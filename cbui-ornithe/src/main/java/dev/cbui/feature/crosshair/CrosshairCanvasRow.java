package dev.cbui.feature.crosshair;

import dev.cbui.Cbui;
import dev.cbui.gui.UiWidgets;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Mouse;

/**
 * The drawing canvas right on the Crosshair card (2026-12-09): left button draws, right button erases, buttons beside
 * it clear, mirror, change the size, undo and open the full-screen editor. While the profile uses a built-in shape, the
 * canvas shows that shape and the first change turns it into the profile's drawing.
 */
final class CrosshairCanvasRow implements Setting.Widget {
  private static final int HEIGHT = 158;
  private static final int GRID = 130;
  private static final int TOP = 16;
  private static final int BUTTON_W = 96;
  private static final int BUTTON_H = 17;
  private static final int ACCENT = 0xFFB57BFF;
  private static final String[] LABELS = {"Clear", "Mirror left-right", "Mirror up-down", "Size", "Undo", "Big editor"};

  private final CrosshairSet profile;
  /** Called after every change: the profile uses its drawing and the card turns on. */
  private final Runnable onEdit;
  private final Deque<String> undo = new ArrayDeque<String>();

  private CrosshairCanvas canvas;
  private String canvasText;
  private int gridX, gridY, cellPx;
  private boolean stroking, wasRight;
  private int strokeButton, lastX = -1, lastY = -1;

  CrosshairCanvasRow(CrosshairSet profile, Runnable onEdit) {
    this.profile = profile;
    this.onEdit = onEdit;
  }

  @Override
  public int height() {
    return HEIGHT;
  }

  /** The canvas the setting holds now (decoded again when something else changed the text, e.g. Reset). */
  private CrosshairCanvas canvas() {
    String text = profile.shown();
    if (canvas == null || !text.equals(canvasText)) {
      canvas = CrosshairCanvas.decode(text);
      canvasText = text;
    }
    return canvas;
  }

  private void store() {
    canvasText = canvas.encode();
    profile.drawing.set(canvasText);
    onEdit.run();
  }

  private void remember() {
    undo.push(profile.shape.get() + '|' + profile.drawing.get());
    while (undo.size() > 40) undo.removeLast();
  }

  private static void save() {
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  private void layout(int x, int y) {
    CrosshairCanvas c = canvas();
    cellPx = Math.max(2, GRID / c.size);
    gridX = x + 3;
    gridY = y + TOP;
  }

  private int cellX(int mx) {
    int x = Math.floorDiv(mx - gridX, cellPx);
    return x >= 0 && x < canvas.size ? x : -1;
  }

  private int cellY(int my) {
    int y = Math.floorDiv(my - gridY, cellPx);
    return y >= 0 && y < canvas.size ? y : -1;
  }

  private int buttonX() {
    return gridX + canvas.size * cellPx + 12;
  }

  private int buttonY(int i) {
    return gridY + i * (BUTTON_H + 4);
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void draw(int x, int y, int w, int mx, int my) {
    try {
      layout(x, y);
      continueStroke(mx, my);
      float u = Onyx.unitsPerGui();
      Onyx.Theme th = Onyx.theme();
      net.minecraft.client.renderer.GlStateManager.pushMatrix();
      net.minecraft.client.renderer.GlStateManager.scale(1 / u, 1 / u, 1);
      String head = profile.shapeIndex() < CrosshairSet.CUSTOM_INDEX ? "Draw to edit: " + profile.shape.get() : "Draw your crosshair";
      float left = x * u + 6, end = (x + w) * u - 4;
      Onyx.text(Onyx.fit(head, 14, false, end - left), left, y * u + 4, 14, false, th.text);
      float room = end - left - Onyx.width(head, 14, false) - 14;
      for (String hint : new String[] {"Left button draws, right button erases", "Left draws, right erases", ""})
        if (Onyx.width(hint, 12.5f, false) <= room || hint.isEmpty()) { Onyx.right(hint, end, y * u + 5, 12.5f, false, th.muted); break; }
      drawButtons(th, u, mx, my);
      net.minecraft.client.renderer.GlStateManager.popMatrix();
      drawGrid(mx, my);
      drawPreview(x + w);
    } catch (Throwable error) {
      Cbui.reportOnce("crosshair canvas row", error);
    }
  }

  private void drawGrid(int mx, int my) {
    int size = canvas.size, mid = canvas.middle();
    int side = size * cellPx;
    int gap = cellPx >= 6 ? 1 : 0;
    int ink = profile.colour.get() | 0xFF000000;
    boolean batch = Draw.beginBatch();
    Draw.rect(gridX - 1, gridY - 1, gridX + side + 1, gridY + side + 1, 0xFF3A3442);
    for (int cy = 0; cy < size; cy++) {
      for (int cx = 0; cx < size; cx++) {
        int fill;
        if (canvas.get(cx, cy)) fill = ink;
        else if (cx == mid || cy == mid) fill = 0xFF2C2634;
        else fill = (cx + cy & 1) == 0 ? 0xFF1B1720 : 0xFF201C26;
        int l = gridX + cx * cellPx, t = gridY + cy * cellPx;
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

  private void drawButtons(Onyx.Theme th, float u, int mx, int my) {
    int bx = buttonX();
    for (int i = 0; i < LABELS.length; i++) {
      int by = buttonY(i);
      boolean hover = Draw.inside(mx, my, bx, by, BUTTON_W, BUTTON_H);
      boolean off = i == 4 && undo.isEmpty();
      float ux = bx * u, uy = by * u, uw = BUTTON_W * u, uh = BUTTON_H * u;
      Onyx.round(ux, uy, uw, uh, Math.min(th.rs, uh / 2), hover && !off ? Onyx.mix(th.button, th.text, 0.1f) : th.button);
      Onyx.outline(ux, uy, uw, uh, Math.min(th.rs, uh / 2), 1, th.line);
      Onyx.label(i == 3 ? "Size: " + canvas.size : LABELS[i], ux, uy, uw, uh, 13, false, off ? Onyx.fade(th.muted, 0.6f) : th.text);
    }
  }

  /** The drawing at about its real size on a light and a dark backdrop, to the right of the buttons when there is room. */
  private void drawPreview(int right) {
    int size = canvas.size;
    int box = Math.max(size + 8, 34);
    int px = buttonX() + BUTTON_W + 12;
    if (px + box > right) return;
    int ink = profile.colour.get() | 0xFF000000;
    boolean batch = Draw.beginBatch();
    for (int k = 0; k < 2; k++) {
      int bx = px, by = gridY + k * (box + 8);
      Draw.rect(bx, by, bx + box, by + box, k == 0 ? 0xFF8DB7E6 : 0xFF17151B);
      int ox = bx + (box - size) / 2, oy = by + (box - size) / 2;
      for (int cy = 0; cy < size; cy++) {
        for (int cx = 0; cx < size; cx++) {
          if (canvas.get(cx, cy)) Draw.rect(ox + cx, oy + cy, ox + cx + 1, oy + cy + 1, ink);
        }
      }
    }
    Draw.endBatch(batch);
  }

  // ---------------------------------------------------------------- input

  @Override
  public boolean click(int x, int y, int w, int mx, int my) {
    try {
      layout(x, y);
      int bx = buttonX();
      for (int i = 0; i < LABELS.length; i++) {
        if (Draw.inside(mx, my, bx, buttonY(i), BUTTON_W, BUTTON_H)) {
          button(i);
          return true;
        }
      }
      return startStroke(0, mx, my);
    } catch (Throwable error) {
      Cbui.reportOnce("crosshair canvas row", error);
      return true;
    }
  }

  private void button(int i) {
    if (i == 5) { // the full-screen editor; it saves into the same setting
      Minecraft mc = Minecraft.getMinecraft();
      mc.displayGuiScreen(new CrosshairCanvasScreen(mc.currentScreen, profile));
      return;
    }
    if (i == 4) {
      if (undo.isEmpty()) return;
      String before = undo.pop();
      int bar = before.indexOf('|');
      profile.shape.set(before.substring(0, bar));
      profile.drawing.set(before.substring(bar + 1));
      save();
      return;
    }
    remember();
    if (i == 0) canvas.clear();
    else if (i == 1) canvas.mirrorLeftRight();
    else if (i == 2) canvas.mirrorUpDown();
    else if (i == 3) {
      int[] sizes = CrosshairCanvas.SIZES;
      int next = sizes[0];
      for (int k = sizes.length - 1; k >= 0; k--) if (sizes[k] > canvas.size) next = sizes[k];
      canvas = canvas.resized(next);
    }
    store();
    save();
  }

  private boolean startStroke(int button, int mx, int my) {
    int cx = cellX(mx), cy = cellY(my);
    if (cx < 0 || cy < 0) return false;
    remember();
    canvas.set(cx, cy, button == 0);
    lastX = cx;
    lastY = cy;
    stroking = true;
    strokeButton = button;
    store();
    return true;
  }

  @Override
  public void drag(int mx, int my) {
    if (!stroking || strokeButton != 0) return;
    paintTo(mx, my);
  }

  @Override
  public void release() {
    if (!stroking || strokeButton != 0) return;
    stroking = false;
    lastX = lastY = -1;
    save();
  }

  private void paintTo(int mx, int my) {
    int cx = cellX(mx), cy = cellY(my);
    if (cx < 0 || cy < 0 || cx == lastX && cy == lastY) return;
    if (lastX >= 0) line(lastX, lastY, cx, cy, strokeButton == 0);
    else canvas.set(cx, cy, strokeButton == 0);
    lastX = cx;
    lastY = cy;
    store();
  }

  /** Mouse polling (works on both versions): carries a stroke on while its button is held; right press starts erasing. */
  private void continueStroke(int mx, int my) {
    boolean right = Mouse.isButtonDown(1);
    if (!stroking && right && !wasRight) startStroke(1, mx, my);
    wasRight = right;
    if (!stroking) return;
    if (!Mouse.isButtonDown(strokeButton)) {
      stroking = false;
      lastX = lastY = -1;
      save();
      return;
    }
    paintTo(mx, my);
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
}
