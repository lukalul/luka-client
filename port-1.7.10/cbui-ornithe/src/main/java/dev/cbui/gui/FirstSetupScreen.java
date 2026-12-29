package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.config.OptimalPreset;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.hud.AbstractHudModule;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;

/**
 * The first start, after the font: what the player mostly plays and which mods they want, on one page. A mode only ticks
 * the mods that suit it; everything can be changed before Done and later in the Mods menu. Esc keeps luka's defaults.
 */
public final class FirstSetupScreen extends GuiScreen {
  private static final String[] MODES = {"Bed Wars", "Duels & PvP", "HCF & Factions", "A bit of everything"};
  /** Card, what it does, and whether each of {@link #MODES} starts with it. */
  private static final String[][] MODS = {
      {"Toggle sprint", "Sprint without holding the key", "1111"},
      {"FPS", "Your frames per second", "1111"},
      {"Keystrokes", "The keys you are pressing", "1101"},
      {"CPS", "Your clicks per second", "1111"},
      {"Armour status", "What is left of your armour", "0110"},
      {"Potion status", "Your effects and their time", "1110"},
      {"Ping", "Your connection to the server", "1110"},
      {"Coordinates", "Where you are in the world", "0010"},
      {"Bed Wars HUD", "Your resources and the generators", "1000"},
      {"Cheater Alerts", "Tells you who may be cheating", "1111"},
  };
  private static final float W = 820, GAP = 12, MODE_H = 52, ROW_H = 56, BUTTON_W = 240, BUTTON_H = 44;

  private final GuiScreen parent;
  private final List<String[]> rows = new ArrayList<>();
  private final List<AbstractHudModule> modules = new ArrayList<>();
  private final boolean[] on;
  private final float[] slide;
  private int mode = -1;
  private long last;

  public FirstSetupScreen(GuiScreen parent) {
    this.parent = parent;
    for (String[] mod : MODS) {
      AbstractHudModule m = Cbui.hud().find(mod[0]);
      if (m == null) continue;
      rows.add(mod);
      modules.add(m);
    }
    on = new boolean[rows.size()];
    slide = new float[on.length];
    for (int i = 0; i < on.length; i++) slide[i] = (on[i] = modules.get(i).userEnabled()) ? 1 : 0;
  }

  private int lines() { return (on.length + 1) / 2; }
  private static float left() { return Onyx.width() / 2 - W / 2; }
  private float top() { return Math.max(96, Onyx.height() / 2 - (MODE_H + 48 + lines() * (ROW_H + GAP) + 16 + BUTTON_H) / 2 + 28); }
  private static float modeW() { return (W - GAP * (MODES.length - 1)) / MODES.length; }
  private static float modeX(int i) { return left() + i * (modeW() + GAP); }
  private static float rowW() { return (W - GAP) / 2; }
  private static float rowX(int i) { return left() + i % 2 * (rowW() + GAP); }
  private float rowY(int i) { return top() + MODE_H + 48 + i / 2 * (ROW_H + GAP); }
  private static float buttonX() { return Onyx.width() / 2 - BUTTON_W / 2; }
  private float buttonY() { return rowY(0) + lines() * (ROW_H + GAP) + 10; }

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    drawDefaultBackground();
    long now = System.nanoTime();
    float step = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f) * 8;
    last = now;
    Onyx.begin();
    try {
      Onyx.Theme th = Onyx.theme();
      float cx = Onyx.width() / 2, y = top();
      Onyx.centred("What do you play most?", cx, y - 74, 28, true, 0xFFFFFFFF);
      Onyx.centred("It picks mods that suit you", cx, y - 34, 14, false, 0xFFB8B8C0);
      for (int i = 0; i < MODES.length; i++)
        Onyx.button(th, modeX(i), y, modeW(), MODE_H, MODES[i], mode == i, Onyx.hover(modeX(i), y, modeW(), MODE_H));
      Onyx.text("Your mods", left() + 2, y + MODE_H + 20, 14, true, 0xFFFFFFFF);
      for (int i = 0; i < on.length; i++) {
        slide[i] = Math.max(0, Math.min(1, slide[i] + (on[i] ? step : -step)));
        float x = rowX(i), ry = rowY(i);
        Onyx.round(x, ry, rowW(), ROW_H, th.rs, th.panel);
        if (Onyx.hover(x, ry, rowW(), ROW_H)) Onyx.round(x, ry, rowW(), ROW_H, th.rs, Onyx.alpha(th.text, 0x0C));
        Onyx.outline(x, ry, rowW(), ROW_H, th.rs, 1, th.line);
        Onyx.text(rows.get(i)[0], x + 16, ry + 10, 14, true, th.text);
        Onyx.text(Onyx.fit(rows.get(i)[1], 12, false, rowW() - 90), x + 16, ry + 31, 12, false, th.muted);
        Onyx.toggle(th, x + rowW() - 54, ry + (ROW_H - 22) / 2, slide[i]);
      }
      float by = buttonY();
      Onyx.button(th, buttonX(), by, BUTTON_W, BUTTON_H, "Done", true, Onyx.hover(buttonX(), by, BUTTON_W, BUTTON_H));
      Onyx.centred("Right Shift opens all mods in game.", cx, by + BUTTON_H + 14, 13, false, 0xFF8C8C96);
    } finally {
      Onyx.end();
    }
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    if (button != 0) return;
    boolean done;
    Onyx.begin();
    try {
      float s = Onyx.unitsPerGui(), x = mx * s, y = my * s;
      for (int i = 0; i < MODES.length; i++) if (Onyx.inside(x, y, modeX(i), top(), modeW(), MODE_H)) pick(i);
      for (int i = 0; i < on.length; i++) if (Onyx.inside(x, y, rowX(i), rowY(i), rowW(), ROW_H)) on[i] = !on[i];
      done = Onyx.inside(x, y, buttonX(), buttonY(), BUTTON_W, BUTTON_H);
    } finally {
      Onyx.end();
    }
    if (done) finish(true);
  }

  private void pick(int which) {
    mode = which;
    for (int i = 0; i < on.length; i++) on[i] = rows.get(i)[2].charAt(which) == '1';
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (c >= '1' && c < '1' + MODES.length) pick(c - '1');
    else if (key == 28 || key == 156) finish(true); // Enter
    else if (key == 1) finish(false);
  }

  private void finish(boolean keep) {
    OptimalPreset.setupDone();
    try {
      if (keep) {
        for (int i = 0; i < on.length; i++) if (modules.get(i).userEnabled() != on[i]) modules.get(i).enabled(on[i]);
        Cbui.config().save(Cbui.hud());
      }
    } catch (Throwable failure) {
      Cbui.reportOnce("first setup save", failure);
    }
    mc.displayGuiScreen(parent);
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
