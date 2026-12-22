package dev.cbui.feature.soundmixer;

import dev.cbui.Cbui;
import dev.cbui.font.Fonts;
import dev.cbui.gui.UiWidgets;
import dev.cbui.gui.onyx.OnyxSounds;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import net.minecraft.client.Minecraft;

/** The row on the Sounds card: how many sounds are changed, and the button that opens the list. */
final class SoundsRow implements Setting.Widget {
  private static final int BUTTON_W = 110, BUTTON_H = 18;
  private final SoundsModule module;

  SoundsRow(SoundsModule module) {
    this.module = module;
  }

  @Override public int height() {
    return 24;
  }

  @Override public void draw(int x, int y, int w, int mx, int my) {
    try {
      int n = module.changed().size();
      Fonts.regular().drawString(n == 0 ? "No sound changed yet" : n + (n == 1 ? " sound changed" : " sounds changed"), x, y + 8, 0xFFFFFFFF);
      int bx = x + w - BUTTON_W;
      UiWidgets.glassButton("Choose sounds", bx, y + 3, BUTTON_W, BUTTON_H, Draw.inside(mx, my, bx, y + 3, BUTTON_W, BUTTON_H), false, false);
    } catch (Throwable error) {
      Cbui.reportOnce("sounds row", error);
    }
  }

  @Override public boolean click(int x, int y, int w, int mx, int my) {
    if (!Draw.inside(mx, my, x + w - BUTTON_W, y + 3, BUTTON_W, BUTTON_H)) return false;
    Minecraft mc = Minecraft.getMinecraft();
    mc.displayGuiScreen(new OnyxSounds(mc.currentScreen));
    return true;
  }
}
