package dev.luka.mixin.combat;

import dev.luka.module.combat.NametagsModule;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Nametags' F1 switches: vanilla hides every living entity's name while F1 hides the HUD; per kind it may stay. */
@Mixin(LivingEntityRenderer.class)
public abstract class NametagsF1Mixin {
    // 1.21.11: the F1 check is the static Minecraft.renderNames() (false while F1 hides the HUD)
    @Redirect(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;renderNames()Z"), require = 0)
    private boolean luka$f1(LivingEntity entity, double distance) {
        boolean show = net.minecraft.client.Minecraft.renderNames();
        try {
            return show || !NametagsModule.hideWithF1(entity);
        } catch (Throwable t) {
            return show;
        }
    }
}
