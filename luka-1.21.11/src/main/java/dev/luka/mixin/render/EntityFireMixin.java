package dev.luka.mixin.render;

import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay Tweaks: "Fire on other entities" off takes the flames off burning entities in the world (their render state). */
@Mixin(EntityRenderer.class)
public abstract class EntityFireMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void luka$entityFire(Entity entity, EntityRenderState state, float partialTick, CallbackInfo ci) {
        if (state != null && state.displayFireAnimation && OverlayTweaks.hideEntityFire()) state.displayFireAnimation = false;
    }
}
