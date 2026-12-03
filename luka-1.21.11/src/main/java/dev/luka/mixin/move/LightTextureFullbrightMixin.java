package dev.luka.mixin.move;

import dev.luka.module.move.FullbrightModule;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Fullbright on 1.21.11: the lightmap is rebuilt as with full night vision and without any darkening. */
@Mixin(LightTexture.class)
public abstract class LightTextureFullbrightMixin {
    // the first hasEffect in updateLightTexture asks for night vision
    @Redirect(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;hasEffect(Lnet/minecraft/core/Holder;)Z", ordinal = 0), require = 0)
    private boolean luka$nightVision(LocalPlayer player, Holder<MobEffect> effect) {
        return FullbrightModule.on() || player.hasEffect(effect);
    }

    @Redirect(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;getNightVisionScale(Lnet/minecraft/world/entity/LivingEntity;F)F"), require = 0)
    private float luka$nightVisionScale(LivingEntity entity, float partial) {
        return FullbrightModule.on() ? 1f : GameRenderer.getNightVisionScale(entity, partial);
    }

    @Redirect(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LightTexture;calculateDarknessScale(Lnet/minecraft/world/entity/LivingEntity;FF)F"), require = 0)
    private float luka$darkness(LightTexture self, LivingEntity entity, float gamma, float partial) {
        return FullbrightModule.on() ? 0f : ((LightTextureInvoker) self).luka$calculateDarknessScale(entity, gamma, partial);
    }

    @Redirect(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;shouldCreateWorldFog()Z"), require = 0)
    private boolean luka$bossFog(net.minecraft.client.gui.components.BossHealthOverlay overlay) {
        return !FullbrightModule.on() && overlay.shouldCreateWorldFog();
    }

    @Redirect(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;getDarkenWorldAmount(F)F"), require = 0)
    private float luka$darkenWorld(GameRenderer renderer, float partial) {
        return FullbrightModule.on() ? 0f : renderer.getDarkenWorldAmount(partial);
    }
}
