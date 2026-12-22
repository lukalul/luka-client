package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
    private void subframe$indicator(float partialTick, boolean hasScreen, int mouseX, int mouseY, CallbackInfo ci) {
        SubFrameMod.renderIndicator();
        SubFrameMod.drawRecordedContainer(partialTick);
        SubFrameMod.drawRecordedChat();
    }

    /** 1.7.10 has no showCrosshair(): the crosshair is the third drawTexturedModalRect of renderGameOverlay, drawn unconditionally. */
    @Redirect(method = "renderGameOverlay",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;drawTexturedModalRect(IIIIII)V", ordinal = 2), require = 0)
    private void subframe$crosshair(GuiIngame gui, int x, int y, int u, int v, int width, int height) {
        boolean cancel = SubFrameMod.shouldCancelCrosshair();
        SubFrameMod.probeCrosshair(!cancel);
        if (!cancel) {
            dev.subframe.PhoneFrame.beforeCrosshair();
            gui.drawTexturedModalRect(x, y, u, v, width, height);
            dev.subframe.PhoneFrame.afterCrosshair();
        }
    }

    // ---- upright videos (PhoneFrame): the crosshair stays in the middle of the video, screen tints cover all of it ----

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderVignette(FII)V"), index = 1, require = 0)
    private int subframe$phoneVignetteWidth(int given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderVignette(FII)V"), index = 2, require = 0)
    private int subframe$phoneVignetteHeight(int given) {
        return dev.subframe.PhoneFrame.fullHeight(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderVignette(FII)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phoneVignetteOut(float partialTick, boolean hasScreen, int mouseX, int mouseY, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPumpkinBlur(II)V"), index = 0, require = 0)
    private int subframe$phonePumpkinWidth(int given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPumpkinBlur(II)V"), index = 1, require = 0)
    private int subframe$phonePumpkinHeight(int given) {
        return dev.subframe.PhoneFrame.fullHeight(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPumpkinBlur(II)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phonePumpkinOut(float partialTick, boolean hasScreen, int mouseX, int mouseY, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;m_56920776(FII)V"), index = 1, require = 0)
    private int subframe$phonePortalWidth(int given) {
        return dev.subframe.PhoneFrame.beginFullFrame(given);
    }

    @ModifyArg(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;m_56920776(FII)V"), index = 2, require = 0)
    private int subframe$phonePortalHeight(int given) {
        return dev.subframe.PhoneFrame.fullHeight(given);
    }

    @Inject(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;m_56920776(FII)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$phonePortalOut(float partialTick, boolean hasScreen, int mouseX, int mouseY, CallbackInfo ci) {
        dev.subframe.PhoneFrame.endFullFrame();
    }
}
