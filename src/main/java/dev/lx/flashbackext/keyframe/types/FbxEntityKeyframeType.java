package dev.lx.flashbackext.keyframe.types;

import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.editor.ui.ReplayUI;
import com.moulberry.flashback.keyframe.KeyframeRegistry;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import dev.lx.flashbackext.keyframe.FbxEntityKeyframe;
import dev.lx.flashbackext.keyframe.FbxKeyframeChangeEntityPose;
import imgui.moulberry90.ImGui;
import imgui.moulberry90.type.ImString;
import org.jetbrains.annotations.Nullable;

/**
 * 时间轴原生类型："FBX 实体"。一条轨道 = 一个实体（在弹窗里命名实体 id），
 * 轨道上的位姿关键帧之间按 LINEAR/SMOOTH 插值运动。
 */
public class FbxEntityKeyframeType implements KeyframeType<FbxEntityKeyframe> {

    public static FbxEntityKeyframeType INSTANCE = new FbxEntityKeyframeType();

    private static String lastEntityId = "demo";
    private static String lastEntityType = "minecraft:armor_stand";
    private static String lastNbt = "";
    /** createNewKeyframe 添加关键帧时的目标轨道（MixinTimelineWindow 回填）。 */
    public static com.moulberry.flashback.state.KeyframeTrack popupTrack;

    private FbxEntityKeyframeType() {
    }

    public static void register() {
        KeyframeRegistry.register(INSTANCE);
    }

    @Override
    public Class<? extends KeyframeChange> keyframeChangeType() {
        return FbxKeyframeChangeEntityPose.class;
    }

    @Override
    public String name() {
        return "FBX 实体";
    }

    @Override
    public String id() {
        return "FBX_ENTITY";
    }

    @Override
    public @Nullable FbxEntityKeyframe createDirect() {
        // 同一轨道的后续关键帧：不再弹窗，直接以相机位姿添加（实体信息沿用轨道上的最后一帧）
        if (popupTrack == null || popupTrack.keyframeType != INSTANCE
            || popupTrack.keyframesByTick.isEmpty()) {
            return null;
        }
        FbxEntityKeyframe last = (FbxEntityKeyframe) popupTrack.keyframesByTick.lastEntry().getValue();
        var camera = ((dev.lx.flashbackext.mixin.GameRendererAccessor)
            net.minecraft.client.Minecraft.getInstance().gameRenderer).flashbackext$getMainCamera();
        net.minecraft.world.phys.Vec3 camPos = camera.position();
        return new FbxEntityKeyframe(last.entityId, last.entityType, last.dimension,
            camPos.x, camPos.y, camPos.z, camera.yRot(), camera.xRot(), false, null,
            com.moulberry.flashback.keyframe.interpolation.InterpolationType.LINEAR);
    }

    @Override
    public KeyframeCreatePopup<FbxEntityKeyframe> createPopup() {
        ImString idInput = ImGuiHelper.createResizableImString(
            popupTrack != null && popupTrack.customName != null ? popupTrack.customName : lastEntityId);
        ImString typeInput = ImGuiHelper.createResizableImString(lastEntityType);
        ImString nbtInput = ImGuiHelper.createResizableImString(lastNbt);
        return () -> {
            ImGui.inputText("##fbx_entity_id", idInput);
            ImGui.inputText("##fbx_entity_type", typeInput);
            ImGui.inputText("##fbx_entity_nbt", nbtInput);
            ImGui.textDisabled("实体id / 实体类型 / SNBT(可选)；位姿默认=当前相机，维度跟随相机");
            if (ImGui.button("添加") || ReplayUI.consumeConfirm()) {
                String id = ImGuiHelper.getString(idInput).trim();
                String type = ImGuiHelper.getString(typeInput).trim();
                String nbt = ImGuiHelper.getString(nbtInput).trim();
                if (id.isEmpty() || type.isEmpty()) {
                    return null;
                }
                lastEntityId = id;
                lastEntityType = type;
                lastNbt = nbt;
                if (popupTrack != null) {
                    // 轨道名 = 实体 id（分轨制：一条轨道一个实体）
                    popupTrack.customName = id;
                }
                var camera = ((dev.lx.flashbackext.mixin.GameRendererAccessor)
                    net.minecraft.client.Minecraft.getInstance().gameRenderer).flashbackext$getMainCamera();
                net.minecraft.world.phys.Vec3 camPos = camera.position();
                ImGui.closeCurrentPopup();
                return new FbxEntityKeyframe(id, type, "",
                    camPos.x, camPos.y, camPos.z, camera.yRot(), camera.xRot(), false,
                    nbt.isEmpty() ? null : nbt,
                    com.moulberry.flashback.keyframe.interpolation.InterpolationType.LINEAR);
            }
            ImGui.sameLine();
            if (ImGui.button("取消") || ReplayUI.consumeCancel()) {
                ImGui.closeCurrentPopup();
            }
            return null;
        };
    }
}
