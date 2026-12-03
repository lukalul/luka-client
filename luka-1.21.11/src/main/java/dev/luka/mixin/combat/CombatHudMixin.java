package dev.luka.mixin.combat;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.luka.module.combat.BetterHurtCamModule;
import dev.luka.module.combat.CrosshairModule;
import dev.luka.module.combat.OldAnimationsModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Crosshair (in place of the crosshair sprite, and in third person), heart blinking (BetterHurtCam, Old Animations). */
@Mixin(Gui.class)
public abstract class CombatHudMixin {
    @Redirect(method = "renderCrosshair", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V",
            ordinal = 0), require = 0)
    private void luka$crosshair(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        boolean drawn = false;
        try {
            drawn = CrosshairModule.drawInstead(g);
        } catch (Throwable t) {
            dev.luka.Luka.report("crosshair hook", t);
        }
        if (!drawn) g.blitSprite(pipeline, sprite, x, y, w, h);
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"), require = 0)
    private void luka$crosshairThirdPerson(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        try {
            CrosshairModule.thirdPerson(g);
        } catch (Throwable t) {
            dev.luka.Luka.report("crosshair third person", t);
        }
    }

    @ModifyArg(method = "renderPlayerHealth", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Gui;renderHearts(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/entity/player/Player;IIIIFIIIZ)V"),
            index = 10, require = 0)
    private boolean luka$heartBlink(boolean blink) {
        try {
            return BetterHurtCamModule.blink(OldAnimationsModule.blink(blink));
        } catch (Throwable t) {
            return blink;
        }
    }
}
