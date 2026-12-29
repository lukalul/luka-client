package dev.cbui.mixin;

import dev.cbui.Cbui;
import dev.cbui.config.OptionSteps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptionSlider;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.GameSettings$Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's Sensitivity slider reaches every percent, and arrow keys step it and FOV, see {@link OptionSteps}. */
@Mixin(GuiOptionSlider.class)
public abstract class OptionSliderMixin extends GuiButton {
  @Shadow private float sliderValue;
  @Shadow public boolean dragging;
  @Shadow private GameSettings$Options options;

  private OptionSliderMixin() { super(0, 0, 0, ""); }

  @ModifyArg(method = {"mousePressed", "mouseDragged"}, index = 1, require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/settings/GameSettings;setOptionFloatValue(Lnet/minecraft/client/settings/GameSettings$Options;F)V"))
  private float cbui$everyValue(float value) {
    try {
      return OptionSteps.dragged(options, value, xPosition, width);
    } catch (Throwable error) {
      Cbui.reportOnce("option slider", error);
      return value;
    }
  }

  @Inject(method = "mouseDragged", at = @At("HEAD"), require = 0)
  private void cbui$arrowKeys(Minecraft mc, int mouseX, int mouseY, CallbackInfo ci) {
    if (dragging || !visible) return;
    boolean over = mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
    if (!over) return;
    try {
      float value = OptionSteps.stepped(options, true);
      if (Float.isNaN(value)) return;
      mc.gameSettings.setOptionFloatValue(options, value);
      sliderValue = options.normalizeValue(value);
      displayString = mc.gameSettings.getKeyBinding(options);
    } catch (Throwable error) {
      Cbui.reportOnce("option slider", error);
    }
  }
}
