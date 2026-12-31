package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.config.ClientImport;
import dev.cbui.config.GlobalOptions;
import dev.cbui.config.OptimalPreset;
import dev.cbui.gui.onyx.Onyx;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Mouse;

/**
 * The first start of someone who has another client on this PC, after the font: their HUD and mods from there, and nothing
 * more to answer; or start fresh, which leads to {@link FirstSetupScreen}. Without another client this page is left out.
 */
public final class FirstImportScreen extends GuiScreen {
  private static final float W = 560, ROW_H = 60, GAP = 10, BUTTON_W = 240, BUTTON_H = 44;
  private static final int MOST = 6;

  private final GuiScreen parent;
  private final List<String[]> rows;
  private int first;
  private final ScrollGrip bar = new ScrollGrip();
  private String done, left = "", problem = "";

  private FirstImportScreen(GuiScreen parent, List<String[]> rows) {
    this.parent = parent;
    this.rows = rows;
  }

  /** What follows the font choice: this page, or the setup page when no other client is found. */
  public static GuiScreen next(GuiScreen parent) {
    List<String[]> found = Collections.emptyList();
    try {
      found = ClientImport.recent();
    } catch (Throwable failure) {
      Cbui.reportOnce("first import", failure);
    }
    return found.isEmpty() ? new FirstSetupScreen(parent) : new FirstImportScreen(parent, found);
  }

  private int shown() { return done != null ? 0 : Math.min(MOST, rows.size()); }
  private static float left() { return Onyx.width() / 2 - W / 2; }
  private float top() { return Math.max(130, Onyx.height() / 2 - (shown() * (ROW_H + GAP) + 24 + BUTTON_H) / 2 + 44); }
  private float rowY(int i) { return top() + i * (ROW_H + GAP); }
  private static float buttonX() { return Onyx.width() / 2 - BUTTON_W / 2; }
  private float buttonY() { return rowY(shown()) + 14; }

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    drawDefaultBackground();
    Onyx.begin();
    try {
      Onyx.Theme th = Onyx.theme();
      float cx = Onyx.width() / 2, y = top();
      Onyx.centred(done != null ? "You're all set" : "Bring your setup along?", cx, y - 92, 28, true, 0xFFFFFFFF);
      Onyx.centred(done != null ? done : "Copies your HUD layout and mods. Your other client stays as it is.", cx, y - 50, 14, false, 0xFFB8B8C0);
      for (int i = 0; i < shown(); i++) {
        String[] row = rows.get(first + i);
        float x = left(), ry = rowY(i);
        boolean hover = Onyx.hover(x, ry, W, ROW_H);
        Onyx.round(x, ry, W, ROW_H, th.rs, th.panel);
        if (hover) Onyx.round(x, ry, W, ROW_H, th.rs, Onyx.alpha(th.text, 0x0C));
        Onyx.outline(x, ry, W, ROW_H, th.rs, 1, th.line);
        Onyx.text(row[2], x + 18, ry + 12, 15, true, th.text);
        Onyx.text(Onyx.fit(row[1], 12, false, W - 160), x + 18, ry + 34, 12, false, th.muted);
        Onyx.button(th, x + W - 112, ry + 12, 96, ROW_H - 24, "Import", true, hover);
      }
      bar.gone();
      if (rows.size() > MOST && done == null) {
        float all = MOST * (ROW_H + GAP) - GAP, handle = all * MOST / rows.size();
        float at = bar.place(left() + W + 4, y, 16, all, handle, first, rows.size() - MOST);
        first = Math.round(at);
        boolean lit = bar.held() || Onyx.hover(left() + W + 4, y, 16, all);
        Onyx.round(left() + W + (lit ? 9 : 10), y + (all - handle) * at / (rows.size() - MOST), lit ? 6 : 4, handle, lit ? 3 : 2, lit ? 0xA0FFFFFF : 0x60FFFFFF);
      }
      float by = buttonY();
      Onyx.button(th, buttonX(), by, BUTTON_W, BUTTON_H, done != null ? "Done" : "Start fresh", done != null, Onyx.hover(buttonX(), by, BUTTON_W, BUTTON_H));
      String below = done != null ? "Right Shift opens all mods in game." : problem;
      Onyx.centred(below, cx, by + BUTTON_H + 14, 13, false, done != null ? 0xFF8C8C96 : 0xFFFF9090);
      if (!left.isEmpty()) Onyx.centred(left, cx, y - 26, 13, false, 0xFF8C8C96);
    } finally {
      Onyx.end();
    }
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    if (button != 0) return;
    int hit = -1;
    boolean go;
    Onyx.begin();
    try {
      float s = Onyx.unitsPerGui(), x = mx * s, y = my * s;
      if (bar.press(x, y)) return;
      for (int i = 0; i < shown(); i++) if (Onyx.inside(x, y, left(), rowY(i), W, ROW_H)) hit = first + i;
      go = Onyx.inside(x, y, buttonX(), buttonY(), BUTTON_W, BUTTON_H);
    } finally {
      Onyx.end();
    }
    if (hit >= 0) copy(rows.get(hit));
    else if (go) leave();
  }

  @Override
  protected void mouseClickMove(int mx, int my, int button, long since) {
    Onyx.begin();
    try {
      bar.drag(my * Onyx.unitsPerGui());
    } finally {
      Onyx.end();
    }
  }

  @Override
  protected void mouseReleased(int mx, int my, int state) {
    super.mouseReleased(mx, my, state);
    if (state >= 0) bar.release();
  }

  private void copy(String[] row) {
    try {
      ClientImport.Result result = ClientImport.apply(row, Cbui.hud(), Cbui.config(), true);
      GlobalOptions.fontChosenForHud(); // the font picked a moment ago, not the other client's
      Cbui.config().save(Cbui.hud());
      OptimalPreset.setupDone();
      done = "Copied " + result.changed + " mods from " + row[2] + ".";
      left = result.missing.isEmpty() ? "" : result.missingLine().substring(2) + ".";
      problem = "";
      mc.displayGuiScreen(this); // the GUI scale may be another one now
    } catch (Throwable failure) {
      problem = "That " + row[2] + " profile could not be read.";
      Cbui.reportOnce("first import", failure);
    }
  }

  private void leave() {
    mc.displayGuiScreen(done != null ? parent : new FirstSetupScreen(parent));
  }

  @Override
  public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0) first = Math.max(0, Math.min(rows.size() - MOST, first + (wheel < 0 ? 1 : -1)));
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (key == 1 || done != null && (key == 28 || key == 156)) leave();
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
