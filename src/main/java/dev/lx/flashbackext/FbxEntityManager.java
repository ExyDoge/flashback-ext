package dev.lx.flashbackext;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 功能 2：回放世界实体 summon + 逐 tick 驱动（无 AI，位置完全由配置关键帧决定）。
 * <p>
 * 假服务端（ReplayServer）是真服务端：{@code addFreshEntity} 后原版同步链路自动生成/
 * 移动/移除包到观众客户端。实体 ID 取 -20 亿区段，避开录制数据（正数）与回放观众
 * （-9.8 亿区段）。
 */
public final class FbxEntityManager {
    private static final AtomicInteger NEXT_ID = new AtomicInteger(-2_000_000_000);

    private static final Map<MinecraftServer, Map<String, Entity>> LIVE = new WeakHashMap<>();
    /** 原生时间轴关键帧驱动的实体（与 JSON 配置驱动的 LIVE 分开簿记，互不清场）。 */
    private static final Map<MinecraftServer, Map<String, Entity>> NATIVE_LIVE = new WeakHashMap<>();
    /** 原生实体当前生效的 SNBT（用于检测 NBT 关键帧变化 → 活体注入）。 */
    private static final Map<MinecraftServer, Map<String, String>> NATIVE_NBT = new WeakHashMap<>();
    /** 原生实体上一 tick 应用的关键帧位姿（差量驱动：锚点间相对移动，命令效果可叠加）。 */
    private static final Map<MinecraftServer, Map<String, double[]>> NATIVE_LAST_POSE = new WeakHashMap<>();
    private static final Map<MinecraftServer, Map<String, Integer>> NATIVE_LAST_TICK = new WeakHashMap<>();
    /** 活体注入 NBT 时剥掉的字段：避免打断插值与实体跟踪。 */
    private static final List<String> NBT_BLOCKED = List.of(
        "id", "UUID", "Pos", "Motion", "Rotation", "OnGround", "Air", "PortalCooldown", "Health");
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private FbxEntityManager() {}

    /** 供 mixin 在 ReplayServer.tickServer TAIL 调用（与资源包同步同一个注入点）。 */
    public static void tick(MinecraftServer server, int currentTick) {
        List<FbxConfig.EntityDef> defs = FbxConfig.get().entities();
        Map<String, Entity> live = null;
        for (FbxConfig.EntityDef def : defs) {
            if (live == null) {
                live = LIVE.computeIfAbsent(server, s -> new HashMap<>());
            }
            boolean shouldExist = currentTick >= def.spawnTick()
                && (def.removeTick() <= 0 || currentTick < def.removeTick());
            Entity entity = live.get(def.id());
            if (shouldExist && entity != null && entity.isRemoved()) {
                live.remove(def.id());
                entity = null;
            }
            if (shouldExist && entity == null) {
                entity = spawn(server, def, currentTick);
                if (entity != null) {
                    live.put(def.id(), entity);
                }
            } else if (!shouldExist && entity != null) {
                entity.discard();
                live.remove(def.id());
                FbxPackService.LOGGER.info("[flashback-ext] tick {}: removed entity '{}'", currentTick, def.id());
                entity = null;
            }
            if (entity != null) {
                double[] pose = poseAt(def, currentTick);
                entity.absSnapTo(pose[0], pose[1], pose[2], (float) pose[3], (float) pose[4]);
                if (entity instanceof LivingEntity living) {
                    living.yHeadRot = (float) pose[3];
                    living.yBodyRot = (float) pose[3];
                }
            }
        }
        // 配置里删除的条目要及时清场（热重载语义）
        if (live != null && !live.isEmpty()) {
            Set<String> valid = defs.stream().map(FbxConfig.EntityDef::id).collect(Collectors.toSet());
            Iterator<Map.Entry<String, Entity>> iterator = live.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, Entity> entry = iterator.next();
                if (!valid.contains(entry.getKey())) {
                    entry.getValue().discard();
                    iterator.remove();
                    FbxPackService.LOGGER.info("[flashback-ext] discarded orphan entity '{}'", entry.getKey());
                }
            }
        }
    }

    /** 原生时间轴关键帧驱动入口（FbxKeyframeChangeEntityPose.apply 每 tick 调用）。 */
    public static void applyKeyedPose(MinecraftServer server, String entityId, String entityType, String dimension,
                                      double x, double y, double z, float yaw, float pitch, boolean remove,
                                      String nbt) {
        try {
            int currentTick = ((dev.lx.flashbackext.mixin.ReplayServerAccessor) server)
                .flashbackext$currentTick();
            Map<String, Entity> live = NATIVE_LIVE.computeIfAbsent(server, s -> new HashMap<>());
            Map<String, String> liveNbt = NATIVE_NBT.computeIfAbsent(server, s -> new HashMap<>());
            Entity entity = live.get(entityId);
            if (remove) {
                if (entity != null && !entity.isRemoved()) {
                    entity.discard();
                    FbxPackService.LOGGER.info("[flashback-ext] keyed entity '{}' removed", entityId);
                }
                live.remove(entityId);
                liveNbt.remove(entityId);
                NATIVE_LAST_POSE.computeIfAbsent(server, s -> new HashMap<>()).remove(entityId);
                NATIVE_LAST_TICK.computeIfAbsent(server, s -> new HashMap<>()).remove(entityId);
                return;
            }
            if (entity != null && entity.isRemoved()) {
                live.remove(entityId);
                liveNbt.remove(entityId);
                entity = null;
            }
            // 维度留空 = 跟随相机所在维度
            String dim = dimension == null || dimension.isBlank()
                ? net.minecraft.client.Minecraft.getInstance().level.dimension().identifier().toString()
                : dimension;
            if (entity == null) {
                entity = spawnByKey(server, entityId, entityType, dim, x, y, z, yaw, pitch);
                if (entity == null) {
                    return;
                }
                live.put(entityId, entity);
                liveNbt.remove(entityId);
            }
            // NBT 关键帧变化 → 活体注入（剥掉位置/身份类字段，不打断插值与跟踪）
            if (nbt != null && !nbt.equals(liveNbt.get(entityId))) {
                applyLiveNbt(entity, level(server, dim), nbt);
                liveNbt.put(entityId, nbt);
            }
            // 位姿驱动（差量模型）：关键帧 tick 硬锚定；锚点之间按相邻关键帧的位姿差
            // 相对移动——/tp、击退等命令效果作为偏移保留，到下一个关键帧才收敛回路径。
            // 刚生成 / seek 跳跃（tick 不连续）时重新锚定。
            Map<String, Integer> lastTicks = NATIVE_LAST_TICK.computeIfAbsent(server, s -> new HashMap<>());
            Integer lastTick = lastTicks.get(entityId);
            boolean reanchor = entity == null || lastTick == null || currentTick != lastTick + 1;
            if (reanchor) {
                entity.absSnapTo(x, y, z, yaw, pitch);
            } else {
                double[] lastPose = NATIVE_LAST_POSE.computeIfAbsent(server, s -> new HashMap<>())
                    .get(entityId);
                if (lastPose == null) {
                    entity.absSnapTo(x, y, z, yaw, pitch);
                } else {
                    entity.absSnapTo(
                        entity.getX() + (x - lastPose[0]),
                        entity.getY() + (y - lastPose[1]),
                        entity.getZ() + (z - lastPose[2]),
                        yaw, pitch);
                }
            }
            NATIVE_LAST_POSE.computeIfAbsent(server, s -> new HashMap<>())
                .put(entityId, new double[]{x, y, z});
            lastTicks.put(entityId, currentTick);
            if (entity instanceof LivingEntity living) {
                living.yHeadRot = yaw;
                living.yBodyRot = yaw;
            }
        } catch (Exception e) {
            FbxPackService.LOGGER.error("[flashback-ext] keyed pose failed for '{}'", entityId, e);
        }
    }

    private static ServerLevel level(MinecraftServer server, String dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)));
    }

    private static void applyLiveNbt(Entity entity, ServerLevel level, String nbt) {
        try {
            net.minecraft.nbt.CompoundTag tag = net.minecraft.nbt.TagParser.parseCompoundFully(nbt);
            for (String blocked : NBT_BLOCKED) {
                tag.remove(blocked);
            }
            var input = net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), tag);
            entity.load(input);
            FbxPackService.LOGGER.info("[flashback-ext] live-injected NBT into entity");
        } catch (Exception e) {
            FbxPackService.LOGGER.error("[flashback-ext] failed to inject NBT (skipping)", e);
        }
    }

    private static Entity spawnByKey(MinecraftServer server, String entityId, String entityType, String dimension,
                                     double x, double y, double z, float yaw, float pitch) {
        try {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
                .getOptional(Identifier.parse(entityType))
                .orElse(null);
            if (type == null) {
                warnOnce("ktype:" + entityType, "unknown entity type '{}'", entityType);
                return null;
            }
            ServerLevel level = server.getLevel(
                ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)));
            if (level == null) {
                warnOnce("kdim:" + dimension, "unknown dimension '{}'", dimension);
                return null;
            }
            Entity entity = type.create(level, EntitySpawnReason.COMMAND);
            if (entity == null) {
                return null;
            }
            entity.setId(NEXT_ID.getAndDecrement());
            entity.absSnapTo(x, y, z, yaw, pitch);
            entity.addTag("fbx_entity");
            String nameTag = entityId.replaceAll("[^a-zA-Z0-9_.+-]", "_");
            if (!nameTag.isBlank()) {
                entity.addTag(nameTag);
            }
            com.moulberry.flashback.ext.ServerLevelExt levelExt =
                (com.moulberry.flashback.ext.ServerLevelExt) level;
            levelExt.flashback$setCanSpawnEntities(true);
            try {
                level.addFreshEntity(entity);
                level.getChunkSource().addTicketWithRadius(
                    com.moulberry.flashback.playback.ReplayServer.ENTITY_LOAD_TICKET,
                    ChunkPos.containing(entity.blockPosition()), 3);
            } finally {
                levelExt.flashback$setCanSpawnEntities(false);
            }
            FbxPackService.LOGGER.info("[flashback-ext] keyed entity '{}' ({}) spawned at {},{},{} in {}",
                entityId, entityType, String.format("%.1f", x), String.format("%.1f", y),
                String.format("%.1f", z), dimension);
            return entity;
        } catch (Exception e) {
            FbxPackService.LOGGER.error("[flashback-ext] failed to spawn keyed entity '{}'", entityId, e);
            return null;
        }
    }

    private static Entity spawn(MinecraftServer server, FbxConfig.EntityDef def, int tick) {
        try {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
                .getOptional(Identifier.parse(def.entityType()))
                .orElse(null);
            if (type == null) {
                warnOnce("type:" + def.entityType(), "unknown entity type '{}'", def.entityType());
                return null;
            }
            ServerLevel level = server.getLevel(
                ResourceKey.create(Registries.DIMENSION, Identifier.parse(def.dimension())));
            if (level == null) {
                warnOnce("dim:" + def.dimension(), "unknown dimension '{}'", def.dimension());
                return null;
            }
            Entity entity = type.create(level, EntitySpawnReason.COMMAND);
            if (entity == null) {
                warnOnce("create:" + def.entityType(), "type refused to create: '{}'", def.entityType());
                return null;
            }
            entity.setId(NEXT_ID.getAndDecrement());
            double[] pose = poseAt(def, def.spawnTick());
            entity.absSnapTo(pose[0], pose[1], pose[2], (float) pose[3], (float) pose[4]);
            if (!level.hasChunkAt(entity.blockPosition())) {
                warnOnce("chunk:" + def.id(),
                    "spawn position of '{}' is outside the replay's loaded chunks; entity may stay invisible",
                    def.id());
            }
            // Flashback 在 ServerLevel 上有"禁止自然刷怪"的门（MixinServerLevel：
            // 非 Player 且 !canSpawnEntities 的 addFreshEntity 会被静默拦截），
            // 录制实体入场前都会把门打开——我们必须照做，否则实体进不了世界
            com.moulberry.flashback.ext.ServerLevelExt levelExt =
                (com.moulberry.flashback.ext.ServerLevelExt) level;
            levelExt.flashback$setCanSpawnEntities(true);
            try {
                level.addFreshEntity(entity);
                level.getChunkSource().addTicketWithRadius(
                    com.moulberry.flashback.playback.ReplayServer.ENTITY_LOAD_TICKET,
                    ChunkPos.containing(entity.blockPosition()), 3);
            } finally {
                levelExt.flashback$setCanSpawnEntities(false);
            }
            for (var player : server.getPlayerList().getPlayers()) {
                if (player instanceof com.moulberry.flashback.playback.ReplayPlayer viewer) {
                    double dist = Math.sqrt(viewer.distanceToSqr(entity));
                    FbxPackService.LOGGER.info("[flashback-ext] spawn '{}': viewer '{}' at {},{} is {} blocks away "
                            + "(超过实体跟踪范围则客户端不可见)",
                        def.id(), viewer.getGameProfile().name(),
                        String.format("%.0f", viewer.getX()), String.format("%.0f", viewer.getZ()),
                        String.format("%.0f", dist));
                }
            }
            FbxPackService.LOGGER.info("[flashback-ext] tick {}: spawned '{}' ({}) at {},{},{} in {}",
                tick, def.id(), def.entityType(), pose[0], pose[1], pose[2], def.dimension());
            return entity;
        } catch (Exception e) {
            FbxPackService.LOGGER.error("[flashback-ext] failed to spawn entity '{}'", def.id(), e);
            return null;
        }
    }

    /**
     * tick 处的应有位姿，返回布局统一为 [x, y, z, yaw, pitch]（注意不是 key 的
     * [tick, x, y, z, yaw, pitch]）：key 范围外取端点；interp = none（阶梯）/ linear /
     * smooth（段内 smoothstep）；yaw 走最短弧。
     */
    private static double[] poseAt(FbxConfig.EntityDef def, int tick) {
        List<double[]> keys = def.keys();
        if (keys.isEmpty()) {
            return new double[]{0, 0, 0, 0, 0};
        }
        if (keys.size() == 1) {
            return keyPose(keys.get(0));
        }
        double[] first = keys.get(0);
        double[] last = keys.get(keys.size() - 1);
        if (tick <= first[0]) {
            return keyPose(first);
        }
        if (tick >= last[0]) {
            return keyPose(last);
        }
        if ("none".equals(def.interp())) {
            double[] best = first;
            for (double[] key : keys) {
                if (key[0] <= tick) {
                    best = key;
                } else {
                    break;
                }
            }
            return keyPose(best);
        }
        double[] a = first;
        double[] b = last;
        for (int i = 0; i + 1 < keys.size(); i++) {
            double[] k0 = keys.get(i);
            double[] k1 = keys.get(i + 1);
            if (tick >= k0[0] && tick <= k1[0]) {
                a = k0;
                b = k1;
                break;
            }
        }
        double span = b[0] - a[0];
        double t = span <= 0 ? 0 : (tick - a[0]) / span;
        if ("smooth".equals(def.interp())) {
            t = t * t * (3 - 2 * t);
        }
        return new double[]{
            a[1] + (b[1] - a[1]) * t,
            a[2] + (b[2] - a[2]) * t,
            a[3] + (b[3] - a[3]) * t,
            a[4] + (((b[4] - a[4] + 540) % 360) - 180) * t,
            a[5] + (b[5] - a[5]) * t
        };
    }

    /** key 的 [tick, x, y, z, yaw, pitch] → 位姿 [x, y, z, yaw, pitch]。 */
    private static double[] keyPose(double[] key) {
        return new double[]{key[1], key[2], key[3], key[4], key[5]};
    }

    private static void warnOnce(String key, String message, Object arg) {
        if (WARNED.add(key)) {
            FbxPackService.LOGGER.warn("[flashback-ext] " + message, arg);
        }
    }
}
