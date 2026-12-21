package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Screen Tweaks "Hide hunger bar" / "Hide armor bar": the icons of a hidden bar are skipped where they are drawn. */
@Mixin(GuiIngame.class)
public abstract class ScreenTweaksBarsMixin {
  @WrapWithCondition(method = "renderPlayerStats", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiIngame;drawTexturedModalRect(IIIIII)V"))
  private boolean cbui$barIcon(GuiIngame gui, int x, int y, int u, int v, int width, int height) {
    return ScreenTweaksModule.drawBarIcon(u, v, width, height);
  }

  @WrapWithCondition(method = "renderPlayerStats", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/Gui;drawTexturedModalRect(IIIIII)V"))
  private boolean cbui$barIconGui(Gui gui, int x, int y, int u, int v, int width, int height) {
    return ScreenTweaksModule.drawBarIcon(u, v, width, height);
  }
}
