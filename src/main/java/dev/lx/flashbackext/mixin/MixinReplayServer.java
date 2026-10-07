package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import dev.lx.flashbackext.FbxCommandLog;
import dev.lx.flashbackext.FbxEntityManager;
import dev.lx.flashbackext.FbxPackService;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * 挂在回放假服务端每 tick 的末尾：此刻 currentTick 已推进到本帧目标
 * （seek 快进也在此收敛）。资源包同步与实体驱动共用这个注入点。
 */
@Mixin(ReplayServer.class)
public abstract class MixinReplayServer {

    @Inject(method = "tickServer(Ljava/util/function/BooleanSupplier;)V", at = @At("TAIL"))
    private void flashbackext$onReplayTick(BooleanSupplier booleanSupplier, CallbackInfo ci) {
        int tick = ((ReplayServerAccessor) (Object) this).flashbackext$currentTick();
        MinecraftServer server = (MinecraftServer) (Object) this;
        FbxPackService.sync(server, tick);
        FbxEntityManager.tick(server, tick);
        FbxCommandLog.tick(server, tick);
    }
}
