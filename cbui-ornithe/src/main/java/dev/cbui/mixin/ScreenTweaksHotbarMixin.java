package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.pings.TeamBar;
import dev.cbui.feature.screentweaks.ScreenSizes;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.GuiSpectator;
import net.minecraft.client.gui.ScaledResolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks sizes: the calls that draw the bottom HUD (hotbar or spectator bar, health/food/armour/air rows, jump or
 * XP bar with the level, held item name) each run under a matrix scaled about the bottom centre. The calls themselves
 * and their arguments are unchanged, so hooks inside them keep working and draw at the same size.
 */
@Mixin(GuiIngame.class)
public abstract class ScreenTweaksHotbarMixin {
  @WrapOperation(method = "renderGameOverlay", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiIngame;renderTooltip(Lnet/minecraft/client/gui/ScaledResolution;F)V"))
  private void cbui$hotbar(GuiIngame self, ScaledResolution res, float partialTicks, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud(res.getScaledWidth(), res.getScaledHeight());
    try {
      original.call(self, res, partialTicks);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiSpectator;renderTooltip(Lnet/minecraft/client/gui/ScaledResolution;F)V"))
  private void cbui$spectatorBar(GuiSpectator self, ScaledResolution res, float partialTicks, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud(res.getScaledWidth(), res.getScaledHeight());
    try {
      original.call(self, res, partialTicks);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay", require = 0, at = {
      @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderPlayerStats(Lnet/minecraft/client/gui/ScaledResolution;)V"),
      @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderSelectedItem(Lnet/minecraft/client/gui/ScaledResolution;)V")})
  private void cbui$statsAndName(GuiIngame self, ScaledResolution res, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud(res.getScaledWidth(), res.getScaledHeight());
    try {
      original.call(self, res);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay", require = 0, at = {
      @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderHorseJumpBar(Lnet/minecraft/client/gui/ScaledResolution;I)V"),
      @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderExpBar(Lnet/minecraft/client/gui/ScaledResolution;I)V")})
  private void cbui$bar(GuiIngame self, ScaledResolution res, int x, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud(res.getScaledWidth(), res.getScaledHeight());
    try {
      original.call(self, res, x);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  /** Teammates go over the XP bar and under the level number. The hotbar's size is set around this method already. */
  @Inject(method = "renderExpBar", require = 0, at = @At(value = "INVOKE_STRING",
      target = "Lnet/minecraft/profiler/Profiler;startSection(Ljava/lang/String;)V", args = "ldc=expLevel"))
  private void cbui$teammates(ScaledResolution res, int x, CallbackInfo ci) {
    TeamBar.overBar(res.getScaledWidth(), res.getScaledHeight(), true);
  }

  @WrapOperation(method = "renderGameOverlay", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiSpectator;renderSelectedItem(Lnet/minecraft/client/gui/ScaledResolution;)V"))
  private void cbui$spectatorName(GuiSpectator self, ScaledResolution res, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud(res.getScaledWidth(), res.getScaledHeight());
    try {
      original.call(self, res);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }
}
