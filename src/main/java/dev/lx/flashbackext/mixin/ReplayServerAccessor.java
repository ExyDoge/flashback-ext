package dev.lx.flashbackext.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ReplayServer.class)
public interface ReplayServerAccessor {

    @Accessor("currentTick")
    int flashbackext$currentTick();
}
