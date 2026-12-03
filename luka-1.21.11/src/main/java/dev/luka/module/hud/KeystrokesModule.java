package dev.luka.module.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;

/**
 * W A S D, the mouse buttons and the space bar, lit while held. Classic is the plain look (filled boxes that switch at once);
 * Smooth (from 1.8.9) is square, softly rounded keys packed close together whose fill, letters and outline fade together to
 * a see-through version of the pressed colour, with a slim space line. Optional: your CPS under LMB and RMB (also at half
 * size), a row of up to 6 extra keys and an outline on held keys.
 */
public final class KeystrokesModule extends HudModule {
    private static final String CLASSIC = "Classic", SMOOTH = "Smooth";
    private static final String KEYS_SHOWN = "Keys shown", STYLE = "Style", PRESSED = "Pressed keys";

    private final Setting.Toggle mouse = add(new Setting.Toggle("Show mouse buttons", true, "LMB and RMB under the keys"));
    private final Setting.Toggle space = add(new Setting.Toggle("Show space bar", true, ""));
    private final Setting.Color pressed = add(new Setting.Color("Pressed colour", 0xC0FFFFFF, "Box colour while the key is held"));
    private final Setting.Color idle = add(new Setting.Color("Idle colour", 0x80000000, "Box colour while the key is up"));
    private final Setting.Color pressedText = add(new Setting.Color("Pressed text colour", 0xFF000000, ""));
    private final Setting.Toggle showCps = add(Setting.grouped(KEYS_SHOWN, new Setting.Toggle("Show CPS", false,
            "Your clicks per second under LMB and RMB")));
    private final Setting.Toggle smallCps = add(Setting.advanced(Setting.grouped(KEYS_SHOWN, new Setting.Toggle("Small CPS text", false,
            "CPS at half size, so the mouse keys stay as tall as the others"))));
    private final Setting.Text extraKeys = add(Setting.grouped(KEYS_SHOWN, new Setting.Text("Extra keys", "", 60,
            "Up to 6, separated by spaces: Q E F R 1 Tab Shift MMB M4 M5")));
    private final Setting.Choice style = add(Setting.grouped(STYLE, new Setting.Choice("Key style", CLASSIC,
            "Classic: filled boxes. Smooth: square, softly rounded see-through keys packed close together that fade to a light "
                    + "see-through fill, with a slim space line", CLASSIC, SMOOTH)));
    private final Setting.Toggle pressedOutline = add(Setting.advanced(Setting.grouped(PRESSED, new Setting.Toggle("Pressed outline", false,
            "An outline in its own colour while the key is held"))));
    private final Setting.Color pressedOutlineColour = add(Setting.advanced(Setting.grouped(PRESSED, new Setting.Color("Pressed outline colour",
            0xFFFFFFFF, ""))));

    private static final int KEY = 22, GAP = 2, SMOOTH_GAP = 1, BAR = 12;
    private static final int W = 0, A = 1, S = 2, D = 3, LMB = 4, RMB = 5, JUMP = 6, EXTRA = 7, MAX_EXTRA = 6, SLOTS = EXTRA + MAX_EXTRA;
    /** Smooth: milliseconds a key takes to light up or fade out (about 95 % of the way). */
    private static final float FADE_MS = 80f;

    /** Eased press amount per key: 0 up, 1 held (Smooth); Classic switches at once. */
    private final float[] fade = new float[SLOTS];
    private long last;
    private float ease;
    private boolean smooth;

    /** The parsed "Extra keys": Setting.Key codes (keys positive, mouse buttons negative) and their labels. */
    private final int[] extraCodes = new int[MAX_EXTRA];
    private final String[] extraLabels = new String[MAX_EXTRA];
    private int extraCount;
    private String extraSource;

    public KeystrokesModule() {
        super("Keystrokes", "Shows the movement keys and mouse buttons you press", true, 0.83f, 0.55f);
        background.setDefault(false);
        textColor.markBasic(); // UI review 2026-12-03 (player report): the letters' colour beside the key colours, not folded
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        long now = System.nanoTime();
        float ms = last == 0 ? 1000 : Math.min(1000, (now - last) / 1_000_000f);
        last = now;
        ease = 1 - (float) Math.exp(-3 * ms / FADE_MS);
        smooth = SMOOTH.equals(style.get());
        String extra = extraKeys.get();
        if (!extra.equals(extraSource)) {
            extraSource = extra;
            parseExtra(extra);
        }

        int gap = smooth ? SMOOTH_GAP : GAP;
        int w = KEY * 3 + gap * 2;
        int y = 0;
        box(g, W, "W", null, InputTrack.down(InputTrack.FORWARD, mc.options.keyUp), KEY + gap, y, KEY, KEY);
        y += KEY + gap;
        box(g, A, "A", null, InputTrack.down(InputTrack.LEFT, mc.options.keyLeft), 0, y, KEY, KEY);
        box(g, S, "S", null, InputTrack.down(InputTrack.BACK, mc.options.keyDown), KEY + gap, y, KEY, KEY);
        box(g, D, "D", null, InputTrack.down(InputTrack.RIGHT, mc.options.keyRight), (KEY + gap) * 2, y, KEY, KEY);
        y += KEY + gap;
        if (mouse.on()) {
            int half = (w - gap) / 2;
            boolean cps = showCps.on();
            box(g, LMB, "LMB", cps ? cpsText(CpsModule.leftCps(), half) : null, InputTrack.down(InputTrack.ATTACK, mc.options.keyAttack), 0, y, half, KEY);
            box(g, RMB, "RMB", cps ? cpsText(CpsModule.rightCps(), w - half - gap) : null, InputTrack.down(InputTrack.USE, mc.options.keyUse), half + gap, y, w - half - gap, KEY);
            y += KEY + gap;
        }
        if (extraCount > 0) {
            int each = (w - (extraCount - 1) * gap) / extraCount;
            for (int k = 0; k < extraCount; k++) {
                int x = k * (each + gap);
                int kw = k == extraCount - 1 ? w - x : each; // the last key takes the leftover pixels
                box(g, EXTRA + k, fit(extraLabels[k], kw - 2), null, extraDown(extraCodes[k], editor), x, y, kw, KEY);
            }
            y += KEY + gap;
        }
        if (space.on()) {
            int h = smooth ? Math.round(KEY * 0.4f) : BAR;
            boolean down = InputTrack.down(InputTrack.JUMP, mc.options.keyJump);
            if (smooth) spaceLine(g, down, 0, y, w, h);
            else box(g, JUMP, "—", null, down, 0, y, w, h);
            y += h + gap;
        }
        size(w, y - gap);
    }

    /** One key: its box in the chosen style and the label in the middle, or the label and the CPS line under it. */
    private void box(GuiGraphics g, int slot, String label, String second, boolean down, int x, int y, int w, int h) {
        float t = animate(slot, down);
        face(g, x, y, w, h, t);
        if (label == null) return;
        int c = smooth ? lerp(color(), pressedText.get(), t) : down ? pressedText.get() : color();
        boolean textShadow = shadow.on() && (smooth ? t < 0.5f : !down);
        if (second == null) {
            dev.luka.gui.Txt.draw(g, mc.font, label, x + (w - textWidth(label)) / 2, y + (h - 8) / 2, c, textShadow);
        } else if (smallCps.on()) {
            // the label, and the CPS at half size under it
            int top = y + (h - 13) / 2;
            dev.luka.gui.Txt.draw(g, mc.font, label, x + (w - textWidth(label)) / 2, top, c, textShadow);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + w / 2f, top + 9);
            pose.scale(0.5f, 0.5f);
            dev.luka.gui.Txt.draw(g, mc.font, second, -textWidth(second) / 2, 0, c, textShadow);
            pose.popMatrix();
        } else {
            int top = y + (h - 18) / 2;
            dev.luka.gui.Txt.draw(g, mc.font, label, x + (w - textWidth(label)) / 2, top, c, textShadow);
            dev.luka.gui.Txt.draw(g, mc.font, second, x + (w - textWidth(second)) / 2, top + 10, c, textShadow);
        }
    }

    /** The key's box: Classic fills it, Smooth rounds it and fades to the pressed colour at half its alpha. */
    private void face(GuiGraphics g, int x, int y, int w, int h, float t) {
        if (smooth) {
            int r = smoothRadius(w, h);
            int p = pressed.get();
            int soft = ((int) ((p >>> 24) * 0.5f) << 24) | (p & 0x00FFFFFF);
            roundFill(g, x, y, x + w, y + h, r, lerp(idle.get(), soft, t));
            if (pressedOutline.on() && t > 0) roundOutline(g, x, y, x + w, y + h, r, fade(pressedOutlineColour.get(), t));
        } else {
            g.fill(x, y, x + w, y + h, t >= 1 ? pressed.get() : idle.get());
            if (pressedOutline.on() && t >= 1) outline(g, x, y, x + w, y + h, pressedOutlineColour.get());
        }
    }

    /** Smooth's soft rounding: about a fifth of the short side, never more than half of it. */
    private static int smoothRadius(int w, int h) {
        int shortSide = Math.min(w, h);
        return Math.min(Math.max(1, Math.round(shortSide * 0.18f)), shortSide / 2);
    }

    /** Smooth's slim space bar: the rounded key with a wide line across it instead of a label, on a whole pixel. */
    private void spaceLine(GuiGraphics g, boolean down, int x, int y, int w, int h) {
        float t = animate(JUMP, down);
        face(g, x, y, w, h, t);
        int line = lerp(color(), pressedText.get(), t);
        int inset = Math.max(3, Math.round(KEY / 5f));
        int ly = y + (h - 1) / 2;
        if (shadow.on() && t < 0.5f) g.fill(x + inset + 1, ly + 1, x + w - inset + 1, ly + 2, (line & 0xFCFCFC) >> 2 | (line & 0xFF000000));
        g.fill(x + inset, ly, x + w - inset, ly + 1, line);
    }

    private float animate(int slot, boolean down) {
        float target = down ? 1 : 0;
        if (!smooth) {
            fade[slot] = target;
            return target;
        }
        float f = fade[slot] + (target - fade[slot]) * ease;
        if (Math.abs(target - f) < 0.004f) f = target;
        fade[slot] = f;
        return f;
    }

    // ---- CPS ----

    private String cpsText(int cps, int keyWidth) {
        String full = cps + " CPS";
        float width = textWidth(full) * (smallCps.on() ? 0.5f : 1f);
        return width > keyWidth - 2 ? Integer.toString(cps) : full;
    }

    // ---- extra keys ----

    /** Reads the "Extra keys" text: key names and MMB / M4..M9; unknown names are skipped. */
    private void parseExtra(String text) {
        extraCount = 0;
        for (String token : text.split("[\\s,;]+")) {
            if (extraCount == MAX_EXTRA) break;
            if (token.isEmpty()) continue;
            String n = token.toUpperCase(Locale.ROOT);
            int code = keyCode(n);
            if (code == 0) continue;
            fade[EXTRA + extraCount] = 0;
            extraCodes[extraCount] = code;
            extraLabels[extraCount++] = label(n, code);
        }
    }

    /** A Setting.Key code for a typed key name: keys are GLFW codes, mouse buttons -1 left, -2 middle, -3 right, -4.. side. */
    private static int keyCode(String n) {
        switch (n) {
            case "LMB": case "M1": return -1;
            case "MMB": case "M3": return -2;
            case "RMB": case "M2": return -3;
            case "SHIFT": case "LSHIFT": return InputConstants.KEY_LSHIFT;
            case "RSHIFT": return InputConstants.KEY_RSHIFT;
            case "CTRL": case "CONTROL": case "LCTRL": return InputConstants.KEY_LCONTROL;
            case "ALT": case "LALT": return InputConstants.KEY_LALT;
            case "CAPS": case "CAPSLOCK": return InputConstants.KEY_CAPSLOCK;
            case "ENTER": case "RETURN": return InputConstants.KEY_RETURN;
            case "ESC": case "ESCAPE": return InputConstants.KEY_ESCAPE;
            case "BKSP": case "BACKSPACE": case "BACK": return InputConstants.KEY_BACKSPACE;
            case "TAB": return InputConstants.KEY_TAB;
            case "SPACE": return InputConstants.KEY_SPACE;
            default: break;
        }
        if (n.length() == 2 && n.charAt(0) == 'M' && n.charAt(1) >= '4' && n.charAt(1) <= '9') return -(n.charAt(1) - '0');
        try {
            InputConstants.Key key = InputConstants.getKey("key.keyboard." + n.toLowerCase(Locale.ROOT));
            if (key != null && key.getType() == InputConstants.Type.KEYSYM && key.getValue() > 0) return key.getValue();
        } catch (Throwable unknown) {
            // not a key name
        }
        return 0;
    }

    /** A short label: the mouse buttons as LMB / RMB / MMB / M4, the long key names shortened. */
    private static String label(String typed, int code) {
        if (code < 0) return code == -1 ? "LMB" : code == -2 ? "MMB" : code == -3 ? "RMB" : "M" + (-code);
        switch (code) {
            case InputConstants.KEY_LSHIFT: case InputConstants.KEY_RSHIFT: return "Shift";
            case InputConstants.KEY_LCONTROL: return "Ctrl";
            case InputConstants.KEY_LALT: return "Alt";
            case InputConstants.KEY_CAPSLOCK: return "Caps";
            case InputConstants.KEY_RETURN: return "Enter";
            case InputConstants.KEY_ESCAPE: return "Esc";
            case InputConstants.KEY_BACKSPACE: return "Bksp";
            case InputConstants.KEY_TAB: return "Tab";
            case InputConstants.KEY_SPACE: return "Space";
            default: break;
        }
        String n = Luka.keyName(code);
        if (n == null || n.isEmpty()) n = typed;
        return n;
    }

    /** An extra key held: not while a screen is open (typing), except in the HUD editor. */
    private boolean extraDown(int code, boolean editor) {
        if (mc.screen != null && !editor) return false;
        try {
            return Luka.isDown(code);
        } catch (Throwable notReady) {
            return false;
        }
    }

    /** The label, shortened until it fits {@code max} pixels. */
    private String fit(String label, int max) {
        if (label == null || textWidth(label) <= max) return label;
        String cut = label;
        while (cut.length() > 1 && textWidth(cut) > max) cut = cut.substring(0, cut.length() - 1);
        return cut;
    }

    // ---- drawing helpers ----

    private static int lerp(int a, int b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = a >>> shift & 255, cb = b >>> shift & 255;
            out |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return out;
    }

    /** {@code argb} with its alpha times {@code t}. */
    private static int fade(int argb, float t) {
        if (t >= 1) return argb;
        return ((int) ((argb >>> 24) * Math.max(0, t)) << 24) | (argb & 0x00FFFFFF);
    }

    private static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int c) {
        g.fill(x1, y1, x2, y1 + 1, c);
        g.fill(x1, y2 - 1, x2, y2, c);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, c);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, c);
    }

    /** How far row {@code i} (0 = the outer row) of a corner of radius {@code r} is pushed in. */
    private static int inset(int r, int i) {
        double d = r - i - 0.5;
        return (int) Math.round(r - Math.sqrt(r * r - d * d));
    }

    /** A filled rectangle with rounded corners; each row filled once, so see-through colours do not double up. */
    private static void roundFill(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int c) {
        if ((c >>> 24) == 0) return;
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (r <= 0) {
            g.fill(x1, y1, x2, y2, c);
            return;
        }
        g.fill(x1, y1 + r, x2, y2 - r, c);
        for (int i = 0; i < r; i++) {
            int in = inset(r, i);
            g.fill(x1 + in, y1 + i, x2 - in, y1 + i + 1, c);
            g.fill(x1 + in, y2 - 1 - i, x2 - in, y2 - i, c);
        }
    }

    /** A one-pixel outline following {@link #roundFill}'s edge. */
    private static void roundOutline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int c) {
        if ((c >>> 24) == 0) return;
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (r <= 0) {
            outline(g, x1, y1, x2, y2, c);
            return;
        }
        int top = inset(r, 0);
        g.fill(x1 + top, y1, x2 - top, y1 + 1, c);
        g.fill(x1 + top, y2 - 1, x2 - top, y2, c);
        for (int i = 1; i < r; i++) {
            int in = inset(r, i), above = inset(r, i - 1);
            int edge = Math.max(1, above - in); // the step from the row above, at least one pixel
            g.fill(x1 + in, y1 + i, x1 + in + edge, y1 + i + 1, c);
            g.fill(x2 - in - edge, y1 + i, x2 - in, y1 + i + 1, c);
            g.fill(x1 + in, y2 - 1 - i, x1 + in + edge, y2 - i, c);
            g.fill(x2 - in - edge, y2 - 1 - i, x2 - in, y2 - i, c);
        }
        g.fill(x1, y1 + r, x1 + 1, y2 - r, c);
        g.fill(x2 - 1, y1 + r, x2, y2 - r, c);
    }
}
