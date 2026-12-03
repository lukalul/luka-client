package dev.luka.mixin.speed;

import dev.luka.perf.FrameLimiter;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The frame cap after each frame goes through luka's precise limiter ({@link FrameLimiter}; it calls vanilla's when off). */
@Mixin(Minecraft.class)
abstract class FrameLimitMixin {
    @Redirect(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;limitDisplayFPS(I)V"))
    private void luka$limit(int fps) {
        FrameLimiter.limit(fps);
    }
}
