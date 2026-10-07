package dev.lx.flashbackext.mixin;

import com.google.gson.GsonBuilder;
import com.moulberry.flashback.FlashbackGson;
import dev.lx.flashbackext.keyframe.FbxCommandKeyframe;
import dev.lx.flashbackext.keyframe.FbxEntityKeyframe;
import dev.lx.flashbackext.keyframe.FbxPackSwitchKeyframe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 把我们的关键帧适配器注册进 Flashback 的全局 Gson。
 * 没有这一步，undo 历史等"按运行时类型序列化"的路径会退回 Gson 反射，
 * 写出没有 type 字段的 JSON，整个编辑器状态加载时直接炸。
 */
@Mixin(FlashbackGson.class)
public abstract class MixinFlashbackGson {

    @Inject(method = "build", at = @At("TAIL"), cancellable = true)
    private static void flashbackext$registerAdapters(CallbackInfoReturnable<GsonBuilder> cir) {
        GsonBuilder builder = cir.getReturnValue()
            .registerTypeAdapter(FbxPackSwitchKeyframe.class, new FbxPackSwitchKeyframe.TypeAdapter())
            .registerTypeAdapter(FbxEntityKeyframe.class, new FbxEntityKeyframe.TypeAdapter())
            .registerTypeAdapter(FbxCommandKeyframe.class, new FbxCommandKeyframe.TypeAdapter());
        cir.setReturnValue(builder);
    }
}
