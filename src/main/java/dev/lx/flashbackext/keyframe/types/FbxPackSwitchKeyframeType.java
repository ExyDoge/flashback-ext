package dev.lx.flashbackext.keyframe.types;

import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.editor.ui.ReplayUI;
import com.moulberry.flashback.keyframe.KeyframeRegistry;
import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.keyframe.change.KeyframeChange;
import dev.lx.flashbackext.FlashbackExt;
import dev.lx.flashbackext.keyframe.FbxPackSwitchKeyframe;
import imgui.moulberry90.ImGui;
import imgui.moulberry90.type.ImString;
import org.jetbrains.annotations.Nullable;

/** 时间轴原生类型："资源包切换"。出现在时间轴"添加轨道"菜单里。 */
public class FbxPackSwitchKeyframeType implements KeyframeType<FbxPackSwitchKeyframe> {

    public static FbxPackSwitchKeyframeType INSTANCE = new FbxPackSwitchKeyframeType();

    private static String lastPath = "";

    private FbxPackSwitchKeyframeType() {
    }

    public static void register() {
        KeyframeRegistry.register(INSTANCE);
    }

    @Override
    public Class<? extends KeyframeChange> keyframeChangeType() {
        return dev.lx.flashbackext.keyframe.FbxKeyframeChangePackSwitch.class;
    }

    @Override
    public String name() {
        return "资源包切换 (FBX)";
    }

    @Override
    public String id() {
        return "FBX_PACK_SWITCH";
    }

    @Override
    public @Nullable FbxPackSwitchKeyframe createDirect() {
        return null;
    }

    @Override
    public KeyframeCreatePopup<FbxPackSwitchKeyframe> createPopup() {
        ImString pathInput = ImGuiHelper.createResizableImString(lastPath);
        java.util.List<String> instancePacks = listInstancePacks();
        return () -> {
            ImGui.text("实例资源包（点击直接添加）：");
            for (String pack : instancePacks) {
                if (ImGui.selectable(displayName(pack))) {
                    lastPath = pack;
                    ImGui.closeCurrentPopup();
                    return new FbxPackSwitchKeyframe(pack);
                }
            }
            ImGui.separator();
            ImGui.inputText("##fbx_pack_path", pathInput);
            ImGui.textDisabled("手动输入完整路径；留空 = 清空资源包");
            if (ImGui.button("添加") || ReplayUI.consumeConfirm()) {
                String path = ImGuiHelper.getString(pathInput).trim();
                lastPath = path;
                ImGui.closeCurrentPopup();
                return new FbxPackSwitchKeyframe(path.isEmpty() ? null : path);
            }
            ImGui.sameLine();
            if (ImGui.button("取消") || ReplayUI.consumeCancel()) {
                ImGui.closeCurrentPopup();
            }
            return null;
        };
    }

    /** 列表展示用：文件名去掉 .zip 后缀（存储值仍是完整路径）。 */
    public static String displayName(String path) {
        String name = path.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    /** 扫描实例 resourcepacks 目录：zip 包 + 含 pack.mcmeta 的文件夹。 */
    public static java.util.List<String> listInstancePacks() {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            var dir = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("resourcepacks");
            if (!java.nio.file.Files.isDirectory(dir)) {
                return out;
            }
            try (var stream = java.nio.file.Files.list(dir)) {
                stream.sorted().forEach(p -> {
                    String name = p.getFileName().toString();
                    try {
                        if (name.endsWith(".zip")) {
                            out.add(p.toString());
                        } else if (java.nio.file.Files.isDirectory(p)
                            && java.nio.file.Files.exists(p.resolve("pack.mcmeta"))) {
                            out.add(p.toString());
                        }
                    } catch (Exception ignored) {
                    }
                });
            }
        } catch (Exception e) {
            FlashbackExt.LOGGER.warn("[flashback-ext] failed to list instance packs", e);
        }
        return out;
    }
}
