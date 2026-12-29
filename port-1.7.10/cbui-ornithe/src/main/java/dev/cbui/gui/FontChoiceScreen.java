package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.config.GlobalOptions;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.gui.onyx.Onyx;
import net.minecraft.client.gui.GuiScreen;

/**
 * The first start: which font luka's menus and HUD use. Both cards show the same small HUD in their font; a click (or
 * 1 and 2) saves the choice. It can be changed later in the Mods menu's settings.
 */
public final class FontChoiceScreen extends GuiScreen {
  private static final float W = 340, H = 250, GAP = 24;
  private static final String[] NAME = {"Smooth", "Minecraft"};
  private static final String[] KEYS = {"W", "A", "S", "D"};
  private static final float[][] KEY_AT = {{34, 0}, {0, 34}, {34, 34}, {68, 34}};
  private final GuiScreen parent;
  private final float[] glow = new float[2];
  private long last;

  public FontChoiceScreen(GuiScreen parent) {
    this.parent = parent;
  }

  private static float cardX(int which) {
    return Onyx.width() / 2 + (which == 0 ? -W - GAP / 2 : GAP / 2);
  }

  private static float cardY() {
    return Onyx.height() / 2 - H / 2 + 34;
  }

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    drawDefaultBackground();
    long now = System.nanoTime();
    float step = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f) * 8;
    last = now;
    boolean saved = LukaFontRenderer.minecraft;
    Onyx.begin();
    try {
      Onyx.Theme th = Onyx.theme();
      float cx = Onyx.width() / 2, y = cardY();
      LukaFontRenderer.minecraft = false;
      Onyx.centred("Welcome to luka", cx, y - 104, 34, true, 0xFFFFFFFF);
      Onyx.centred("Pick the font for your menus and HUD", cx, y - 52, 16, false, 0xFFB8B8C0);
      for (int which = 0; which < 2; which++) {
        boolean hover = Onyx.hover(cardX(which), y, W, H);
        glow[which] = Math.max(0, Math.min(1, glow[which] + (hover ? step : -step)));
        card(th, which, cardX(which), y, glow[which]);
      }
      LukaFontRenderer.minecraft = false;
      Onyx.centred("You can change this any time under Mods > Settings.", cx, y + H + 26, 13, false, 0xFF8C8C96);
    } finally {
      LukaFontRenderer.minecraft = saved;
      Onyx.end();
    }
  }

  private static void card(Onyx.Theme th, int which, float x, float y, float glow) {
    LukaFontRenderer.minecraft = false;
    Onyx.panel(th, x, y, W, H, th.r);
    if (glow > 0) {
      Onyx.round(x, y, W, H, th.r, Onyx.fade(0x12FFFFFF, glow));
      Onyx.outline(x, y, W, H, th.r, 1.5f, Onyx.fade(0xD0FFFFFF, glow));
    }
    LukaFontRenderer.minecraft = which == 1;
    float left = x + 36, top = y + 36;
    for (int i = 0; i < KEYS.length; i++) {
      boolean down = i == 0;
      float kx = left + KEY_AT[i][0], ky = top + KEY_AT[i][1];
      Onyx.round(kx, ky, 30, 30, 5, down ? 0xF2FFFFFF : 0x24FFFFFF);
      Onyx.label(KEYS[i], kx, ky, 30, 30, 15, true, down ? 0xFF000000 : 0xFFFFFFFF);
    }
    String[] lines = {"1,240 FPS", "12 | 9 CPS", "23 ms"};
    for (int i = 0; i < lines.length; i++) {
      Onyx.round(left + 132, top + i * 34, 126, 28, 5, 0x24FFFFFF);
      Onyx.label(lines[i], left + 132, top + i * 34, 126, 28, 15, false, 0xFFFFFFFF);
    }
    Onyx.button(th, x + 24, y + H - 64, W - 48, 40, NAME[which], true, glow > 0.5f);
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    if (button != 0) return;
    int hit = -1;
    Onyx.begin();
    try {
      float s = Onyx.unitsPerGui();
      for (int which = 0; which < 2; which++) {
        if (Onyx.inside(mx * s, my * s, cardX(which), cardY(), W, H)) hit = which;
      }
    } finally {
      Onyx.end();
    }
    if (hit >= 0) choose(hit);
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (c == '1' || c == '2') choose(c - '1');
    else if (key == 1) choose(GlobalOptions.uiFont == 0 ? 0 : 1); // Esc keeps the font shown so far (Minecraft's) and stops asking
  }

  private void choose(int font) {
    GlobalOptions.uiFont = font;
    GlobalOptions.applyFont();
    GlobalOptions.fontChosenForHud();
    try {
      Cbui.config().save(Cbui.hud());
    } catch (Throwable failure) {
      Cbui.reportOnce("font choice save", failure);
    }
    mc.displayGuiScreen(dev.cbui.config.OptimalPreset.setupDue() ? FirstImportScreen.next(parent) : parent);
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
