package dev.luka.mixin;

import dev.luka.Luka;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** luka's HUD boxes after the vanilla HUD. */
@Mixin(Gui.class)
public abstract class HudMixin {
    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void luka$hud(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        Luka.hud(g);
    }
}
