package dev.lx.flashbackext;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * {@code <实例>/config/flashbackext.json} 的统一解析（资源包事件 + 实体编排），
 * 按文件 mtime 热重载；缺失时自动写出默认配置。
 */
public final class FbxConfig {
    public record PackEvent(int tick, String pack) {}

    /**
     * @param id      稳定标识（同 id 的实体跨 seek 保持唯一）
     * @param keys    [tick, x, y, z, yaw, pitch]，按 tick 升序；单个 key 即静止实体
     */
    public record EntityDef(String id, String entityType, String dimension, int spawnTick, int removeTick,
                            String interp, List<double[]> keys) {}

    public record Config(List<PackEvent> packEvents, List<EntityDef> entities) {}

    private static volatile Config cached;
    private static volatile Path loadedFrom;
    private static volatile FileTime loadedMtime;

    private FbxConfig() {}

    public static Config get() {
        Path cfg = FabricLoader.getInstance().getConfigDir().resolve("flashbackext.json");
        try {
            FileTime mtime = Files.exists(cfg) ? Files.getLastModifiedTime(cfg) : null;
            Config current = cached;
            if (current != null && cfg.equals(loadedFrom) && Objects.equals(mtime, loadedMtime)) {
                return current;
            }
            Config parsed = parseOrCreate(cfg);
            loadedFrom = cfg;
            loadedMtime = mtime;
            cached = parsed;
            FbxPackService.LOGGER.info("[flashback-ext] config loaded: {} pack events, {} entities",
                parsed.packEvents().size(), parsed.entities().size());
            return parsed;
        } catch (Exception e) {
            FbxPackService.LOGGER.error("[flashback-ext] failed to load config, keeping previous", e);
            Config current = cached;
            return current != null ? current : new Config(List.of(), List.of());
        }
    }

    private static Config parseOrCreate(Path cfg) throws IOException {
        if (!Files.exists(cfg)) {
            String example = """
                {
                  "events": [
                    { "tick": 0, "pack": null }
                  ],
                  "entities": [
                  ]
                }
                """;
            Files.createDirectories(cfg.getParent());
            Files.writeString(cfg, example, StandardCharsets.UTF_8);
            FbxPackService.LOGGER.info("[flashback-ext] wrote default config to {}", cfg);
        }
        JsonObject root = JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8)).getAsJsonObject();

        List<PackEvent> events = new ArrayList<>();
        if (root.has("events") && root.get("events").isJsonArray()) {
            for (JsonElement element : root.getAsJsonArray("events")) {
                JsonObject obj = element.getAsJsonObject();
                int tick = obj.get("tick").getAsInt();
                String pack = obj.has("pack") && !obj.get("pack").isJsonNull()
                    ? obj.get("pack").getAsString()
                    : null;
                events.add(new PackEvent(tick, pack));
            }
        }
        events.sort(Comparator.comparingInt(PackEvent::tick));

        List<EntityDef> entities = new ArrayList<>();
        if (root.has("entities") && root.get("entities").isJsonArray()) {
            int autoId = 1;
            for (JsonElement element : root.getAsJsonArray("entities")) {
                JsonObject obj = element.getAsJsonObject();
                String id = obj.has("id") && !obj.get("id").isJsonNull()
                    ? obj.get("id").getAsString()
                    : "entity-" + autoId++;
                String entityType = obj.get("entity").getAsString();
                String dimension = obj.has("dimension") && !obj.get("dimension").isJsonNull()
                    ? obj.get("dimension").getAsString()
                    : "minecraft:overworld";
                int spawnTick = obj.has("spawnTick") ? obj.get("spawnTick").getAsInt() : 0;
                int removeTick = obj.has("removeTick") ? obj.get("removeTick").getAsInt() : -1;
                String interp = obj.has("interp") && !obj.get("interp").isJsonNull()
                    ? obj.get("interp").getAsString()
                    : "linear";
                List<double[]> keys = new ArrayList<>();
                if (obj.has("keys") && obj.get("keys").isJsonArray()) {
                    for (JsonElement keyElement : obj.getAsJsonArray("keys")) {
                        JsonArray arr = keyElement.getAsJsonArray();
                        if (arr.size() < 6) {
                            continue;
                        }
                        double[] key = new double[6];
                        for (int i = 0; i < 6; i++) {
                            key[i] = arr.get(i).getAsDouble();
                        }
                        keys.add(key);
                    }
                    keys.sort(Comparator.comparingDouble(key -> key[0]));
                }
                entities.add(new EntityDef(id, entityType, dimension, spawnTick, removeTick,
                    interp, List.copyOf(keys)));
            }
        }
        return new Config(List.copyOf(events), List.copyOf(entities));
    }
}
