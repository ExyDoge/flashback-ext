package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.Flashback;
import dev.lx.flashbackext.FbxPackService;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 探针 + 补推触发：确认回放客户端是否收到资源包收发事件（定位链路断点用）；
 * 看到"清空全部"的 POP（观众入服 / 维度切换）时通知服务端补推当前包。
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class MixinClientCommonPacketListener {

    @Inject(method = "handleResourcePackPush(Lnet/minecraft/network/protocol/common/ClientboundResourcePackPushPacket;)V",
        at = @At("HEAD"))
    private void flashbackext$dbg$onPush(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
        FbxPackService.LOGGER.info("[flashback-ext][dbg] client received PUSH id={} url={}", packet.id(), packet.url());
    }

    @Inject(method = "handleResourcePackPop(Lnet/minecraft/network/protocol/common/ClientboundResourcePackPopPacket;)V",
        at = @At("HEAD"))
    private void flashbackext$dbg$onPop(ClientboundResourcePackPopPacket packet, CallbackInfo ci) {
        FbxPackService.LOGGER.info("[flashback-ext][dbg] client received POP id={}", packet.id());
        if (packet.id().isEmpty()) {
            FbxPackService.onClientWipedAll(Flashback.getReplayServer());
        }
    }
}
