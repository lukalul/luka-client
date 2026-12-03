package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.config.GlobalOptions;
import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.render.Draw;
import net.minecraft.client.gui.GuiScreen;

/**
 * luka V2 (2026-12-03, players: "this should be like you choose when you first launch"): asked once, on the title
 * screen, which font luka's menus and HUD use. Both cards show the same lines in their font; a click saves the choice.
 * It can be changed later in the Mods menu, Settings > Style > Font.
 */
public final class FontChoiceScreen extends GuiScreen {
  private static final String[] SAMPLE = {"luka", "Keystrokes   CPS 12 | 9", "FPS 1,240   Ping 23 ms"};
  private final GuiScreen parent;

  public FontChoiceScreen(GuiScreen parent) {
    this.parent = parent;
  }

  private float cardW() {
    return Math.min(200, (width - 60) / 2f);
  }

  private float cardTop() {
    return height / 2f - 50;
  }

  private boolean over(int mx, int my, int which) {
    float w = cardW(), x = width / 2f + (which == 0 ? -w - 8 : 8);
    return mx >= x && mx < x + w && my >= cardTop() && my < cardTop() + 100;
  }

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    drawDefaultBackground();
    Draw.rect(0, 0, width, height, 0xB00B0910);
    boolean saved = LukaFontRenderer.minecraft;
    try {
      LukaFontRenderer.minecraft = false;
      Fonts.bold(14).drawCentered("Pick your font", width / 2f, cardTop() - 44, 0xFFFFFFFF);
      Fonts.regular().drawCentered("You can change it later in Mods > Settings > Style.", width / 2f, cardTop() - 24, 0xFFB2BAC7);
      for (int which = 0; which < 2; which++) {
        float w = cardW(), x = width / 2f + (which == 0 ? -w - 8 : 8), y = cardTop();
        boolean hover = over(mx, my, which);
        UiWidgets.glass(x, y, x + w, y + 100, 4, hover ? 0xE02A1F3D : 0xD0161320);
        if (hover) Draw.rounded(x, y + 98, x + w, y + 100, 1, 0xFF9E59FF);
        LukaFontRenderer.minecraft = which == 1;
        float cx = x + w / 2f;
        Fonts.bold(which == 0 ? 16 : 10).drawCentered(SAMPLE[0], cx, y + 14, 0xFFC9A6FF);
        Fonts.regular().drawCentered(SAMPLE[1], cx, y + 44, 0xFFFFFFFF);
        Fonts.regular().drawCentered(SAMPLE[2], cx, y + 58, 0xFFFFFFFF);
        LukaFontRenderer.minecraft = false;
        Fonts.bold().drawCentered(which == 0 ? "LUKA FONT" : "MINECRAFT FONT", cx, y + 80, hover ? 0xFFFFFFFF : 0xFFB2BAC7);
      }
    } finally {
      LukaFontRenderer.minecraft = saved;
    }
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    if (button != 0) return;
    for (int which = 0; which < 2; which++) {
      if (over(mx, my, which)) {
        choose(which);
        return;
      }
    }
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (key == 1) choose(GlobalOptions.uiFont == 0 ? 0 : 1); // Esc keeps the font shown so far (Minecraft's) and stops asking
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
    mc.displayGuiScreen(parent);
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
