package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.CpsCounter;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import dev.cbui.render.Shapes;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Keystrokes: the movement keys plus optional mouse buttons (with your CPS), sneak key and space bar. Each key is its own
 * box in the chosen style using the module's background and text colours; a pressed key eases to the pressed colours
 * (optionally with a small pop, a rainbow sweep, a click ripple on LMB/RMB and a CPS bar). The keys show the keys
 * actually bound (W/A/S/D by default).
 */
public final class KeystrokesModule extends AbstractHudModule {
  private static final int FORWARD = 0, LEFT = 1, BACK = 2, RIGHT = 3, LMB = 4, RMB = 5, JUMP = 6, SNEAK = 7, KEYS = 8;
  private static final String CLASSIC = "Classic", ROUNDED = "Rounded", OUTLINE = "Outline", GLASS = "Glass";
  private static final String WASD_MOUSE = "WASD + mouse", WASD_ONLY = "WASD only", FULL = "Full", COMPACT = "Compact";
  private static final int S_CLASSIC = 0, S_ROUNDED = 1, S_OUTLINE = 2, S_GLASS = 3;

  private final Setting.Choice layout = grouped("Keys shown", add(Setting.tip(new Setting.Choice("Layout", WASD_MOUSE, WASD_MOUSE, WASD_ONLY, FULL, COMPACT),
      "Preset that sets the switches below: WASD + mouse, WASD only, Full (also sneak and space) or Compact (small keys, no gaps)")));
  private final Setting.Toggle mouseButtons = grouped("Keys shown", add(new Setting.Toggle("Show mouse buttons", true, "Add left and right click boxes with your CPS")));
  private final Setting.Toggle showCps = Setting.showWhen(grouped("Keys shown", add(new Setting.Toggle("Show CPS", true, "Show your clicks per second under LMB and RMB"))),
      () -> mouseButtons.get());
  private final Setting.Toggle cpsBar = Setting.showWhen(grouped("Keys shown", add(new Setting.Toggle("CPS bar", false, "A thin bar along the bottom of LMB and RMB that fills up to 20 CPS"))),
      () -> mouseButtons.get());
  private final Setting.Toggle sneakKey = grouped("Keys shown", add(new Setting.Toggle("Show sneak key", false, "Add a box for the sneak key under the movement keys")));
  private final Setting.Toggle spaceBar = grouped("Keys shown", add(new Setting.Toggle("Show space bar", false, "Add a jump bar under the movement keys")));
  private final Setting.Choice style = grouped("Style", add(Setting.tip(new Setting.Choice("Key style", CLASSIC, CLASSIC, ROUNDED, OUTLINE, GLASS),
      "Classic: filled boxes. Rounded: softer corners. Outline: a thin outline that fills when pressed. Glass: see-through with a light top edge")));
  private final Setting.Toggle shadow = grouped("Style", add(new Setting.Toggle("Key shadow", false, "A soft drop shadow under each key")));
  private final Setting.Color pressedColor = grouped("Pressed keys", adv(new Setting.Color("Pressed color", 0xD0FFFFFF, "Key background while the key is held (not held: Background color)")));
  private final Setting.Color pressedText = grouped("Pressed keys", adv(new Setting.Color("Pressed text color", 0xFF000000, "Letter colour while the key is held (not held: Text color)")));
  private final Setting.Toggle chromaPressed = grouped("Pressed keys", add(new Setting.Toggle("Chroma pressed keys", false,
      "Held keys light up in a slow rainbow that sweeps across the keys from left to right (keeps the Pressed color's see-through amount)")));
  private final Setting.Color accent = grouped("Pressed keys", adv(new Setting.Color("Accent color", 0xFF8641D5, "Second colour: the CPS bar shifts to it at high CPS")));
  private final Setting.Toggle pop = grouped("Animation", add(new Setting.Toggle("Pop on press", false, "A pressed key briefly grows a little and settles back")));
  private final Setting.Toggle ripple = grouped("Animation", add(new Setting.Toggle("Click ripple", true, "A soft ring spreads from the middle of LMB and RMB on every click")));
  private final Setting.Color rippleColor = Setting.showWhen(grouped("Animation", adv(new Setting.Color("Ripple color", 0xB08641D5, "Colour of the click ripple"))),
      () -> ripple.get());
  private final Setting.Slider animTime = grouped("Animation", adv(new Setting.Slider("Animation time", 80, 0, 300, 10, "How long a key takes to light up or fade out, in milliseconds")));
  private final Setting.Slider keySize = grouped("Size", adv(new Setting.Slider("Key size", 20, 14, 32, 1, "Width of one key; the height follows")));
  private final Setting.Slider keyGap = grouped("Size", adv(new Setting.Slider("Key gap", 2, 0, 6, .5f, "Space between the keys")));

  /** Eased press amount per key: 0 up, 1 held. */
  private final float[] fade = new float[KEYS];
  private final boolean[] wasDown = new boolean[KEYS];
  /** When each key was last pressed (nanos, 0 = never): drives the pop. */
  private final long[] pressedAt = new long[KEYS];
  private static final int RIPPLES = 6;
  private static final float RIPPLE_MS = 420, POP_MIN_MS = 150;
  /** Start times of the running ripples (nanos, 0 = free slot): LMB's slots, then RMB's. */
  private final long[] ripples = new long[2 * RIPPLES];
  private final int[] rippleNext = new int[2];
  /** The key code each label was made for, and the label (only rebuilt when a binding changes). */
  private final int[] codes = new int[KEYS];
  private final String[] labels = new String[KEYS];
  /** The labels as drawn: cut short when a long key name does not fit its box. */
  private final String[] shown = new String[KEYS];
  private static final String[] CPS_TEXT = new String[100], CPS_NUMBER = new String[100];
  private int leftCps, rightCps;
  /** CPS as the bars show it, eased toward the real count. */
  private float leftBar, rightBar;
  /** True when "20 CPS" does not fit the mouse keys (small keys): only the number is shown. */
  private boolean shortCps;
  private String lastLayout;
  private long last;
  // per-frame values, set at the top of draw()
  private long frameNanos, frameMillis;
  private float ease, barEase;
  private int styleIndex;

  public KeystrokesModule() {
    super("Keystrokes", true, Anchor.BOTTOM_RIGHT, -5, -5, 64, 38);
    background.set(false);
    for (int i = 0; i < KEYS; i++) codes[i] = Integer.MIN_VALUE;
    String[] defaults = {"W", "A", "S", "D", "LMB", "RMB", null, "Shift"};
    for (int i = 0; i < KEYS; i++) labels[i] = shown[i] = defaults[i];
  }

  @Override protected boolean padded() { return false; }

  private float key() { return keySize.get(); }
  private float gap() { return keyGap.get(); }
  /** Height of a movement key row (18 for the default 20-wide key). */
  private float row() { return Math.round(key() * .9f); }
  /** Height of the space bar (10 for the default key). */
  private float barHeight() { return Math.max(Math.round(key() / 2f), labels[JUMP] == null ? 0 : lineHeight() + 1); }
  private boolean cps() { return mouseButtons.get() && showCps.get(); }
  private boolean bar() { return mouseButtons.get() && cpsBar.get(); }
  /** Height of the mouse row: two text lines when the CPS is shown, and room for the CPS bar. */
  private float mouseRow() { return (cps() ? Math.max(row(), linesHeight(2) + 3) : row()) + (bar() ? 3 : 0); }

  @Override public void tick() {
    String current = layout.get();
    if (lastLayout == null) lastLayout = current;
    else if (!current.equals(lastLayout)) {
      applyLayout(lastLayout, current);
      lastLayout = current;
    }
    if (mc.gameSettings != null) {
      label(FORWARD, mc.gameSettings.keyBindForward);
      label(LEFT, mc.gameSettings.keyBindLeft);
      label(BACK, mc.gameSettings.keyBindBack);
      label(RIGHT, mc.gameSettings.keyBindRight);
      label(SNEAK, mc.gameSettings.keyBindSneak);
      // the space bar shows its line when bound to space, the key's name otherwise
      int jump = mc.gameSettings.keyBindJump.getKeyCode();
      if (jump != codes[JUMP]) {
        codes[JUMP] = jump;
        labels[JUMP] = jump == Keyboard.KEY_SPACE ? null : name(jump);
      }
    }
    float g0 = gap();
    float fullWidth = 3 * key() + 2 * g0;
    for (int i = 0; i < KEYS; i++) {
      float max = (i == SNEAK || i == JUMP ? fullWidth : i == LMB || i == RMB ? (fullWidth - g0) / 2f : key()) - 2;
      shown[i] = fit(labels[i], max);
    }
    shortCps = textWidth("20 CPS") > (fullWidth - g0) / 2f + 4;
    long now = dev.cbui.input.InputTrack.now();
    leftCps = dev.cbui.input.InputTrack.left().count(now);
    rightCps = dev.cbui.input.InputTrack.right().count(now);
    float g = gap(), h = 2 * row() + g;
    if (mouseButtons.get()) h += g + mouseRow();
    if (sneakKey.get()) h += g + row();
    if (spaceBar.get()) h += g + barHeight();
    if (shadow.get()) h += 2;
    size(3 * key() + 2 * g, h);
  }

  /** The layout preset sets the key switches (and Compact the key size); leaving Compact restores the size if untouched. */
  private void applyLayout(String from, String to) {
    mouseButtons.set(!WASD_ONLY.equals(to));
    sneakKey.set(FULL.equals(to));
    spaceBar.set(FULL.equals(to));
    if (COMPACT.equals(to)) {
      keySize.set(16f);
      keyGap.set(0f);
    } else if (COMPACT.equals(from) && keySize.get() == 16f && keyGap.get() == 0f) {
      keySize.reset();
      keyGap.reset();
    }
  }

  private void label(int i, KeyBinding binding) {
    int code = binding.getKeyCode();
    if (code == codes[i]) return;
    codes[i] = code;
    labels[i] = name(code);
  }

  /** A short name for a key code: the game's own name, with the long ones shortened (LSHIFT: Shift, mouse button 4: M4). */
  private static String name(int code) {
    if (code == 0) return "-";
    if (code < 0) {
      int button = code + 100;
      return button == 0 ? "LMB" : button == 1 ? "RMB" : button == 2 ? "MMB" : "M" + (button + 1);
    }
    String n;
    try {
      n = GameSettings.getKeyDisplayString(code);
    } catch (Throwable unknown) {
      n = "?";
    }
    if (n == null || n.isEmpty()) return "?";
    switch (n) {
      case "LSHIFT": case "RSHIFT": return "Shift";
      case "LCONTROL": case "RCONTROL": return "Ctrl";
      case "LMENU": case "RMENU": return "Alt";
      case "SPACE": return "Space";
      case "CAPITAL": return "Caps";
      case "TAB": return "Tab";
      case "RETURN": return "Enter";
      case "BACK": return "Bksp";
      default: break;
    }
    if (n.length() > 1 && n.equals(n.toUpperCase(java.util.Locale.ROOT)) && n.chars().allMatch(Character::isLetter))
      return n.charAt(0) + n.substring(1).toLowerCase(java.util.Locale.ROOT);
    return n;
  }

  /** The label, shortened until it fits {@code max} (nothing is built when it already fits). */
  private String fit(String label, float max) {
    if (label == null || textWidth(label) <= max) return label;
    String cut = label;
    while (cut.length() > 1 && textWidth(cut) > max) cut = cut.substring(0, cut.length() - 1);
    return cut;
  }

  private String cpsText(int cps) {
    if (shortCps) {
      if (cps >= CPS_NUMBER.length) return Integer.toString(cps);
      String text = CPS_NUMBER[cps];
      if (text == null) CPS_NUMBER[cps] = text = Integer.toString(cps);
      return text;
    }
    if (cps >= CPS_TEXT.length) return cps + " CPS";
    String text = CPS_TEXT[cps];
    if (text == null) CPS_TEXT[cps] = text = cps + " CPS";
    return text;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    long now = System.nanoTime();
    float ms = last == 0 ? 1000 : Math.min(1000, (now - last) / 1_000_000f);
    last = now;
    frameNanos = now;
    frameMillis = dev.cbui.render.ReplayClock.hudMillis(); // chroma follows a replay's shown moment
    // exponential ease-out toward the target: about 95 % of the way after the animation time, smooth on reversal too
    float time = animTime.get();
    ease = time <= 0 ? 1 : 1 - (float) Math.exp(-3 * ms / time);
    barEase = 1 - (float) Math.exp(-ms / 90f);
    String s = style.get();
    styleIndex = ROUNDED.equals(s) ? S_ROUNDED : OUTLINE.equals(s) ? S_OUTLINE : GLASS.equals(s) ? S_GLASS : S_CLASSIC;
    float key = key(), gap = gap(), row = row();
    float x2 = key + gap, x3 = 2 * (key + gap);
    box(FORWARD, shown[FORWARD], null, x2, 0, key, row, dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.FORWARD, mc.gameSettings.keyBindForward));
    box(LEFT, shown[LEFT], null, 0, row + gap, key, row, dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.LEFT, mc.gameSettings.keyBindLeft));
    box(BACK, shown[BACK], null, x2, row + gap, key, row, dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.BACK, mc.gameSettings.keyBindBack));
    box(RIGHT, shown[RIGHT], null, x3, row + gap, key, row, dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.RIGHT, mc.gameSettings.keyBindRight));
    float y = 2 * (row + gap);
    if (mouseButtons.get()) {
      float half = (contentWidth() - gap) / 2f, h = mouseRow();
      boolean cps = cps();
      leftBar += (leftCps - leftBar) * barEase;
      rightBar += (rightCps - rightBar) * barEase;
      box(LMB, shown[LMB], cps ? cpsText(leftCps) : null, 0, y, half, h, dev.cbui.input.InputTrack.mouseDown(0));
      box(RMB, shown[RMB], cps ? cpsText(rightCps) : null, half + gap, y, half, h, dev.cbui.input.InputTrack.mouseDown(1));
      y += h + gap;
    }
    if (sneakKey.get()) {
      box(SNEAK, shown[SNEAK], null, 0, y, contentWidth(), row, dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.SNEAK, mc.gameSettings.keyBindSneak));
      y += row + gap;
    }
    if (spaceBar.get()) {
      boolean down = dev.cbui.input.InputTrack.down(dev.cbui.input.InputTrack.JUMP, mc.gameSettings.keyBindJump);
      float h = barHeight();
      if (labels[JUMP] != null) {
        box(JUMP, shown[JUMP], null, 0, y, contentWidth(), h, down);
      } else {
        float t = animate(JUMP, down);
        face(JUMP, 0, y, contentWidth(), h, t);
        Draw.rect(contentWidth() / 2f - 10, y + h / 2f - .5f, contentWidth() / 2f + 10, y + h / 2f + .5f,
            Draw.lerpColor(textColor.get(), pressedText.get(), t));
      }
    }
  }

  /** One key: its box, the label in the middle, or the label and a second line (the CPS) under it. Text sits on whole pixels. */
  private void box(int i, String label, String second, float x, float y, float w, float h, boolean down) {
    float t = animate(i, down);
    face(i, x, y, w, h, t);
    if (label == null) return;
    int color = Draw.lerpColor(textColor.get(), pressedText.get(), t);
    float area = (i == LMB || i == RMB) && bar() ? h - 3 : h;
    if (second == null) {
      text(label, Math.round(x + (w - textWidth(label)) / 2f), (float) Math.floor(y + (area - lineHeight()) / 2f + 1), color);
    } else {
      float top = (float) Math.floor(y + (area - linesHeight(2)) / 2f + 1);
      text(label, Math.round(x + (w - textWidth(label)) / 2f), top, color);
      text(second, Math.round(x + (w - textWidth(second)) / 2f), top + lineStep(), color);
    }
  }

  /** The key's box in the chosen style, with its shadow, ripples and CPS bar; {@code t} is the press amount. */
  private void face(int i, float x, float y, float w, float h, float t) {
    float r = styleIndex == S_ROUNDED ? Math.max(radius.get(), Math.min(w, h) * .3f) : radius.get();
    float grow = 0;
    if (pop.get() && pressedAt[i] != 0) {
      float u = (frameNanos - pressedAt[i]) / 1e6f / Math.max(POP_MIN_MS, animTime.get() * 2.2f);
      // a quick rise to about 6 % larger, then a slower settle back
      if (u >= 0 && u < 1) grow = (float) Math.sin(Math.PI * Math.sqrt(u)) * .03f * key();
    }
    float cx = x + w / 2f, cy = y + h / 2f;
    if (grow > 0) {
      GlStateManager.pushMatrix();
      GlStateManager.translate(cx, cy, 0);
      GlStateManager.scale(1 + 2 * grow / w, 1 + 2 * grow / h, 1);
      GlStateManager.translate(-cx, -cy, 0);
    }
    if (shadow.get()) {
      Draw.rounded(x - .5f, y + .5f, x + w + .5f, y + h + 2, r + .5f, 0x1E000000);
      Draw.rounded(x, y + 1, x + w, y + h + 1, r, 0x30000000);
    }
    int pressed = pressedFill(cx);
    switch (styleIndex) {
      case S_OUTLINE: {
        int fill = Draw.lerpColor(pressed & 0x00FFFFFF, pressed, t);
        if (fill >>> 24 != 0) Draw.rounded(x, y, x + w, y + h, r, fill);
        int line = border.get() ? borderColor.get() : (textColor.get() & 0x00FFFFFF) | 0x8C000000;
        Shapes.roundedOutline(x, y, x + w, y + h, r, 1, Draw.lerpColor(line, pressed | 0xFF000000, t));
        break;
      }
      case S_GLASS: {
        int bg = backgroundColor.get();
        int glass = (int) ((bg >>> 24) * .6f) << 24 | (bg & 0x00FFFFFF);
        Draw.rounded(x, y, x + w, y + h, r, Draw.lerpColor(glass, pressed, t));
        Shapes.roundedOutline(x, y, x + w, y + h, r, 1, border.get() ? borderColor.get() : 0x28FFFFFF);
        // light along the top edge, like the menu's glass panels
        float inset = Math.max(1, r);
        Draw.rect(x + inset, y, x + w - inset, y + 1, Draw.lerpColor(0x48FFFFFF, 0x90FFFFFF, t));
        break;
      }
      default:
        Draw.rounded(x, y, x + w, y + h, r, Draw.lerpColor(backgroundColor.get(), pressed, t));
        if (border.get()) Shapes.roundedOutline(x, y, x + w, y + h, r, 1, borderColor.get());
    }
    if (i == LMB || i == RMB) {
      if (ripple.get()) ripples(i - LMB, x, y, w, h, r, cx, cy);
      if (bar()) cpsBar(i == LMB ? leftBar : rightBar, x, y, w, h, r, pressed);
    }
    if (grow > 0) GlStateManager.popMatrix();
  }

  /** The pressed colour, or with Chroma a slow rainbow whose hue moves from left to right across the keys. */
  private int pressedFill(float cx) {
    int c = pressedColor.get();
    if (!chromaPressed.get()) return c;
    float period = 24000f / chromaSpeed.get();
    float hue = (frameMillis % 1000000L) / period - cx / Math.max(1, contentWidth()) * .35f;
    hue -= (float) Math.floor(hue);
    return (c & 0xFF000000) | (java.awt.Color.HSBtoRGB(hue, .6f, 1f) & 0x00FFFFFF);
  }

  /** A thin track at the bottom of the key, filled up to 20 CPS; the fill shifts to the accent colour at high CPS. */
  private void cpsBar(float cps, float x, float y, float w, float h, float r, int pressed) {
    float inset = Math.max(2, r * .7f), by = y + h - 2;
    float left = x + inset, right = x + w - inset;
    Draw.rect(left, by, right, by + 1, 0x50000000);
    float f = Math.min(1, cps / 20f);
    if (f <= .02f) return;
    float hot = Math.max(0, Math.min(1, (cps - 6) / 10f));
    hot = hot * hot * (3 - 2 * hot);
    Draw.rect(left, by, left + (right - left) * f, by + 1, Draw.lerpColor(pressed | 0xFF000000, accent.get(), hot));
  }

  private float animate(int i, boolean down) {
    if (down && !wasDown[i]) {
      pressedAt[i] = frameNanos;
      if (i == LMB || i == RMB) {
        int b = i - LMB;
        ripples[b * RIPPLES + rippleNext[b]] = frameNanos;
        rippleNext[b] = (rippleNext[b] + 1) % RIPPLES;
      }
    }
    wasDown[i] = down;
    float target = down ? 1 : 0, f = fade[i] + (target - fade[i]) * ease;
    if (Math.abs(target - f) < .004f) f = target;
    fade[i] = f;
    return f;
  }

  // ---- click ripple: a circle (flash) and a ring growing from the key centre, clipped to the rounded key ----

  private static final int SEGMENTS = 24;
  private static final float[] COS = new float[SEGMENTS], SIN = new float[SEGMENTS];
  private static final float[] OUTER = new float[2 * SEGMENTS], INNER = new float[2 * SEGMENTS];

  static {
    // clockwise on screen from the left point, the same winding as Draw.rounded's fan
    for (int k = 0; k < SEGMENTS; k++) {
      double a = Math.PI + 2 * Math.PI * k / SEGMENTS;
      COS[k] = (float) Math.cos(a);
      SIN[k] = (float) Math.sin(a);
    }
  }

  private void ripples(int b, float x, float y, float w, float h, float r, float cx, float cy) {
    float maxR = (float) Math.sqrt(w * w + h * h) / 2f + 1;
    int color = rippleColor.get(), alpha = color >>> 24, rgb = color & 0x00FFFFFF;
    for (int s = b * RIPPLES, end = s + RIPPLES; s < end; s++) {
      long start = ripples[s];
      if (start == 0) continue;
      float u = (frameNanos - start) / (RIPPLE_MS * 1e6f);
      if (u < 0 || u >= 1) {
        ripples[s] = 0;
        continue;
      }
      float out = 1 - u, rad = Math.max(.5f, (1 - out * out * out) * maxR);
      int flash = (int) (alpha * .3f * out * out), ring = (int) (alpha * out);
      if (flash > 0) circle(x, y, w, h, r, cx, cy, rad, 0, flash << 24 | rgb);
      if (ring > 0) circle(x, y, w, h, r, cx, cy, rad, Math.max(0, rad - 1.25f), ring << 24 | rgb);
    }
  }

  /** A disc ({@code inner} 0) or ring around (cx, cy), every point pulled inside the rounded box (x, y, w, h, r). */
  private static void circle(float x, float y, float w, float h, float r, float cx, float cy, float outer, float inner, int color) {
    float rr = Math.max(0, Math.min(r, Math.min(w, h) / 2f));
    float l = x + rr, t = y + rr, rt = x + w - rr, bt = y + h - rr;
    for (int k = 0; k < SEGMENTS; k++) {
      clip(OUTER, k, cx + COS[k] * outer, cy + SIN[k] * outer, l, t, rt, bt, rr);
      clip(INNER, k, cx + COS[k] * inner, cy + SIN[k] * inner, l, t, rt, bt, rr);
    }
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color((color >>> 16 & 255) / 255f, (color >>> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24 & 255) / 255f);
    WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
    wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
    for (int k = 0; k < SEGMENTS; k++) {
      int i = 2 * k, j = 2 * ((k + 1) % SEGMENTS);
      wr.pos(INNER[j], INNER[j + 1], 0).endVertex();
      wr.pos(OUTER[j], OUTER[j + 1], 0).endVertex();
      wr.pos(OUTER[i], OUTER[i + 1], 0).endVertex();
      wr.pos(INNER[i], INNER[i + 1], 0).endVertex();
    }
    Tessellator.getInstance().draw();
    GlStateManager.enableTexture2D();
    GlStateManager.color(1, 1, 1, 1);
  }

  /** Stores the point of the rounded box (inner rect l,t-rt,bt grown by rr) nearest to (px, py). */
  private static void clip(float[] out, int k, float px, float py, float l, float t, float rt, float bt, float rr) {
    float qx = Math.max(l, Math.min(rt, px)), qy = Math.max(t, Math.min(bt, py));
    float dx = px - qx, dy = py - qy, d2 = dx * dx + dy * dy;
    if (d2 > rr * rr) {
      float s = d2 > 0 ? rr / (float) Math.sqrt(d2) : 0;
      px = qx + dx * s;
      py = qy + dy * s;
    }
    out[2 * k] = px;
    out[2 * k + 1] = py;
  }
}
