package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import net.minecraft.client.gui.ScaledResolution;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiIngame.class)
abstract class GuiIngameMixin {
    /** A background render with "hide the HUD": nothing of the in-game overlay (the hand stays). */
    @Inject(method = "renderGameOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$hideHud(CallbackInfo ci) {
        if (SubFrameMod.lookHides("hud")) {
            ci.cancel();
        }
    }

    /** A background render with "hide the scoreboard" (luka's Scoreboard module is switched off for it too). */
    @Inject(method = "renderScoreboard", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$hideScoreboard(CallbackInfo ci) {
        if (SubFrameMod.lookHides("scoreboard")) {
            ci.cancel();
        }
    }

    @Inject(method = "renderGameOverlay", at = @At("RETURN"), require = 0)
    private void subframe$indicator(float partialTick, CallbackInfo ci) {
        SubFrameMod.renderIndicator();
        SubFrameMod.drawRecordedContainer(partialTick);
        SubFrameMod.drawRecordedChat();
    }

    @Inject(method = "showCrosshair", at = @At("RETURN"), require = 0)
    private void subframe$crosshairProbe(CallbackInfoReturnable<Boolean> cir) {
        SubFrameMod.probeCrosshair(cir.getReturnValue());
    }

    @Inject(method = "showCrosshair", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$crosshair(CallbackInfoReturnable<Boolean> cir) {
        if (SubFrameMod.shouldCancelCrosshair()) {
            cir.setReturnValue(false);
        }
    }

    // ---- upright videos (PhoneFrame): the crosshair stays in the middle of the video, screen tints cover all of it ----

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V", ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private void subframe$phoneCrosshairIn(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.beforeCrosshair();
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/profiler/Profiler;startSection(Ljava/lang/String;)V", ordinal = 0), require = 0)
    private void subframe$phoneCrosshairOut(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.afterCrosshair();
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderVignette(FLnet/minecraft/client/gui/ScaledResolution;)V"), index = 1, require = 0)
    private ScaledResolution subframe$phoneVignetteIn(ScaledResolution given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderVignette(FLnet/minecraft/client/gui/ScaledResolution;)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phoneVignetteOut(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPumpkinOverlay(Lnet/minecraft/client/gui/ScaledResolution;)V"), index = 0, require = 0)
    private ScaledResolution subframe$phonePumpkinOverlayIn(ScaledResolution given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPumpkinOverlay(Lnet/minecraft/client/gui/ScaledResolution;)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phonePumpkinOverlayOut(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPortal(FLnet/minecraft/client/gui/ScaledResolution;)V"), index = 1, require = 0)
    private ScaledResolution subframe$phonePortalIn(ScaledResolution given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPortal(FLnet/minecraft/client/gui/ScaledResolution;)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phonePortalOut(float partialTicks, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }
}
