package dev.cbui.hud.module;

import dev.cbui.font.Fonts;
import dev.cbui.gui.UiWidgets;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import net.minecraft.client.Minecraft;

/** The Custom layout's row on the Keystrokes card: how many keys there are, and the button that opens the key editor. */
final class KeystrokesKeysRow implements Setting.Widget {
  private static final int HEIGHT = 34;
  private static final int BUTTON_W = 84;
  private static final int BUTTON_H = 17;
  private static final int MUTED = 0xFF8E98A8;

  private final KeystrokesModule module;

  KeystrokesKeysRow(KeystrokesModule module) {
    this.module = module;
  }

  @Override
  public int height() {
    return HEIGHT;
  }

  @Override
  public void draw(int x, int y, int w, int mx, int my) {
    int n = module.customCount();
    int textW = w - BUTTON_W - 8;
    Fonts.regular().drawStringWithShadow(cut("Custom keys: " + n, textW), x, y + 6, 0xFFFFFFFF);
    Fonts.regular().drawStringWithShadow(cut("Any key or action, your own labels", textW), x, y + 18, MUTED);
    int bx = x + w - BUTTON_W, by = y + (HEIGHT - BUTTON_H) / 2;
    UiWidgets.glassButton("Edit keys", bx, by, BUTTON_W, BUTTON_H, Draw.inside(mx, my, bx, by, BUTTON_W, BUTTON_H), true, false);
  }

  @Override
  public boolean click(int x, int y, int w, int mx, int my) {
    int bx = x + w - BUTTON_W, by = y + (HEIGHT - BUTTON_H) / 2;
    if (!Draw.inside(mx, my, bx, by, BUTTON_W, BUTTON_H)) return false;
    Minecraft mc = Minecraft.getMinecraft();
    mc.displayGuiScreen(new KeystrokesEditorScreen(mc.currentScreen, module));
    return true;
  }

  private static String cut(String s, int max) {
    if (max <= 0) return "";
    String out = s;
    while (out.length() > 1 && Fonts.regular().getStringWidth(out) > max) out = out.substring(0, out.length() - 1);
    return out;
  }
}
