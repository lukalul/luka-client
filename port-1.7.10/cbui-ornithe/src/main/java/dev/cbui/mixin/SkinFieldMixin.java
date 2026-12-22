package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Text boxes in luka's look ({@link GameSkin}): a rounded frame instead of the grey and black boxes. */
@Mixin(GuiTextField.class)
public abstract class SkinFieldMixin {
  @Shadow private boolean isFocused;

  @Redirect(method = "drawTextBox", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiTextField;drawRect(IIIII)V", ordinal = 0), require = 0)
  private void cbui$frame(int left, int top, int right, int bottom, int color) {
    if (!GameSkin.on() || !GameSkin.field(left, top, right - left, bottom - top, this.isFocused)) Gui.drawRect(left, top, right, bottom, color);
  }

  @Redirect(method = "drawTextBox", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiTextField;drawRect(IIIII)V", ordinal = 1), require = 0)
  private void cbui$inside(int left, int top, int right, int bottom, int color) {
    if (!GameSkin.on()) Gui.drawRect(left, top, right, bottom, color);
  }
}
