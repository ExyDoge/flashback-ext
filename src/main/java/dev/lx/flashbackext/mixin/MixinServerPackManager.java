package dev.lx.flashbackext.mixin;

import com.google.common.hash.HashCode;
import dev.lx.flashbackext.FlashbackExt;
import net.minecraft.client.resources.server.ServerPackManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.URL;
import java.util.UUID;

/** 探针：确认资源包进入了 ServerPackManager（下载/应用层）。 */
@Mixin(ServerPackManager.class)
public abstract class MixinServerPackManager {

    @Inject(method = "pushPack(Ljava/util/UUID;Ljava/net/URL;Lcom/google/common/hash/HashCode;)V", at = @At("HEAD"))
    private void flashbackext$dbg$onPushPack(UUID id, URL url, HashCode hash, CallbackInfo ci) {
        FlashbackExt.LOGGER.info("[flashback-ext][dbg] ServerPackManager.pushPack id={} url={}", id, url);
    }
}
