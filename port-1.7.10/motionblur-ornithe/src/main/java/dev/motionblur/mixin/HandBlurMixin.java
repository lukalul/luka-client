package dev.motionblur.mixin;

import dev.motionblur.HandBlur;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Motion blur for the hand alone or with a strength of its own: the first-person hand is drawn into its own layer (see HandBlur). */
@Mixin(EntityRenderer.class)
public abstract class HandBlurMixin {
    @Inject(method = "renderHand", at = @At("HEAD"), require = 0)
    private void motionblur$handLayer(float partialTicks, int pass, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && player.getItemInUseCount() > 0 && mc.gameSettings.thirdPersonView == 0) {
            ItemStack held = player.getHeldItem();
            HandBlur.look(held != null && held.getItemUseAction() == EnumAction.block, player.getSwingProgress(partialTicks) > 0);
        }
        if (!HandBlur.wanted() && !HandBlur.wantedApart()) return;
        HandBlur.beginHand(mc.displayWidth, mc.displayHeight);
    }

    @Inject(method = "renderHand", at = @At("RETURN"), require = 0)
    private void motionblur$handLayerDone(float partialTicks, int pass, CallbackInfo ci) {
        HandBlur.endHand();
    }
}
