package dev.luka.mixin.move;

import dev.luka.module.move.ZoomModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom's "Hide HUD in cinematic zoom" (also hides luka's own HUD boxes, which are drawn at the end of the same method). */
@Mixin(Gui.class)
public abstract class HudHideMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$cinematic(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (ZoomModule.hidesHud()) ci.cancel();
    }
}
