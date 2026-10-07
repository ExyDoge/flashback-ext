package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.handler.ReplayServerKeyframeHandler;
import dev.lx.flashbackext.keyframe.FbxKeyframeChangeCommand;
import dev.lx.flashbackext.keyframe.FbxKeyframeChangeEntityPose;
import dev.lx.flashbackext.keyframe.FbxKeyframeChangePackSwitch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 服务端关键帧 handler 默认只认 Tickrate/Freeze——放行我们的变化类型。 */
@Mixin(ReplayServerKeyframeHandler.class)
public abstract class MixinReplayServerKeyframeHandler {

    @Inject(method = "supportsKeyframeChange", at = @At("HEAD"), cancellable = true)
    private void flashbackext$supportsFbxChanges(Class<? extends KeyframeChange> clazz,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (clazz == FbxKeyframeChangePackSwitch.class || clazz == FbxKeyframeChangeEntityPose.class
            || clazz == FbxKeyframeChangeCommand.class) {
            cir.setReturnValue(true);
        }
    }
}
