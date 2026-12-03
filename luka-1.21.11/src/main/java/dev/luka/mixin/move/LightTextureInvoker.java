package dev.luka.mixin.move;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Calls LightTexture's private darkness calculation (Fullbright keeps vanilla's value while off). */
@Mixin(LightTexture.class)
public interface LightTextureInvoker {
    @Invoker("calculateDarknessScale")
    float luka$calculateDarknessScale(LivingEntity entity, float gamma, float partial);
}
