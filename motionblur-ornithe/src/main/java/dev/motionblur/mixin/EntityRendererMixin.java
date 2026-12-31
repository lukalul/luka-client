package dev.motionblur.mixin;

import dev.motionblur.BlurRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After luka's Colour Correction, which hooks the same place with the usual priority: the trail is made of corrected frames. */
@Mixin(value = EntityRenderer.class, priority = 1100)
public abstract class EntityRendererMixin {
    @Inject(
        method = "updateCameraAndRender",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V",
            shift = At.Shift.BEFORE
        ),
        require = 0
    )
    private void motionblur$afterWorldBeforeGui(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        BlurRenderer.render(Minecraft.getMinecraft());
    }
}
