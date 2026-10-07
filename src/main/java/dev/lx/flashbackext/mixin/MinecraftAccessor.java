package dev.lx.flashbackext.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.CompletableFuture;

/** 读 26.x 的 pendingReload 字段。 */
@Mixin(Minecraft.class)
public interface MinecraftAccessor {

    @Accessor("pendingReload")
    CompletableFuture<Void> flashbackext$getPendingReload();
}
