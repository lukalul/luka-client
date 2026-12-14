package dev.subframe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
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
    private static Method onyxBegin, onyxEnd, onyxText, onyxWidth, onyxTheme;
    private static Field robotoField, uiFontField;

    private static boolean luka() {
        if (!lukaLooked) {
            lukaLooked = true;
            try {
                Class<?> onyx = Class.forName("dev.cbui.gui.onyx.Onyx");
                onyxBegin = onyx.getMethod("begin");
                onyxEnd = onyx.getMethod("end");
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
        gui = Math.max(1, Math.round(dw / (float) Math.max(1, screen.width)));
        k = Math.max(0.5f, Math.min(6f, Math.min(dw / 1280f, dh / 720f)));
        sw = dw / k;
        sh = dh / k;
    }

    private float units(int guiCoord) {
        return guiCoord * gui / k;
    }

    private static boolean inside(float px, float py, float x, float y, float w, float h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private boolean hover(float x, float y, float w, float h) {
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

    private void setSpeed(Replay r, double s) {
        speed = s;
        speedOwner = r;
    }

    /** The replay menu (render settings and Render), as Esc opens it. */
    void openMenu() {
        if (Freecam.on() && !Freecam.cursorFree()) {
            Freecam.toggleCursor(); // the menu needs the mouse
        }
        mc.displayGuiScreen(new ReplayMenuScreen());
    }

    // ---- drawing ----

    void draw(FontRenderer font, int mouseX, int mouseY) {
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
        }
        layout();
        mx = units(mouseX);
        my = units(mouseY);
        long now = System.nanoTime();
        if (Math.abs(mx - lastMx) > 0.5f || Math.abs(my - lastMy) > 0.5f) {
            if (lastMx >= 0) {
                lastMove = now;
            }
            lastMx = mx;
            lastMy = my;
        }
        boolean free = Freecam.cursorFree();
        boolean want = drag != Drag.NONE || r.isPaused() || showKeys || now - lastKey < SHOW_NS
                || free && (now - lastMove < SHOW_NS || my > sh - 190);
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        appear = want ? Math.min(1, appear + dt / 0.18f) : Math.max(0, appear - dt / 0.25f);
        if (appear <= 0) {
            hits = new ArrayList<Hit>();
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
        String keys = "Space play   Left/Right 5 s   I/O render range   J/K kills   F free camera   Esc menu   H all keys";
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
        if (Freecam.on()) {
            append(state, Freecam.describe() + (Freecam.cursorFree() ? " (Tab: steer)" : " (Tab: mouse, right click a player: their view)"));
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
        // kills: small diamonds over the track, as idek marks its keyframes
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
        right.add(new Object[] {"Leave", 74f, false, false, (Act) r::quit});
        right.add(new Object[] {"Render", 84f, true, false, (Act) this::openMenu});
        if (r.rangeActive()) {
            right.add(new Object[] {"Clear", 64f, false, false, (Act) () -> clearRange(r)});
            right.add(new Object[] {"Loop", 64f, false, r.isLooping(), (Act) () -> toggleLoop(r)});
        }
        right.add(new Object[] {"Out", 58f, false, false, (Act) () -> setOut(r)});
        right.add(new Object[] {"In", 52f, false, false, (Act) () -> setIn(r)});
        right.add(new Object[] {"Free camera", 112f, false, Freecam.on(), (Act) Freecam::toggle});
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
        }
        // the right side
        rx = x + w - 22;
        for (Object[] b : right) {
            float bw = (Float) b[1];
            rx -= bw;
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
                {"J / K", "previous / next kill"},
                {"F", "free camera (move keys, jump / sneak: up / down)"},
                {"Tab", "free camera: mouse for the bar / steer"},
                {"Right click", "free camera: see through a player's eyes"},
                {view, "first / third person view"},
                {menu, "luka menu"},
                {"Esc", "replay menu (render settings, render)"},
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
        if (r == null || !r.isPreview() || button != 0 || !Freecam.cursorFree() || appear < 0.5f) {
            return false;
        }
        layout();
        mx = units(x);
        my = units(y);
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
        mx = units(x);
        my = units(y);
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
        long anchor = toNs(r, clampX(units(guiX)));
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
