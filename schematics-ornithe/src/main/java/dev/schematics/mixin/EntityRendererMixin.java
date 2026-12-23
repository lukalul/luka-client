package dev.schematics.mixin;

import dev.schematics.Schematics;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    /** After the world, before the game clears the depth buffer for the hand. */
    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE_STRING",
        target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=hand", shift = At.Shift.AFTER), require = 0)
    private void schematics$draw(int pass, float partialTicks, long deadline, CallbackInfo ci) {
        Schematics.draw(partialTicks);
    }
}
