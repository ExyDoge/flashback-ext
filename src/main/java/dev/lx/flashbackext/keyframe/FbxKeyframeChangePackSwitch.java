package dev.lx.flashbackext.keyframe;

import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.handler.KeyframeHandler;
import com.moulberry.flashback.keyframe.handler.ReplayServerKeyframeHandler;
import dev.lx.flashbackext.FbxPackService;

/**
 * 变化：把该回放的"应有资源包"切换到 packPath（null = 清空）。
 * HOLD 语义：保持到下一切换点（interpolate 走多数决）。
 */
public record FbxKeyframeChangePackSwitch(String packPath) implements KeyframeChange {

    @Override
    public void apply(KeyframeHandler keyframeHandler) {
        if (keyframeHandler instanceof ReplayServerKeyframeHandler serverHandler) {
            FbxPackService.applyKeyedPack(serverHandler.replayServer(), this.packPath);
            FbxPackService.markNativeTouched(((dev.lx.flashbackext.mixin.ReplayServerAccessor)
                serverHandler.replayServer()).flashbackext$currentTick());
        }
    }

    @Override
    public KeyframeChange interpolate(KeyframeChange to, double amount) {
        return amount < 0.5 ? this : to;
    }
}
