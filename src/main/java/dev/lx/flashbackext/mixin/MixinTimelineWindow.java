package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.keyframe.KeyframeType;
import com.moulberry.flashback.state.KeyframeTrack;
import dev.lx.flashbackext.keyframe.types.FbxEntityKeyframeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 捕获"添加关键帧"时的目标轨道：FBX 实体轨道据此绑定实体名（轨道名 = 实体 id）。
 */
@Mixin(value = com.moulberry.flashback.editor.ui.windows.TimelineWindow.class, remap = false)
public abstract class MixinTimelineWindow {

    @Inject(method = "createNewKeyframe", at = @At("HEAD"))
    private static void flashbackext$captureTrack(int trackIndex, int tick, KeyframeType<?> keyframeType,
                                                  KeyframeTrack keyframeTrack, CallbackInfo ci) {
        if (keyframeType instanceof FbxEntityKeyframeType) {
            FbxEntityKeyframeType.popupTrack = keyframeTrack;
        }
    }
}
