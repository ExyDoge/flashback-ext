package dev.lx.flashbackext;

import com.sun.net.httpserver.HttpServer;
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 功能 1：tick → 资源包切换。
 * <p>
 * 复用原版"服务端资源包"协议：Flashback 的回放假服务端（ReplayServer extends
 * IntegratedServer）在目标 tick 广播 {@code ClientboundResourcePackPush/PopPacket}，
 * 客户端按原版流程下载并分层应用——不碰用户的全局资源包设置，pop 即完全卸载。
 * 客户端侧的接收/应用由 Flashback 自己的接管 mixin 直通
 * {@code DownloadedPackSource.pushPack}（我们只负责在服务端把包广播出去）。
 * 本地 zip 由 127.0.0.1 回环 HTTP 服务按需流式托管。
 */
public final class FbxPackService {
    public static final Logger LOGGER = LoggerFactory.getLogger("FlashbackExt");

    private record ServedPack(String url, String hashHex, Path file, UUID id) {}

    /** 每个 ReplayServer 实例一份的推送状态（WeakHashMap，回放关闭自动清理）。 */
    private static final class ServerState {
        String activePath;
        UUID activeId;
        int lastViewers;
        int pushCount;
        int lastPushTick;
        /** 客户端世界重建（wipe）后的补推冷却：风暴期不推，稳定后再推一次。 */
        long wipeCooldownUntilMillis;
    }

    private static final Map<MinecraftServer, ServerState> STATES = new WeakHashMap<>();
    /** 客户端已确认进入应用层的包（MixinDownloadedPackSource 回填）——确认后不再重推。 */
    private static final Set<UUID> CLIENT_CONFIRMED = ConcurrentHashMap.newKeySet();
    private static final Map<String, ServedPack> SERVED_BY_PATH = new ConcurrentHashMap<>();
    private static final Set<String> WARNED_MISSING = ConcurrentHashMap.newKeySet();
    private static volatile HttpServer httpServer;
    /**
     * 原生时间轴关键帧最后一次应用的 tick（FbxKeyframeChangePackSwitch 回填）。
     * 该 tick 内 JSON 配置同步自动让位，避免两套系统互相覆盖。
     */
    private static volatile int nativeTouchedTick = Integer.MIN_VALUE;

    private FbxPackService() {}

    /** MixinDownloadedPackSource 在客户端侧回填：该包已进入下载/应用层，传输层无需再重试。 */
    public static void onClientConfirmed(UUID packId) {
        CLIENT_CONFIRMED.add(packId);
    }

    /**
     * 客户端探针发现"清空全部服务端包"的 POP（Flashback 在观众入服和每次维度切换时都会发）。
     * 把当前包标记为"客户端已丢"，让下一次 sync 直接补推（不占用传输重试的次数上限）。
     */
    public static void onClientWipedAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        ServerState state = STATES.get(server);
        if (state == null) {
            return;
        }
        // wipe 风暴（seek 反复重建世界）期间不补推：推了也会被下一次重建清掉，
        // 客户端下载反复重启永远完不成。冷却 2 秒，风暴结束后补推一次。
        state.wipeCooldownUntilMillis = System.currentTimeMillis() + 2000;
        if (state.activeId == null) {
            return;
        }
        LOGGER.info("[flashback-ext] client wiped all server packs -> re-push after cooldown ({})", state.activePath);
        CLIENT_CONFIRMED.remove(state.activeId);
        state.activeId = null;
        state.activePath = null;
        state.pushCount = 0;
    }

    /** 供 mixin 在 ReplayServer.tickServer TAIL 调用；任何异常都不能炸掉回放。 */
    public static void sync(MinecraftServer server, int tick) {
        try {
            if (nativeTouchedTick >= tick - 1) {
                // 本 tick（或上一 tick——applyKeyframes 先于 handleActions，currentTick 差一）
                // 原生时间轴关键帧已接管资源包，JSON 配置让位。
                // 原生轨道存在时 change.apply 每 tick 触发，此条件恒成立；
                // 轨道不存在时 nativeTouchedTick 停在旧值，JSON 正常接管。
                return;
            }
            PlayerList playerList = server.getPlayerList();
            if (playerList == null) {
                return;
            }
            List<FbxConfig.PackEvent> events = FbxConfig.get().packEvents();
            String desired = desiredPack(events, tick);
            if (desired != null) {
                if (!Files.isRegularFile(Path.of(desired))) {
                    if (WARNED_MISSING.add(desired)) {
                        LOGGER.warn("[flashback-ext] tick {}: pack file missing, ignored: {}", tick, desired);
                    }
                    desired = null;
                }
            }

            boolean[] fresh = {false};
            ServerState state = STATES.computeIfAbsent(server, s -> {
                fresh[0] = true;
                return new ServerState();
            });
            if (fresh[0]) {
                // 新回放会话：客户端的确认记录全部作废（上一次会话的确认对本次无效）
                CLIENT_CONFIRMED.clear();
            }
            // wipe 风暴冷却期：不推（推了也会被下一次重建清掉）
            if (System.currentTimeMillis() < state.wipeCooldownUntilMillis) {
                return;
            }
            // 只数真实观众（ReplayPlayer）；FlashbackFakePlayer 也在 playerList 里，会把计数吹大
            int viewers = (int) playerList.getPlayers().stream()
                .filter(p -> p instanceof com.moulberry.flashback.playback.ReplayPlayer).count();
            // 观众在推包之后才接入（回放刚打开）：补推当前包
            boolean viewerJoined = state.activeId != null && viewers > 0 && state.lastViewers == 0;
            state.lastViewers = viewers;

            // 推送可能落在观众连接还在 configuration 阶段时被丢掉：确认前最多重推到 2 次为止
            boolean confirmed = state.activeId != null && CLIENT_CONFIRMED.contains(state.activeId);
            boolean needRetry = state.activeId != null && viewers > 0 && !confirmed
                && state.pushCount < 2 && tick - state.lastPushTick >= 40;

            if (!viewerJoined && !needRetry && Objects.equals(state.activePath, desired)) {
                return;
            }
            boolean isRetry = needRetry && Objects.equals(state.activePath, desired);

            if (state.activeId != null) {
                playerList.broadcastAll(new ClientboundResourcePackPopPacket(Optional.of(state.activeId)));
                state.activeId = null;
            }
            if (desired != null) {
                ServedPack served = serve(Path.of(desired));
                playerList.broadcastAll(new ClientboundResourcePackPushPacket(
                    served.id(), served.url(), served.hashHex(), true, Optional.empty()));
                state.activeId = served.id();
                state.pushCount = isRetry || viewerJoined ? state.pushCount + 1 : 1;
                state.lastPushTick = tick;
                FbxExportGate.arm();
                LOGGER.info("[flashback-ext] tick {}: pushed pack -> {} (viewers={}, attempt={}, confirmed={})",
                    tick, desired, viewers, state.pushCount, CLIENT_CONFIRMED.contains(served.id()));
            } else {
                state.pushCount = 0;
                state.activePath = desired;
                LOGGER.info("[flashback-ext] tick {}: active pack -> <none> (viewers={})", tick, viewers);
                return;
            }
            state.activePath = desired;
        } catch (Exception e) {
            LOGGER.error("[flashback-ext] pack sync failed (tick {})", tick, e);
        }
    }

    /**
     * 原生时间轴关键帧驱动入口（FbxKeyframeChangePackSwitch.apply 每 tick 调用）。
     * 与 sync 共用同一份 ServerState，保证 pop/push 与 wipe 补推不打架。
     */
    public static void applyKeyedPack(MinecraftServer server, String desiredRaw) {
        try {
            PlayerList playerList = server.getPlayerList();
            if (playerList == null) {
                return;
            }
            String desired = desiredRaw;
            if (desired != null) {
                if (!Files.isRegularFile(Path.of(desired))) {
                    if (WARNED_MISSING.add(desired)) {
                        LOGGER.warn("[flashback-ext] keyed pack file missing, ignored: {}", desired);
                    }
                    desired = null;
                }
            }
            ServerState state = STATES.computeIfAbsent(server, s -> new ServerState());
            // wipe 风暴冷却期：不推（推了也会被下一次重建清掉）
            if (System.currentTimeMillis() < state.wipeCooldownUntilMillis) {
                return;
            }
            state.lastViewers = (int) playerList.getPlayers().stream()
                .filter(p -> p instanceof com.moulberry.flashback.playback.ReplayPlayer).count();
            if (Objects.equals(state.activePath, desired)) {
                return;
            }
            if (state.activeId != null) {
                playerList.broadcastAll(new ClientboundResourcePackPopPacket(Optional.of(state.activeId)));
                state.activeId = null;
            }
            if (desired != null) {
                ServedPack served = serve(Path.of(desired));
                playerList.broadcastAll(new ClientboundResourcePackPushPacket(
                    served.id(), served.url(), served.hashHex(), true, Optional.empty()));
                state.activeId = served.id();
                FbxExportGate.arm();
                LOGGER.info("[flashback-ext] keyed pack -> {}", desired);
            }
            state.activePath = desired;
        } catch (Exception e) {
            LOGGER.error("[flashback-ext] keyed pack sync failed", e);
        }
    }

    /** tick 处的应有包 = events 中 tick <= 该 tick 的最后一条（列表已按 tick 升序）。 */
    private static String desiredPack(List<FbxConfig.PackEvent> events, int tick) {
        String pack = null;
        for (FbxConfig.PackEvent event : events) {
            if (event.tick() <= tick) {
                pack = event.pack();
            } else {
                break;
            }
        }
        return pack;
    }

    /** FbxKeyframeChangePackSwitch 回填：本 tick 原生关键帧已接管。 */
    public static void markNativeTouched(int tick) {
        nativeTouchedTick = tick;
    }

    /** 客户端关闭时调用：停掉回环 HTTP 服务（其线程非守护，不停会导致 JVM 退出挂起）。 */
    public static void shutdown() {        synchronized (FbxPackService.class) {
            if (httpServer != null) {
                httpServer.stop(0);
                httpServer = null;
                LOGGER.info("[flashback-ext] local pack server stopped");
            }
            SERVED_BY_PATH.clear();
            WARNED_MISSING.clear();
            CLIENT_CONFIRMED.clear();
            STATES.clear();
        }
    }

    private static ServedPack serve(Path packPath) throws IOException {
        ServedPack cached = SERVED_BY_PATH.get(packPath.toString());
        if (cached != null) {
            return cached;
        }
        byte[] bytes = Files.readAllBytes(packPath);
        // SHA-1 是原版资源包协议的固定要求（hash 字段就是 40 位 SHA-1），非安全用途
        java.security.MessageDigest digest;
        try {
            digest = java.security.MessageDigest.getInstance("SHA-1");
        } catch (Exception e) {
            throw new IOException("SHA-1 unavailable", e);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest(bytes)) {
            hex.append(String.format("%02x", b));
        }
        String hashHex = hex.toString();
        ensureServer();
        String url = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/fbx/" + hashHex + ".zip";
        ServedPack served = new ServedPack(url, hashHex, packPath,
            UUID.nameUUIDFromBytes(hashHex.getBytes(StandardCharsets.US_ASCII)));
        SERVED_BY_PATH.put(packPath.toString(), served);
        LOGGER.info("[flashback-ext] serving {} ({} bytes) at {}", packPath, bytes.length, url);
        return served;
    }

    private static void ensureServer() throws IOException {
        if (httpServer != null) {
            return;
        }
        synchronized (FbxPackService.class) {
            if (httpServer != null) {
                return;
            }
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                try {
                    String path = exchange.getRequestURI().getPath();
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    String hash = name.endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
                    ServedPack served = null;
                    for (ServedPack candidate : SERVED_BY_PATH.values()) {
                        if (candidate.hashHex().equals(hash)) {
                            served = candidate;
                            break;
                        }
                    }
                    if (served == null || !Files.isRegularFile(served.file())) {
                        exchange.sendResponseHeaders(404, -1);
                    } else {
                        // 流式发送：zip 不驻留堆内存
                        byte[] bytes = Files.readAllBytes(served.file());
                        exchange.getResponseHeaders().set("Content-Type", "application/zip");
                        exchange.sendResponseHeaders(200, bytes.length);
                        try (var out = exchange.getResponseBody()) {
                            out.write(bytes);
                        }
                    }
                } finally {
                    exchange.close();
                }
            });
            server.setExecutor(null);
            server.start();
            httpServer = server;
            LOGGER.info("[flashback-ext] local pack server listening on {}", server.getAddress());
        }
    }
}
