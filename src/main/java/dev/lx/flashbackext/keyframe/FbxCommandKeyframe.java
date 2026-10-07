package dev.lx.flashbackext.keyframe;

import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.keyframe.Keyframe;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.interpolation.InterpolationType;
import dev.lx.flashbackext.keyframe.types.FbxCommandKeyframeType;
import imgui.moulberry90.ImGui;
import imgui.moulberry90.type.ImString;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 「命令」关键帧：一个关键帧 = 同一 tick 的若干条命令
 * （KeyframeTrack.keyframesByTick 是 TreeMap，同 tick 只能放一个关键帧，所以用列表）。
 * 应用语义见 FbxKeyframeChangeCommand：一次性执行、seek 回退重放。
 * 命令不带斜杠；重放时 @s 自动改写为观众玩家名。
 */
public class FbxCommandKeyframe extends Keyframe {

    public List<String> commands;

    public FbxCommandKeyframe(List<String> commands) {
        this.commands = new ArrayList<>(commands);
        this.interpolationType(InterpolationType.HOLD);
    }

    @Override
    public KeyframeType<?> keyframeType() {
        return FbxCommandKeyframeType.INSTANCE;
    }

    @Override
    public Keyframe copy() {
        return new FbxCommandKeyframe(this.commands);
    }

    /** 常规路径不会走到（hasCustomKeyframeChangeCalculation = true），仅兜底。 */
    @Override
    public KeyframeChange createChange() {
        return new FbxKeyframeChangeCommand(Integer.MIN_VALUE, List.copyOf(this.commands));
    }

    @Override
    public KeyframeChange createSmoothInterpolatedChange(Keyframe p1, Keyframe p2, Keyframe p3, float t0, float t1, float t2, float t3, float amount) {
        return createChange();
    }

    @Override
    public KeyframeChange createHermiteInterpolatedChange(java.util.Map<Float, Keyframe> keyframes, float tick) {
        return createChange();
    }

    private transient List<ImString> cmdEdits;

    @Override
    public void renderEditKeyframe(Consumer<Consumer<Keyframe>> update) {
        if (this.cmdEdits == null || this.cmdEdits.size() != this.commands.size()) {
            this.cmdEdits = new ArrayList<>();
            for (String cmd : this.commands) {
                this.cmdEdits.add(ImGuiHelper.createResizableImString(cmd));
            }
        }
        for (int i = 0; i < this.commands.size(); i++) {
            final int idx = i;
            if (ImGui.inputText("##fbx_cmd" + i, this.cmdEdits.get(i))) {
                String text = ImGuiHelper.getString(this.cmdEdits.get(i)).trim();
                update.accept(keyframe -> ((FbxCommandKeyframe) keyframe).commands.set(idx, text));
            }
            ImGui.sameLine();
            if (ImGui.button("删##fbx_cmd_del" + i)) {
                update.accept(keyframe -> ((FbxCommandKeyframe) keyframe).commands.remove(idx));
            }
        }
        if (ImGui.button("+ 添加命令")) {
            update.accept(keyframe -> ((FbxCommandKeyframe) keyframe).commands.add(""));
        }
        ImGui.textDisabled("命令不带斜杠；@s 重放时自动替换为 Replay Viewer；空行会被忽略");
    }

    public static class TypeAdapter implements com.google.gson.JsonSerializer<FbxCommandKeyframe>,
        com.google.gson.JsonDeserializer<FbxCommandKeyframe> {

        @Override
        public FbxCommandKeyframe deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
            JsonObject obj = json.getAsJsonObject();
            List<String> cmds = new ArrayList<>();
            if (obj.has("commands") && obj.get("commands").isJsonArray()) {
                for (JsonElement element : obj.getAsJsonArray("commands")) {
                    cmds.add(element.getAsString());
                }
            }
            InterpolationType interp = null;
            try {
                interp = context.deserialize(obj.get("interpolation_type"), InterpolationType.class);
            } catch (Exception ignored) {
            }
            FbxCommandKeyframe keyframe = new FbxCommandKeyframe(cmds);
            if (interp != null) {
                keyframe.interpolationType(interp);
            }
            return keyframe;
        }

        @Override
        public JsonElement serialize(FbxCommandKeyframe src, Type typeOfSrc, JsonSerializationContext context) {
            JsonObject obj = new JsonObject();
            obj.addProperty("type", "fbx_command");
            JsonArray array = new JsonArray();
            for (String cmd : src.commands) {
                array.add(cmd);
            }
            obj.add("commands", array);
            obj.add("interpolation_type", context.serialize(src.interpolationType()));
            return obj;
        }
    }
}
