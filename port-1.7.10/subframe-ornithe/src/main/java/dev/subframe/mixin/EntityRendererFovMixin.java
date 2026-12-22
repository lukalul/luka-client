package dev.subframe.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.7.10 takes the view entity for the own player when it works out the sprint and speed field of view, every tick, and
 * throws when it is anything else: the replay's free camera, or a player looked through. Those keep the plain field of view.
 */
@Mixin(EntityRenderer.class)
abstract class EntityRendererFovMixin {
    @Shadow private Minecraft mc;
    @Shadow private float fovModifierHand;
    @Shadow private float fovModifierHandPrev;

    @Inject(method = "updateFovModifierHand", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$otherViewFov(CallbackInfo ci) {
        if (!(mc.renderViewEntity instanceof EntityPlayerSP)) {
            fovModifierHandPrev = fovModifierHand;
            fovModifierHand += (1.0F - fovModifierHand) * 0.5F;
            ci.cancel();
        }
    }
}
