package dev.cbui.mixin;

import dev.cbui.config.GlobalOptions;
import dev.cbui.feature.customweather.CustomWeatherModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Custom Weather on 1.8.9 Normal: Argentum draws the weather itself. While the card is on, its pass reports "not drawn", so the
 * game's own rain and snow run with Custom Weather's changes. The Video Settings "Rain / snow" switch still wins when off.
 */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.impl.render.environment.WeatherRenderer", remap = false)
public abstract class CustomWeatherArgentumMixin {
  @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$customWeather(CallbackInfoReturnable<Boolean> cir) {
    if ((GlobalOptions.animationEnabled("rain_snow") || CustomWeatherModule.replayFalls()) && CustomWeatherModule.steered()) cir.setReturnValue(Boolean.FALSE);
  }
}
