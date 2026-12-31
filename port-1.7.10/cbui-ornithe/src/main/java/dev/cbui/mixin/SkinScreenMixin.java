package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's screens in luka's look ({@link GameSkin}): the background instead of dirt, and their titles and lines. */
@Mixin(GuiScreen.class)
public abstract class SkinScreenMixin extends Gui {
  @Shadow public int width;
  @Shadow public int height;

  @Inject(method = "drawBackground(I)V", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$background(int tint, CallbackInfo ci) {
    if (GameSkin.on() && GameSkin.background(this.width, this.height)) ci.cancel();
  }

  @Inject(method = "drawWorldBackground", at = @At("HEAD"), require = 0)
  private void cbui$dimmed(int tint, CallbackInfo ci) {
    GameSkin.dimmed();
  }

  @Shadow protected java.util.List buttonList;

  @Inject(method = "drawScreen", at = @At("TAIL"), require = 0)
  private void cbui$shown(CallbackInfo ci) {
    dev.cbui.gui.onyx.ShowOption.draw((GuiScreen) (Object) this, this.buttonList);
  }

  @Inject(method = "drawScreen", at = @At("HEAD"), require = 0)
  private void cbui$frame(CallbackInfo ci) {
    GameSkin.frame();
  }

  @Override
  public void drawCenteredString(FontRenderer font, String text, int x, int y, int color) {
    if (GameSkin.text((GuiScreen) (Object) this) && GameSkin.line(text, x, y, color, true, y <= 40 && (color & 0xFFFFFF) == 0xFFFFFF)) return;
    super.drawCenteredString(font, text, x, y, color);
  }

  @Override
  public void drawString(FontRenderer font, String text, int x, int y, int color) {
    if (GameSkin.text((GuiScreen) (Object) this) && GameSkin.line(text, x, y, color, false, false)) return;
    super.drawString(font, text, x, y, color);
  }
}
