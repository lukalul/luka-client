package dev.cbui.hud.module;

import dev.cbui.Cbui;
import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.gui.UiWidgets;
import dev.cbui.hud.module.KeystrokesModule.CustomKey;
import dev.cbui.render.Draw;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.ChatAllowedCharacters;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The key editor of the Keystrokes Custom layout. Drag a key to move it (its edges snap to the other keys, at the
 * key gap too), drag its corner to resize it, and set what it shows: a game action (follows rebinds) or one key or
 * mouse button, the bound key's name or your own text, and where the text sits. Changes show at once; Cancel puts the
 * keys back as they were.
 */
final class KeystrokesEditorScreen extends GuiScreen {
  private static final int MUTED = 0xFF8E98A8;
  private static final int ACCENT = 0xFF8942DA;
  private static final int COLUMN = 156;
  private static final int BUTTON_H = 14;
  private static final int LIST_ROW = 12;
  private static final String[] ALIGN = {"Text: left", "Text: centre", "Text: right"};
  private static final String[] KIND = {"Plain key", "Space bar", "LMB + CPS", "RMB + CPS"};

  private final GuiScreen parent;
  private final KeystrokesModule module;
  /** The keys as they were when the editor opened (Cancel). */
  private final String original;
  private final List<CustomKey> keys;
  private int selected = -1;
  private boolean snapping = true;
  private boolean editingLabel;
  /** The next key press or mouse click becomes the selected key's key. */
  private boolean capturing;
  /** The game action list is open in the side column. */
  private boolean picking;
  private List<Object> actionRows = Collections.emptyList();
  private float listScroll, listMax;

  /** 0 nothing, 1 moving the selected key, 2 resizing it. */
  private int dragMode;
  private float grabX, grabY;
  private float guideX = Float.NaN, guideY = Float.NaN;

  // layout, in GUI pixels (initGui)
  private int px, py, pw, ph, canvasX, canvasY, canvasW, canvasH;
  private float zoom = 2, originX, originY;
  private long lastTick;
  private int blink;

  /** A clickable area drawn this frame. */
  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;

    Hit(float x, float y, float w, float h, Runnable action) {
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.action = action;
    }
  }

  private final List<Hit> hits = new ArrayList<Hit>();

  KeystrokesEditorScreen(GuiScreen parent, KeystrokesModule module) {
    this.parent = parent;
    this.module = module;
    module.tick();
    this.original = module.customText();
    this.keys = module.customKeysCopy();
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }

  @Override
  public void initGui() {
    Keyboard.enableRepeatEvents(true);
    pw = Math.min(width - 16, 500);
    ph = Math.min(height - 16, 300);
    px = (width - pw) / 2;
    py = (height - ph) / 2;
    canvasX = px + 12;
    canvasY = py + 26;
    canvasW = pw - 24 - COLUMN - 10;
    canvasH = ph - 26 - 30;
  }

  @Override
  public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
  }

  // ---------------------------------------------------------------- editing

  private CustomKey selectedKey() {
    return selected >= 0 && selected < keys.size() ? keys.get(selected) : null;
  }

  private void apply() {
    module.setCustomKeys(keys);
  }

  private void add(int kind) {
    if (keys.size() >= KeystrokesModule.MAX_CUSTOM) return;
    float gap = module.spacing(), full = module.fullWidth(), half = (full - gap) / 2f;
    float bottom = 0;
    for (CustomKey k : keys) bottom = Math.max(bottom, k.y + k.h + gap);
    CustomKey last = keys.isEmpty() ? null : keys.get(keys.size() - 1);
    CustomKey k;
    if (kind == CustomKey.SPACE) {
      k = CustomKey.action(CustomKey.SPACE, "key.jump", 0, bottom, full, module.spaceHeight());
    } else if (kind == CustomKey.LMB_CPS) {
      k = CustomKey.action(CustomKey.LMB_CPS, "key.attack", 0, bottom, half, module.cpsKeyHeight());
    } else if (kind == CustomKey.RMB_CPS) {
      // beside a left one that was just added
      boolean beside = last != null && last.kind == CustomKey.LMB_CPS;
      k = CustomKey.action(CustomKey.RMB_CPS, "key.use", beside ? last.x + last.w + gap : half + gap, beside ? last.y : bottom,
          beside ? last.w : half, beside ? last.h : module.cpsKeyHeight());
    } else {
      k = CustomKey.code(CustomKey.KEY, 0, 0, bottom, module.unit(), module.rowHeight());
    }
    keys.add(k);
    selected = keys.size() - 1;
    editingLabel = false;
    capturing = kind == CustomKey.KEY; // a plain key asks for its key straight away
    picking = false;
    k.binding = module.binding(k.action());
    apply();
  }

  private void remove() {
    if (selectedKey() == null) return;
    keys.remove(selected);
    selected = -1;
    editingLabel = capturing = picking = false;
    apply();
  }

  private void duplicate() {
    CustomKey k = selectedKey();
    if (k == null || keys.size() >= KeystrokesModule.MAX_CUSTOM) return;
    CustomKey copy = k.copy();
    // under every key, so it covers none
    float bottom = 0;
    for (CustomKey o : keys) bottom = Math.max(bottom, o.y + o.h + module.spacing());
    copy.x = 0;
    copy.y = Math.min(400, bottom);
    keys.add(copy);
    selected = keys.size() - 1;
    apply();
  }

  private void resetAll() {
    keys.clear();
    keys.addAll(module.defaultKeys());
    for (CustomKey k : keys) k.binding = module.binding(k.action());
    selected = -1;
    editingLabel = capturing = picking = false;
    apply();
  }

  private void bindCode(int code) {
    CustomKey k = selectedKey();
    if (k == null) return;
    k.bind = "code:" + code;
    k.binding = null;
    apply();
  }

  private void bindAction(KeyBinding b) {
    CustomKey k = selectedKey();
    if (k == null) return;
    k.bind = "act:" + b.getKeyDescription();
    k.binding = b;
    picking = false;
    apply();
  }

  private void cycleKind(CustomKey k) {
    k.kind = (k.kind + 1) % KIND.length;
    apply();
  }

  private void done() {
    apply();
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
    mc.displayGuiScreen(parent);
  }

  private void cancel() {
    module.customText(original);
    mc.displayGuiScreen(parent);
  }

  /** The game's actions, by category then name, with a heading row (a String) before each category. */
  private List<Object> actions() {
    List<KeyBinding> list = new ArrayList<KeyBinding>();
    if (mc.gameSettings != null && mc.gameSettings.keyBindings != null)
      for (KeyBinding b : mc.gameSettings.keyBindings) if (b != null) list.add(b);
    Collections.sort(list, (a, b) -> {
      int c = I18n.format(a.getKeyCategory()).compareToIgnoreCase(I18n.format(b.getKeyCategory()));
      return c != 0 ? c : I18n.format(a.getKeyDescription()).compareToIgnoreCase(I18n.format(b.getKeyDescription()));
    });
    List<Object> rows = new ArrayList<Object>();
    String category = null;
    for (KeyBinding b : list) {
      String c = I18n.format(b.getKeyCategory());
      if (!c.equals(category)) {
        rows.add(c);
        category = c;
      }
      rows.add(b);
    }
    return rows;
  }

  // ---------------------------------------------------------------- snapping

  /**
   * Snaps a key edge pair (value and value + size; size 0 for one edge) to the other keys' edges, or a key gap away from
   * them, and to 0. Sets the guide line of that axis.
   */
  private float snap(float value, float size, boolean horizontal) {
    float best = value, bestD = Math.max(1.5f, 4 / zoom), guide = Float.NaN;
    if (snapping) {
      float gap = module.spacing();
      List<Float> targets = new ArrayList<Float>();
      targets.add(0f);
      for (int i = 0; i < keys.size(); i++) {
        if (i == selected) continue;
        CustomKey o = keys.get(i);
        float a = horizontal ? o.x : o.y, b = a + (horizontal ? o.w : o.h);
        targets.add(a);
        targets.add(b);
        if (gap > 0) {
          targets.add(b + gap);
          targets.add(a - gap);
        }
      }
      float[] edges = size > 0 ? new float[] {0, size} : new float[] {0};
      for (float t : targets) {
        for (float e : edges) {
          float d = Math.abs(value + e - t);
          if (d < bestD) {
            bestD = d;
            best = t - e;
            guide = t;
          }
        }
      }
    }
    if (horizontal) guideX = guide;
    else guideY = guide;
    return best;
  }

  private static float half(float v) {
    return Math.round(v * 2) / 2f;
  }

  // ---------------------------------------------------------------- input

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    try {
      if (capturing) {
        capturing = false;
        if (button >= 0 && button < 16) bindCode(-100 + button);
        return;
      }
      if (button != 0) return;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit h = hits.get(i);
        if (Draw.inside(mx, my, h.x, h.y, h.w, h.h)) {
          editingLabel = false;
          h.action.run();
          return;
        }
      }
      editingLabel = false;
      if (picking || !Draw.inside(mx, my, canvasX, canvasY, canvasW, canvasH)) return;
      float u = (mx - originX) / zoom, v = (my - originY) / zoom;
      CustomKey s = selectedKey();
      if (s != null && onHandle(s, mx, my)) {
        dragMode = 2;
        return;
      }
      for (int i = keys.size() - 1; i >= 0; i--) {
        CustomKey k = keys.get(i);
        if (u >= k.x && u < k.x + k.w && v >= k.y && v < k.y + k.h) {
          selected = i;
          dragMode = 1;
          grabX = u - k.x;
          grabY = v - k.y;
          return;
        }
      }
      selected = -1;
    } catch (Throwable error) {
      Cbui.reportOnce("keystrokes editor click", error);
    }
  }

  /** The resize corner at the bottom right of a key, a few pixels each way. */
  private boolean onHandle(CustomKey k, int mx, int my) {
    float r = originX + (k.x + k.w) * zoom, b = originY + (k.y + k.h) * zoom;
    return mx >= r - 5 && mx <= r + 3 && my >= b - 5 && my <= b + 3;
  }

  @Override
  protected void mouseClickMove(int mx, int my, int button, long held) {
    CustomKey k = selectedKey();
    if (dragMode == 0 || k == null) return;
    float u = (mx - originX) / zoom, v = (my - originY) / zoom;
    if (dragMode == 1) {
      place(k, CustomKey.clamp(snap(half(u - grabX), k.w, true), 0, 400), CustomKey.clamp(snap(half(v - grabY), k.h, false), 0, 400),
          k.w, k.h);
    } else {
      place(k, k.x, k.y, CustomKey.clamp(snap(half(u), 0, true) - k.x, 4, 200), CustomKey.clamp(snap(half(v), 0, false) - k.y, 4, 200));
    }
    apply();
  }

  /**
   * Moves or resizes a key, but never onto another key: when the new box would cover one, each axis that causes it keeps
   * its old value (so a key dragged into a neighbour stops at its edge and can still slide along it).
   */
  private void place(CustomKey k, float x, float y, float w, float h) {
    // a key that already covers another (an older layout) moves freely until it is clear
    if (!overlaps(k, x, y, w, h) || overlaps(k, k.x, k.y, k.w, k.h)) {
      k.x = x; k.y = y; k.w = w; k.h = h;
    } else if (!overlaps(k, x, k.y, w, k.h)) {
      k.x = x; k.w = w;
    } else if (!overlaps(k, k.x, y, k.w, h)) {
      k.y = y; k.h = h;
    }
  }

  /** Whether the box would cover any other key (touching edges is fine). */
  private boolean overlaps(CustomKey self, float x, float y, float w, float h) {
    for (CustomKey o : keys) {
      if (o == self) continue;
      if (x < o.x + o.w && x + w > o.x && y < o.y + o.h && y + h > o.y) return true;
    }
    return false;
  }

  @Override
  protected void mouseReleased(int mx, int my, int state) {
    dragMode = 0;
    guideX = guideY = Float.NaN;
  }

  @Override
  public void handleMouseInput() {
    try {
      super.handleMouseInput();
    } catch (Exception error) {
      Cbui.reportOnce("keystrokes editor mouse", error);
    }
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0 && picking) listScroll = Math.max(0, Math.min(listMax, listScroll - Math.signum(wheel) * 3 * LIST_ROW));
  }

  @Override
  protected void keyTyped(char c, int key) {
    if (capturing) {
      capturing = false;
      if (key != Keyboard.KEY_ESCAPE && key != 0) bindCode(key);
      return;
    }
    if (picking) {
      if (key == Keyboard.KEY_ESCAPE) picking = false;
      return;
    }
    CustomKey k = selectedKey();
    if (editingLabel && k != null) {
      if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) {
        editingLabel = false;
      } else if (key == Keyboard.KEY_BACK) {
        if (!k.label.isEmpty()) {
          k.label = k.label.substring(0, k.label.length() - 1);
          apply();
        }
      } else if (ChatAllowedCharacters.isAllowedCharacter(c) && k.label.length() < CustomKey.MAX_LABEL) {
        k.label += c;
        apply();
      }
      return;
    }
    if (key == Keyboard.KEY_ESCAPE) {
      done();
      return;
    }
    if (k == null) return;
    boolean size = isShiftKeyDown();
    float x = k.x, y = k.y, w = k.w, h = k.h;
    switch (key) {
      case Keyboard.KEY_DELETE:
        remove();
        return;
      case Keyboard.KEY_LEFT:
        if (size) w = Math.max(4, w - 1);
        else x = Math.max(0, x - 1);
        break;
      case Keyboard.KEY_RIGHT:
        if (size) w = Math.min(200, w + 1);
        else x = Math.min(400, x + 1);
        break;
      case Keyboard.KEY_UP:
        if (size) h = Math.max(4, h - 1);
        else y = Math.max(0, y - 1);
        break;
      case Keyboard.KEY_DOWN:
        if (size) h = Math.min(200, h + 1);
        else y = Math.min(400, y + 1);
        break;
      default:
        return;
    }
    place(k, x, y, w, h);
    apply();
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void drawScreen(int mx, int my, float partialTicks) {
    try {
      long now = System.currentTimeMillis();
      if (now - lastTick >= 50) {
        // CPS and the bound keys' names stay live while the editor is open
        lastTick = now;
        module.tick();
      }
      blink++;
      hits.clear();
      fit();
      if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF100C13, 0xFF1A1522);
      else drawGradientRect(0, 0, width, height, 0x90000000, 0xC0000000);
      UiWidgets.glass(px, py, px + pw, py + ph, 6, 0xF0080709);
      LukaFontRenderer font = Fonts.regular();
      Fonts.bold().drawStringWithShadow("KEYSTROKES KEYS", px + 12, py + 9, 0xFFFFFFFF);
      String count = keys.size() + " / " + KeystrokesModule.MAX_CUSTOM + " keys";
      font.drawStringWithShadow(count, canvasX + canvasW - font.getStringWidth(count), py + 9, MUTED);
      drawCanvas(mx, my, partialTicks);
      if (picking) drawActions(mx, my);
      else drawColumn(mx, my);
      int by = py + ph - 22;
      button("Reset all", px + 12, by, 64, 16, mx, my, false, this::resetAll);
      button(snapping ? "Snap: on" : "Snap: off", px + 80, by, 64, 16, mx, my, snapping, () -> snapping = !snapping);
      button("Cancel", px + pw - 12 - 2 * 64 - 6, by, 64, 16, mx, my, false, this::cancel);
      button("Done", px + pw - 12 - 64, by, 64, 16, mx, my, true, this::done);
      if (capturing) {
        String hint = "Press a key or click a mouse button (Esc: stop)";
        font.drawStringWithShadow(hint, px + 150, by + 4, 0xFFFFFFFF);
      }
    } catch (Throwable error) {
      Cbui.reportOnce("keystrokes editor", error);
      mc.displayGuiScreen(parent);
    }
  }

  /** The zoom that fits the keys with some room around them; it holds still while a key is dragged. */
  private void fit() {
    if (dragMode == 0) {
      float right = 60, bottom = 50;
      for (CustomKey k : keys) {
        right = Math.max(right, k.x + k.w);
        bottom = Math.max(bottom, k.y + k.h);
      }
      float z = Math.min((canvasW - 16) / (right + 24), (canvasH - 16) / (bottom + 24));
      zoom = Math.max(1, Math.min(5, (float) Math.floor(z * 2) / 2f));
    }
    originX = canvasX + 8;
    originY = canvasY + 8;
  }

  private void drawCanvas(int mx, int my, float partialTicks) {
    Draw.rect(canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, 0xFF131017);
    boolean batch = Draw.beginBatch();
    float step = 10 * zoom;
    for (float gx = originX; gx < canvasX + canvasW; gx += step) Draw.rect(gx, canvasY, gx + 1, canvasY + canvasH, 0x0EFFFFFF);
    for (float gy = originY; gy < canvasY + canvasH; gy += step) Draw.rect(canvasX, gy, canvasX + canvasW, gy + 1, 0x0EFFFFFF);
    Draw.endBatch(batch);
    UiWidgets.beginClip(canvasX, canvasY, canvasW, canvasH);
    try {
      module.renderAt(originX, originY, zoom, partialTicks, true);
      for (int i = 0; i < keys.size(); i++) {
        CustomKey k = keys.get(i);
        float sx = originX + k.x * zoom, sy = originY + k.y * zoom, sw = k.w * zoom, sh = k.h * zoom;
        boolean hover = Draw.inside(mx, my, sx, sy, sw, sh) && !picking;
        int line = i == selected ? ACCENT : hover ? 0xA0FFFFFF : 0x40FFFFFF;
        UiWidgets.outline(sx - 1, sy - 1, sx + sw + 1, sy + sh + 1, line);
        if (i == selected) Draw.rect(sx + sw - 3, sy + sh - 3, sx + sw + 2, sy + sh + 2, ACCENT);
      }
      if (dragMode != 0) {
        if (!Float.isNaN(guideX)) {
          float gx = originX + guideX * zoom;
          Draw.rect(gx, canvasY, gx + 1, canvasY + canvasH, 0xA08942DA);
        }
        if (!Float.isNaN(guideY)) {
          float gy = originY + guideY * zoom;
          Draw.rect(canvasX, gy, canvasX + canvasW, gy + 1, 0xA08942DA);
        }
      }
    } finally {
      UiWidgets.endClip();
    }
    if (keys.isEmpty()) {
      String hint = "No keys yet: add one on the right";
      Fonts.regular().drawStringWithShadow(hint, canvasX + (canvasW - Fonts.regular().getStringWidth(hint)) / 2f,
          canvasY + canvasH / 2f - 4, MUTED);
    }
  }

  private void drawColumn(int mx, int my) {
    LukaFontRenderer font = Fonts.regular();
    int x = px + pw - 12 - COLUMN, y = py + 26, half = (COLUMN - 4) / 2;
    font.drawStringWithShadow("Add", x, y, MUTED);
    y += 10;
    boolean room = keys.size() < KeystrokesModule.MAX_CUSTOM;
    button("Key", x, y, half, BUTTON_H, mx, my, false, room ? () -> add(CustomKey.KEY) : null);
    button("Space bar", x + half + 4, y, half, BUTTON_H, mx, my, false, room ? () -> add(CustomKey.SPACE) : null);
    y += BUTTON_H + 3;
    button("LMB + CPS", x, y, half, BUTTON_H, mx, my, false, room ? () -> add(CustomKey.LMB_CPS) : null);
    button("RMB + CPS", x + half + 4, y, half, BUTTON_H, mx, my, false, room ? () -> add(CustomKey.RMB_CPS) : null);
    y += BUTTON_H + 5;
    final CustomKey k = selectedKey();
    if (k == null) {
      String[] help = {"Click a key to change it.", "Drag a key to move it,", "its corner to resize it.", "Arrows move it,",
          "Shift + arrows resize it,", "Delete removes it."};
      for (String line : help) {
        font.drawStringWithShadow(line, x, y, MUTED);
        y += 10;
      }
      return;
    }
    font.drawStringWithShadow("Label", x, y, MUTED);
    String where = "x " + CustomKey.num(k.x) + "  y " + CustomKey.num(k.y) + "   " + CustomKey.num(k.w) + " x " + CustomKey.num(k.h);
    font.drawStringWithShadow(where, x + COLUMN - font.getStringWidth(where), y, MUTED);
    y += 10;
    String synced = KeystrokesModule.keyName(k.code());
    String value = k.sync ? synced : k.label;
    if (editingLabel && !k.sync && blink / 30 % 2 == 0) value += "_";
    UiWidgets.field(fitText(value, COLUMN - 8), x, y, COLUMN, BUTTON_H, editingLabel);
    hits.add(new Hit(x, y, COLUMN, BUTTON_H, () -> {
      if (k.sync) {
        // typing starts from the name it showed
        k.sync = false;
        k.label = CustomKey.clean(synced);
        apply();
      }
      editingLabel = true;
    }));
    y += BUTTON_H + 3;
    button(k.sync ? "Shows: the key's name" : "Shows: your text", x, y, COLUMN, BUTTON_H, mx, my, k.sync, () -> {
      k.sync = !k.sync;
      if (!k.sync && k.label.isEmpty()) k.label = CustomKey.clean(synced);
      apply();
    });
    y += BUTTON_H + 3;
    button(ALIGN[k.align], x, y, half, BUTTON_H, mx, my, false, () -> {
      k.align = (k.align + 1) % ALIGN.length;
      apply();
    });
    button(KIND[k.kind], x + half + 4, y, half, BUTTON_H, mx, my, false, () -> cycleKind(k));
    y += BUTTON_H + 6;
    font.drawStringWithShadow("Bound to", x, y, MUTED);
    y += 10;
    font.drawStringWithShadow(fitText(boundName(k), COLUMN), x, y, 0xFFFFFFFF);
    y += 11;
    button(capturing ? "Press a key..." : "Press a key", x, y, half, BUTTON_H, mx, my, capturing, () -> capturing = true);
    button("Game action", x + half + 4, y, half, BUTTON_H, mx, my, false, () -> {
      picking = true;
      listScroll = 0;
      actionRows = actions();
    });
    y += BUTTON_H + 3;
    button("Duplicate", x, y, half, BUTTON_H, mx, my, false, room ? this::duplicate : null);
    button("Remove", x + half + 4, y, half, BUTTON_H, mx, my, false, this::remove);
  }

  /** The game action list in the side column: click one to bind the selected key to it. */
  private void drawActions(int mx, int my) {
    LukaFontRenderer font = Fonts.regular();
    int x = px + pw - 12 - COLUMN, y = py + 26;
    button("Back", x, y, COLUMN, BUTTON_H, mx, my, false, () -> picking = false);
    int top = y + BUTTON_H + 4, bottom = py + ph - 28;
    listMax = Math.max(0, actionRows.size() * LIST_ROW - (bottom - top));
    listScroll = Math.max(0, Math.min(listMax, listScroll));
    CustomKey k = selectedKey();
    String current = k == null ? null : k.action();
    UiWidgets.beginClip(x, top, COLUMN, bottom - top);
    try {
      float yy = top - listScroll;
      for (Object row : actionRows) {
        if (yy + LIST_ROW > top && yy < bottom) {
          if (row instanceof String) {
            Fonts.bold().drawStringWithShadow(fitText((String) row, COLUMN), x, yy + 2, MUTED);
          } else {
            final KeyBinding b = (KeyBinding) row;
            boolean on = b.getKeyDescription().equals(current);
            boolean hover = Draw.inside(mx, my, x, yy, COLUMN, LIST_ROW) && my >= top && my < bottom;
            if (on || hover) Draw.rect(x, yy, x + COLUMN, yy + LIST_ROW, on ? 0x668942DA : 0x22FFFFFF);
            String keyText = KeystrokesModule.keyName(b.getKeyCode());
            int kw = font.getStringWidth(keyText);
            font.drawStringWithShadow(fitText(I18n.format(b.getKeyDescription()), COLUMN - kw - 10), x + 3, yy + 2, 0xFFFFFFFF);
            font.drawStringWithShadow(keyText, x + COLUMN - 3 - kw, yy + 2, MUTED);
            float vt = Math.max(top, yy), vb = Math.min(bottom, yy + LIST_ROW);
            hits.add(new Hit(x, vt, COLUMN, vb - vt, () -> bindAction(b)));
          }
        }
        yy += LIST_ROW;
      }
    } finally {
      UiWidgets.endClip();
    }
  }

  private String boundName(CustomKey k) {
    String action = k.action();
    if (action != null) {
      String name = I18n.format(action);
      return k.binding == null ? name + " (not found)" : name + " (" + KeystrokesModule.keyName(k.code()) + ")";
    }
    int code = k.code();
    return code == 0 ? "Nothing yet" : "Key " + KeystrokesModule.keyName(code);
  }

  /** A button; {@code action} null draws it dimmed and does nothing. */
  private void button(String label, float x, float y, float w, float h, int mx, int my, boolean active, Runnable action) {
    boolean hover = action != null && Draw.inside(mx, my, x, y, w, h);
    UiWidgets.glassButton(label, x, y, w, h, hover, active, false);
    if (action == null) Draw.rect(x, y, x + w, y + h, 0x80080709);
    else hits.add(new Hit(x, y, w, h, action));
  }

  private static String fitText(String s, int max) {
    if (s == null) return "";
    LukaFontRenderer font = Fonts.regular();
    if (font.getStringWidth(s) <= max) return s;
    String out = s;
    while (out.length() > 1 && font.getStringWidth(out + "..") > max) out = out.substring(0, out.length() - 1);
    return out + "..";
  }
}
