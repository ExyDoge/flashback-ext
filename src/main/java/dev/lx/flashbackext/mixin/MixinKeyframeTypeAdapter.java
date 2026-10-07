package dev.lx.flashbackext.mixin;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import com.moulberry.flashback.keyframe.Keyframe;
import dev.lx.flashbackext.keyframe.FbxCommandKeyframe;
import dev.lx.flashbackext.keyframe.FbxEntityKeyframe;
import dev.lx.flashbackext.keyframe.FbxPackSwitchKeyframe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Type;

/**
 * Keyframe.TypeAdapter 的 deserialize/serialize 都是硬编码 switch——
 * 在 HEAD 注入提前拦截我们自己的关键帧类型（type = "fbx_pack" / "fbx_entity" / "fbx_command"）。
 */
@Mixin(targets = "com.moulberry.flashback.keyframe.Keyframe$TypeAdapter")
public abstract class MixinKeyframeTypeAdapter {

    @Inject(method = "deserialize", at = @At("HEAD"), cancellable = true)
    private void flashbackext$deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context,
                                          CallbackInfoReturnable<Keyframe> cir) {
        if (!json.isJsonObject()) {
            return;
        }
        JsonObject obj = json.getAsJsonObject();
        String type = obj.has("type") ? obj.get("type").getAsString() : null;
        if ("fbx_pack".equals(type)) {
            cir.setReturnValue(new FbxPackSwitchKeyframe.TypeAdapter().deserialize(json, typeOfT, context));
        } else if ("fbx_entity".equals(type)) {
            cir.setReturnValue(new FbxEntityKeyframe.TypeAdapter().deserialize(json, typeOfT, context));
        } else if ("fbx_command".equals(type)) {
            cir.setReturnValue(new FbxCommandKeyframe.TypeAdapter().deserialize(json, typeOfT, context));
        } else if (type == null) {
            // 自愈：0.4.0 的 undo 历史曾把我们的关键帧按 Gson 反射形状写出（无 type 字段），
            // 识别字段形状直接修复，让旧的坏状态文件能正常加载
            if (obj.has("commands")) {
                try {
                    cir.setReturnValue(new FbxCommandKeyframe.TypeAdapter().deserialize(json, typeOfT, context));
                } catch (Exception ignored) {
                }
            } else if (obj.has("entityId")) {
                try {
                    cir.setReturnValue(new FbxEntityKeyframe(
                        obj.get("entityId").getAsString(),
                        obj.has("entityType") ? obj.get("entityType").getAsString() : "minecraft:armor_stand",
                        obj.has("dimension") ? obj.get("dimension").getAsString() : "minecraft:overworld",
                        obj.get("x").getAsDouble(), obj.get("y").getAsDouble(), obj.get("z").getAsDouble(),
                        obj.get("yaw").getAsFloat(), obj.get("pitch").getAsFloat(),
                        obj.has("remove") && obj.get("remove").getAsBoolean(),
                        null,
                        readLegacyInterpolation(obj)));
                } catch (Exception ignored) {
                }
            } else if (obj.has("packPath")) {
                try {
                    cir.setReturnValue(new FbxPackSwitchKeyframe(
                        obj.get("packPath").isJsonNull() ? null : obj.get("packPath").getAsString(),
                        readLegacyInterpolation(obj)));
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static com.moulberry.flashback.keyframe.interpolation.InterpolationType readLegacyInterpolation(JsonObject obj) {
        try {
            String name = obj.has("interpolationType")
                ? obj.get("interpolationType").getAsString()
                : obj.get("interpolation_type").getAsString();
            return com.moulberry.flashback.keyframe.interpolation.InterpolationType.valueOf(name);
        } catch (Exception e) {
            return null;
        }
    }

    @Inject(method = "serialize", at = @At("HEAD"), cancellable = true)
    private void flashbackext$serialize(Keyframe src, Type typeOfSrc, JsonSerializationContext context,
                                        CallbackInfoReturnable<JsonElement> cir) {
        if (src instanceof FbxPackSwitchKeyframe packSwitch) {
            cir.setReturnValue(new FbxPackSwitchKeyframe.TypeAdapter().serialize(packSwitch, typeOfSrc, context));
        } else if (src instanceof FbxEntityKeyframe entity) {
            cir.setReturnValue(new FbxEntityKeyframe.TypeAdapter().serialize(entity, typeOfSrc, context));
        } else if (src instanceof FbxCommandKeyframe command) {
            cir.setReturnValue(new FbxCommandKeyframe.TypeAdapter().serialize(command, typeOfSrc, context));
        }
    }
}
