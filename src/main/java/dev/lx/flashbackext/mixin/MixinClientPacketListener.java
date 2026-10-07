package dev.lx.flashbackext.mixin;

import dev.lx.flashbackext.FlashbackExt;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 探针：确认客户端是否收到了我们注入的实体生成包（ID -20 亿区段）。 */
@Mixin(ClientPacketListener.class)
public abstract class MixinClientPacketListener {

    @Inject(method = "handleAddEntity(Lnet/minecraft/network/protocol/game/ClientboundAddEntityPacket;)V",
        at = @At("HEAD"))
    private void flashbackext$dbg$onAddEntity(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        if (packet.getId() <= -2_000_000_000) {
            FlashbackExt.LOGGER.info("[flashback-ext][dbg] client received ADD_ENTITY id={} type={}",
                packet.getId(), packet.getType());
        }
    }
}
