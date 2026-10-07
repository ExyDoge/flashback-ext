package dev.lx.flashbackext.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 26.x 移除了 GameRenderer.getMainCamera()，用 accessor 开门。 */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {

    @Accessor("mainCamera")
    Camera flashbackext$getMainCamera();
}
