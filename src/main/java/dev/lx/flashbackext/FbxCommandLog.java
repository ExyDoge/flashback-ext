package dev.lx.flashbackext;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.moulberry.flashback.Flashback;
import com.moulberry.flashback.playback.ReplayPlayer;
import com.moulberry.flashback.playback.ReplayServer;
import com.moulberry.flashback.state.EditorScene;
import com.moulberry.flashback.state.EditorState;
import com.moulberry.flashback.state.KeyframeTrack;
import dev.lx.flashbackext.keyframe.FbxCommandKeyframe;
import dev.lx.flashbackext.keyframe.types.FbxCommandKeyframeType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 命令进时间轴：预览期观众命令（MixinServerGamePacketListenerImpl 捕获，仅 ReplayServer）
 * 直接写成「命令 (FBX)」关键帧——同 tick 已有关键帧则追加为下一条命令。
 * ~ 相对坐标（可带偏移）在捕获时按观众当时位置固定为绝对坐标（聊天栏提示转换结果）；
 * /summon 不捕获（回放不保留其实体，聊天栏黄字警告走「FBX 实体」轨道）；重放时 @s 改写为观众名。
 * 旧版日志文件（command_logs/<replayIdentifier>.json）在新会话首个 tick 自动导入关键帧
 * 并改名 .imported；此后命令只有关键帧一条执行路径，不会双重执行。
 * 编辑器写入照抄 Flashback BlockOverride 录制路径：服务器线程 + acquireWrite/release。
 */
public final class FbxCommandLog {
    public static final Logger LOGGER = LoggerFactory.getLogger("FlashbackExt");

    /** 「命令」关键帧执行游标（每服务器）：keyframeTick > last 才执行；seek 回退重置重放。 */
    private static final Map<MinecraftServer, Integer> KF_LAST_RUN_TICK = new WeakHashMap<>();
    private static final Map<MinecraftServer, Boolean> MIGRATED = new WeakHashMap<>();

    private FbxCommandLog() {}

    /** 捕获：观众在预览里执行了命令 → 固定相对坐标 → 写成关键帧。 */
    public static void record(MinecraftServer server, int tick, String mcCommand, ServerPlayer player) {
        try {
            String firstWord = firstWord(mcCommand);
            // 回放基础设施命令不捕获（影响的是观众/回放本身，不是场景）：
            // summon —— 实体入场门关着，预览里也静默失败，导出更不会有，请走「FBX 实体」轨道；
            // gamemode —— 改的是观众 ReplayPlayer 自己的模式，会破坏旁观相机，与场景无关。
            if (firstWord.equals("summon")) {
                showOverlay("[FBX] 回放不保留 /summon 创建的实体（预览里不会生成、导出也不会有）——请改用时间轴的「FBX 实体」轨道");
                LOGGER.info("[flashback-ext] tick {}: summon ignored (use FBX entity track): '{}'", tick, mcCommand);
                return;
            }
            if (firstWord.equals("gamemode")) {
                showOverlay("[FBX] /gamemode 改的是观众视角状态而非场景，已忽略不记录");
                LOGGER.info("[flashback-ext] tick {}: gamemode ignored: '{}'", tick, mcCommand);
                return;
            }
            String fixed = fixRelativeCoordinates(mcCommand, player.position());
            if (!fixed.equals(mcCommand)) {
                showOverlay(String.format("[FBX] 相对坐标已固定为绝对坐标: %s", fixed));
            }
            insertKeyframe(server, tick, fixed);
            // 这条命令刚通过真实聊天执行过一次——把游标拨到 tick，
            // 免得下一 tick 关键帧路径再执行一遍（seek 回退后仍会照常重放）
            KF_LAST_RUN_TICK.put(server, tick);
            LOGGER.info("[flashback-ext] tick {}: command -> FBX_COMMAND keyframe '{}'", tick, fixed);
        } catch (Exception e) {
            LOGGER.error("[flashback-ext] failed to record command", e);
        }
    }

    private static String firstWord(String mcCommand) {
        if (mcCommand == null) {
            return "";
        }
        String word = mcCommand.trim().split("\\s+", 2)[0];
        return word.startsWith("/") ? word.substring(1) : word;
    }

    /** 编辑器内提示（同撤销/粘贴的 overlay）：捕获在服务器线程，须投递到渲染线程。 */
    private static void showOverlay(String text) {
        try {
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            minecraft.submit(() -> com.moulberry.flashback.editor.ui.ReplayUI.setInfoOverlay(text));
        } catch (Exception e) {
            LOGGER.warn("[flashback-ext] failed to show overlay notice", e);
        }
    }

    /** 每 tick（MixinReplayServer TAIL 调）：只剩一件事——旧日志文件一次性迁移。 */
    public static void tick(MinecraftServer server, int currentTick) {
        if (MIGRATED.containsKey(server)) {
            return;
        }
        MIGRATED.put(server, Boolean.TRUE);
        if (Flashback.isExporting() || !(server instanceof ReplayServer replayServer)) {
            return; // 导出会话不迁移，文件保留到下次预览会话
        }
        try {
            Path file = legacyFileFor(server);
            if (!Files.exists(file)) {
                return;
            }
            JsonObject root = com.google.gson.JsonParser.parseString(
                Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            int count = 0;
            for (JsonElement element : root.getAsJsonArray("commands")) {
                JsonObject obj = element.getAsJsonObject();
                insertKeyframe(server, obj.get("tick").getAsInt(), obj.get("cmd").getAsString());
                count++;
            }
            Files.move(file, file.resolveSibling(file.getFileName().toString() + ".imported"));
            LOGGER.info("[flashback-ext] imported {} legacy recorded commands into FBX_COMMAND track", count);
        } catch (Exception e) {
            LOGGER.error("[flashback-ext] legacy command log migration failed", e);
        }
    }

    /** 原生「命令」关键帧路径（FbxKeyframeChangeCommand 每 tick 调）：
     *  同一关键帧 tick 只执行一次；seek 回退（currentTick 倒退）重置游标，随时间轴重放；
     *  大跳转只执行落点所在关键帧（与"seek 不回放过程"一致）。 */
    public static void applyKeyframeTick(MinecraftServer server, int keyframeTick, int currentTick, List<String> commands) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        try {
            int last = KF_LAST_RUN_TICK.getOrDefault(server, Integer.MIN_VALUE);
            if (currentTick < last) {
                last = Integer.MIN_VALUE;
            }
            if (keyframeTick > last) {
                dispatchToServer(server, commands);
                KF_LAST_RUN_TICK.put(server, currentTick);
            }
        } catch (Exception e) {
            LOGGER.error("[flashback-ext] keyframe command failed", e);
        }
    }

    /** 写关键帧：找第一条「命令 (FBX)」轨道（没有则新建），
     *  同 tick 已有关键帧就追加命令（去重），否则放新关键帧。 */
    private static void insertKeyframe(MinecraftServer server, int tick, String fixedCommand) {
        if (!(server instanceof ReplayServer replayServer) || Flashback.isExporting()) {
            return;
        }
        EditorState editorState = replayServer.getEditorState();
        long stamp = editorState.acquireWrite();
        try {
            EditorScene scene = editorState.getCurrentScene(stamp);
            for (KeyframeTrack track : scene.keyframeTracks) {
                if (track.keyframeType == FbxCommandKeyframeType.INSTANCE) {
                    if (track.keyframesByTick.get(tick) instanceof FbxCommandKeyframe existing) {
                        if (!existing.commands.contains(fixedCommand)) {
                            existing.commands.add(fixedCommand);
                        }
                    } else {
                        track.keyframesByTick.put(tick, new FbxCommandKeyframe(List.of(fixedCommand)));
                    }
                    return;
                }
            }
            KeyframeTrack track = new KeyframeTrack(FbxCommandKeyframeType.INSTANCE);
            track.keyframesByTick.put(tick, new FbxCommandKeyframe(List.of(fixedCommand)));
            scene.keyframeTracks.add(track);
        } finally {
            editorState.release(stamp);
        }
    }

    /** 通过 Minecraft 命令分发器执行（非 SQL；/damage 等斜杠命令）。 */
    private static void dispatchToServer(MinecraftServer server, List<String> mcCommands) {
        String viewerName = viewerName(server);
        for (String mcCommand : mcCommands) {
            try {
                var commandSourceStack = server.createCommandSourceStack();
                server.getCommands().performPrefixedCommand(commandSourceStack, rewriteAtSelf(mcCommand, viewerName));
            } catch (Exception e) {
                LOGGER.error("[flashback-ext] command dispatch failed: {}", mcCommand, e);
            }
        }
    }

    /** @s 在控制台源下没有"自己"——重放时把 @s（可带选择器参数）整体替换成观众玩家名（带引号）。 */
    static String rewriteAtSelf(String mcCommand, String viewerName) {
        if (mcCommand == null || !mcCommand.contains("@s")) {
            return mcCommand;
        }
        return mcCommand.replaceAll("(?<![\\w])@s(?:\\[[^\\]]*\\])?",
            java.util.regex.Matcher.quoteReplacement("\"" + viewerName + "\""));
    }

    private static String viewerName(MinecraftServer server) {
        try {
            return server.getPlayerList().getPlayers().stream()
                .filter(p -> p instanceof ReplayPlayer)
                .map(p -> p.getGameProfile().name())
                .findFirst().orElse("Replay Viewer");
        } catch (Exception e) {
            return "Replay Viewer";
        }
    }

    /**
     * 把命令里的 ~ 相对坐标（~、~5、~-1.5）按 base 固定为录制时刻的绝对坐标。
     * 连续的坐标类 token 为一组，组内第 n 个 token 的轴 = n%3（x,y,z）——
     * 兼容混合写法（`summon pig 10 ~ ~`）和一组多个三元组（`fill x ~ z x ~ z`）。
     * 引号内的内容不动；^ 本地坐标暂不改写（原样保留并警告，需手动改关键帧）。
     */
    static String fixRelativeCoordinates(String mcCommand, Vec3 base) {
        if (mcCommand == null || !mcCommand.contains("~")) {
            return mcCommand;
        }
        List<String> tokens = tokenize(mcCommand);
        boolean warnedCaret = false;
        int i = 0;
        while (i < tokens.size()) {
            if (!isCoordToken(tokens.get(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < tokens.size() && isCoordToken(tokens.get(i))) {
                i++;
            }
            for (int n = start; n < i; n++) {
                String token = tokens.get(n);
                if (token.startsWith("^")) {
                    if (!warnedCaret) {
                        warnedCaret = true;
                        LOGGER.warn("[flashback-ext] '^' local coords not auto-fixed: '{}' (edit the keyframe manually)", mcCommand);
                    }
                } else if (token.startsWith("~")) {
                    double delta = token.length() > 1 ? Double.parseDouble(token.substring(1)) : 0.0;
                    // 轴 = 组内第几个 token（n - start），不是全局下标
                    double axisValue = switch ((n - start) % 3) {
                        case 0 -> base.x;
                        case 1 -> base.y;
                        default -> base.z;
                    };
                    tokens.set(n, fmt(axisValue + delta));
                }
            }
        }
        return String.join(" ", tokens);
    }

    private static boolean isCoordToken(String token) {
        return token.startsWith("~") || token.startsWith("^")
            || ABS_NUMBER.matcher(token).matches();
    }

    private static final java.util.regex.Pattern ABS_NUMBER =
        java.util.regex.Pattern.compile("^[-+]?[0-9]+(?:\\.[0-9]+)?$");

    /** 按空白切 token，但引号（'/")内的空白不切，反斜杠可转义引号。 */
    private static List<String> tokenize(String command) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (quote != 0) {
                current.append(c);
                if (c == '\\' && i + 1 < command.length()) {
                    current.append(command.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                inToken = true;
                current.append(c);
            } else if (Character.isWhitespace(c)) {
                if (inToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                }
            } else {
                inToken = true;
                current.append(c);
            }
        }
        if (inToken) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static String fmt(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
    }

    /**
     * 存档 key 必须用 metadata.replayIdentifier（回放文件内持久化的稳定 UUID），
     * 不能用 ReplayServer.playbackUUID —— 那是每次打开回放都随机生成的会话 ID。
     */
    private static Path legacyFileFor(MinecraftServer server) {
        String name = "unknown";
        if (server instanceof ReplayServer replayServer) {
            try {
                name = replayServer.getMetadata().replayIdentifier.toString();
            } catch (Exception ignored) {
            }
        }
        return Flashback.getDataDirectory()
            .resolve("flashback_ext_command_logs")
            .resolve(name + ".json");
    }
}
