package dev.lx.flashbackext.keyframe;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.keyframe.Keyframe;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.interpolation.InterpolationType;
import dev.lx.flashbackext.keyframe.types.FbxEntityKeyframeType;
import imgui.moulberry90.ImGui;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 实体位姿关键帧：一条轨道 = 一个实体（轨道名/实体 id 标识），
 * 多个位姿关键帧之间用关键帧系统的 LINEAR/SMOOTH 插值产生运动。
 */
public class FbxEntityKeyframe extends Keyframe {

    public String entityId;
    public String entityType;
    public String dimension;
    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public boolean remove;
    /** 可选 SNBT：与本帧 NBT 不同的关键帧触发时，实体按新 NBT 重生（硬切换）。 */
    public String nbt;

    public FbxEntityKeyframe(String entityId, String entityType, String dimension,
                             double x, double y, double z, float yaw, float pitch, boolean remove,
                             String nbt, InterpolationType interpolationType) {
        this.entityId = entityId;
        this.entityType = entityType;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.remove = remove;
        this.nbt = nbt == null || nbt.isBlank() ? null : nbt;
        this.interpolationType(interpolationType);
    }

    @Override
    public KeyframeType<?> keyframeType() {
        return FbxEntityKeyframeType.INSTANCE;
    }

    @Override
    public Keyframe copy() {
        return new FbxEntityKeyframe(this.entityId, this.entityType, this.dimension,
            this.x, this.y, this.z, this.yaw, this.pitch, this.remove, this.nbt, this.interpolationType());
    }

    @Override
    public KeyframeChange createChange() {
        return new FbxKeyframeChangeEntityPose(this.entityId, this.entityType, this.dimension,
            this.x, this.y, this.z, this.yaw, this.pitch, this.remove, this.nbt);
    }

    @Override
    public KeyframeChange createSmoothInterpolatedChange(Keyframe p1, Keyframe p2, Keyframe p3, float t0, float t1, float t2, float t3, float amount) {
        // Catmull-Rom（与 Flashback 相机路径同族曲线），yaw 走最短弧；NBT 变化不插值
        String nbt = this.nbt != null ? this.nbt : ((FbxEntityKeyframe) p2).nbt;
        FbxEntityKeyframe k0 = (FbxEntityKeyframe) p1;
        FbxEntityKeyframe k1 = (FbxEntityKeyframe) p2;
        FbxEntityKeyframe k2 = (FbxEntityKeyframe) p3;
        float u1 = t1 - t0;
        float u2 = t2 - t0;
        float u3 = t3 - t0;
        return new FbxKeyframeChangeEntityPose(this.entityId, this.entityType, this.dimension,
            catmull(this.x, k0.x, k1.x, k2.x, u1, u2, u3, amount),
            catmull(this.y, k0.y, k1.y, k2.y, u1, u2, u3, amount),
            catmull(this.z, k0.z, k1.z, k2.z, u1, u2, u3, amount),
            (float) catmullAngle(this.yaw, k0.yaw, k1.yaw, k2.yaw, u1, u2, u3, amount),
            (float) catmull(this.pitch, k0.pitch, k1.pitch, k2.pitch, u1, u2, u3, amount),
            false, nbt);
    }

    @Override
    public KeyframeChange createHermiteInterpolatedChange(Map<Float, Keyframe> keyframes, float tick) {
        return createChange();
    }

    private static double catmull(double p0, double p1, double p2, double p3, double u1, double u2, double u3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;
        return 0.5 * ((2 * p1) + (-p0 + p2) * t
            + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2
            + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }

    private static double catmullAngle(double p0, double p1, double p2, double p3, double u1, double u2, double u3, double t) {
        // 先把三个增量按最短弧展开到 p1 邻域，再做同样的 Catmull-Rom
        double a1 = shortestArc(p0 - p1);
        double a2 = shortestArc(p2 - p1);
        double a3 = shortestArc(p3 - p1);
        return p1 + shortestArc(catmull(p1 + a1, p1, p1 + a2, p1 + a3, u1, u2, u3, t) - p1);
    }

    private static double shortestArc(double delta) {
        return ((delta % 360.0) + 540.0) % 360.0 - 180.0;
    }

    @Override
    public void renderEditKeyframe(Consumer<Consumer<Keyframe>> update) {
        float[] pos = {(float) this.x, (float) this.y, (float) this.z};
        if (ImGui.inputFloat3("位置", pos)) {
            update.accept(keyframe -> {
                FbxEntityKeyframe k = (FbxEntityKeyframe) keyframe;
                k.x = pos[0];
                k.y = pos[1];
                k.z = pos[2];
            });
        }
        float[] rot = {this.yaw, this.pitch};
        if (ImGui.inputFloat2("朝向(yaw,pitch)", rot)) {
            update.accept(keyframe -> {
                FbxEntityKeyframe k = (FbxEntityKeyframe) keyframe;
                k.yaw = rot[0];
                k.pitch = rot[1];
            });
        }
        if (this.nbtEdit == null) {
            this.nbtEdit = ImGuiHelper.createResizableImString(this.nbt == null ? "" : this.nbt);
        }
        if (ImGui.inputText("##fbx_nbt", this.nbtEdit)) {
            String text = ImGuiHelper.getString(this.nbtEdit);
            update.accept(keyframe -> ((FbxEntityKeyframe) keyframe).nbt = text.isBlank() ? null : text);
        }
        ImGui.sameLine();
        ImGui.textDisabled("SNBT(可选)");
        if (ImGui.button("捕获相机位置")) {
            var camera = ((dev.lx.flashbackext.mixin.GameRendererAccessor)
                Minecraft.getInstance().gameRenderer).flashbackext$getMainCamera();
            Vec3 camPos = camera.position();
            float camYaw = camera.yRot();
            float camPitch = camera.xRot();
            update.accept(keyframe -> {
                FbxEntityKeyframe k = (FbxEntityKeyframe) keyframe;
                k.x = camPos.x;
                k.y = camPos.y;
                k.z = camPos.z;
                k.yaw = camYaw;
                k.pitch = camPitch;
            });
        }
        ImGui.sameLine();
        if (ImGui.selectable(this.remove ? "[移除帧]" : "[位姿帧]")) {
            update.accept(keyframe -> ((FbxEntityKeyframe) keyframe).remove = !((FbxEntityKeyframe) keyframe).remove);
        }
    }

    private transient imgui.moulberry90.type.ImString nbtEdit;

    public static class TypeAdapter implements JsonSerializer<FbxEntityKeyframe>, JsonDeserializer<FbxEntityKeyframe> {

        @Override
        public FbxEntityKeyframe deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
            JsonObject obj = json.getAsJsonObject();
            InterpolationType interp = context.deserialize(obj.get("interpolation_type"), InterpolationType.class);
            return new FbxEntityKeyframe(
                obj.get("entity").getAsString(),
                obj.has("entity_type") ? obj.get("entity_type").getAsString() : "minecraft:armor_stand",
                obj.has("dimension") ? obj.get("dimension").getAsString() : "",
                obj.get("x").getAsDouble(), obj.get("y").getAsDouble(), obj.get("z").getAsDouble(),
                obj.get("yaw").getAsFloat(), obj.get("pitch").getAsFloat(),
                obj.has("remove") && obj.get("remove").getAsBoolean(),
                obj.has("nbt") && !obj.get("nbt").isJsonNull() ? obj.get("nbt").getAsString() : null,
                interp);
        }

        @Override
        public JsonElement serialize(FbxEntityKeyframe src, Type typeOfSrc, JsonSerializationContext context) {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "fbx_entity");
            obj.addProperty("entity", src.entityId);
            obj.addProperty("entity_type", src.entityType);
            obj.addProperty("dimension", src.dimension);
            obj.addProperty("x", src.x);
            obj.addProperty("y", src.y);
            obj.addProperty("z", src.z);
            obj.addProperty("yaw", src.yaw);
            obj.addProperty("pitch", src.pitch);
            obj.addProperty("remove", src.remove);
            if (src.nbt != null) {
                obj.addProperty("nbt", src.nbt);
            }
            obj.add("interpolation_type", context.serialize(src.interpolationType()));
            return obj;
        }
    }
}
