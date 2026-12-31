package dev.subframe.mixin;

import dev.subframe.Freecam;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The first-person hand belongs to the recorded player: it is not drawn while the view is the free camera or someone else's eyes. */
@Mixin(EntityRenderer.class)
abstract class EntityRendererHandMixin {
    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$noHand(float partialTicks, int pass, CallbackInfo ci) {
        if (Freecam.detached() || dev.subframe.SubFrameMod.lookHides("hand")) {
            ci.cancel();
        }
    }

    /** The free camera's own zoom, by hand or from the camera path (also in a render). */
    @Inject(method = "getFOVModifier", at = @At("RETURN"), cancellable = true, require = 0)
    private void subframe$viewAngle(float partialTicks, boolean world, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
        float angle = Freecam.viewAngle();
        if (world && angle > 0.0F) {
            cir.setReturnValue(angle);
        }
    }

    /** The replay viewer's camera path, drawn in the world after everything else, just before the hand. */
    @Inject(method = "renderWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;renderHand(FI)V"), require = 0)
    private void subframe$cameraPath(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        dev.subframe.CameraPath.drawInWorld(partialTicks);
    }

    /** A blended render draws the in-game overlay once, on the finished frame (Replay.drawHud). */
    @org.spongepowered.asm.mixin.injection.Redirect(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(FZII)V"), require = 0)
    private void subframe$overlayOnce(net.minecraft.client.gui.GuiIngame gui, float partialTicks, boolean screen, int mouseX, int mouseY) {
        if (!dev.subframe.SubFrameMod.holdHud()) {
            gui.renderGameOverlay(partialTicks, screen, mouseX, mouseY);
        }
    }

    /** Upright videos and their preview: the in-game overlay goes into the part phone apps leave free (PhoneFrame). */
    @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(FZII)V"), require = 0)
    private void subframe$phoneOverlayIn(float partialTicks, CallbackInfo ci) {
        dev.subframe.SubFrameMod.beforeHud();
        dev.subframe.PhoneFrame.enterOverlay();
    }

    @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(FZII)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phoneOverlayOut(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.leaveOverlay();
    }
}
