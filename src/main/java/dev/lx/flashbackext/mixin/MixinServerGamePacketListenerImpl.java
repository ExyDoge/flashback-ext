package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.Flashback;
import dev.lx.flashbackext.FbxCommandLog;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 捕获回放观众在预览期执行的命令（命令 + 当时位置 → 直接写成时间轴关键帧）。 */
@Mixin(value = net.minecraft.server.network.ServerGamePacketListenerImpl.class, remap = false)
public abstract class MixinServerGamePacketListenerImpl {

    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleChatCommand", at = @At("HEAD"))
    private void flashbackext$recordCommand(ServerboundChatCommandPacket packet, CallbackInfo ci) {
        var replayServer = Flashback.getReplayServer();
        if (replayServer != null) {
            int tick = ((dev.lx.flashbackext.mixin.ReplayServerAccessor) replayServer)
                .flashbackext$currentTick();
            FbxCommandLog.record(replayServer, tick, packet.command(), player);
        }
    }
}
