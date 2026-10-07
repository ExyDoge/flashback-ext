package dev.lx.flashbackext.mixin;

import dev.lx.flashbackext.FbxPackService;
import net.minecraft.client.resources.server.DownloadedPackSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.URL;
import java.util.UUID;

/** 探针 + 确认回执：pushPack 触发即代表包已过 Flashback 接管层，进入下载/应用层。 */
@Mixin(DownloadedPackSource.class)
public abstract class MixinDownloadedPackSource {

    @Inject(method = "pushPack(Ljava/util/UUID;Ljava/net/URL;Ljava/lang/String;)V", at = @At("HEAD"))
    private void flashbackext$dbg$onPushPack(UUID id, URL url, String hash, CallbackInfo ci) {
        FbxPackService.LOGGER.info("[flashback-ext][dbg] DownloadedPackSource.pushPack id={} url={} hash={}", id, url, hash);
        FbxPackService.onClientConfirmed(id);
    }
}
