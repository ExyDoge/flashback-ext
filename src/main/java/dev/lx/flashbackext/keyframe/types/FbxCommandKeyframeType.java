package dev.lx.flashbackext.keyframe.types;

import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.editor.ui.ReplayUI;
import com.moulberry.flashback.keyframe.Keyframe;
import com.moulberry.flashback.keyframe.KeyframeRegistry;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import dev.lx.flashbackext.keyframe.FbxCommandKeyframe;
import dev.lx.flashbackext.keyframe.FbxKeyframeChangeCommand;
import imgui.moulberry90.ImGui;
import imgui.moulberry90.type.ImString;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.TreeMap;

/** 时间轴原生类型："命令 (FBX)"。一个关键帧 = 同一 tick 的若干条命令。 */
public class FbxCommandKeyframeType implements KeyframeType<FbxCommandKeyframe> {

    public static FbxCommandKeyframeType INSTANCE = new FbxCommandKeyframeType();

    private static String lastCommand = "";

    private FbxCommandKeyframeType() {
    }

    public static void register() {
        KeyframeRegistry.register(INSTANCE);
    }

    @Override
    public Class<? extends KeyframeChange> keyframeChangeType() {
        return FbxKeyframeChangeCommand.class;
    }

    @Override
    public String name() {
        return "命令 (FBX)";
    }

    @Override
    public String id() {
        return "FBX_COMMAND";
    }

    @Override
    public @Nullable FbxCommandKeyframe createDirect() {
        return null;
    }

    @Override
    public KeyframeCreatePopup<FbxCommandKeyframe> createPopup() {
        ImString input = ImGuiHelper.createResizableImString(lastCommand);
        return () -> {
            ImGui.text("命令（不带斜杠）：");
            ImGui.inputText("##fbx_command", input);
            ImGui.textDisabled("例：damage @e[tag=demo] 0.5 minecraft:arrow");
            ImGui.textDisabled("@s 重放时自动替换为 Replay Viewer；同 tick 多条命令可在关键帧编辑里添加");
            if (ImGui.button("添加") || ReplayUI.consumeConfirm()) {
                String cmd = ImGuiHelper.getString(input).trim();
                if (cmd.isEmpty()) {
                    return null;
                }
                lastCommand = cmd;
                ImGui.closeCurrentPopup();
                return new FbxCommandKeyframe(List.of(cmd));
            }
            ImGui.sameLine();
            if (ImGui.button("取消") || ReplayUI.consumeCancel()) {
                ImGui.closeCurrentPopup();
            }
            return null;
        };
    }

    /**
     * 自定义计算：把关键帧自己的 tick 带进变化对象 —— 命令一次性执行的
     * 去重与 seek 重放都依赖它（常规 HOLD 路径的 createChange() 拿不到 tick）。
     */
    @Override
    public boolean hasCustomKeyframeChangeCalculation() {
        return true;
    }

    @Override
    public KeyframeChange customKeyframeChange(TreeMap<Integer, Keyframe> keyframes, float tick) {
        var entry = keyframes.floorEntry((int) tick);
        if (entry == null) {
            return null;
        }
        FbxCommandKeyframe keyframe = (FbxCommandKeyframe) entry.getValue();
        if (keyframe.commands.isEmpty()) {
            return null;
        }
        return new FbxKeyframeChangeCommand(entry.getKey(), List.copyOf(keyframe.commands));
    }
}
