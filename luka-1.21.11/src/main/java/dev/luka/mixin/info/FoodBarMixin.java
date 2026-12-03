package dev.luka.mixin.info;

import dev.luka.module.info.SaturationModule;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Saturation: drawing around the vanilla hunger bar (renderFood(g, player, top, right)). */
@Mixin(Gui.class)
public abstract class FoodBarMixin {
    @Inject(method = "renderFood", at = @At("HEAD"), require = 0)
    private void luka$beforeFood(GuiGraphics g, Player player, int top, int right, CallbackInfo ci) {
        SaturationModule.beforeFood(g, player, top, right);
    }

    @Inject(method = "renderFood", at = @At("TAIL"), require = 0)
    private void luka$afterFood(GuiGraphics g, Player player, int top, int right, CallbackInfo ci) {
        SaturationModule.afterFood(g, player, top, right);
    }
}
