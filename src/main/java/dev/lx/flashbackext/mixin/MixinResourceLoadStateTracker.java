package dev.lx.flashbackext.mixin;

import dev.lx.flashbackext.FbxExportGate;
import net.minecraft.client.ResourceLoadStateTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 资源重载事件源（vanilla 全局跟踪器的两个公开方法）：
 * startReload = 重载开始，finishReload = 重载结束。供导出抓帧闸门使用。
 */
@Mixin(ResourceLoadStateTracker.class)
public abstract class MixinResourceLoadStateTracker {

    @Inject(method = "startReload", at = @At("TAIL"))
    private void flashbackext$onReloadStart(CallbackInfo ci) {
        FbxExportGate.onReloadStarted();
    }

    @Inject(method = "finishReload", at = @At("TAIL"))
    private void flashbackext$onReloadFinish(CallbackInfo ci) {
        FbxExportGate.onReloadFinished();
    }
}
