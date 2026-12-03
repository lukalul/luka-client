package dev.luka.mixin.chat;

import dev.luka.module.chat.BossBarModule;
import dev.luka.module.chat.ScoreboardModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scoreboard and Boss bar HUD elements: vanilla's sidebar and boss bars are drawn by those modules (or hidden). */
@Mixin(Gui.class)
public abstract class ChatHudMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void luka$frame(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        ScoreboardModule.frame();
    }

    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$sidebar(GuiGraphics g, Objective objective, CallbackInfo ci) {
        if (ScoreboardModule.takeOver(objective)) ci.cancel();
    }

    @Inject(method = "renderBossOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$bossBars(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (BossBarModule.takeOver()) ci.cancel();
    }
}
