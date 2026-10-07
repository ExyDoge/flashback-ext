package dev.lx.flashbackext.mixin;

import dev.lx.flashbackext.FbxPackService;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 游戏退出时停掉回环 HTTP 服务：sun.net.httpserver 的线程非守护，
 * 不停机会让 JVM 在退出末尾挂起，触发 "Client shutdown from post-main" 看门狗崩溃。
 */
@Mixin(Minecraft.class)
public abstract class MixinMinecraft {

    @Inject(method = "close()V", at = @At("TAIL"))
    private void flashbackext$onClientClose(CallbackInfo ci) {
        FbxPackService.shutdown();
    }
}
