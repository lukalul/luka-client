package dev.cbui.mixin;

import dev.cbui.font.Fonts;
import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The text of the game's own menus in the menus' font, drawn and measured ({@link GameSkin#font}). Before other mods'
 * cached widths, which are those of the game's font. */
@Mixin(value = FontRenderer.class, priority = 500)
public abstract class SkinFontMixin {
  @Inject(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$draw(String text, float x, float y, int color, boolean shadow, CallbackInfoReturnable<Integer> cir) {
    if (GameSkin.fontHere() && text != null && !text.isEmpty() && GameSkin.covers(text)) cir.setReturnValue(GameSkin.draw(text, x, y, color, shadow));
  }

  @Inject(method = "getStringWidth", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$width(String text, CallbackInfoReturnable<Integer> cir) {
    if (GameSkin.fontHere() && text != null && !text.isEmpty() && GameSkin.covers(text)) cir.setReturnValue(GameSkin.width(text));
  }

  @Inject(method = "getCharWidth", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$char(char c, CallbackInfoReturnable<Integer> cir) {
    if (GameSkin.fontHere() && c < 256 && c != 167) cir.setReturnValue(Fonts.screen().getStringWidth(String.valueOf(c)));
  }
}
