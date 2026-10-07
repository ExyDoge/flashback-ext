package dev.lx.flashbackext.keyframe;

import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.handler.KeyframeHandler;
import com.moulberry.flashback.keyframe.handler.ReplayServerKeyframeHandler;
import dev.lx.flashbackext.FbxCommandLog;

import java.util.List;

/**
 * 变化：执行「命令」关键帧的命令（服务器控制台身份，@s 自动改写为观众名）。
 * keyframeTick 用于一次性执行去重 + seek 回退重放（游标逻辑见 FbxCommandLog.applyKeyframeTick）。
 */
public record FbxKeyframeChangeCommand(int keyframeTick, List<String> commands) implements KeyframeChange {

    @Override
    public void apply(KeyframeHandler keyframeHandler) {
        if (keyframeHandler instanceof ReplayServerKeyframeHandler serverHandler) {
            var server = serverHandler.replayServer();
            int currentTick = ((dev.lx.flashbackext.mixin.ReplayServerAccessor) server).flashbackext$currentTick();
            FbxCommandLog.applyKeyframeTick(server, this.keyframeTick, currentTick, this.commands);
        }
    }

    @Override
    public KeyframeChange interpolate(KeyframeChange to, double amount) {
        return amount < 0.5 ? this : to;
    }
}
