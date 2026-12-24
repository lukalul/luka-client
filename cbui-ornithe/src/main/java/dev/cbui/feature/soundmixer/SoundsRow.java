package dev.cbui.feature.soundmixer;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.gui.onyx.OnyxSounds;
import dev.cbui.hud.Setting;
import net.minecraft.client.Minecraft;

/** The row on the Sounds card: how many sounds are changed, and the button that opens the list. */
final class SoundsRow implements Setting.Widget {
  /** In the menu's units, so it looks the same at every GUI scale. */
  private static final float BUTTON_W = 150, BUTTON_H = 34, ROW_H = 42;
  private final SoundsModule module;

  SoundsRow(SoundsModule module) {
    this.module = module;
  }

  @Override public int height() {
    return Math.round(ROW_H / Onyx.units(1));
  }

  private static boolean onButton(int x, int y, int w, int mx, int my, float u) {
    float bx = (x + w) * u - BUTTON_W, by = y * u + (ROW_H - BUTTON_H) / 2;
    return (mx + 0.5f) * u >= bx && (mx + 0.5f) * u < bx + BUTTON_W && (my + 0.5f) * u >= by && (my + 0.5f) * u < by + BUTTON_H;
  }

  @Override public void draw(int x, int y, int w, int mx, int my) {
    try {
      int n = module.changed().size();
      float u = Onyx.unitsPerGui(), by = y * u + (ROW_H - BUTTON_H) / 2;
      Onyx.Theme th = Onyx.theme();
      net.minecraft.client.renderer.GlStateManager.pushMatrix();
      net.minecraft.client.renderer.GlStateManager.scale(1 / u, 1 / u, 1);
      Onyx.text(n == 0 ? "No sound changed yet" : n + (n == 1 ? " sound changed" : " sounds changed"), x * u + 6, by + 9, 14, false, th.text);
      Onyx.button(th, (x + w) * u - BUTTON_W, by, BUTTON_W, BUTTON_H, "Choose sounds", false, onButton(x, y, w, mx, my, u));
      net.minecraft.client.renderer.GlStateManager.popMatrix();
    } catch (Throwable error) {
      Cbui.reportOnce("sounds row", error);
    }
  }

  @Override public boolean click(int x, int y, int w, int mx, int my) {
    if (!onButton(x, y, w, mx, my, Onyx.units(1))) return false;
    Minecraft mc = Minecraft.getMinecraft();
    mc.displayGuiScreen(new OnyxSounds(mc.currentScreen));
    return true;
  }
}
