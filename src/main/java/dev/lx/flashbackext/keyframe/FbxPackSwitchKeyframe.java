package dev.lx.flashbackext.keyframe;

import com.moulberry.flashback.keyframe.Keyframe;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.interpolation.InterpolationType;
import dev.lx.flashbackext.keyframe.types.FbxPackSwitchKeyframeType;
import imgui.moulberry90.ImGui;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonParseException;

import java.lang.reflect.Type;
import java.util.function.Consumer;

/** 资源包切换关键帧：packPath = null 表示清空全部服务端资源包。 */
public class FbxPackSwitchKeyframe extends Keyframe {

    public String packPath;

    public FbxPackSwitchKeyframe(String packPath) {
        this.packPath = packPath;
        this.interpolationType(InterpolationType.HOLD);
    }

    public FbxPackSwitchKeyframe(String packPath, InterpolationType interpolationType) {
        this.packPath = packPath;
        this.interpolationType(interpolationType);
    }

    @Override
    public KeyframeType<?> keyframeType() {
        return FbxPackSwitchKeyframeType.INSTANCE;
    }

    @Override
    public Keyframe copy() {
        return new FbxPackSwitchKeyframe(this.packPath, this.interpolationType());
    }

    @Override
    public KeyframeChange createChange() {
        return new FbxKeyframeChangePackSwitch(this.packPath);
    }

    @Override
    public KeyframeChange createSmoothInterpolatedChange(Keyframe p1, Keyframe p2, Keyframe p3, float t0, float t1, float t2, float t3, float amount) {
        return createChange();
    }

    @Override
    public KeyframeChange createHermiteInterpolatedChange(java.util.Map<Float, Keyframe> keyframes, float tick) {
        return createChange();
    }

    @Override
    public void renderEditKeyframe(Consumer<Consumer<Keyframe>> update) {
        ImGui.text("实例资源包（点击更换）：");
        for (String pack : FbxPackSwitchKeyframeType.listInstancePacks()) {
            if (ImGui.selectable(FbxPackSwitchKeyframeType.displayName(pack),
                    pack.equals(this.packPath))) {
                update.accept(keyframe -> ((FbxPackSwitchKeyframe) keyframe).packPath = pack);
            }
        }
        ImGui.separator();
        if (ImGui.selectable("[清空资源包]", this.packPath == null)) {
            update.accept(keyframe -> ((FbxPackSwitchKeyframe) keyframe).packPath = null);
        }
    }

    public static class TypeAdapter implements com.google.gson.JsonSerializer<FbxPackSwitchKeyframe>,
        com.google.gson.JsonDeserializer<FbxPackSwitchKeyframe> {

        @Override
        public FbxPackSwitchKeyframe deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
            JsonObject obj = json.getAsJsonObject();
            String pack = obj.has("pack") && !obj.get("pack").isJsonNull() ? obj.get("pack").getAsString() : null;
            InterpolationType interp = context.deserialize(obj.get("interpolation_type"), InterpolationType.class);
            return new FbxPackSwitchKeyframe(pack, interp);
        }

        @Override
        public JsonElement serialize(FbxPackSwitchKeyframe src, Type typeOfSrc, JsonSerializationContext context) {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "fbx_pack");
            if (src.packPath != null) {
                obj.addProperty("pack", src.packPath);
            }
            obj.add("interpolation_type", context.serialize(src.interpolationType()));
            return obj;
        }
    }
}
