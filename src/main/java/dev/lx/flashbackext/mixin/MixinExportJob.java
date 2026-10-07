package dev.lx.flashbackext.mixin;

import dev.lx.flashbackext.FbxExportGate;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Overlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 资源包切换闸门：doExport 的 dummy 帧循环用 gui.overlay() != null 判断
 * "渲染但不抓帧"。我们的资源包重载期间让它返回非空 → 导出自然等重载
 * + 区块重烘焙完成后才恢复抓帧（切换点无闪烁帧、无丢帧）。
 */
@Mixin(value = com.moulberry.flashback.exporting.ExportJob.class, remap = false)
public abstract class MixinExportJob {

    private static final Overlay FLASHBACK_EXT_DUMMY_OVERLAY = new Overlay() {
        @Override
        public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor extractor,
                                       int mouseX, int mouseY, float partialTick) {
        }
    };

    @Redirect(method = "doExport",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Gui;overlay()Lnet/minecraft/client/gui/screens/Overlay;"))
    private Overlay flashbackext$gateOverlay(Gui gui) {
        if (FbxExportGate.shouldShowDummyOverlay()) {
            return FLASHBACK_EXT_DUMMY_OVERLAY;
        }
        return gui.overlay();
    }
}
