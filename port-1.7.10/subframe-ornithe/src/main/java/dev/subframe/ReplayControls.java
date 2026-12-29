package dev.subframe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/**
 * The viewer's controls in luka's Onyx look, the bar idek shows over a playing replay: a rounded panel at the bottom
 * with the replay's name and state, the timeline (click it or drag the playhead, kills as green marks, the part to
 * render as a band between its two ends), play / pause, back and forward 5 s, the time, the speed, and buttons for the
 * free camera, the render range, Render (the render settings) and Leave. Laid out in 1280 x 720 units scaled to the
 * window. It shows while paused, while the pointer moves or rests on it, while dragging and for a moment after a key,
 * and fades away while the replay plays untouched. The text is luka's Onyx text (Roboto) when luka is there, found by
 * class name so SubFrame runs without it; otherwise the game's font.
 */
final class ReplayControls {
    static final double[] SPEEDS = {0.25, 0.5, 1, 2, 4, 8};
    private static final long MIN_VIEW_NS = 2_000_000_000L, SHOW_NS = 2_500_000_000L, MIN_RANGE_NS = 200_000_000L;
    private static final int KILL = 0xFF5AE06C;
    /** Camera path keyframes on the timeline: the yellow of the path drawn in the world. */
    private static final int PATH_KEY = 0xFFFFD933;

    // ---- the look (luka's Onyx themes, the same colours idek uses) ----

    private static final class Theme {
        final boolean glass;
        final int panel, line, text, muted, accent, button, primary, primaryText, selected, off;
        final float r = 14, rs = 10;

        Theme(boolean glass, int panel, int line, int text, int muted, int accent, int button, int primary, int primaryText, int selected, int off) {
            this.glass = glass;
            this.panel = panel;
            this.line = line;
            this.text = text;
            this.muted = muted;
            this.accent = accent;
            this.button = button;
            this.primary = primary;
            this.primaryText = primaryText;
            this.selected = selected;
            this.off = off;
        }

        int tip() {
            return alpha(mix(panel | 0xFF000000, text, 0.06f), 0xF4);
        }
    }

    private static final Theme SOLID = new Theme(false, 0xFF0B0B0B, 0xFF262626, 0xFFF5F5F5, 0xFF8A8A8A, 0xFFFFFFFF, 0xFF121212,
            0xFFFFFFFF, 0xFF000000, 0xFF1C1C1C, 0xFF2A2A2A);
    private static final Theme GLASS = new Theme(true, 0xE6080808, 0x26FFFFFF, 0xFFF5F5F5, 0xFFA0A0A0, 0xFFFFFFFF, 0x14FFFFFF,
            0xF2FFFFFF, 0xFF000000, 0x22FFFFFF, 0x38FFFFFF);

    // ---- luka's text, found by name ----

    private static boolean lukaLooked, lukaBroken;
    private static Method onyxBegin, onyxEnd, onyxText, onyxWidth, onyxTheme, onyxScale;
    private static Field robotoField, uiFontField;

    private static boolean luka() {
        if (!lukaLooked) {
            lukaLooked = true;
            try {
                Class<?> onyx = Class.forName("dev.cbui.gui.onyx.Onyx");
                onyxBegin = onyx.getMethod("begin");
                onyxEnd = onyx.getMethod("end");
                onyxScale = onyx.getMethod("scaleFor", int.class, int.class);
                onyxText = onyx.getMethod("text", String.class, float.class, float.class, float.class, boolean.class, int.class);
                onyxWidth = onyx.getMethod("width", String.class, float.class, boolean.class);
                try {
                    onyxTheme = onyx.getMethod("theme");
                } catch (Throwable ignored) {
                    onyxTheme = null;
                }
                try {
                    robotoField = Class.forName("dev.cbui.font.LukaFontRenderer").getField("moduleRoboto");
                    uiFontField = Class.forName("dev.cbui.config.GlobalOptions").getField("uiFont");
                } catch (Throwable ignored) {
                    robotoField = null;
                }
            } catch (Throwable notThere) {
                lukaBroken = true;
            }
        }
        return !lukaBroken;
    }

    private static void lukaFailed(Throwable t) {
        if (!lukaBroken) {
            lukaBroken = true;
            SubFrameMod.LOG.warn("Replay controls: luka's text failed, the game's font is used instead: " + t);
        }
    }

    private static Theme lookTheme() {
        if (onyxTheme == null || lukaBroken) {
            return SOLID;
        }
        try {
            Object t = onyxTheme.invoke(null);
            return t != null && t.getClass().getField("glass").getBoolean(t) ? GLASS : SOLID;
        } catch (Throwable t) {
            return SOLID;
        }
    }

    // ---- state ----

    private interface Act {
        void run();
    }

    private static final class Hit {
        final float x, y, w, h;
        final Act act;

        Hit(float x, float y, float w, float h, Act act) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.act = act;
        }
    }

    private static final Act TRACK = () -> { };

    private enum Drag { NONE, SEEK, IN, OUT }

    /** Every viewer key in a panel over the bar (H); kept while the game runs. */
    static boolean showKeys;
    /** The viewer's speed, for the replay it was chosen in. */
    private static double speed = 1;
    private static Replay speedOwner;

    private final GuiScreen screen;
    private final Minecraft mc = Minecraft.getMinecraft();
    private Theme th = SOLID;
    private FontRenderer font;
    private float k = 1, sw = 1280, sh = 720, mx = -1, my = -1, lastMx = -1, lastMy = -1;
    private int gui = 1;
    private boolean onyx, robotoWas;
    /** What luka's scale is multiplied by to be {@link #k}. */
    private float matrixFix = 1;
    /**
     * The viewer makes a new screen when it re-joins the recording (a seek back), so what has to outlast that is kept
     * here, for the replay it belongs to: how far the bar is shown (0 hidden to 1 shown), when the pointer moved or a
     * key was used last, the message and the timeline's zoom.
     */
    private static Replay stateFor;
    private static float appear;
    private static long lastMove, lastKey, messageAt;
    private static String message;
    private static long viewStart, viewLen = -1;
    /** Every colour is faded by this (the bar fading in and out). */
    private float fadeAll = 1;
    private long lastFrame;
    private List<Hit> hits = new ArrayList<Hit>();
    /** The timeline's box, last drawn: x, y, width (the track itself). */
    private float tx, ty, tw;
    private Drag drag = Drag.NONE;
    private long dragNs;

    ReplayControls(GuiScreen screen) {
        this.screen = screen;
    }

    static double speedFor(Replay r) {
        return r != null && r == speedOwner ? speed : 1;
    }

    // ---- units ----

    private void layout() {
        int dw = Math.max(1, mc.displayWidth), dh = Math.max(1, mc.displayHeight);
        // the scale the game draws screens with this frame (the screen's own width can be from an older size)
        gui = Math.max(1, new net.minecraft.client.gui.ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor());
        k = Math.max(0.5f, Math.min(6f, Math.min(dw / 1280f, dh / 720f)));
        matrixFix = 1;
        if (luka()) {
            try {
                // luka's text brings its own scale, which holds the menu size too. A smaller one is followed; a bigger one
                // is taken back, or the panels would not fit the window.
                float own = (Float) onyxScale.invoke(null, dw, dh);
                k = Math.min(k, own);
                matrixFix = k / own;
            } catch (Throwable t) {
                lukaFailed(t);
            }
        }
        sw = dw / k;
        sh = dh / k;
    }

    /**
     * A pointer coordinate the game handed over, in units. The game scaled the window pixels by the screen's own size,
     * which is stale when the window or the GUI scale changed while the screen was open: undone with that same size.
     */
    private float unitsX(int guiX) {
        return guiX * (Math.max(1, mc.displayWidth) / (float) Math.max(1, screen.width)) / k;
    }

    private float unitsY(int guiY) {
        return guiY * (Math.max(1, mc.displayHeight) / (float) Math.max(1, screen.height)) / k;
    }

    private static boolean inside(float px, float py, float x, float y, float w, float h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private boolean hover(float x, float y, float w, float h) {
        if (overlay() && !inOverlay) {
            return false;
        }
        return Freecam.cursorFree() && drag == Drag.NONE && inside(mx, my, x, y, w, h);
    }

    private long total(Replay r) {
        return Math.max(1, r.totalNs());
    }

    private void fitView(Replay r) {
        long t = total(r);
        if (viewLen < 0 || viewLen > t) {
            viewLen = t;
        }
        viewLen = Math.max(Math.min(t, MIN_VIEW_NS), viewLen);
        viewStart = Math.max(0, Math.min(t - viewLen, viewStart));
    }

    private float toX(long ns) {
        return tx + (float) ((ns - viewStart) * (double) tw / viewLen);
    }

    private long toNs(Replay r, float x) {
        double f = (x - tx) / Math.max(1, tw);
        return Math.max(0, Math.min(total(r) - 1, viewStart + (long) (f * viewLen)));
    }

    private boolean zoomed(Replay r) {
        return viewLen > 0 && viewLen < total(r);
    }

    /** "m:ss", as idek shows times. */
    static String clock(long ns) {
        long s = Math.max(0, ns / 1_000_000_000L);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static String precise(long ns) {
        return RenderRange.format(ns / 1e9);
    }

    // ---- actions (the buttons and the keys) ----

    /** A key was used: the bar shows for a moment. */
    void poke() {
        lastKey = System.nanoTime();
    }

    void say(String m) {
        message = m;
        messageAt = System.nanoTime();
        poke();
    }

    private void step(Replay r, long ns) {
        r.seekRel(r.posNs() + ns);
    }

    void setIn(Replay r) {
        r.setRange(r.posNs(), r.rangeActive() ? Math.max(r.outNs(), r.posNs() + MIN_RANGE_NS) : r.totalNs());
        say("Render from " + precise(r.inNs()) + " to " + precise(r.outNs()));
    }

    void setOut(Replay r) {
        r.setRange(r.rangeActive() ? Math.min(r.inNs(), r.posNs() - MIN_RANGE_NS) : 0, r.posNs());
        say("Render from " + precise(r.inNs()) + " to " + precise(r.outNs()));
    }

    // shared by all viewers: jumping back in a replay opens a new one while the clip is still being written
    private static volatile boolean cutting;
    private static volatile java.io.File cutDone;
    private static volatile String cutFail;

    /** Saves the In..Out part as a recording of its own and puts it on the studio timeline. */
    void saveCut(final Replay r) {
        if (!r.rangeActive()) {
            say("Set the part first: I at its start, O at its end");
            return;
        }
        if (cutting) {
            say("Still saving the last clip");
            return;
        }
        cutting = true;
        final java.io.File src = r.file();
        final Recording rec = r.recording();
        final long in = r.inNs(), out = r.outNs();
        say("Saving the clip...");
        Thread t = new Thread(() -> {
            try {
                cutDone = ClipCut.cut(src, rec, in, out);
            } catch (Throwable e) {
                SubFrameMod.LOG.warn("Could not save the clip", e);
                cutFail = String.valueOf(e.getMessage());
            } finally {
                cutting = false;
            }
        }, "SubFrame-Cut");
        t.setDaemon(true);
        t.start();
    }

    /** Main thread, every drawn frame: a clip saved by {@link #saveCut} goes on the studio timeline. */
    private void pollCut() {
        java.io.File f = cutDone;
        if (f != null) {
            cutDone = null;
            Studio.addCut(f);
            say("Saved " + f.getName() + " and put it on the studio timeline");
        }
        String e = cutFail;
        if (e != null) {
            cutFail = null;
            say("Could not save the clip: " + e);
        }
    }

    void clearRange(Replay r) {
        r.clearRange();
        say("Render: the whole recording");
    }

    void toggleLoop(Replay r) {
        r.toggleLoop();
        say(r.isLooping() ? "Looping the part to render" : "Not looping");
    }

    /** J / K: the previous or next kill, 3 s before it. */
    void killJump(Replay r, boolean next) {
        List<KillMarks.Kill> kills = r.kills();
        long now = r.posNs() + (next ? 4_000_000_000L : -2_000_000_000L);
        KillMarks.Kill pick = null;
        int index = 0;
        for (int i = 0; i < kills.size(); i++) {
            KillMarks.Kill k = kills.get(i);
            if (next && k.ns > now && pick == null) {
                pick = k;
                index = i;
            }
            if (!next && k.ns < now) {
                pick = k;
                index = i;
            }
        }
        if (pick != null) {
            r.seekRel(Math.max(0, pick.ns - 3_000_000_000L));
            say("Kill " + (index + 1) + " of " + kills.size() + ": " + pick.victim);
        } else {
            say(kills.isEmpty() ? "No kills in this replay" : next ? "No more kills ahead" : "No kills before this");
        }
    }

    // ---- the camera path ----

    /** F and the Free camera button: the free camera on or off; either way the camera stops following the path. */
    void toggleFree(Replay r) {
        if (r.pathOn()) {
            r.setPathOn(false);
        }
        Freecam.toggle();
    }

    /** N: the camera as it is now becomes a keyframe at this moment. */
    void addPathKey(Replay r) {
        CameraPath.Key k = r.addPathKey();
        if (k == null) {
            say("No camera to take a keyframe from");
            return;
        }
        int n = r.cameraPath().size();
        say("Keyframe at " + precise(r.nsAtTicks(k.t)) + " (" + n + (n == 1 ? " keyframe: add one more for a path)" : " keyframes)"));
    }

    /** M: the keyframe nearest to this moment goes; Shift+M: all of them. */
    void removePathKey(Replay r, boolean all) {
        CameraPath p = r.cameraPath();
        if (p.size() == 0) {
            say("No keyframes yet: N adds one");
            return;
        }
        if (all) {
            r.clearPath();
            say("Keyframes cleared");
            return;
        }
        r.removePathKey(r.ticksNow(), Double.MAX_VALUE);
        say("Keyframe removed (" + p.size() + " left)");
    }

    /** P: the camera follows the path, or flies free again from where the path had it. */
    void togglePath(Replay r) {
        if (!r.pathOn() && r.cameraPath().size() < 2) {
            say("The path needs two keyframes: move the free camera, press N, then again");
            return;
        }
        r.setPathOn(!r.pathOn());
        say(r.pathOn() ? "Following the camera path (P: free camera again)" : "Free camera again, where the path had it");
    }

    /** A right click on a keyframe mark over the timeline removes it; true when it did. */
    boolean rightClickKey(int x, int y) {
        Replay r = Replay.active;
        if (r == null || !r.isPreview() || overlay() || !Freecam.cursorFree() || appear < 0.5f || tw <= 0) {
            return false;
        }
        layout();
        mx = unitsX(x);
        my = unitsY(y);
        if (!inside(mx, my, tx - 8, ty - 12, tw + 16, 30)) {
            return false;
        }
        CameraPath p = r.cameraPath();
        int best = -1;
        float bestD = 8;
        for (int i = 0; i < p.size(); i++) {
            long ns = r.nsAtTicks(p.keys.get(i).t);
            if (ns < viewStart || ns > viewStart + viewLen) {
                continue;
            }
            float d = Math.abs(mx - toX(ns));
            if (d <= bestD) {
                best = i;
                bestD = d;
            }
        }
        if (best < 0) {
            return false;
        }
        r.removePathKey(p.keys.get(best).t, 0);
        say("Keyframe removed (" + p.size() + " left)");
        return true;
    }

    /** True while the viewer's bar shows for this replay (the camera path is drawn in the world then). */
    static boolean shown(Replay r) {
        return r != null && stateFor == r && appear > 0;
    }

    private void setSpeed(Replay r, double s) {
        speed = s;
        speedOwner = r;
    }


    // ---- the replay menu and the tour, drawn over the viewer ----

    /** The replay menu (Esc or Render): a card over the viewer, kept while the viewer re-joins the recording. */
    static boolean menuOpen;
    /** The tour's step, -1 when it is not shown. */
    static int tour = -1;
    /** Whether the replay was playing when the menu or the tour opened (it is held meanwhile and plays again after). */
    private static boolean resumeAfter;
    private List<Hit> overlayHits = new ArrayList<Hit>();
    /** True while the menu or the tour draws, so only their own parts light up under the pointer. */
    private boolean inOverlay;
    /** Parts of the bar, last drawn ({x, y, w, h}), for the tour to point at; null when not shown. */
    private float[] rTimeline, rPlay, rSpeed, rFree, rRange, rRender, rHelp;

    /** The tour: what each step points at, its title and its text. */
    private static final String[][] TOUR = {
            {"", "Welcome to replays",
                    "This is a recording of your game. You can watch it from any angle and turn the best part into a video. This tour takes about 30 seconds."},
            {"timeline", "The timeline",
                    "Click or drag anywhere on it to jump to that moment. Green diamonds are your kills. Scroll over it to zoom in."},
            {"play", "Play, pause and skip",
                    "Pause and play with this button or Space. -5 s and +5 s jump back and forward, and so do the arrow keys."},
            {"speed", "Speed",
                    "Slow down to see a close fight frame by frame, or speed through the quiet parts."},
            {"free", "Free camera",
                    "Fly anywhere: move with your walk keys, jump and sneak go up and down. Tab switches between steering and the mouse. Right-click a player to see through their eyes."},
            {"range", "Pick the part for your video",
                    "Go to where the video should start and press In, then to where it should end and press Out. Without them the whole recording is used."},
            {"render", "Make the video",
                    "Press Render (or Esc), choose how it should look and the frame rate, and press Make video. All settings has every option."},
            {"help", "That's it",
                    "Press ? to see this tour again. H lists every key."}};

    static boolean overlay() {
        return menuOpen || tour >= 0;
    }

    /** Holds the replay and frees the pointer as the menu or the tour opens; walk keys held down are let go. */
    private void holdReplay(Replay r) {
        if (!overlay()) {
            resumeAfter = !r.isPaused();
            r.setPaused(true);
        }
        if (Freecam.on() && !Freecam.cursorFree()) {
            Freecam.toggleCursor();
        }
        for (net.minecraft.client.settings.KeyBinding kb : mc.gameSettings.keyBindings) {
            net.minecraft.client.settings.KeyBinding.setKeyBindState(kb.getKeyCode(), false);
        }
    }

    /** Plays the replay again when the last of the menu and the tour closed, if it played before. */
    private void releaseReplay() {
        Replay r = Replay.active;
        if (!overlay()) {
            if (resumeAfter && r != null) {
                r.setPaused(false);
            }
            resumeAfter = false;
        }
        poke();
    }

    /** The replay menu (make a video, game options, the tour), as Esc and Render open it. */
    void openMenu() {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        holdReplay(r);
        menuPage = 0;
        editing = 0;
        menuOpen = true;
        poke();
    }

    void closeMenu() {
        commitEdit();
        menuOpen = false;
        releaseReplay();
    }

    void startTour() {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        holdReplay(r);
        menuOpen = false;
        tour = 0;
        if (!SubFrameMod.replayTourSeen) {
            SubFrameMod.replayTourSeen = true;
            SubFrameMod.saveConfig();
        }
    }

    void endTour() {
        tour = -1;
        releaseReplay();
    }

    private void nextStep() {
        if (tour >= TOUR.length - 1) {
            endTour();
        } else {
            tour++;
        }
    }

    /** A key while the menu or the tour shows: they take every key. False when neither shows. */
    boolean overlayKey(char typed, int keyCode) {
        if (menuOpen && editing != 0) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitEdit();
            } else if (keyCode == Keyboard.KEY_ESCAPE) {
                editing = 0;
                editText = "";
            } else if (keyCode == Keyboard.KEY_BACK) {
                if (!editText.isEmpty()) {
                    editText = editText.substring(0, editText.length() - 1);
                }
            } else if (editText.length() < 12 && (Character.isDigit(typed) || typed == 'x' || typed == 'X' || typed == '*' || typed == ' ')) {
                editText += typed;
            }
            return true;
        }
        if (tour >= 0) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                endTour();
            } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_RIGHT || keyCode == Keyboard.KEY_SPACE) {
                nextStep();
            } else if (keyCode == Keyboard.KEY_LEFT && tour > 0) {
                tour--;
            }
            return true;
        }
        if (menuOpen) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                if (menuPage != 0) {
                    menuPage = 0;
                } else {
                    closeMenu();
                }
            }
            return true;
        }
        return false;
    }

    private void overlays(Replay r) {
        List<Hit> oh = new ArrayList<Hit>();
        editBox = null;
        inOverlay = true;
        try {
            if (menuOpen) {
                menu(r, oh);
            }
            if (tour >= 0) {
                tourCard(oh);
            }
        } finally {
            inOverlay = false;
        }
        overlayHits = oh;
    }

    private void dim(float x, float y, float w, float h, int argb) {
        if (w > 0 && h > 0) {
            gradient(x, y, w, h, argb, argb);
        }
    }

    /** A pill-shaped choice; returns its width. */
    private float pill(float x, float y, float h, String label, boolean on, List<Hit> out, Act act) {
        float pw = width(label, 12.5f, true) + 22;
        boolean hv = act != null && hover(x, y, pw, h);
        round(x, y, pw, h, 8, on ? th.selected : hv ? fade(th.selected, 0.6f) : th.button);
        outline(x, y, pw, h, 8, on ? 1.5f : 1, on ? th.accent : th.line);
        centred(label, x + pw / 2, y + (h - 12.5f * 1.17f) / 2, 12.5f, true, on || hv ? th.text : th.muted);
        if (act != null) {
            out.add(new Hit(x, y, pw, h, act));
        }
        return pw;
    }

    /** Which page of the replay menu shows: 0 the main one, 1 all settings. */
    static int menuPage;
    /** The box being typed in (0 none, 1 frame rate, 2 size), its text, and where it is (a click elsewhere takes it). */
    private static int editing;
    private static String editText = "";
    private float[] editBox;

    private interface Pick {
        void run(int i);
    }

    /** A row of pills that wraps inside {@code maxW}; returns the height it took. */
    private float pills(float x, float y, float maxW, String[] labels, int selected, boolean enabled, List<Hit> out, Pick pick) {
        float px = x, py = y, h = 28;
        for (int i = 0; i < labels.length; i++) {
            float pw = width(labels[i], 12.5f, true) + 22;
            if (px > x && px + pw > x + maxW) {
                px = x;
                py += h + 6;
            }
            final int n = i;
            if (enabled) {
                pill(px, py, h, labels[i], i == selected, out, () -> pick.run(n));
            } else {
                round(px, py, pw, h, 8, fade(th.button, 0.5f));
                centred(labels[i], px + pw / 2, py + (h - 12.5f * 1.17f) / 2, 12.5f, true, fade(th.muted, 0.5f));
            }
            px += pw + 6;
        }
        return py - y + h;
    }

    private void toggle(float x, float y, String label, boolean on, List<Hit> out, Act act) {
        float w = 36 + 10 + width(label, 13, false);
        boolean hv = hover(x, y, w, 22);
        round(x, y + 1, 36, 20, 10, on ? th.accent : th.off);
        circle(on ? x + 26 : x + 10, y + 11, 7, on ? th.primaryText : th.text);
        text(label, x + 46, y + 3, 13, false, hv ? th.text : mix(th.text, th.muted, 0.3f));
        out.add(new Hit(x, y, w, 22, () -> {
            act.run();
            SubFrameMod.saveConfig();
        }));
    }

    /** A box to type a value in ({@code id} 1 frame rate, 2 size); Enter or a click elsewhere takes it, Esc drops it. */
    private void box(float x, float y, float w, final int id, String shown, String placeholder, List<Hit> out) {
        boolean on = editing == id, hv = hover(x, y, w, 28);
        round(x, y, w, 28, 8, th.button);
        outline(x, y, w, 28, 8, on ? 1.5f : 1, on ? th.accent : hv ? mix(th.line, th.text, 0.3f) : th.line);
        String s = on ? editText : shown;
        if (s.isEmpty() && !on) {
            text(fit(placeholder, 12.5f, false, w - 20), x + 10, y + 7, 12.5f, false, fade(th.muted, 0.8f));
        } else {
            text(fit(s, 12.5f, false, w - 20), x + 10, y + 7, 12.5f, false, on ? th.text : th.muted);
            if (on && System.currentTimeMillis() / 500 % 2 == 0) {
                float caret = x + 10 + width(s, 12.5f, false) + 1;
                gradient(caret, y + 6, 1.5f, 16, th.text, th.text);
            }
        }
        if (on) {
            editBox = new float[] {x, y, w, 28};
        }
        out.add(new Hit(x, y, w, 28, () -> {
            if (editing != id) {
                editing = id;
                editText = "";
            }
        }));
    }

    private void commitEdit() {
        int id = editing;
        String t = editText.trim();
        editing = 0;
        editText = "";
        if (t.isEmpty()) {
            return;
        }
        if (id == 1) {
            int fps = -1;
            try {
                fps = Integer.parseInt(t);
            } catch (NumberFormatException ignored) {
            }
            if (fps < ReplayMenuScreen.MIN_FPS || fps > ReplayMenuScreen.MAX_FPS) {
                say("Not a frame rate: " + t);
                return;
            }
            SubFrameMod.outputFps = SubFrameMod.allowedFps(fps);
            SubFrameMod.saveConfig();
        } else if (id == 2) {
            int[] s = ReplayMenuScreen.parseSize(t);
            if (s == null) {
                say("Not a size: " + t + " (like 2560x1080, up to " + ReplayMenuScreen.MAX_W + "x" + ReplayMenuScreen.MAX_H + ")");
                return;
            }
            SubFrameMod.renderWidth = s[0];
            SubFrameMod.renderHeight = s[1];
            SubFrameMod.saveConfig();
        }
    }

    private static String[] numbers(int[] values) {
        String[] s = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            s[i] = Integer.toString(values[i]);
        }
        return s;
    }

    private static int indexOf(int[] values, int v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == v) {
                return i;
            }
        }
        return -1;
    }

    /** The frame rates offered: 30 / 60 with motion blur (the most it allows), more without. */
    private static int[] frameRates() {
        return SubFrameMod.blend ? SubFrameMod.BLEND_FPS : ReplayMenuScreen.FPS;
    }

    /** Shown with an upright size (PhoneFrame). */
    private static final String PHONE_HINT = "For TikTok, Shorts, Reels: the HUD avoids their buttons";

    private String[] sizeNames() {
        return new String[] {"Window " + mc.displayWidth + "x" + mc.displayHeight, "720p", "1080p", "1440p", "4K", "9:16"};
    }

    private int sizeIndex() {
        for (int i = 0; i < ReplayMenuScreen.SIZES.length; i++) {
            if (SubFrameMod.renderWidth == ReplayMenuScreen.SIZES[i][0] && SubFrameMod.renderHeight == ReplayMenuScreen.SIZES[i][1]) {
                return i;
            }
        }
        return -1;
    }

    private void setSize(int i) {
        SubFrameMod.renderWidth = ReplayMenuScreen.SIZES[i][0];
        SubFrameMod.renderHeight = ReplayMenuScreen.SIZES[i][1];
        SubFrameMod.saveConfig();
    }

    // ---- sound: game, desktop audio and microphone volumes (the viewer's and its videos') ----

    /** The volume the pointer drags (VolumeSlider.GAME / DESKTOP / MIC), or -1. */
    private int volDrag = -1;
    /** A track delete waiting for its second click, and when it was armed. */
    private String armedTrack;
    private long armedTrackAt;

    private void soundRows(Replay r, float x, float y, float w, List<Hit> out) {
        AudioTracks a = AudioTracks.load(r.recordingFile());
        text("Sound", x, y, 12.5f, true, th.muted);
        y += 22;
        for (int which = 0; which < 3; which++) {
            String track = which == VolumeSlider.DESKTOP ? AudioTracks.DESKTOP : which == VolumeSlider.MIC ? AudioTracks.MIC : null;
            volumeRow(r, x, y, w, which, track == null || a != null && a.has(track), track, out);
            y += 30;
        }
    }

    private static float volumeAt(float p) {
        float v = Math.round(Math.max(0f, Math.min(1f, p)) * 40) / 20f;
        return Math.abs(v - 1f) < 0.06f ? 1f : v;
    }

    private void volumeRow(final Replay r, float x, float y, float w, final int which, boolean has, final String track, List<Hit> out) {
        String name = which == VolumeSlider.GAME ? "Game" : which == VolumeSlider.DESKTOP ? "Desktop" : "Mic";
        text(name, x, y + 4, 12.5f, false, has ? th.text : th.muted);
        final float bx = x + 64;
        if (!has) {
            text(fit("not recorded", 12, false, w - 64), bx, y + 4, 12, false, th.muted);
            return;
        }
        // every row's bar the same length: room after it for the value and a Delete
        final float bw = w - 64 - 112;
        float v = VolumeSlider.get(which);
        if (volDrag == which) {
            if (org.lwjgl.input.Mouse.isButtonDown(0)) {
                v = volumeAt((mx - bx) / bw);
                VolumeSlider.set(which, v);
            } else {
                volDrag = -1;
                SubFrameMod.saveConfig();
            }
        }
        float fill = bw * v / 2f;
        round(bx, y + 8, bw, 6, 3, th.off);
        if (fill > 0) {
            round(bx, y + 8, fill, 6, 3, th.accent);
        }
        circle(bx + fill, y + 11, 7, hover(bx - 8, y, bw + 16, 22) || volDrag == which ? 0xFFFFFFFF : th.text);
        text(v <= 0f ? "Off" : Math.round(v * 100) + "%", bx + bw + 12, y + 4, 12, false, th.muted);
        out.add(new Hit(bx - 8, y, bw + 16, 22, () -> {
            volDrag = which;
            VolumeSlider.set(which, volumeAt((mx - bx) / bw));
        }));
        if (track != null) {
            final float dx = x + w - 44;
            boolean armed = track.equals(armedTrack) && System.currentTimeMillis() - armedTrackAt < 4000;
            String label = armed ? "Sure?" : "Delete";
            boolean hv = hover(dx, y, 46, 22);
            text(label, dx, y + 4, 12, false, armed ? 0xFFFF5555 : hv ? th.text : th.muted);
            out.add(new Hit(dx, y, 46, 22, () -> {
                if (track.equals(armedTrack) && System.currentTimeMillis() - armedTrackAt < 4000) {
                    AudioTracks.deleteTrack(r.recordingFile(), track);
                    AudioPlayer.reload();
                    armedTrack = null;
                } else {
                    armedTrack = track;
                    armedTrackAt = System.currentTimeMillis();
                }
            }));
        }
    }

    private void setFps(int fps) {
        SubFrameMod.outputFps = SubFrameMod.allowedFps(fps);
        SubFrameMod.saveConfig();
    }

    private void makeVideo(Replay r) {
        commitEdit();
        menuOpen = false;
        releaseReplay();
        ReplayMenuScreen.renderNow(mc, r, screen);
    }

    private void menu(Replay r, List<Hit> out) {
        dim(0, 0, sw, sh, 0x99000000);
        if (menuPage == 1) {
            allSettings(r, out);
            return;
        }
        int preset = ReplayMenuScreen.currentPreset();
        float w = Math.min(sw - 48, 840), h = preset < 0 ? 556 : 536;
        float x = (sw - w) / 2, y = Math.max(16, (sh - 150 - h) / 2);
        panel(x, y, w, h, th.r);
        text("Replay menu", x + 28, y + 24, 20, true, th.text);
        String name = r.playerName();
        String who = (name == null || name.isEmpty() ? "Replay" : "Replay of " + name) + "  ·  " + clock(total(r));
        text(fit(who, 13, false, w - 56), x + 28, y + 52, 13, false, th.muted);

        // the left side: where to go
        float lx = x + 18, lw = 262, ly = y + 86;
        Object[][] rows = {
                {"Back to the replay", "Esc", (Act) this::closeMenu},
                {"Game options", "Video settings, resource packs, shaders", (Act) () -> mc.displayGuiScreen(new GuiOptions(screen, mc.gameSettings))},
                {"Other mods", "The pause menu, for other mods' settings", (Act) () -> mc.displayGuiScreen(new ReplayPauseMenu())},
                {"How replays work", "A short tour of the controls", (Act) this::startTour},
                {"Close the replay", "Back to your replays", (Act) () -> {
                    menuOpen = false;
                    tour = -1;
                    resumeAfter = false;
                    r.quit();
                }}};
        for (Object[] row : rows) {
            boolean hv = hover(lx, ly, lw, 56);
            if (hv) {
                round(lx, ly, lw, 56, th.rs, th.selected);
            }
            text((String) row[0], lx + 14, ly + 10, 14.5f, true, th.text);
            text(fit((String) row[1], 12, false, lw - 28), lx + 14, ly + 32, 12, false, th.muted);
            out.add(new Hit(lx, ly, lw, 56, (Act) row[2]));
            ly += 62;
        }
        soundRows(r, lx + 14, ly + 6, lw - 28, out);
        dim(x + 296, y + 86, 1, h - 112, th.line);

        // the right side: make a video
        float cx = x + 320, cw = x + w - 28 - cx, cy = y + 86;
        text("Make a video", cx, cy, 16, true, th.text);
        cy += 28;
        String part = r.rangeActive()
                ? "Part: " + precise(r.inNs()) + " to " + precise(r.outNs()) + String.format(Locale.ROOT, " (%.1f s)", (r.outNs() - r.inNs()) / 1e9)
                : "Part: the whole recording (" + clock(total(r)) + ")";
        text(fit(part, 13, false, cw), cx, cy, 13, false, th.text);
        cy += 19;
        text(fit(r.rangeActive() ? "Change it with In and Out on the bar, or X to use the whole recording."
                : "To make a shorter video, pick a part with In and Out on the bar.", 12, false, cw), cx, cy, 12, false, th.muted);
        cy += 30;

        text("Look", cx, cy, 12.5f, true, th.muted);
        cy += 20;
        String[][] looks = {
                {"Smooth", "Light, even motion blur.", "Good for most clips."},
                {"Cinematic", "Long, film-like blur.", "For flowing shots."},
                {"Raw frames", "No blur, any frame rate.", "For editing it yourself."}};
        float gap = 10, cardW = (cw - 2 * gap) / 3, cardH = 72;
        for (int i = 0; i < looks.length; i++) {
            float bx = cx + i * (cardW + gap);
            boolean on = preset == i, hv = hover(bx, cy, cardW, cardH);
            round(bx, cy, cardW, cardH, th.rs, on ? th.selected : hv ? fade(th.selected, 0.6f) : th.button);
            outline(bx, cy, cardW, cardH, th.rs, on ? 1.5f : 1, on ? th.accent : th.line);
            text(looks[i][0], bx + 12, cy + 10, 14, true, th.text);
            text(fit(looks[i][1], 11.5f, false, cardW - 24), bx + 12, cy + 33, 11.5f, false, th.muted);
            text(fit(looks[i][2], 11.5f, false, cardW - 24), bx + 12, cy + 49, 11.5f, false, th.muted);
            final int pick = i;
            out.add(new Hit(bx, cy, cardW, cardH, () -> ReplayMenuScreen.pickPreset(pick)));
        }
        cy += cardH + 14;
        if (preset < 0) {
            text(fit("Your own settings from All settings are used.", 11.5f, false, cw), cx, cy, 11.5f, false, th.muted);
            cy += 20;
        }

        // the frame rate: 30 or 60 with blur, more without
        text("Frame rate", cx, cy + 7, 12.5f, true, th.muted);
        int[] rates = frameRates();
        float fx = cx + 90;
        float used = pills(fx, cy, cw - 90, numbers(rates), indexOf(rates, SubFrameMod.outputFps), true, out, i -> setFps(rates[i]));
        if (indexOf(rates, SubFrameMod.outputFps) < 0) {
            // a typed frame rate (All settings) shows as its own pill
            float px = fx;
            for (String s : numbers(rates)) {
                px += width(s, 12.5f, true) + 22 + 6;
            }
            pill(px, cy, 28, Integer.toString(SubFrameMod.outputFps), true, out, null);
        }
        text("fps", fx + 6 + pillsWidth(numbers(rates)) + (indexOf(rates, SubFrameMod.outputFps) < 0
                ? width(Integer.toString(SubFrameMod.outputFps), 12.5f, true) + 28 : 0), cy + 7, 12.5f, false, th.muted);
        cy += used + 16;

        text("Size", cx, cy, 12.5f, true, th.muted);
        cy += 20;
        String[] sizes = sizeNames();
        int si = sizeIndex();
        float px = cx;
        for (int i = 0; i < sizes.length; i++) {
            final int n = i;
            px += pill(px, cy, 30, sizes[i], si == i, out, () -> setSize(n)) + 6;
        }
        if (si < 0) {
            pill(px, cy, 30, SubFrameMod.renderWidth + "x" + SubFrameMod.renderHeight, true, out, null);
        }
        cy += 30 + 16;
        if (PhoneFrame.upright(SubFrameMod.renderWidth, SubFrameMod.renderHeight) && PhoneFrame.enabled()) {
            text(fit(PHONE_HINT, 11.5f, false, x + w - 28 - cx), cx, cy - 8, 11.5f, false, th.muted);
            cy += 14;
        }

        // Discord: a switch, and the limit when it is on
        toggle(cx, cy, "Small enough to send on Discord", SubFrameMod.discord, out, () -> SubFrameMod.discord = !SubFrameMod.discord);
        if (SubFrameMod.discord) {
            float hx = cx + 46 + width("Small enough to send on Discord", 13, false) + 12;
            text(fit("10 MB without Nitro", 11.5f, false, x + w - 28 - hx), hx, cy + 4, 11.5f, false, th.muted);
        }
        cy += 30;
        if (SubFrameMod.discord) {
            text("At most", cx, cy + 6, 12, false, th.muted);
            px = cx + width("At most", 12, false) + 12;
            for (final int mb : SubFrameMod.DISCORD_SIZES) {
                px += pill(px, cy, 26, mb + " MB", SubFrameMod.discordMb == mb, out, () -> {
                    SubFrameMod.discordMb = mb;
                    SubFrameMod.saveConfig();
                }) + 6;
            }
        }

        // the buttons
        float by = y + h - 24 - 40;
        boolean hv = hover(cx, by, 170, 40);
        button(cx, by, 170, 40, "Make video", true, hv);
        out.add(new Hit(cx, by, 170, 40, () -> makeVideo(r)));
        hv = hover(cx + 180, by, 130, 40);
        button(cx + 180, by, 130, 40, "All settings", false, hv);
        out.add(new Hit(cx + 180, by, 130, 40, () -> menuPage = 1));
        java.io.File file = r.file();
        if (file != null) {
            // the end of the folder's path is the part that says which folder
            String path = SubFrameMod.videoDirFor(file).getAbsolutePath();
            float room = x + w - 28 - (cx + 322);
            String where = "Saved in " + path;
            for (int cut = 1; cut < path.length() && width(where, 11.5f, false) > room; cut++) {
                where = "Saved in ..." + path.substring(cut);
            }
            text(where, cx + 322, by + 13, 11.5f, false, th.muted);
        }
    }

    private float pillsWidth(String[] labels) {
        float w = 0;
        for (String s : labels) {
            w += width(s, 12.5f, true) + 22 + 6;
        }
        return w;
    }

    /** A setting's name with its help beside it; returns where its controls go. */
    private float label(float x, float y, float w, String name, String help) {
        text(name, x, y, 13.5f, true, th.text);
        if (help != null) {
            float nw = width(name, 13.5f, true);
            text(fit(help, 11.5f, false, w - nw - 12), x + nw + 12, y + 2, 11.5f, false, th.muted);
        }
        return y + 22;
    }

    /** All settings: every render setting, in two columns, saved as soon as it changes. */
    private void allSettings(Replay r, List<Hit> out) {
        float w = Math.min(sw - 48, 1000), h = 566;
        float x = (sw - w) / 2, y = Math.max(12, (sh - 150 - h) / 2);
        panel(x, y, w, h, th.r);
        text("All settings", x + 28, y + 24, 20, true, th.text);
        text("Every setting for the video. Changes are kept at once.", x + 28, y + 52, 13, false, th.muted);
        float bx = x + w - 28 - 150;
        boolean hv = hover(bx, y + 22, 150, 38);
        button(bx, y + 22, 150, 38, "Make video", true, hv);
        out.add(new Hit(bx, y + 22, 150, 38, () -> makeVideo(r)));
        bx -= 98;
        hv = hover(bx, y + 22, 90, 38);
        button(bx, y + 22, 90, 38, "Back", false, hv);
        out.add(new Hit(bx, y + 22, 90, 38, () -> {
            commitEdit();
            menuPage = 0;
        }));

        float colW = (w - 56 - 40) / 2, lx = x + 28, rx = lx + colW + 40;
        dim(lx + colW + 20, y + 86, 1, h - 106, th.line);
        boolean blur = SubFrameMod.blend;

        // left: the video file
        float ly = y + 86;
        text("Video file", lx, ly, 15, true, th.text);
        ly += 28;
        ly = label(lx, ly, colW, "Frame rate", blur ? "30 or 60 with motion blur on" : "Frames per second of the video");
        int[] rates = frameRates();
        float used = pills(lx, ly, colW - 104, numbers(rates), indexOf(rates, SubFrameMod.outputFps), true, out, i -> setFps(rates[i]));
        if (!blur) {
            box(lx + colW - 96, ly, 96, 1, indexOf(rates, SubFrameMod.outputFps) < 0 ? Integer.toString(SubFrameMod.outputFps) : "", "Other", out);
        }
        ly += used + 14;
        ly = label(lx, ly, colW, "Size", PhoneFrame.upright(SubFrameMod.renderWidth, SubFrameMod.renderHeight) && PhoneFrame.enabled()
                ? PHONE_HINT : "The window's, or a fixed one");
        int si = sizeIndex();
        used = pills(lx, ly, colW - 134, sizeNames(), si, true, out, this::setSize);
        box(lx + colW - 126, ly, 126, 2, si < 0 ? SubFrameMod.renderWidth + "x" + SubFrameMod.renderHeight : "", "e.g. 2560x1080", out);
        ly += used + 14;
        ly = label(lx, ly, colW, "Render scale", SubFrameMod.renderScale > 1
                ? "Drawn " + SubFrameMod.renderScale + "x bigger, then shrunk: smoother edges, slower render" : "Draw each frame bigger, then shrink it (anti-aliasing)");
        used = pills(lx, ly, colW, new String[] {"1x", "2x", "3x", "4x"}, SubFrameMod.renderScale - 1, true, out, i -> {
            SubFrameMod.renderScale = i + 1;
            SubFrameMod.saveConfig();
        });
        ly += used + 14;
        ly = label(lx, ly, colW, "Save as", SubFrameMod.outputPng ? "One PNG picture per frame, in a folder" : "One video file");
        used = pills(lx, ly, colW, new String[] {"Video", "PNG pictures"}, SubFrameMod.outputPng ? 1 : 0, true, out, i -> {
            SubFrameMod.outputPng = i == 1;
            SubFrameMod.saveConfig();
        });
        ly += used + 14;
        boolean video = !SubFrameMod.outputPng;
        ly = label(lx, ly, colW, "Encoder", "Auto: the graphics card when it can, else the processor");
        String[] modes = {"auto", "cpu", "gpu"};
        int mode = Math.max(0, java.util.Arrays.asList(modes).indexOf(SubFrameMod.encoderMode));
        used = pills(lx, ly, colW, new String[] {"Auto", "CPU", "GPU"}, mode, video, out, i -> {
            SubFrameMod.encoderMode = modes[i];
            SubFrameMod.saveConfig();
        });
        ly += used + 14;
        ly = label(lx, ly, colW, "Quality", SubFrameMod.hevcLossless ? "Every pixel kept (NVIDIA): best for editing, very big files"
                : "Looks the same, about 4x smaller files");
        used = pills(lx, ly, colW, new String[] {"Lossless", "Smaller files"}, SubFrameMod.hevcLossless ? 0 : 1, video, out, i -> {
            SubFrameMod.hevcLossless = i == 0;
            SubFrameMod.saveConfig();
        });
        ly += used + 16;
        toggle(lx, ly, "Small enough to send on Discord", SubFrameMod.discord, out, () -> SubFrameMod.discord = !SubFrameMod.discord);
        ly += 30;
        if (SubFrameMod.discord) {
            String[] mbs = new String[SubFrameMod.DISCORD_SIZES.length];
            for (int i = 0; i < mbs.length; i++) {
                mbs[i] = SubFrameMod.DISCORD_SIZES[i] + " MB";
            }
            pills(lx, ly, colW, mbs, indexOf(SubFrameMod.DISCORD_SIZES, SubFrameMod.discordMb), blur, out, i -> {
                SubFrameMod.discordMb = SubFrameMod.DISCORD_SIZES[i];
                SubFrameMod.saveConfig();
            });
        }

        // right: the motion blur and what the video shows
        float ry = y + 86;
        text("Motion blur", rx, ry, 15, true, th.text);
        ry += 28;
        ry = label(rx, ry, colW, "Motion blur", blur ? "Each frame mixes several moments" : "Plain frames, no blur");
        used = pills(rx, ry, colW, new String[] {"On", "Off (raw frames)"}, blur ? 0 : 1, true, out, i -> {
            SubFrameMod.blend = i == 0;
            SubFrameMod.outputFps = SubFrameMod.allowedFps(SubFrameMod.outputFps); // blur on: 30 or 60 only
            SubFrameMod.saveConfig();
        });
        ry += used + 14;
        ry = label(rx, ry, colW, "Subframes", "Moments in each frame: more is smoother and slower");
        int[] subs = ReplayMenuScreen.SUBFRAMES;
        used = pills(rx, ry, colW, numbers(subs), indexOf(subs, SubFrameMod.subframes), blur, out, i -> {
            SubFrameMod.subframes = subs[i];
            SubFrameMod.saveConfig();
        });
        ry += used + 14;
        ry = label(rx, ry, colW, "Blur length", "In frames: 0.5 film, 1 smooth, 2 heavy");
        double[] lengths = ReplayMenuScreen.INTENSITIES;
        String[] lengthNames = new String[lengths.length];
        int li = -1;
        for (int i = 0; i < lengths.length; i++) {
            lengthNames[i] = ReplayMenuScreen.intensityText(lengths[i]);
            if (Math.abs(lengths[i] - SubFrameMod.shutter) < 1e-6) {
                li = i;
            }
        }
        used = pills(rx, ry, colW, lengthNames, li, blur, out, i -> {
            SubFrameMod.shutter = lengths[i];
            SubFrameMod.saveConfig();
        });
        ry += used + 14;
        String style = BlendPlan.normalizeName(SubFrameMod.weighting);
        ry = label(rx, ry, colW, "Blur style", blur ? ReplayMenuScreen.weightingHint(style) : null);
        String[] styles = BlendPlan.WEIGHTINGS;
        String[] styleNames = new String[styles.length];
        int st = -1;
        for (int i = 0; i < styles.length; i++) {
            styleNames[i] = ReplayMenuScreen.shapeName(styles[i]);
            if (styles[i].equals(style)) {
                st = i;
            }
        }
        used = pills(rx, ry, colW, styleNames, st, blur, out, i -> {
            SubFrameMod.weighting = styles[i];
            SubFrameMod.saveConfig();
        });
        ry += used + 20;
        text("In the video", rx, ry, 15, true, th.text);
        ry += 28;
        toggle(rx, ry, "Show chests and inventories the player opened", SubFrameMod.showContainers, out,
                () -> SubFrameMod.showContainers = !SubFrameMod.showContainers);
        ry += 30;
        toggle(rx, ry, "Draw the crosshair", SubFrameMod.crosshairOverlay, out,
                () -> SubFrameMod.crosshairOverlay = !SubFrameMod.crosshairOverlay);
    }

    private float[] tourTarget(String which) {
        switch (which) {
            case "timeline": return rTimeline;
            case "play": return rPlay;
            case "speed": return rSpeed;
            case "free": return rFree;
            case "range": return rRange;
            case "render": return rRender;
            case "help": return rHelp;
            default: return null;
        }
    }

    private List<String> wrap(String s, float size, float max) {
        List<String> lines = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String longer = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && width(longer, size, false) > max) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line.setLength(0);
                line.append(longer);
            }
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    /** One step of the tour: the screen dimmed except the part it is about, and a card beside that part. */
    private void tourCard(List<Hit> out) {
        if (tour >= TOUR.length) {
            endTour();
            return;
        }
        String[] step = TOUR[tour];
        float[] t = tourTarget(step[0]);
        int shade = 0xA8000000;
        float ax = 0, ay = 0, aw = 0, ah = 0;
        if (t == null) {
            dim(0, 0, sw, sh, shade);
        } else {
            float p = 8;
            ax = t[0] - p;
            ay = t[1] - p;
            aw = t[2] + 2 * p;
            ah = t[3] + 2 * p;
            dim(0, 0, sw, ay, shade);
            dim(0, ay + ah, sw, sh - ay - ah, shade);
            dim(0, ay, ax, ah, shade);
            dim(ax + aw, ay, sw - ax - aw, ah, shade);
            outline(ax, ay, aw, ah, 10, 2, th.accent);
        }
        float cw = t == null ? 460 : 390;
        List<String> lines = wrap(step[2], 13.5f, cw - 48);
        float ch = 22 + 20 + 32 + lines.size() * 20 + 16 + 34 + 22;
        float cx, cy;
        boolean above = true;
        if (t == null) {
            cx = (sw - cw) / 2;
            cy = Math.max(16, (sh - 150 - ch) / 2);
        } else {
            cx = Math.max(16, Math.min(sw - cw - 16, t[0] + t[2] / 2 - cw / 2));
            cy = ay - 14 - ch;
            if (cy < 16) {
                cy = ay + ah + 14;
                above = false;
            }
        }
        panel(cx, cy, cw, ch, th.r);
        if (t != null) {
            // a small arrow from the card to the part
            float tipX = Math.max(cx + 24, Math.min(cx + cw - 24, t[0] + t[2] / 2));
            if (above) {
                triangle(tipX - 9, cy + ch - 0.5f, tipX + 9, cy + ch - 0.5f, tipX, cy + ch + 9, th.panel | 0xFF000000);
            } else {
                triangle(tipX, cy - 9, tipX + 9, cy + 0.5f, tipX - 9, cy + 0.5f, th.panel | 0xFF000000);
            }
        }
        float yy = cy + 22;
        text("Step " + (tour + 1) + " of " + TOUR.length, cx + 24, yy, 12, false, th.muted);
        yy += 20;
        text(step[1], cx + 24, yy, 18, true, th.text);
        yy += 32;
        for (String line : lines) {
            text(line, cx + 24, yy, 13.5f, false, mix(th.text, th.muted, 0.3f));
            yy += 20;
        }
        yy += 16;
        boolean last = tour == TOUR.length - 1;
        float bw = 96, bh = 34, bx = cx + cw - 24 - bw;
        boolean hv = hover(bx, yy, bw, bh);
        button(bx, yy, bw, bh, last ? "Done" : tour == 0 ? "Start" : "Next", true, hv);
        out.add(new Hit(bx, yy, bw, bh, this::nextStep));
        if (tour > 0) {
            bx -= bw + 8;
            hv = hover(bx, yy, bw, bh);
            button(bx, yy, bw, bh, "Back", false, hv);
            out.add(new Hit(bx, yy, bw, bh, () -> tour = Math.max(0, tour - 1)));
        }
        if (!last) {
            String skip = tour == 0 ? "No thanks" : "Skip tour";
            float skw = width(skip, 13, false);
            hv = hover(cx + 24, yy, skw, bh);
            text(skip, cx + 24, yy + 9, 13, false, hv ? th.text : th.muted);
            out.add(new Hit(cx + 24, yy, skw, bh, this::endTour));
        }
    }

    // ---- drawing ----

    void draw(FontRenderer font, int mouseX, int mouseY) {
        pollCut();
        Replay r = Replay.active;
        if (r == null || !r.isPreview()) {
            return;
        }
        this.font = font;
        if (stateFor != r) {
            stateFor = r;
            appear = 0;
            viewLen = -1;
            viewStart = 0;
            message = null;
            // shown for a moment as the replay starts
            lastKey = System.nanoTime();
            menuOpen = false;
            tour = -1;
            resumeAfter = false;
            if (!SubFrameMod.replayTourSeen) {
                startTour();
            }
        }
        layout();
        mx = unitsX(mouseX);
        my = unitsY(mouseY);
        long now = System.nanoTime();
        if (Math.abs(mx - lastMx) > 0.5f || Math.abs(my - lastMy) > 0.5f) {
            if (lastMx >= 0) {
                lastMove = now;
            }
            lastMx = mx;
            lastMy = my;
        }
        boolean free = Freecam.cursorFree();
        boolean want = drag != Drag.NONE || overlay() || r.isPaused() || showKeys || now - lastKey < SHOW_NS
                || free && (now - lastMove < SHOW_NS || my > sh - 190);
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        appear = want ? Math.min(1, appear + dt / 0.18f) : Math.max(0, appear - dt / 0.25f);
        if (appear <= 0) {
            hits = new ArrayList<Hit>();
            overlayHits = new ArrayList<Hit>();
            tw = 0;
            return;
        }
        fadeAll = appear;
        boolean lukaText = luka();
        th = lukaText ? lookTheme() : SOLID;
        onyx = false;
        if (lukaText) {
            try {
                onyxBegin.invoke(null);
                onyx = true;
                GlStateManager.scale(matrixFix, matrixFix, 1);
                if (robotoField != null) {
                    robotoWas = robotoField.getBoolean(null);
                    // Roboto unless the Minecraft font was chosen, as idek does
                    if (uiFontField.getInt(null) != 1) {
                        robotoField.setBoolean(null, true);
                    }
                }
            } catch (Throwable t) {
                lukaFailed(t);
            }
        }
        if (!onyx) {
            GlStateManager.pushMatrix();
            GlStateManager.scale(k / gui, k / gui, 1);
            GlStateManager.enableBlend();
        }
        try {
            bar(r, now);
            overlays(r);
        } finally {
            if (onyx) {
                try {
                    if (robotoField != null) {
                        robotoField.setBoolean(null, robotoWas);
                    }
                    onyxEnd.invoke(null);
                } catch (Throwable t) {
                    lukaFailed(t);
                    GlStateManager.popMatrix();
                }
            } else {
                GlStateManager.popMatrix();
            }
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private void bar(Replay r, long now) {
        List<Hit> h2 = new ArrayList<Hit>();
        float ease = 1 - (1 - appear) * (1 - appear);
        // a soft shade under the bar, so it reads over a bright world
        gradient(0, sh - 190, sw, 190, 0x00000000, 0x90000000);
        float w = Math.min(sw - 64, 1180), h = 118;
        float x = (sw - w) / 2, y = sh - h - 24 + (1 - ease) * 16;
        panel(x, y, w, h, th.r);

        // the top line: whose replay, its state, the keys
        String name = r.playerName();
        String who = name == null || name.isEmpty() ? "Replay" : "Replay of " + name;
        float whoW = text(who, x + 22, y + 14, 14, true, th.text);
        String keys = "Space play   Left/Right 5 s   I/O video part   C save clip   J/K kills   F free camera   N/P camera path   Esc menu   H all keys   ? tour";
        String keysFit = fit(keys, 12.5f, false, w * 0.5f);
        float keysW = width(keysFit, 12.5f, false);
        text(keysFit, x + w - 22 - keysW, y + 15.5f, 12.5f, false, th.muted);
        StringBuilder state = new StringBuilder();
        if (r.isPaused()) {
            state.append("Paused");
        }
        append(state, r.rangeActive() ? "Render " + precise(r.inNs()) + " - " + precise(r.outNs())
                + String.format(Locale.ROOT, " (%.1f s)", (r.outNs() - r.inNs()) / 1e9) : "Render: whole recording");
        if (r.isLooping()) {
            append(state, "looping");
        }
        int pathKeys = r.cameraPath().size();
        if (r.pathOn()) {
            append(state, "Following the camera path (" + pathKeys + " keyframes)");
        } else {
            if (Freecam.on()) {
                append(state, Freecam.describe() + (Freecam.cursorFree() ? " (Tab: steer)" : " (Tab: mouse, right click a player: their view)"));
            }
            if (pathKeys > 0) {
                append(state, pathKeys + (pathKeys == 1 ? " keyframe" : " keyframes"));
            }
        }
        fitView(r);
        if (zoomed(r)) {
            append(state, "Zoom " + clock(viewStart) + " - " + clock(viewStart + viewLen));
        }
        float stateX = x + 34 + whoW;
        text(fit(state.toString(), 13, false, x + w - 22 - keysW - 18 - stateX), stateX, y + 15, 13, false, th.muted);

        // the timeline
        tx = x + 22;
        ty = y + 46;
        tw = w - 44;
        long pos = drag == Drag.SEEK ? dragNs : r.posNs();
        if (drag == Drag.NONE && !r.isPaused() && zoomed(r)) {
            // keep the playhead in view while playing
            if (pos > viewStart + viewLen - viewLen / 20 || pos < viewStart) {
                viewStart = Math.max(0, Math.min(total(r) - viewLen, pos - viewLen / 10));
            }
        }
        boolean hoverTrack = hover(tx - 6, ty - 12, tw + 12, 30);
        round(tx, ty, tw, 6, 3, th.off);
        long in = drag == Drag.IN ? dragNs : r.inNs();
        long out = drag == Drag.OUT ? dragNs : r.outNs();
        boolean sel = r.rangeActive() || drag == Drag.IN || drag == Drag.OUT;
        float px = clampX(toX(pos));
        if (px > tx) {
            round(tx, ty, px - tx, 6, 3, th.accent);
        }
        if (sel) {
            // the part to render: a band over the track between its two ends
            float ix = clampX(toX(in)), ox = clampX(toX(out));
            if (ox > ix) {
                round(ix, ty - 4, ox - ix, 14, 5, fade(th.accent, 0.16f));
                outline(ix, ty - 4, ox - ix, 14, 5, 1, fade(th.accent, 0.45f));
            }
            for (float ex : new float[] {ix, ox}) {
                boolean grab = drag == Drag.NONE && hoverTrack && Math.abs(mx - ex) <= 6;
                round(ex - 2, ty - 8, 4, 22, 2, grab || drag == Drag.IN && ex == ix || drag == Drag.OUT && ex == ox ? 0xFFFFFFFF : mix(th.accent, th.muted, 0.25f));
            }
        }
        // camera path keyframes: small yellow diamonds over the track (a right click on one removes it)
        for (CameraPath.Key key : r.cameraPath().keys) {
            long kns = r.nsAtTicks(key.t);
            if (kns < viewStart || kns > viewStart + viewLen) {
                continue;
            }
            float kx = toX(kns);
            float d = hoverTrack && Math.abs(mx - kx) <= 6 ? 6.5f : 5;
            triangle(kx, ty + 3 - d, kx + d, ty + 3, kx - d, ty + 3, PATH_KEY);
            triangle(kx, ty + 3 + d, kx - d, ty + 3, kx + d, ty + 3, PATH_KEY);
        }
        // kills: small diamonds over the track
        KillMarks.Kill hovered = null;
        for (KillMarks.Kill kill : r.kills()) {
            if (kill.ns < viewStart || kill.ns > viewStart + viewLen) {
                continue;
            }
            float kx = toX(kill.ns);
            boolean on = hovered == null && hoverTrack && Math.abs(mx - kx) <= 6;
            if (on) {
                hovered = kill;
            }
            float d = on ? 7.5f : 6;
            triangle(kx, ty + 3 - d, kx + d, ty + 3, kx - d, ty + 3, KILL);
            triangle(kx, ty + 3 + d, kx - d, ty + 3, kx + d, ty + 3, KILL);
        }
        circle(px, ty + 3, hoverTrack && hovered == null || drag == Drag.SEEK ? 9 : 7, 0xFFFFFFFF);
        if (!th.glass) {
            ring(px, ty + 3, hoverTrack && hovered == null || drag == Drag.SEEK ? 9 : 7, 1, 0x40000000);
        }
        h2.add(new Hit(tx - 6, ty - 12, tw + 12, 30, TRACK));
        rTimeline = new float[] {tx - 6, ty - 12, tw + 12, 30};
        // the time under the pointer (or the kill there) in a tip over the track
        if (hoverTrack || drag != Drag.NONE) {
            long t = drag != Drag.NONE ? dragNs : hovered != null ? hovered.ns : toNs(r, mx);
            String label = hovered != null ? "Kill: " + hovered.victim + "  " + clock(t) : zoomed(r) ? precise(t) : clock(t);
            float lw = width(label, 12.5f, true) + 16;
            float bx = Math.max(x + 6, Math.min(x + w - lw - 6, clampX(toX(t)) - lw / 2));
            round(bx, ty - 34, lw, 22, 6, th.tip());
            centred(label, bx + lw / 2, ty - 30.5f, 12.5f, true, hovered != null ? KILL : th.text);
        }

        // the controls' row: from the right first, so the left side knows where to stop
        float ry = y + 68;
        List<Object[]> right = new ArrayList<Object[]>();
        right.add(new Object[] {"?", 36f, false, tour >= 0, (Act) this::startTour});
        right.add(new Object[] {"Leave", 74f, false, false, (Act) r::quit});
        right.add(new Object[] {"Render", 84f, true, false, (Act) this::openMenu});
        if (r.rangeActive()) {
            right.add(new Object[] {"Clear", 64f, false, false, (Act) () -> clearRange(r)});
            right.add(new Object[] {"Loop", 64f, false, r.isLooping(), (Act) () -> toggleLoop(r)});
            right.add(new Object[] {"Save clip", 96f, false, cutting, (Act) () -> saveCut(r)});
        }
        right.add(new Object[] {"Out", 58f, false, false, (Act) () -> setOut(r)});
        right.add(new Object[] {"In", 52f, false, false, (Act) () -> setIn(r)});
        right.add(new Object[] {"Free camera", 112f, false, Freecam.on() && !r.pathOn(), (Act) () -> toggleFree(r)});
        float rx = x + w - 22;
        for (Object[] b : right) {
            rx -= (Float) b[1] + 8;
        }
        float rightStart = rx + 8;

        // play / pause: a round button
        float pcx = x + 44, pcy = ry + 20;
        boolean playHover = hover(pcx - 20, pcy - 20, 40, 40);
        circle(pcx, pcy, 20, playHover ? mix(th.primary, th.primaryText, 0.1f) : th.primary);
        if (r.isPaused()) {
            triangle(pcx - 5, pcy - 8, pcx - 5, pcy + 8, pcx + 8, pcy, th.primaryText);
        } else {
            round(pcx - 7, pcy - 8, 5, 16, 1.5f, th.primaryText);
            round(pcx + 2, pcy - 8, 5, 16, 1.5f, th.primaryText);
        }
        h2.add(new Hit(pcx - 20, pcy - 20, 40, 40, () -> {
            r.togglePause();
            poke();
        }));
        // back and forward five seconds
        float bx = pcx + 32;
        for (final long stepNs : new long[] {-5_000_000_000L, 5_000_000_000L}) {
            boolean hv = hover(bx, ry + 4, 56, 32);
            button(bx, ry + 4, 56, 32, stepNs < 0 ? "-5 s" : "+5 s", false, hv);
            h2.add(new Hit(bx, ry + 4, 56, 32, () -> step(r, stepNs)));
            bx += 62;
        }
        String time = clock(pos) + " / " + clock(total(r));
        text(time, bx + 8, ry + 11, 15, true, th.text);
        bx += 8 + Math.max(width(time, 15, true), width("00:00 / 00:00", 15, true)) + 18;
        rPlay = new float[] {pcx - 20, ry, bx - 18 - (pcx - 20), 40};
        rSpeed = null;
        float speedX = bx;
        // the speed
        double current = speedFor(r);
        float pillsW = 0;
        for (double s : SPEEDS) {
            pillsW += width(speedLabel(s), 12.5f, true) + 16 + 4;
        }
        float labelW = width("Speed", 12.5f, false) + 10;
        boolean withLabel = bx + labelW + pillsW <= rightStart - 12;
        if (withLabel || bx + pillsW <= rightStart - 12) {
            if (withLabel) {
                text("Speed", bx, ry + 12, 12.5f, false, th.muted);
                bx += labelW;
            }
            for (final double s : SPEEDS) {
                String label = speedLabel(s);
                float pw = width(label, 12.5f, true) + 16;
                boolean on = Math.abs(current - s) < 1e-3;
                boolean hv = hover(bx, ry + 6, pw, 28);
                int fill = on ? th.selected : hv ? fade(th.selected, 0.6f) : 0;
                round(bx, ry + 6, pw, 28, 8, fill);
                if (on) {
                    outline(bx, ry + 6, pw, 28, 8, 1, fade(th.accent, 0.7f));
                }
                centred(label, bx + pw / 2, ry + 12.5f, 12.5f, true, on || hv ? th.text : th.muted);
                h2.add(new Hit(bx, ry + 6, pw, 28, () -> {
                    setSpeed(r, s);
                    poke();
                }));
                bx += pw + 4;
            }
            rSpeed = new float[] {speedX - 4, ry + 2, bx - speedX + 4, 36};
        }
        // the right side
        rx = x + w - 22;
        rFree = rRange = rRender = rHelp = null;
        for (Object[] b : right) {
            float bw = (Float) b[1];
            rx -= bw;
            float[] where = {rx, ry + 4, bw, 32};
            String label = (String) b[0];
            if ("Free camera".equals(label)) {
                rFree = where;
            } else if ("Render".equals(label)) {
                rRender = where;
            } else if ("?".equals(label)) {
                rHelp = where;
            } else if ("In".equals(label) || "Out".equals(label)) {
                rRange = rRange == null ? where : new float[] {Math.min(rRange[0], rx), ry + 4,
                        Math.max(rRange[0] + rRange[2], rx + bw) - Math.min(rRange[0], rx), 32};
            }
            boolean hv = hover(rx, ry + 4, bw, 32);
            button(rx, ry + 4, bw, 32, (String) b[0], (Boolean) b[2], hv);
            if ((Boolean) b[3]) {
                outline(rx, ry + 4, bw, 32, th.rs, 1.5f, th.accent);
            }
            final Act act = (Act) b[4];
            h2.add(new Hit(rx, ry + 4, bw, 32, () -> {
                act.run();
                poke();
            }));
            rx -= 8;
        }

        // a message for a few seconds, over the bar
        if (message != null) {
            float age = (now - messageAt) / 1e9f;
            if (age < 4) {
                float a = Math.min(4 - age, 1);
                float mw = width(message, 13.5f, false) + 32;
                round(sw / 2 - mw / 2, y - 50, mw, 36, th.rs, fade(th.tip(), a));
                centred(message, sw / 2, y - 40.5f, 13.5f, false, fade(th.text, a));
            } else {
                message = null;
            }
        }
        if (showKeys) {
            keyList(x + w, message != null ? y - 62 : y - 12);
        }
        hits = h2;
    }

    private float clampX(float v) {
        return Math.max(tx, Math.min(tx + tw, v));
    }

    private static void append(StringBuilder b, String s) {
        if (b.length() > 0) {
            b.append("  \u00b7  ");
        }
        b.append(s);
    }

    private static String speedLabel(double s) {
        return s < 1 ? (s == 0.25 ? "0.25x" : "0.5x") : (int) s + "x";
    }

    /** A key's name for the help ("F5"), or {@code fallback} when it is unbound or a mouse button. */
    private static String keyLabel(int code, String fallback) {
        String name = code > 0 && code < 256 ? Keyboard.getKeyName(code) : null;
        return name == null || name.isEmpty() || "NONE".equals(name) ? fallback : name;
    }

    /** Every viewer key in a panel whose bottom right is at (right, bottom). The keys are fixed, except the view and luka menu keys. */
    private void keyList(float right, float bottom) {
        String view = keyLabel(mc.gameSettings.keyBindTogglePerspective.getKeyCode(), "F5");
        String menu = keyLabel(SubFrameMod.clientMenuKey, "RSHIFT");
        String[][] keys = {
                {"Space", "pause / play"},
                {"Left / Right", "back / forward 5 s (hold Shift: 1 s)"},
                {"Home", "jump to the start"},
                {"R", "play again from the start"},
                {"Click / drag bar", "jump there (wheel: zoom the bar)"},
                {"I / O", "start / end of the part to render"},
                {"X", "clear that part (render everything)"},
                {"L", "loop the part"},
                {"C", "save the part as its own clip, put on the studio timeline"},
                {"J / K", "previous / next kill"},
                {"F", "free camera (move keys, jump / sneak: up / down)"},
                {"Tab", "free camera: mouse for the bar / steer"},
                {"Right click", "free camera: see through a player's eyes"},
                {"Middle click", "free camera: keep looking at that player"},
                {"Ctrl + wheel", "free camera: zoom (a keyframe keeps both)"},
                {"N", "camera path: keyframe here (free camera's place and look)"},
                {"M / Shift+M", "remove the nearest keyframe / all of them"},
                {"Right click mark", "remove that keyframe (yellow marks on the bar)"},
                {"P", "camera follows the path / free again (renders follow it)"},
                {view, "first / third person view"},
                {menu, "luka menu"},
                {"Esc", "replay menu (make a video, options, the tour)"},
                {"H", "hide this list"}};
        float keyW = 0, textW = 0;
        for (String[] k : keys) {
            keyW = Math.max(keyW, width(k[0], 12.5f, true));
            textW = Math.max(textW, width(k[1], 12.5f, false));
        }
        float rowH = 20, pw = 22 + keyW + 18 + textW + 22, ph = 44 + keys.length * rowH + 10;
        float px = Math.max(8, right - pw), py = Math.max(8, bottom - ph);
        panel(px, py, pw, ph, th.r);
        text("Keys", px + 22, py + 16, 14, true, th.text);
        for (int i = 0; i < keys.length; i++) {
            float yy = py + 44 + i * rowH;
            text(keys[i][0], px + 22, yy, 12.5f, true, th.text);
            text(keys[i][1], px + 22 + keyW + 18, yy, 12.5f, false, th.muted);
        }
    }

    // ---- input ----

    /** A press; true when the controls took it. */
    boolean mouseClicked(int x, int y, int button) {
        Replay r = Replay.active;
        if (r != null && r.isPreview() && overlay()) {
            // the menu and the tour take every click
            if (button == 0) {
                layout();
                mx = unitsX(x);
                my = unitsY(y);
                Hit target = null;
                for (int i = overlayHits.size() - 1; i >= 0 && target == null; i--) {
                    Hit h = overlayHits.get(i);
                    if (inside(mx, my, h.x, h.y, h.w, h.h)) {
                        target = h;
                    }
                }
                // a click anywhere but the box being typed in takes what was typed
                if (editing != 0 && (editBox == null || !inside(mx, my, editBox[0], editBox[1], editBox[2], editBox[3]))) {
                    commitEdit();
                }
                if (target != null) {
                    target.act.run();
                }
            }
            return true;
        }
        if (r == null || !r.isPreview() || button != 0 || !Freecam.cursorFree() || appear < 0.5f) {
            return false;
        }
        layout();
        mx = unitsX(x);
        my = unitsY(y);
        lastMove = System.nanoTime();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!inside(mx, my, h.x, h.y, h.w, h.h)) {
                continue;
            }
            if (h.act == TRACK) {
                pressTrack(r);
            } else {
                h.act.run();
            }
            return true;
        }
        return false;
    }

    private void pressTrack(Replay r) {
        fitView(r);
        for (KillMarks.Kill kill : r.kills()) {
            if (kill.ns >= viewStart && kill.ns <= viewStart + viewLen && Math.abs(mx - toX(kill.ns)) <= 6) {
                r.seekRel(Math.max(0, kill.ns - 3_000_000_000L));
                say("Kill: " + kill.victim);
                return;
            }
        }
        if (r.rangeActive() && Math.abs(mx - clampX(toX(r.inNs()))) <= 6) {
            drag = Drag.IN;
            dragNs = r.inNs();
        } else if (r.rangeActive() && Math.abs(mx - clampX(toX(r.outNs()))) <= 6) {
            drag = Drag.OUT;
            dragNs = r.outNs();
        } else {
            drag = Drag.SEEK;
            dragNs = toNs(r, mx);
        }
    }

    void mouseDragged(int x, int y) {
        Replay r = Replay.active;
        if (r == null || drag == Drag.NONE) {
            return;
        }
        layout();
        mx = unitsX(x);
        my = unitsY(y);
        dragNs = toNs(r, mx);
        if (drag == Drag.IN) {
            dragNs = Math.min(dragNs, r.outNs() - MIN_RANGE_NS);
        } else if (drag == Drag.OUT) {
            dragNs = Math.max(dragNs, r.inNs() + MIN_RANGE_NS);
        }
    }

    /** Letting go: the seek (or the range end) happens where the playhead was let go. */
    void mouseReleased() {
        Replay r = Replay.active;
        Drag d = drag;
        drag = Drag.NONE;
        if (r == null || d == Drag.NONE) {
            return;
        }
        if (d == Drag.SEEK) {
            r.seekRel(dragNs);
        } else if (d == Drag.IN) {
            r.setRange(dragNs, r.outNs());
        } else {
            r.setRange(r.inNs(), dragNs);
        }
    }

    /** The wheel zooms the timeline around the pointer, so what is under it stays put. */
    void wheel(int wheel, int guiX) {
        Replay r = Replay.active;
        if (wheel == 0 || r == null || !r.isPreview() || !Freecam.cursorFree() || tw <= 0) {
            return;
        }
        layout();
        lastMove = System.nanoTime();
        fitView(r);
        long anchor = toNs(r, clampX(unitsX(guiX)));
        double f = (anchor - viewStart) / (double) viewLen;
        viewLen = wheel > 0 ? (long) (viewLen * 0.8) : (long) (viewLen * 1.25);
        fitView(r);
        viewStart = anchor - (long) (f * viewLen);
        fitView(r);
    }

    // ---- text ----

    private float text(String s, float x, float y, float size, boolean bold, int argb) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        argb = fade(argb, fadeAll);
        if ((argb >>> 24) < 4) {
            return width(s, size, bold);
        }
        if (onyx && !lukaBroken) {
            try {
                return (Float) onyxText.invoke(null, s, x, y, size, bold, argb);
            } catch (Throwable t) {
                lukaFailed(t);
            }
        }
        float f = pixelScale(size);
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y + size * 0.1f, 0);
        GlStateManager.scale(f, f, 1);
        font.drawString(bold ? "\u00a7l" + s : s, 0, 0, argb);
        GlStateManager.popMatrix();
        GlStateManager.enableBlend();
        return width(s, size, bold);
    }

    private float width(String s, float size, boolean bold) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        if (onyx && !lukaBroken) {
            try {
                return (Float) onyxWidth.invoke(null, s, size, bold);
            } catch (Throwable t) {
                lukaFailed(t);
            }
        }
        return font.getStringWidth(bold ? "\u00a7l" + s : s) * pixelScale(size);
    }

    /** The game's 9-pixel font scaled to {@code size} units, on whole screen pixels. */
    private float pixelScale(float size) {
        return Math.max(1, Math.round(size / 9 * k)) / k;
    }

    private void centred(String s, float cx, float y, float size, boolean bold, int argb) {
        text(s, cx - width(s, size, bold) / 2, y, size, bold, argb);
    }

    private String fit(String s, float size, boolean bold, float max) {
        if (s == null || width(s, size, bold) <= max) {
            return s;
        }
        String cut = s;
        while (cut.length() > 1 && width(cut + "...", size, bold) > max) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut.length() <= 1 ? "" : cut + "...";
    }

    // ---- shapes: soft-edged rounded boxes in plain GL ----

    /** Whether face culling was on before the shapes started (the fills are wound either way, so it is off meanwhile). */
    private boolean cullWas;

    private void shapes(boolean on) {
        if (on) {
            cullWas = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            GlStateManager.disableCull();
            GlStateManager.disableTexture2D();
            GlStateManager.enableBlend();
            GlStateManager.disableAlpha();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
        } else {
            GlStateManager.shadeModel(GL11.GL_FLAT);
            if (cullWas) {
                GlStateManager.enableCull();
            }
            GlStateManager.enableAlpha();
            GlStateManager.enableTexture2D();
            // the vertex colours changed the GL colour behind GlStateManager's back
            GlStateManager.color(0, 0, 0, 0);
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private static void vertex(float x, float y, int argb) {
        GL11.glColor4ub((byte) (argb >> 16), (byte) (argb >> 8), (byte) argb, (byte) (argb >>> 24));
        GL11.glVertex2f(x, y);
    }

    private int steps(float r) {
        return Math.max(1, Math.min(16, (int) Math.ceil(r * k / 1.5f)));
    }

    /** The outline of a rounded box grown by {@code grow} units, clockwise from the top of its right top corner. */
    private static float[] contour(float x, float y, float w, float h, float r, float grow, int steps) {
        float[][] corners = {{x + w - r, y + r, -90}, {x + w - r, y + h - r, 0}, {x + r, y + h - r, 90}, {x + r, y + r, 180}};
        float[] out = new float[4 * (steps + 1) * 2];
        int i = 0;
        for (float[] c : corners) {
            for (int s = 0; s <= steps; s++) {
                double a = Math.toRadians(c[2] + 90.0 * s / steps);
                out[i++] = c[0] + (float) Math.cos(a) * (r + grow);
                out[i++] = c[1] + (float) Math.sin(a) * (r + grow);
            }
        }
        return out;
    }

    /** A band between two outlines of the same number of points. */
    private static void strip(float[] a, float[] b, int ca, int cb) {
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= a.length; i += 2) {
            int j = i % a.length;
            vertex(a[j], a[j + 1], ca);
            vertex(b[j], b[j + 1], cb);
        }
        GL11.glEnd();
    }

    private void round(float x, float y, float w, float h, float r, int argb) {
        argb = fade(argb, fadeAll);
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) {
            return;
        }
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        float px = 1 / k;
        int n = steps(r);
        float[] in = contour(x, y, w, h, r, -px / 2, n);
        float[] out = contour(x, y, w, h, r, px / 2, n);
        shapes(true);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        vertex(x + w / 2, y + h / 2, argb);
        for (int i = 0; i < in.length; i += 2) {
            vertex(in[i], in[i + 1], argb);
        }
        vertex(in[0], in[1], argb);
        GL11.glEnd();
        // a soft edge one screen pixel wide
        strip(in, out, argb, argb & 0xFFFFFF);
        shapes(false);
    }

    private void outline(float x, float y, float w, float h, float r, float t, int argb) {
        argb = fade(argb, fadeAll);
        if ((argb >>> 24) == 0) {
            return;
        }
        t = Math.max(t, 1 / k);
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        int n = steps(r);
        shapes(true);
        strip(contour(x, y, w, h, r, 0, n), contour(x, y, w, h, r, -t, n), argb, argb);
        shapes(false);
    }

    private void circle(float cx, float cy, float r, int argb) {
        round(cx - r, cy - r, 2 * r, 2 * r, r, argb);
    }

    private void ring(float cx, float cy, float r, float t, int argb) {
        outline(cx - r, cy - r, 2 * r, 2 * r, r, t, argb);
    }

    /** A soft shadow around a box, fading out over {@code spread} units. */
    private void shadow(float x, float y, float w, float h, float r, float spread, int argb) {
        argb = fade(argb, fadeAll);
        if ((argb >>> 24) == 0) {
            return;
        }
        int n = steps(r + spread);
        shapes(true);
        strip(contour(x, y + 4, w, h, r, 0, n), contour(x, y + 4, w, h, r, spread, n), argb, argb & 0xFFFFFF);
        shapes(false);
    }

    /** A box shading from {@code top} to {@code bottom}. */
    private void gradient(float x, float y, float w, float h, int top, int bottom) {
        top = fade(top, fadeAll);
        bottom = fade(bottom, fadeAll);
        shapes(true);
        GL11.glBegin(GL11.GL_QUADS);
        vertex(x, y, top);
        vertex(x, y + h, bottom);
        vertex(x + w, y + h, bottom);
        vertex(x + w, y, top);
        GL11.glEnd();
        shapes(false);
    }

    private void triangle(float ax, float ay, float bx, float by, float cx, float cy, int argb) {
        argb = fade(argb, fadeAll);
        if ((argb >>> 24) == 0) {
            return;
        }
        shapes(true);
        GL11.glBegin(GL11.GL_TRIANGLES);
        vertex(ax, ay, argb);
        vertex(bx, by, argb);
        vertex(cx, cy, argb);
        GL11.glEnd();
        shapes(false);
    }

    // ---- widgets, as idek draws them ----

    /** The menus' panel: a soft shadow, the fill, a light top edge in the Glass look and the outline. */
    private void panel(float x, float y, float w, float h, float r) {
        shadow(x, y, w, h, r, 28, th.glass ? 0x30000000 : 0x60000000);
        round(x, y, w, h, r, th.panel);
        if (th.glass) {
            gradient(x + r, y + 0.5f, w - 2 * r, 1, 0x30FFFFFF, 0x00FFFFFF);
        }
        outline(x, y, w, h, r, 1, th.line);
    }

    /** A button; {@code primary}: filled white. */
    private void button(float x, float y, float w, float h, String label, boolean primary, boolean hover) {
        if (primary) {
            round(x, y, w, h, th.rs, hover ? mix(th.primary, th.primaryText, 0.1f) : th.primary);
        } else {
            round(x, y, w, h, th.rs, hover ? mix(th.button, th.text, 0.08f) : th.button);
            outline(x, y, w, h, th.rs, 1, th.line);
        }
        centred(label, x + w / 2, y + (h - 14 * 1.17f) / 2, 14, true, primary ? th.primaryText : th.text);
    }

    static int fade(int argb, float f) {
        int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, f)));
        return a << 24 | (argb & 0xFFFFFF);
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int out = 0;
        for (int sh = 0; sh < 32; sh += 8) {
            int x = (a >>> sh) & 255, y = (b >>> sh) & 255;
            out |= (Math.round(x + (y - x) * t) & 255) << sh;
        }
        return out;
    }

    static int alpha(int argb, int a) {
        return (a & 255) << 24 | (argb & 0xFFFFFF);
    }
}
