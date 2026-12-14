package dev.cbui.feature.crosshair;

import dev.cbui.Cbui;
import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.gui.UiWidgets;
import dev.cbui.render.Draw;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Paints one crosshair profile's canvas pixel by pixel: left click paints, right click erases, dragging paints a
 * continuous line and shift-click draws a straight line from the last cell. Nothing is kept until Done.
 */
final class CrosshairCanvasScreen extends GuiScreen {
  private static final int MUTED = 0xFF8E98A8;
  private static final int ACCENT = 0xFF8942DA;
  /** Colours offered next to the grid; picking one sets the profile colour (its alpha is kept). */
  private static final int[] PALETTE = {0xFFFFFF, 0x000000, 0xFF3C3C, 0x3CFF5A, 0x3CC8FF, 0xFFE03C, 0xFF5AE6, 0x8942DA};
  /** Backgrounds of the two real-size previews: daylight sky and a dark cave. */
  private static final int[] PREVIEW_BACKS = {0xFF8DB7FF, 0xFF1C1F24};
  private static final int COLUMN = 150;
  private static final int UNDO_LIMIT = 60;

  private final GuiScreen parent;
  private final CrosshairSet profile;
  private CrosshairCanvas canvas;
  private int colour;
  /** The colour wheel while it is open (the last swatch opens it); like the canvas, kept only on Done. */
  private dev.cbui.gui.onyx.ColourWheel picker;
  private final Deque<CrosshairCanvas> undo = new ArrayDeque<CrosshairCanvas>();

  // layout, in GUI pixels; rebuilt by initGui (which also runs when the window is resized)
  private int px, py, pw, ph;
  private int gridX, gridY, cellPx;
  private int previewY;
  private final List<Button> buttons = new ArrayList<Button>();

  // the stroke being painted
  private boolean stroking;
  private int strokeButton;
  private int lastX = -1, lastY = -1;

  /** A clickable label with what it does. */
  private static final class Button {
    final String label;
    final int x, y, w, h;
    final Runnable action;
    final java.util.function.BooleanSupplier active;

    Button(String label, int x, int y, int w, int h, Runnable action, java.util.function.BooleanSupplier active) {
      this.label = label;
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.action = action;
      this.active = active;
    }
  }

  CrosshairCanvasScreen(GuiScreen parent, CrosshairSet profile) {
    this.parent = parent;
    this.profile = profile;
    this.canvas = CrosshairCanvas.decode(profile.drawing.get());
    this.colour = profile.colour.get();
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }

  @Override
  public void initGui() {
    pw = Math.min(width - 16, 420);
    ph = Math.min(height - 16, 280);
    px = (width - pw) / 2;
    py = (height - ph) / 2;
    layoutGrid();
    buttons.clear();

    int cx = px + pw - 12 - COLUMN;
    int y = py + 38;
    int third = (COLUMN - 8) / 3;
    for (int i = 0; i < CrosshairCanvas.SIZES.length; i++) {
      final int size = CrosshairCanvas.SIZES[i];
      buttons.add(new Button(size + " x " + size, cx + i * (third + 4), y, third, 16, () -> resize(size),
          () -> canvas.size == size));
    }
    y += 34;
    int half = (COLUMN - 4) / 2;
    buttons.add(new Button("Clear", cx, y, half, 16, () -> edit(() -> canvas.clear()), null));
    buttons.add(new Button("Centre dot", cx + half + 4, y, half, 16,
        () -> edit(() -> canvas.set(canvas.middle(), canvas.middle(), true)), null));
    y += 20;
    buttons.add(new Button("Mirror L/R", cx, y, half, 16, () -> edit(() -> canvas.mirrorLeftRight()), null));
    buttons.add(new Button("Mirror U/D", cx + half + 4, y, half, 16, () -> edit(() -> canvas.mirrorUpDown()), null));
    y += 20;
    buttons.add(new Button("Mirror both", cx, y, half, 16, () -> edit(() -> {
      canvas.mirrorLeftRight();
      canvas.mirrorUpDown();
    }), null));
    buttons.add(new Button("Undo", cx + half + 4, y, half, 16, this::undo, null));
    // y + 34 is the colour row (drawn by hand), then the previews
    previewY = y + 34 + 14 + 18;

    int by = py + ph - 24;
    buttons.add(new Button("Cancel", px + pw - 12 - 2 * 64 - 6, by, 64, 18, this::cancel, null));
    buttons.add(new Button("Done", px + pw - 12 - 64, by, 64, 18, this::done, () -> true));
  }

  /** The grid takes the room left of the side column, in whole pixels per cell. */
  private void layoutGrid() {
    int room = Math.min(ph - 30 - 28, pw - 12 - 12 - 14 - COLUMN);
    cellPx = Math.max(2, room / canvas.size);
    int side = cellPx * canvas.size;
    gridX = px + 12 + (room - side) / 2;
    gridY = py + 30 + (room - side) / 2;
  }

  // ---------------------------------------------------------------- editing

  private void remember() {
    undo.push(canvas.copy());
    while (undo.size() > UNDO_LIMIT) undo.removeLast();
  }

  private void edit(Runnable change) {
    remember();
    change.run();
  }

  private void undo() {
    if (undo.isEmpty()) return;
    canvas = undo.pop();
    lastX = lastY = -1;
    layoutGrid();
  }

  private void resize(int size) {
    if (canvas.size == size) return;
    remember();
    canvas = canvas.resized(size);
    lastX = lastY = -1;
    layoutGrid();
  }

  private void done() {
    profile.drawing.set(canvas.encode());
    profile.colour.set(colour);
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
    mc.displayGuiScreen(parent);
  }

  private void cancel() {
    mc.displayGuiScreen(parent);
  }

  /** The cell under a point, or -1 when it is outside the grid. */
  private int cellX(int mx) {
    int x = Math.floorDiv(mx - gridX, cellPx);
    return x >= 0 && x < canvas.size ? x : -1;
  }

  private int cellY(int my) {
    int y = Math.floorDiv(my - gridY, cellPx);
    return y >= 0 && y < canvas.size ? y : -1;
  }

  /** Sets every cell on the straight line between two cells (Bresenham). */
  private void line(int x0, int y0, int x1, int y1, boolean on) {
    int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
    int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
    int err = dx + dy;
    while (true) {
      canvas.set(x0, y0, on);
      if (x0 == x1 && y0 == y1) return;
      int e2 = 2 * err;
      if (e2 >= dy) {
        err += dy;
        x0 += sx;
      }
      if (e2 <= dx) {
        err += dx;
        y0 += sy;
      }
    }
  }

  /** Carries the stroke on to the cell under the mouse while the button is held; mouse polling works on both versions. */
  private void continueStroke(int mx, int my) {
    if (!stroking) return;
    if (!Mouse.isButtonDown(strokeButton)) {
      stroking = false;
      return;
    }
    int x = cellX(mx), y = cellY(my);
    if (x < 0 || y < 0) return;
    if (x == lastX && y == lastY) return;
    if (lastX >= 0) line(lastX, lastY, x, y, strokeButton == 0);
    else canvas.set(x, y, strokeButton == 0);
    lastX = x;
    lastY = y;
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    try {
      if (picker != null) {
        if (button == 0 && picker.press(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my))) return;
        if (button == 0) closePicker();
        return;
      }
      if (button == 0) {
        for (Button b : buttons) {
          if (Draw.inside(mx, my, b.x, b.y, b.w, b.h)) {
            b.action.run();
            return;
          }
        }
        int swatch = swatchAt(mx, my);
        if (swatch == PALETTE.length) {
          picker = new dev.cbui.gui.onyx.ColourWheel("Crosshair colour", () -> colour, argb -> colour = argb, null).noRecent();
          return;
        }
        if (swatch >= 0) {
          int alpha = colour >>> 24 == 0 ? 0xFF000000 : colour & 0xFF000000;
          colour = alpha | PALETTE[swatch];
          return;
        }
      }
      if (button != 0 && button != 1) return;
      int x = cellX(mx), y = cellY(my);
      if (x < 0 || y < 0) return;
      remember();
      boolean on = button == 0;
      boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
      if (shift && lastX >= 0 && lastX < canvas.size && lastY < canvas.size) line(lastX, lastY, x, y, on);
      else canvas.set(x, y, on);
      lastX = x;
      lastY = y;
      stroking = true;
      strokeButton = button;
    } catch (Throwable error) {
      Cbui.reportOnce("crosshair canvas click", error);
    }
  }

  @Override
  protected void mouseClickMove(int mx, int my, int button, long held) {
    if (picker != null) picker.drag(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my));
  }

  @Override
  protected void mouseReleased(int mx, int my, int state) {
    if (picker != null) picker.release();
  }

  private void closePicker() {
    if (picker != null) picker.close();
    picker = null;
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (picker != null) {
      if (!picker.key(c, key)) closePicker();
      return;
    }
    if (key == Keyboard.KEY_ESCAPE) {
      cancel();
      return;
    }
    if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
      done();
      return;
    }
    boolean ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
    if (ctrl && key == Keyboard.KEY_Z) undo();
  }

  // ---------------------------------------------------------------- colour row

  private int swatchX(int i) {
    return px + pw - 12 - COLUMN + i * 16;
  }

  private int swatchY() {
    return previewY - 18 - 14;
  }

  private int swatchAt(int mx, int my) {
    for (int i = 0; i <= PALETTE.length; i++) {
      if (Draw.inside(mx, my, swatchX(i), swatchY(), 14, 14)) return i;
    }
    return -1;
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    try {
      continueStroke(mx, my);
      if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF100C13, 0xFF1A1522);
      else drawGradientRect(0, 0, width, height, 0x90000000, 0xC0000000);
      UiWidgets.glass(px, py, px + pw, py + ph, 6, 0xF0080709);

      LukaFontRenderer font = Fonts.regular();
      Fonts.bold().drawStringWithShadow("CROSSHAIR CANVAS", px + 12, py + 10, 0xFFFFFFFF);
      String which = profile.title + " profile";
      font.drawStringWithShadow(which, px + pw - 12 - font.getStringWidth(which), py + 10, MUTED);

      drawGrid(mx, my);

      int cx = px + pw - 12 - COLUMN;
      font.drawStringWithShadow("Size", cx, py + 28, MUTED);
      font.drawStringWithShadow("Tools", cx, py + 62, MUTED);
      font.drawStringWithShadow("Colour", cx, swatchY() - 10, MUTED);
      font.drawStringWithShadow("Real size", cx, previewY - 10, MUTED);
      for (Button b : buttons) {
        boolean active = b.active != null && b.active.getAsBoolean();
        UiWidgets.glassButton(b.label, b.x, b.y, b.w, b.h, Draw.inside(mx, my, b.x, b.y, b.w, b.h), active, false);
      }
      drawSwatches(mx, my);
      drawPreviews(cx);

      String hint = "Left paint   Right erase   Shift line   Ctrl+Z undo";
      font.drawStringWithShadow(hint, px + 12, py + ph - 20, 0xFF6C7380);
      if (picker != null) {
        dev.cbui.gui.onyx.Onyx.begin();
        try {
          picker.draw(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my));
        } finally {
          dev.cbui.gui.onyx.Onyx.end();
        }
      }
    } catch (Throwable error) {
      Cbui.reportOnce("crosshair canvas screen", error);
      mc.displayGuiScreen(parent);
    }
  }

  private void drawGrid(int mx, int my) {
    int size = canvas.size, mid = canvas.middle();
    int side = size * cellPx;
    int gap = cellPx >= 6 ? 1 : 0;
    int ink = colour | 0xFF000000;
    boolean batch = Draw.beginBatch();
    Draw.rect(gridX - 1, gridY - 1, gridX + side + 1, gridY + side + 1, 0xFF3A3442);
    for (int y = 0; y < size; y++) {
      for (int x = 0; x < size; x++) {
        int fill;
        if (canvas.get(x, y)) fill = ink;
        else if (x == mid || y == mid) fill = 0xFF2C2634; // the centre lines, to aim by
        else fill = (x + y & 1) == 0 ? 0xFF1B1720 : 0xFF201C26;
        int l = gridX + x * cellPx, t = gridY + y * cellPx;
        Draw.rect(l, t, l + cellPx - gap, t + cellPx - gap, fill);
      }
    }
    int ml = gridX + mid * cellPx, mt = gridY + mid * cellPx;
    UiWidgets.outline(ml - 1, mt - 1, ml + cellPx + 1 - gap, mt + cellPx + 1 - gap, ACCENT);
    int hx = cellX(mx), hy = cellY(my);
    if (hx >= 0 && hy >= 0) {
      int l = gridX + hx * cellPx, t = gridY + hy * cellPx;
      UiWidgets.outline(l, t, l + cellPx - gap, t + cellPx - gap, 0xC0FFFFFF);
    }
    Draw.endBatch(batch);
  }

  private void drawSwatches(int mx, int my) {
    boolean batch = Draw.beginBatch();
    int y = swatchY();
    for (int i = 0; i < PALETTE.length; i++) {
      int x = swatchX(i);
      boolean picked = (colour & 0xFFFFFF) == PALETTE[i];
      boolean hover = Draw.inside(mx, my, x, y, 14, 14);
      Draw.rect(x - 1, y - 1, x + 15, y + 15, picked ? 0xFFFFFFFF : hover ? 0xFF8E98A8 : 0xFF3A3442);
      Draw.rect(x, y, x + 14, y + 14, 0xFF000000 | PALETTE[i]);
    }
    // the last swatch opens the colour wheel: hue stripes, outlined when the colour is not one of the swatches
    int x = swatchX(PALETTE.length);
    boolean custom = true;
    for (int c : PALETTE) if ((colour & 0xFFFFFF) == c) custom = false;
    boolean hover = Draw.inside(mx, my, x, y, 14, 14);
    Draw.rect(x - 1, y - 1, x + 15, y + 15, custom ? 0xFFFFFFFF : hover ? 0xFF8E98A8 : 0xFF3A3442);
    for (int i = 0; i < 7; i++) Draw.rect(x + i * 2, y, x + i * 2 + 2, y + 14, 0xFF000000 | java.awt.Color.HSBtoRGB(i / 7f, 0.85f, 1f));
    Draw.endBatch(batch);
  }

  /**
   * The canvas at its in-game size (one cell per GUI pixel at default settings) over a light and a dark backdrop.
   * With "invert background" on, each pixel shows what the game's inverting blend would make of that backdrop.
   */
  private void drawPreviews(int cx) {
    int box = Math.max(canvas.size + 10, 36);
    boolean invert = profile.invert.get();
    int tint = profile.invertTint.get();
    boolean batch = Draw.beginBatch();
    for (int i = 0; i < PREVIEW_BACKS.length; i++) {
      int back = PREVIEW_BACKS[i];
      int bx = cx + i * (box + 8), by = previewY;
      Draw.rect(bx, by, bx + box, by + box, back);
      int ox = bx + (box - canvas.size) / 2, oy = by + (box - canvas.size) / 2;
      int pixel = invert ? inverted(colour, tint, back) : colour;
      for (int y = 0; y < canvas.size; y++) {
        for (int x = 0; x < canvas.size; x++) {
          if (canvas.get(x, y)) Draw.rect(ox + x, oy + y, ox + x + 1, oy + y + 1, pixel);
        }
      }
    }
    Draw.endBatch(batch);
    if (invert) Fonts.regular().drawStringWithShadow("Inverted", cx + 2 * (box + 8), previewY + box / 2 - 4, MUTED);
  }

  /** The painter's inverting blend on a known backdrop: out = s * (1 - d) + d * (1 - s), s = colour * alpha * tint. */
  private static int inverted(int colour, int tint, int back) {
    float a = (colour >>> 24) / 255F;
    int out = 0xFF000000;
    for (int shift = 16; shift >= 0; shift -= 8) {
      float s = (colour >> shift & 255) / 255F * a * ((tint >> shift & 255) / 255F);
      float d = (back >> shift & 255) / 255F;
      float v = s * (1F - d) + d * (1F - s);
      out |= Math.round(Math.max(0F, Math.min(1F, v)) * 255F) << shift;
    }
    return out;
  }
}
