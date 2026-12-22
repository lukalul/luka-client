package dev.subframe;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * The replay studio's screen (see {@link Studio}): a top bar, the game's own picture of the moment as the preview, the
 * clip and render settings on the right, and the transport and the timeline (tracks T1 to T3, T3 on top) at the bottom.
 * Laid out in 1280 x 720 units scaled to the window, like luka's Onyx menus, drawn with plain rectangles and the game's
 * font, so the 1.7.10 copy is the same code.
 */
final class StudioScreen extends ReplayScreen {
    private static final float TOP = 46, BOTTOM_H = 252, RIGHT_W = 290, TRACK_H = 46, RULER_H = 22, LABEL_W = 46;
    private static final int PANEL = 0xFF0B0B0B, LINE = 0xFF262626, TEXT = 0xFFF5F5F5, MUTED = 0xFF8A8A8A, BUTTON = 0xFF161616,
            HOVER = 0xFF222222, PRIMARY = 0xFFFFFFFF, PRIMARY_TEXT = 0xFF000000, SELECTED = 0xFFFFFFFF, PLAYHEAD = 0xFFFF5555;
    private static final int[] CLIP_COLOURS = {0xFF3B5B8C, 0xFF4F7A4A, 0xFF8C5A3B, 0xFF6E4C8C, 0xFF3B7F86, 0xFF8C3B5A, 0xFF7A7A3B};

    private interface Action {
        void run();
    }

    private static final class Hit {
        final float x, y, w, h;
        final Action action;

        Hit(float x, float y, float w, float h, Action action) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
        }
    }

    private enum Drag { NONE, SCRUB, MOVE, TRIM_IN, TRIM_OUT }

    private float k = 1, W = 1280, H = 720, mx, my;
    private int gui = 2;
    private List<Hit> hits = new ArrayList<>();
    // timeline view: seconds at the left edge and units per second
    private static double viewStart, pps = -1;
    /** The timeline length the view was last fitted to; the view refits when it changes, until the player zooms. */
    private static double fittedTo = -1;
    private static boolean zoomed;
    /** H: the panels are hidden, the whole picture shows. */
    private static boolean hidden;
    private Drag drag = Drag.NONE;
    private Studio.Clip dragClip;
    private double grab;
    private boolean dragMoved;
    private boolean picker;
    private List<File> files = new ArrayList<>();
    private float pickerScroll;

    // ---- units ----

    private int guiScale() {
        return Math.max(1, new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor());
    }

    private void layout() {
        gui = guiScale();
        k = Math.max(0.5f, Math.min(6f, Math.min(mc.displayWidth / 1280f, mc.displayHeight / 720f)));
        W = mc.displayWidth / k;
        H = mc.displayHeight / k;
    }

    /**
     * A pointer coordinate the game handed over, in units. The game scaled the window pixels by the screen's own size,
     * which is stale when the window or the GUI scale changed while the screen was open: undone with that same size.
     */
    private float unitsX(int guiX) {
        return guiX * (Math.max(1, mc.displayWidth) / (float) Math.max(1, this.width)) / k;
    }

    private float unitsY(int guiY) {
        return guiY * (Math.max(1, mc.displayHeight) / (float) Math.max(1, this.height)) / k;
    }

    // ---- drawing ----

    private void rect(float x, float y, float w, float h, int c) {
        int x0 = Math.round(x * k), y0 = Math.round(y * k), x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        if (x1 > x0 && y1 > y0) {
            drawRect(x0, y0, x1, y1, c);
        }
    }

    /** A rectangle with round corners: the corners are rows one screen pixel high. */
    private void round(float x, float y, float w, float h, float r, int c) {
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        int px = Math.max(1, Math.round(r * k));
        if (px <= 1) {
            rect(x, y, w, h, c);
            return;
        }
        int x0 = Math.round(x * k), y0 = Math.round(y * k), x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        if (y1 - y0 > 2 * px) {
            drawRect(x0, y0 + px, x1, y1 - px, c);
        }
        for (int i = 0; i < px; i++) {
            double dy = px - (i + 0.5);
            int inset = (int) Math.round(px - Math.sqrt(Math.max(0, px * px - dy * dy)));
            drawRect(x0 + inset, y0 + i, x1 - inset, y0 + i + 1, c);
            drawRect(x0 + inset, y1 - i - 1, x1 - inset, y1 - i, c);
        }
    }

    private void outline(float x, float y, float w, float h, int c) {
        float t = 1 / k;
        rect(x, y, w, t, c);
        rect(x, y + h - t, w, t, c);
        rect(x, y, t, h, c);
        rect(x + w - t, y, t, h, c);
    }

    private float text(String s, float x, float y, float size, int c) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        GL11.glPushMatrix();
        GL11.glTranslatef(x * k, y * k, 0);
        float f = size * k / 9f;
        GL11.glScalef(f, f, 1);
        fontRendererObj.drawString(s, 0, 0, c);
        GL11.glPopMatrix();
        GL11.glEnable(GL11.GL_BLEND);
        return width(s, size);
    }

    private float width(String s, float size) {
        return fontRendererObj.getStringWidth(s) * size / 9f;
    }

    private void centred(String s, float cx, float y, float size, int c) {
        text(s, cx - width(s, size) / 2, y, size, c);
    }

    private String fit(String s, float size, float max) {
        if (width(s, size) <= max) {
            return s;
        }
        while (s.length() > 1 && width(s + "...", size) > max) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "...";
    }

    private boolean over(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void hit(float x, float y, float w, float h, Action a) {
        hits.add(new Hit(x, y, w, h, a));
    }

    /** A button; returns its width. */
    private float button(String label, float x, float y, float h, boolean primary, Action a) {
        float w = width(label, 13) + 26;
        boolean hover = over(x, y, w, h);
        round(x, y, w, h, 8, primary ? (hover ? 0xFFDDDDDD : PRIMARY) : hover ? HOVER : BUTTON);
        if (!primary) {
            outline(x, y, w, h, LINE);
        }
        centred(label, x + w / 2, y + (h - 13) / 2 + 1, 13, primary ? PRIMARY_TEXT : TEXT);
        hit(x, y, w, h, a);
        return w;
    }

    /** "Label   < value >": a press on the left half steps back, on the right half forward. */
    /** The distance between two rows of choices, smaller in a low window. */
    private float row = 30;

    private void choice(String label, String value, float x, float y, float w, final Action back, final Action forward) {
        float high = Math.min(26, row - 2), in = (high - 12) / 2;
        text(label, x, y + in, 13, TEXT);
        float bw = Math.max(80, width(value, 13) + 40), bx = x + w - bw;
        boolean hover = over(bx, y, bw, high);
        round(bx, y, bw, high, high / 2, hover ? HOVER : BUTTON);
        outline(bx, y, bw, high, LINE);
        centred(value, bx + bw / 2, y + in, 13, TEXT);
        text("<", bx + 9, y + in, 13, MUTED);
        text(">", bx + bw - 16, y + in, 13, MUTED);
        hit(bx, y, bw / 2, high, back);
        hit(bx + bw / 2, y, bw / 2, high, forward);
    }

    private static String time(double s) {
        s = Math.max(0, s);
        int m = (int) (s / 60);
        return String.format(Locale.ROOT, "%d:%05.2f", m, s - m * 60);
    }

    // ---- the screen ----

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        try {
            Studio.frame();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("[studio] preview step failed", t);
        }
        layout();
        mx = unitsX(mouseX);
        my = unitsY(mouseY);
        hits = new ArrayList<>();
        CastSource.poll();
        // the studio itself names people as recorded
        Cast.plainText = true;
        // the game's picture of this frame (the world and its HUD), taken before the studio covers the window
        boolean live = !hidden && mc.theWorld != null && Studio.top(Studio.playhead) != null && copyFrame();
        GL11.glPushMatrix();
        GL11.glScalef(1f / gui, 1f / gui, 1);
        // flat shapes, all at the same depth: with the depth test on, a shape drawn over another one could lose to it
        // along its diagonal and leave thin cracks showing the world behind
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        try {
            hit(0, 0, W, H, null);
            if (hidden) {
                // the whole window shows the game as it drew itself
                if (mc.theWorld == null || Studio.top(Studio.playhead) == null) {
                    rect(0, 0, W, H, 0xFF060606);
                    centred(emptyMessage(), W / 2, H / 2 - 6, 15, MUTED);
                }
                text("H: show the studio", 10, H - 20, 11, 0xAAFFFFFF);
                return;
            }
            preview(live);
            topBar();
            rightPanel();
            bottomPanel();
            if (picker) {
                pickerPopup();
            }
            if (soundPanel) {
                soundPopup();
            }
            if (people != null) {
                peoplePopup();
            }
        } finally {
            Cast.plainText = false;
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glPopMatrix();
        }
    }

    // ---- the preview ----

    /** A copy of the frame the game drew (window sized), shown scaled down in the preview. */
    private static int frameTex, frameW, frameH;

    private String emptyMessage() {
        if (mc.theWorld != null) {
            return "No clip here";
        }
        return Studio.clips.isEmpty() ? "Add a replay to start" : Studio.top(Studio.playhead) == null ? "No clip at the playhead" : "Loading the replay...";
    }

    /**
     * Copies what is drawn so far this frame (the replayed world and its HUD, full window) into {@link #frameTex}. The
     * framebuffer the game draws into is the one bound for reading here, as for the motion blur's copy.
     */
    private boolean copyFrame() {
        int w = mc.displayWidth, h = mc.displayHeight;
        if (w <= 0 || h <= 0) {
            return false;
        }
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        try {
            if (frameTex == 0) {
                frameTex = GL11.glGenTextures();
                frameW = frameH = 0;
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, frameTex);
            if (w != frameW || h != frameH) {
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
                frameW = w;
                frameH = h;
            }
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
            // scaled down to about half, the HUD's text stays clean with mipmaps
            boolean mip = StudioThumbs.generateMipmaps(4);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, mip ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            GL11.glPopAttrib();
        }
    }

    /**
     * The preview area (left of the settings, above the timeline): the whole frame, scaled down to fit with its shape
     * kept, centred, with dark bars where the area is wider or taller than the frame.
     */
    private void preview(boolean live) {
        float ax = 0, ay = TOP, aw = W - RIGHT_W, ah = H - BOTTOM_H - TOP, pad = 14;
        rect(ax, ay, aw, ah, 0xFF060606);
        float aspect = mc.displayWidth / (float) Math.max(1, mc.displayHeight);
        float bw = Math.max(1, aw - 2 * pad), bh = Math.max(1, ah - 2 * pad);
        float pw = bw, ph = bw / aspect;
        if (ph > bh) {
            ph = bh;
            pw = bh * aspect;
        }
        float px = ax + (aw - pw) / 2, py = ay + (ah - ph) / 2;
        rect(px, py, pw, ph, 0xFF000000);
        if (live) {
            drawFrame(px, py, pw, ph);
        } else {
            centred(emptyMessage(), px + pw / 2, py + ph / 2 - 6, 15, MUTED);
        }
        outline(px - 1 / k, py - 1 / k, pw + 2 / k, ph + 2 / k, LINE);
    }

    private void drawFrame(float x, float y, float w, float h) {
        int x0 = Math.round(x * k), y0 = Math.round(y * k), x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, frameTex);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            // the copy's rows run bottom-up
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0, 1);
            GL11.glVertex2f(x0, y0);
            GL11.glTexCoord2f(0, 0);
            GL11.glVertex2f(x0, y1);
            GL11.glTexCoord2f(1, 0);
            GL11.glVertex2f(x1, y1);
            GL11.glTexCoord2f(1, 1);
            GL11.glVertex2f(x1, y0);
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void topBar() {
        rect(0, 0, W, TOP, PANEL);
        rect(0, TOP - 1 / k, W, 1 / k, LINE);
        round(18, 14, 18, 18, 5, PRIMARY);
        float x = 44 + text("luka studio", 44, 15, 16, TEXT) + 18;
        int n = Studio.clips.size();
        x += text(n + (n == 1 ? " clip" : " clips") + "  ·  " + time(Studio.length()), x, 17, 13, MUTED) + 18;
        String msg = Studio.message();
        if (!msg.isEmpty()) {
            text(fit(msg, 13, W - x - 260), x, 17, 13, TEXT);
        }
        float bx = W - 18;
        bx -= width("Close", 13) + 26;
        button("Close", bx, 9, 28, false, Studio::close);
        bx -= width("Add replay", 13) + 26 + 8;
        button("Add replay", bx, 9, 28, true, () -> openPicker());
    }

    private void rightPanel() {
        float x = W - RIGHT_W, y = TOP, w = RIGHT_W, h = H - BOTTOM_H - TOP;
        rect(x, y, w, h, PANEL);
        rect(x, y, 1 / k, h, LINE);
        float px = x + 18, pw = w - 36, py = y + 14;
        final Studio.Clip c = Studio.selectedClip();
        // every row fits, also in a low window
        row = Math.max(20, Math.min(30, c == null ? (h - 166) / 7 : (h - 176) / 11));
        text("CLIP", px, py, 11, MUTED);
        py += 18;
        if (c == null) {
            text("Select a clip on the timeline", px, py, 13, MUTED);
            py += 26;
        } else {
            text(fit(c.name(), 14, pw), px, py, 14, TEXT);
            py += 18;
            text(time(c.in) + " to " + time(c.out) + " of " + time(Studio.fileLength(c)), px, py, 12, MUTED);
            py += 20;
            choice("Speed", speedText(c.speed), px, py, pw, () -> stepSpeed(c, -1), () -> stepSpeed(c, 1));
            py += row;
            int n = c.cast.changed();
            choice("Players", n > 0 ? n + " changed" : c.cast.isEmpty() ? "As recorded" : "Some hidden", px, py, pw, () -> openPeople(c), () -> openPeople(c));
            py += row;
            choice("Time of day", TIMES[timeStep(c)], px, py, pw, () -> stepTime(c, -1), () -> stepTime(c, 1));
            py += row;
            choice("Weather", new String[] {"As recorded", "Clear", "Rain", "Snow"}[c.weather + 1], px, py, pw, () -> stepWeather(c, -1), () -> stepWeather(c, 1));
            py += row + 2;
        }
        text("CAMERA", px, py + 2, 11, MUTED);
        py += 18;
        choice("Free camera (F)", Freecam.on() ? "On" : "Off", px, py, pw, Freecam::toggle, Freecam::toggle);
        py += row;
        String[] views = {"As recorded", "First person", "Behind", "Front"};
        final int view = Math.max(0, Math.min(3, Replay.viewerView + 1));
        choice("View", views[view], px, py, pw, () -> setView(view + 3), () -> setView(view + 1));
        py += row + 2;
        text("RENDER", px, py, 11, MUTED);
        py += 18;
        choice("Size", Studio.SIZES[Studio.size], px, py, pw, () -> Studio.size = step(Studio.size, -1, Studio.SIZES.length),
                () -> Studio.size = step(Studio.size, 1, Studio.SIZES.length));
        py += row;
        choice("Frame rate", Studio.FPS[Studio.fps] + " fps", px, py, pw, () -> Studio.fps = step(Studio.fps, -1, Studio.FPS.length),
                () -> Studio.fps = step(Studio.fps, 1, Studio.FPS.length));
        py += row;
        choice("Motion blur", Studio.BLUR[Studio.blur] == 1 ? "Off" : Studio.BLUR[Studio.blur] + " frames", px, py, pw,
                () -> Studio.blur = step(Studio.blur, -1, Studio.BLUR.length), () -> Studio.blur = step(Studio.blur, 1, Studio.BLUR.length));
        py += row;
        choice("HUD", Studio.HUD[Studio.hud], px, py, pw, () -> Studio.hud = step(Studio.hud, -1, Studio.HUD.length),
                () -> Studio.hud = step(Studio.hud, 1, Studio.HUD.length));
        py += row;
        choice("Sound", soundSummary(), px, py, pw, () -> soundPanel = true, () -> soundPanel = true);
        py += row + 4;
        row = 30;
        float by = Math.min(py, y + h - 40);
        if (Studio.rendering()) {
            String state = Studio.renderState;
            String label = state.equals("starting") ? "Starting the render game..." : state.equals("queued") ? "Waiting for the render game..."
                    : state.equals("joining") ? "Joining the parts..." : "Rendering " + Math.round(Studio.renderProgress * 100) + "%";
            text(label, px, by, 13, TEXT);
            round(px, by + 20, pw, 8, 4, BUTTON);
            round(px, by + 20, Math.max(8, pw * (float) Studio.renderProgress), 8, 4, PRIMARY);
            if (by + 50 < y + h) text("Runs in a hidden copy of the game: keep playing.", px, by + 36, 11, MUTED);
        } else {
            float bw = button("Render video", px, by, 34, true, Studio::render);
            if ("done".equals(Studio.renderState) && Studio.renderOut != null) {
                button("Show", px + bw + 8, by, 34, false, () -> showInFolder(Studio.renderOut));
            }
            if (by + 58 < y + h) text("Renders in the background: keep playing.", px, by + 44, 11, MUTED);
        }
    }

    private static String speedText(double s) {
        return (s == Math.rint(s) ? String.valueOf((int) s) : String.valueOf(s)) + "x";
    }

    private static final String[] TIMES = {"As recorded", "Morning", "Noon", "Sunset", "Night"};
    private static final int[] TIME_AT = {-1, 1000, 6000, 12500, 18000};

    private static int timeStep(Studio.Clip c) {
        int best = 0;
        for (int i = 1; i < TIME_AT.length && c.time >= 0; i++) {
            if (best == 0 || Math.abs(TIME_AT[i] - c.time) < Math.abs(TIME_AT[best] - c.time)) {
                best = i;
            }
        }
        return best;
    }

    private static void stepTime(Studio.Clip c, int by) {
        Studio.remember();
        c.time = TIME_AT[step(timeStep(c), by, TIMES.length)];
    }

    private static void stepWeather(Studio.Clip c, int by) {
        Studio.remember();
        c.weather = step(c.weather + 1, by, 4) - 1;
    }

    private void stepSpeed(Studio.Clip c, int by) {
        int i = 0;
        for (int j = 0; j < Studio.SPEEDS.length; j++) {
            if (Math.abs(Studio.SPEEDS[j] - c.speed) < 1e-6) {
                i = j;
            }
        }
        i = Math.max(0, Math.min(Studio.SPEEDS.length - 1, i + by));
        Studio.setSpeed(c, Studio.SPEEDS[i]);
    }

    private static int step(int v, int by, int n) {
        return ((v + by) % n + n) % n;
    }

    private void setView(int v) {
        if (Freecam.on()) {
            return;
        }
        Replay.chooseView(v % 4 - 1);
    }

    // ---- the bottom: transport and timeline ----

    private float tlX0() {
        return 18 + LABEL_W;
    }

    private float tlX1() {
        return W - 18;
    }

    private void fitView() {
        zoomed = false;
        fittedTo = Studio.length();
        double len = Math.max(20, Studio.length() * 1.08);
        pps = (tlX1() - tlX0()) / len;
        viewStart = 0;
    }

    private float toX(double t) {
        return (float) (tlX0() + (t - viewStart) * pps);
    }

    private double toT(float x) {
        return Math.max(0, viewStart + (x - tlX0()) / pps);
    }

    private float trackY(int track) {
        float y0 = H - BOTTOM_H + 50 + RULER_H + 6;
        return y0 + (Studio.TRACKS - 1 - track) * (TRACK_H + 6);
    }

    private void bottomPanel() {
        if (pps <= 0 || !zoomed && Math.abs(Studio.length() - fittedTo) > 1e-6) {
            fitView();
        }
        float y = H - BOTTOM_H;
        rect(0, y, W, BOTTOM_H, PANEL);
        rect(0, y, W, 1 / k, LINE);
        // transport
        float x = 18, ty = y + 10;
        x += button(Studio.playing ? "Pause" : "Play", x, ty, 30, true, Studio::togglePlay) + 12;
        x += text(time(Studio.playhead) + " / " + time(Studio.length()), x, ty + 9, 13, TEXT) + 18;
        x += button("Split (S)", x, ty, 30, false, Studio::split) + 6;
        x += button("Delete", x, ty, 30, false, Studio::deleteSelected) + 6;
        x += button("Undo", x, ty, 30, false, Studio::undo) + 6;
        x += button("Redo", x, ty, 30, false, Studio::redo) + 6;
        x += button("Fit", x, ty, 30, false, this::fitView) + 6;
        text("Space play  ·  S split  ·  drag clips, or their ends to trim  ·  wheel zoom  ·  H hide", x + 12, ty + 10, 11, MUTED);
        // the ruler and the track lanes
        float ry = y + 50, x0 = tlX0(), x1 = tlX1(), bottom = trackY(0) + TRACK_H;
        round(x0, ry, x1 - x0, RULER_H, 6, 0xFF141414);
        hit(x0, ry, x1 - x0, RULER_H, () -> startScrub());
        for (int i = 0; i < Studio.TRACKS; i++) {
            float yy = trackY(i);
            round(x0, yy, x1 - x0, TRACK_H, 6, 0xFF101010);
            text("T" + (i + 1), 18, yy + (TRACK_H - 12) / 2, 12, MUTED);
            hit(x0, yy, x1 - x0, TRACK_H, () -> {
                Studio.selected = -1;
                startScrub();
            });
        }
        // what is out of the view is cut at its edges
        clip(x0, ry, x1 - x0, bottom - ry);
        try {
            double stepS = niceStep(70 / pps);
            double first = Math.floor(viewStart / stepS) * stepS;
            for (double t = first; toX(t) < x1; t += stepS) {
                float tx = toX(t);
                rect(toX(t + stepS / 2), ry + RULER_H - 4, 1 / k, 4, 0x33FFFFFF);
                rect(tx, ry + RULER_H - 8, 1 / k, 8, 0x66FFFFFF);
                text(time(t).replaceAll("\\.00$", ""), tx + 4, ry + 4, 10, MUTED);
            }
            // clips, lower tracks first, so the higher ones are drawn over them and their hits win
            List<Studio.Clip> order = new ArrayList<>(Studio.clips);
            Collections.sort(order, (a, b) -> Integer.compare(a.track, b.track));
            for (final Studio.Clip c : order) {
                drawClip(c, x0, x1);
            }
        } finally {
            unclip();
        }
        // the playhead: a line over the ruler and the tracks, a small head on the ruler
        float phx = toX(Studio.playhead);
        if (phx >= x0 - 1 && phx <= x1 + 1) {
            int hx = Math.round(phx * k), top = Math.round(ry * k), end = Math.round(bottom * k);
            int lw = Math.max(2, Math.round(1.5f * k)), l0 = hx - lw / 2;
            drawRect(l0, top, l0 + lw, end, PLAYHEAD);
            int hw = Math.max(4, Math.round(6 * k)), hh = Math.max(4, Math.round(8 * k));
            for (int i = 0; i < hh; i++) {
                int half = Math.max(lw / 2, Math.round(hw * (1 - (i + 0.5f) / hh)));
                drawRect(l0 + lw / 2 - half, top + i, l0 + lw / 2 + half + lw % 2, top + i + 1, PLAYHEAD);
            }
        }
    }

    private static int mix(int a, int b, float f) {
        int r = 0;
        for (int s = 0; s < 32; s += 8) {
            int ca = a >>> s & 255, cb = b >>> s & 255;
            r |= Math.round(ca + (cb - ca) * f) << s;
        }
        return r;
    }

    /** A clip on its track: a rounded block with a rim, the picture strip inside, the name and length on a pill. */
    private void drawClip(Studio.Clip c, float x0, float x1) {
        float sx0 = toX(c.at), cw = Math.max(3 / k, toX(c.end()) - sx0), sx1 = sx0 + cw;
        if (sx1 <= x0 || sx0 >= x1) {
            return;
        }
        float cy = trackY(c.track) + 3, ch = TRACK_H - 6;
        float vx0 = Math.max(x0, sx0), vx1 = Math.min(x1, sx1);
        boolean sel = Studio.selectedClip() == c;
        boolean hover = drag == Drag.NONE && !picker && over(vx0, cy, vx1 - vx0, ch);
        int colour = CLIP_COLOURS[Math.abs(c.file.getName().hashCode()) % CLIP_COLOURS.length];
        int fill = hover ? mix(colour, 0xFFFFFFFF, 0.12f) : colour;
        float rim = (sel ? 2 : 1) / k;
        round(sx0, cy, cw, ch, 6, sel ? SELECTED : mix(colour, 0xFF000000, 0.5f));
        round(sx0 + rim, cy + rim, cw - 2 * rim, ch - 2 * rim, 6 - rim, fill);
        if (!c.placeholder) {
            float in = rim + 2 / k;
            strip(c, sx0 + in, cy + in, cw - 2 * in, ch - 2 * in, 6 - in, fill, x0, x1);
        }
        // trimming: a grip shows at the end under the pointer
        if (hover && cw > 24) {
            if (Math.abs(mx - sx0) <= 7) {
                round(sx0 + 3, cy + 7, 3, ch - 14, 1.5f, 0xFFFFFFFF);
            } else if (Math.abs(mx - sx1) <= 7) {
                round(sx1 - 6, cy + 7, 3, ch - 14, 1.5f, 0xFFFFFFFF);
            }
        }
        String label = c.name() + (c.speed != 1 ? "  " + speedText(c.speed) : "") + (c.placeholder ? "  (reading...)" : "");
        String len = time(c.length());
        float lx = vx0 + 6, room = vx1 - lx - 6, pad = 6, lenW = width(len, 10);
        if (room > 22) {
            boolean showLen = room - 2 * pad >= lenW + 8 + 24;
            String name = fit(label, 11, Math.max(4, room - 2 * pad - (showLen ? lenW + 8 : 0)));
            float pw = Math.min(room, width(name, 11) + (showLen ? lenW + 8 : 0) + 2 * pad), py = cy + 5;
            round(lx, py, pw, 16, 8, 0xC8000000);
            float tx = lx + pad + text(name, lx + pad, py + 3.5f, 11, TEXT);
            if (showLen) {
                text(len, tx + 8, py + 4.5f, 10, 0xFFB4B4B4);
            }
        }
        final int index = Studio.clips.indexOf(c);
        hit(vx0, cy, vx1 - vx0, ch, () -> pressClip(index));
    }

    private static double niceStep(double s) {
        double[] steps = {0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600};
        for (double st : steps) {
            if (st >= s) {
                return st;
            }
        }
        return 1200;
    }

    /**
     * The clip's pictures in its inner area (x, y, w, h; corners of radius r): equal 16:9 tiles from the clip's start,
     * whole screen pixels wide with a one pixel dark gap, each the moment at its middle, its picture's middle cut to the
     * tile's shape (never stretched). The last tile is cut where the clip ends, and the corners are rounded off in
     * the clip's colour.
     */
    private void strip(Studio.Clip c, float x, float y, float w, float h, float r, int under, float viewX0, float viewX1) {
        StudioThumbs.Strip s = StudioThumbs.strip(c.file);
        if (s.count <= 0) {
            return;
        }
        int px0 = Math.round(x * k), px1 = Math.round((x + w) * k), py0 = Math.round(y * k), py1 = Math.round((y + h) * k);
        int th = py1 - py0;
        int vx0 = Math.max(px0, (int) Math.floor(viewX0 * k)), vx1 = Math.min(px1, (int) Math.ceil(viewX1 * k));
        if (th < 6 || vx1 - vx0 < 2) {
            return;
        }
        int tw = Math.max(8, Math.round(th * 16f / 9f)), gap = 1, shown = tw - gap;
        float ta = shown / (float) th;
        drawRect(vx0, py0, vx1, py1, 0xFF050505);
        float start = toX(c.at);
        for (int i = Math.max(0, (vx0 - px0) / tw); ; i++) {
            int a0 = px0 + i * tw, a1 = a0 + shown;
            if (a0 >= vx1) {
                break;
            }
            int b0 = Math.max(a0, vx0), b1 = Math.min(a1, vx1);
            if (b1 <= b0) {
                continue;
            }
            double mid = c.in + ((a0 + tw / 2.0) / k - start) / pps * c.speed;
            net.minecraft.util.ResourceLocation pic = StudioThumbs.at(s, Math.max(0, Math.min(c.out - 1e-3, mid)));
            if (pic == null) {
                continue;
            }
            float ia = StudioThumbs.aspect(pic);
            float cu0 = 0, cu1 = 1, cv0 = 0, cv1 = 1;
            if (ia > ta) {
                float f = ta / ia;
                cu0 = (1 - f) / 2;
                cu1 = (1 + f) / 2;
            } else {
                float f = ia / ta;
                cv0 = (1 - f) / 2;
                cv1 = (1 + f) / 2;
            }
            float u0 = cu0 + (cu1 - cu0) * (b0 - a0) / shown, u1 = cu0 + (cu1 - cu0) * (b1 - a0) / shown;
            StudioThumbs.blit(pic, b0, py0, b1, py1, u0, cv0, u1, cv1, 255);
        }
        corners(px0, py0, px1, py1, Math.round(r * k), under);
    }

    /** Fills what lies outside round corners of radius px (screen pixels) in a rectangle, in a colour. */
    private void corners(int x0, int y0, int x1, int y1, int px, int c) {
        px = Math.min(px, Math.min(x1 - x0, y1 - y0) / 2);
        for (int i = 0; i < px; i++) {
            double dy = px - (i + 0.5);
            int inset = (int) Math.round(px - Math.sqrt(Math.max(0, px * px - dy * dy)));
            if (inset <= 0) {
                continue;
            }
            drawRect(x0, y0 + i, x0 + inset, y0 + i + 1, c);
            drawRect(x1 - inset, y0 + i, x1, y0 + i + 1, c);
            drawRect(x0, y1 - i - 1, x0 + inset, y1 - i, c);
            drawRect(x1 - inset, y1 - i - 1, x1, y1 - i, c);
        }
    }

    /** Drawing is cut to a rectangle until {@link #unclip}. */
    private void clip(float x, float y, float w, float h) {
        int x0 = Math.round(x * k), y0 = Math.round(y * k), x1 = Math.round((x + w) * k), y1 = Math.round((y + h) * k);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(x0, mc.displayHeight - y1, Math.max(0, x1 - x0), Math.max(0, y1 - y0));
    }

    private void unclip() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    private void startScrub() {
        drag = Drag.SCRUB;
        Studio.playing = false;
        Studio.seek(toT(mx));
    }

    private void pressClip(int index) {
        if (index < 0 || index >= Studio.clips.size()) {
            return;
        }
        Studio.selected = index;
        Studio.Clip c = Studio.clips.get(index);
        float edge = 7;
        float cx0 = toX(c.at), cx1 = toX(c.end());
        dragClip = c;
        dragMoved = false;
        if (Math.abs(mx - cx0) <= edge) {
            drag = Drag.TRIM_IN;
        } else if (Math.abs(mx - cx1) <= edge) {
            drag = Drag.TRIM_OUT;
        } else {
            drag = Drag.MOVE;
            grab = toT(mx) - c.at;
        }
    }

    /** A moment near one of the clip's or the playhead's moments snaps to it (Shift: no snapping). */
    private double snap(double t, Studio.Clip self) {
        if (isShiftKeyDown()) {
            return t;
        }
        double best = t, dist = 8 / pps;
        List<Double> marks = new ArrayList<>();
        marks.add(0.0);
        marks.add(Studio.playhead);
        for (Studio.Clip o : Studio.clips) {
            if (o != self) {
                marks.add(o.at);
                marks.add(o.end());
            }
        }
        for (double m : marks) {
            if (Math.abs(m - t) < dist) {
                dist = Math.abs(m - t);
                best = m;
            }
        }
        return best;
    }

    private void dragTo() {
        if (drag == Drag.SCRUB) {
            Studio.seek(toT(mx));
            return;
        }
        Studio.Clip c = dragClip;
        if (c == null || !Studio.clips.contains(c)) {
            return;
        }
        if (!dragMoved) {
            Studio.remember();
            dragMoved = true;
        }
        double t = toT(mx);
        if (drag == Drag.MOVE) {
            double at = Math.max(0, t - grab);
            double snapped = snap(at, c);
            if (snapped == at) {
                double endSnap = snap(at + c.length(), c);
                snapped = endSnap - c.length();
            }
            c.at = Math.max(0, snapped);
            for (int i = 0; i < Studio.TRACKS; i++) {
                float ty = trackY(i);
                if (my >= ty - 3 && my < ty + TRACK_H + 3) {
                    c.track = i;
                }
            }
        } else if (drag == Drag.TRIM_IN) {
            t = snap(t, c);
            double in = c.in + (t - c.at) * c.speed;
            in = Math.max(0, Math.min(c.out - 0.1, in));
            c.at = Math.max(0, c.at + (in - c.in) / c.speed);
            c.in = in;
        } else if (drag == Drag.TRIM_OUT) {
            t = snap(t, c);
            double out = c.in + (t - c.at) * c.speed;
            c.out = Math.max(c.in + 0.1, Math.min(Studio.fileLength(c), out));
        }
    }

    // ---- adding replays ----

    private void openPicker() {
        files = new ArrayList<>();
        File[] all = ReplayManagerScreen.dir().listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.isFile() && f.getName().endsWith(".sfr")) {
                    files.add(f);
                }
            }
        }
        Collections.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        pickerScroll = 0;
        picker = true;
    }

    // ---- sound: the game, desktop audio and microphone volumes of this timeline ----

    boolean soundPanel;
    /** A track delete waiting for its second click: "<file>|<track>", and when it was armed. */
    private String armedDelete;
    private long armedAt;

    private static String percent(float v) {
        return v <= 0f ? "Off" : Math.round(v * 100) + "%";
    }

    private static String soundSummary() {
        return percent(Studio.volGame) + " / " + percent(Studio.volDesktop) + " / " + percent(Studio.volMic);
    }

    private static float stepVolume(float v, int by) {
        return Math.max(0f, Math.min(2f, Math.round(v * 10 + by) / 10f));
    }

    private void soundPopup() {
        rect(0, 0, W, H, 0x80000000);
        hit(0, 0, W, H, () -> soundPanel = false);
        float pw = 420, ph = 250, px = (W - pw) / 2, py = (H - ph) / 2;
        round(px, py, pw, ph, 14, 0xF40B0B0B);
        outline(px, py, pw, ph, LINE);
        hit(px, py, pw, ph, () -> { });
        text("Sound", px + 20, py + 18, 16, TEXT);
        text("Volumes of this timeline's preview and its video", px + 20, py + 40, 12, MUTED);
        float rx = px + 20, rw = pw - 40, ry = py + 66;
        choice("Game sound", percent(Studio.volGame), rx, ry, rw, () -> Studio.volGame = stepVolume(Studio.volGame, -1),
                () -> Studio.volGame = stepVolume(Studio.volGame, 1));
        ry += 32;
        choice("Desktop audio", percent(Studio.volDesktop), rx, ry, rw, () -> Studio.volDesktop = stepVolume(Studio.volDesktop, -1),
                () -> Studio.volDesktop = stepVolume(Studio.volDesktop, 1));
        ry += 32;
        choice("Microphone", percent(Studio.volMic), rx, ry, rw, () -> Studio.volMic = stepVolume(Studio.volMic, -1),
                () -> Studio.volMic = stepVolume(Studio.volMic, 1));
        ry += 40;
        // the selected clip's recording: its tracks can be deleted (for every timeline and the viewer)
        final Studio.Clip c = Studio.selectedClip();
        AudioTracks a = c == null ? null : AudioTracks.load(c.file);
        if (a == null) {
            text(c == null ? "Select a clip to delete its recording's tracks" : "This clip's recording has no desktop or mic track", rx, ry + 8, 12, MUTED);
        } else {
            float bx = rx;
            for (final String t : a.tracks) {
                final String key = c.file.getAbsolutePath() + "|" + t;
                boolean armed = key.equals(armedDelete) && System.currentTimeMillis() - armedAt < 4000;
                String name = AudioTracks.label(t).toLowerCase(Locale.ROOT);
                bx += button(armed ? "Sure? Delete " + name : "Delete " + name, bx, ry, 30, false, () -> {
                    if (key.equals(armedDelete) && System.currentTimeMillis() - armedAt < 4000) {
                        AudioTracks.deleteTrack(c.file, t);
                        AudioPlayer.reload();
                        armedDelete = null;
                        Studio.say(AudioTracks.label(t) + " track deleted");
                    } else {
                        armedDelete = key;
                        armedAt = System.currentTimeMillis();
                    }
                }) + 8;
            }
        }
        button("Done", px + pw - 20 - width("Done", 13) - 26, py + ph - 48, 30, true, () -> {
            soundPanel = false;
            Studio.save();
        });
    }

    // ---- the people of a clip ----

    /** The clip whose people window is open, null when it is closed. */
    private Studio.Clip people;
    /** The person picked in the list, and which text field takes the keys. */
    private String person;
    private enum Field { SEARCH, NAME, SKIN }
    private Field field = Field.SEARCH;
    private String search = "", skinOf = "";
    private float peopleScroll;

    private void openPeople(Studio.Clip c) {
        Studio.remember();
        people = c;
        person = null;
        field = Field.SEARCH;
        search = skinOf = "";
        peopleScroll = 0;
    }

    private void closePeople() {
        people = null;
        Studio.save();
    }

    /** The change of the picked person, made when there is none yet. */
    private Cast.Change change() {
        Cast.Change c = people.cast.people.get(person);
        if (c == null) {
            people.cast.people.put(person, c = new Cast.Change());
        }
        return c;
    }

    /** After every change: the picture follows at once (the changes are looked at again). */
    private void peopleChanged() {
        if (person != null && change().isEmpty() && change().slim == null) {
            people.cast.people.remove(person);
        }
        Cast.use(people.cast);
    }

    private void textField(String value, String hint, Field f, float x, float y, float w) {
        boolean on = field == f;
        round(x, y, w, 28, 8, on ? HOVER : BUTTON);
        outline(x, y, w, 28, on ? PRIMARY : LINE);
        String shown = value;
        while (width(shown, 13) > w - 24) {
            shown = shown.substring(1);
        }
        boolean caret = on && System.currentTimeMillis() / 500 % 2 == 0;
        if (shown.isEmpty() && !on) {
            text(hint, x + 10, y + 8, 13, MUTED);
        } else {
            float end = text(shown, x + 10, y + 8, 13, TEXT);
            if (caret) {
                rect(x + 11 + end, y + 7, 1, 14, TEXT);
            }
        }
        hit(x, y, w, 28, () -> field = f);
    }

    private void typePeople(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            closePeople();
            return;
        }
        if (field != Field.SEARCH && person == null) {
            field = Field.SEARCH;
        }
        String now = field == Field.SEARCH ? search : field == Field.SKIN ? skinOf : change().name;
        if (key == Keyboard.KEY_BACK) {
            now = isCtrlKeyDown() || now.isEmpty() ? "" : now.substring(0, now.length() - 1);
        } else if (key == Keyboard.KEY_RETURN) {
            if (field == Field.SKIN) {
                skinOfPlayer();
            }
            return;
        } else if (isCtrlKeyDown() && key == Keyboard.KEY_V) {
            for (char p : getClipboardString().toCharArray()) {
                now = typed(now, p);
            }
        } else {
            now = typed(now, c);
        }
        if (field == Field.SEARCH) {
            search = now;
            peopleScroll = 0;
        } else if (field == Field.SKIN) {
            skinOf = now;
        } else {
            change().name = now;
            peopleChanged();
        }
    }

    private String typed(String now, char c) {
        boolean name = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
        // a shown name may be anything the game can draw, with & colours
        boolean ok = field == Field.NAME ? c >= ' ' && c != 127 && c != '\u00a7' : name;
        return ok && now.length() < (field == Field.NAME ? 40 : 16) ? now + c : now;
    }

    private void skinOfPlayer() {
        final Studio.Clip c = people;
        final String who = person;
        CastSource.ofPlayer(skinOf, (file, slim) -> setSkin(c, who, file, slim));
    }

    private void setSkin(Studio.Clip c, String who, File file, Boolean slim) {
        Cast.Change ch = c.cast.people.get(who);
        if (ch == null) {
            c.cast.people.put(who, ch = new Cast.Change());
        }
        ch.skin = file;
        ch.slim = slim;
        Studio.save();
    }

    private void peoplePopup() {
        rect(0, 0, W, H, 0x80000000);
        hit(0, 0, W, H, this::closePeople);
        // to the left, so the picture's middle stays in view where there is room
        float pw = 660, ph = Math.min(470, H - 40), px = (W - pw) / 2, py = (H - ph) / 2;
        round(px, py, pw, ph, 14, 0xF40B0B0B);
        outline(px, py, pw, ph, LINE);
        hit(px, py, pw, ph, () -> { });
        text("Players in this clip", px + 20, py + 18, 16, TEXT);
        text("Only the video changes. Nobody's account does.", px + 20, py + 40, 12, MUTED);
        float lx = px + 20, lw = 230, top = py + 66;
        textField(search, "Search", Field.SEARCH, lx, top, lw);
        List<String> found = CastSource.people(people.file);
        List<String> rows = new ArrayList<>();
        // the changed ones first
        for (java.util.Map.Entry<String, Cast.Change> e : people.cast.people.entrySet()) {
            if (!e.getValue().isEmpty()) {
                rows.add(e.getKey());
            }
        }
        if (found != null) {
            // then who is around at this moment
            for (Object o : mc.theWorld == null ? java.util.Collections.emptyList() : mc.theWorld.playerEntities) {
                String n = ((net.minecraft.entity.player.EntityPlayer) o).getCommandSenderName();
                if (found.contains(n) && !rows.contains(n)) {
                    rows.add(n);
                }
            }
            for (String n : found) {
                if (!rows.contains(n)) {
                    rows.add(n);
                }
            }
        }
        final String q = search.toLowerCase(Locale.ROOT);
        rows.removeIf(n -> !n.toLowerCase(Locale.ROOT).contains(q));
        float ly = top + 36, room = ph - (ly - py) - 66, rowH = 28;
        peopleScroll = Math.max(0, Math.min(peopleScroll, Math.max(0, rows.size() * rowH - room)));
        if (rows.isEmpty()) {
            text(found == null ? "Reading the recording..." : "Nobody found", lx + 4, ly + 8, 12, MUTED);
        }
        for (int i = (int) Math.ceil(peopleScroll / rowH); i < rows.size(); i++) {
            float ry = ly + i * rowH - peopleScroll;
            if (ry + rowH > ly + room) {
                break;
            }
            final String n = rows.get(i);
            Cast.Change ch = people.cast.people.get(n);
            boolean hover = over(lx, ry, lw, rowH - 2);
            if (hover || n.equals(person)) {
                round(lx, ry, lw, rowH - 2, 6, n.equals(person) ? BUTTON : HOVER);
            }
            String mark = ch == null || ch.isEmpty() ? "" : ch.hide ? "hidden" : "changed";
            text(fit(n, 13, lw - 70), lx + 8, ry + 7, 13, TEXT);
            text(mark, lx + lw - 8 - width(mark, 11), ry + 8, 11, MUTED);
            hit(lx, ry, lw, rowH - 2, () -> {
                person = n;
                field = Field.NAME;
                skinOf = "";
            });
        }
        float rx = lx + lw + 24, rw = pw - 40 - lw - 24, ry = top;
        if (person == null) {
            text("Pick a player to change the name or skin", rx, ry + 8, 12, MUTED);
            ry += 40;
        } else {
            final Studio.Clip clip = people;
            final String who = person;
            final Cast.Change ch = people.cast.people.containsKey(person) ? people.cast.people.get(person) : new Cast.Change();
            text("Name to show", rx, ry, 11, MUTED);
            textField(ch.name, person, Field.NAME, rx, ry + 15, rw);
            ry += 54;
            text("Skin: " + (ch.skin == null ? "as recorded" : fit(ch.skin.getName().replaceAll("-[0-9a-f]{8}\\.png$", ""), 11, rw - 40)), rx, ry, 11, MUTED);
            float bw = button("Get", rx + rw - width("Get", 13) - 26, ry + 15, 28, false, this::skinOfPlayer);
            textField(skinOf, "Skin of this player name", Field.SKIN, rx, ry + 15, rw - bw - 8);
            float bx = rx + button("Choose a picture", rx, ry + 50, 28, false, () -> CastSource.pick((file, slim) -> setSkin(clip, who, file, slim))) + 8;
            if (ch.skin != null) {
                button("As recorded", bx, ry + 50, 28, false, () -> {
                    change().skin = null;
                    change().slim = null;
                    peopleChanged();
                });
                choice("Arms", ch.slim == null ? "Automatic" : ch.slim ? "Slim" : "Wide", rx, ry + 86, rw, () -> stepArms(-1), () -> stepArms(1));
            }
            ry += 120;
            Runnable flip = () -> {
                change().hide = !change().hide;
                peopleChanged();
            };
            choice("Show this player", ch.hide ? "No" : "Yes", rx, ry, rw, flip::run, flip::run);
            ry += 42;
        }
        final Cast cast = people.cast;
        text("EVERYONE", rx, ry, 11, MUTED);
        ry += 16;
        Action a = () -> cast.hidePlayers = !cast.hidePlayers, b = () -> cast.hideMobs = !cast.hideMobs, d = () -> cast.hideItems = !cast.hideItems;
        choice("Other players", cast.hidePlayers ? "Hidden" : "Shown", rx, ry, rw, a, a);
        choice("Mobs", cast.hideMobs ? "Hidden" : "Shown", rx, ry + 30, rw, b, b);
        choice("Items on the ground", cast.hideItems ? "Hidden" : "Shown", rx, ry + 60, rw, d, d);
        float by = py + ph - 48;
        float x = px + 20;
        x += button("Reset all", x, by, 30, false, () -> {
            people.cast = new Cast();
        }) + 8;
        button("Use for all clips of this recording", x, by, 30, false, () -> Studio.castForAll(people));
        String m = Studio.message();
        button("Done", px + pw - 20 - width("Done", 13) - 26, by, 30, true, this::closePeople);
        text(fit(m, 11, rw), rx, by - 16, 11, MUTED);
    }

    private void stepArms(int by) {
        Boolean s = change().slim;
        int at = step((s == null ? 0 : s ? 1 : 2) + by, 0, 3);
        change().slim = at == 0 ? null : (Boolean) (at == 1);
    }

    private void pickerPopup() {
        rect(0, 0, W, H, 0x80000000);
        hit(0, 0, W, H, () -> picker = false);
        float pw = 560, ph = Math.min(520, H - 120), px = (W - pw) / 2, py = (H - ph) / 2;
        round(px, py, pw, ph, 14, 0xF40B0B0B);
        outline(px, py, pw, ph, LINE);
        hit(px, py, pw, ph, () -> { });
        text("Add a replay", px + 20, py + 18, 16, TEXT);
        text("Your recordings, newest first", px + 20, py + 40, 12, MUTED);
        float top = py + 66, room = ph - 66 - 16, rowH = 40;
        pickerScroll = Math.max(0, Math.min(pickerScroll, Math.max(0, files.size() * rowH - room)));
        if (files.isEmpty()) {
            text("No recordings yet: press F6 in a game to record, or save an instant replay clip.", px + 20, top + 8, 12, MUTED);
        }
        SimpleDateFormat date = new SimpleDateFormat("d MMM, HH:mm", Locale.ROOT);
        int first = (int) (pickerScroll / rowH);
        for (int i = first; i < files.size(); i++) {
            float ry = top + i * rowH - pickerScroll;
            if (ry + rowH > top + room) {
                break;
            }
            final File f = files.get(i);
            boolean hover = over(px + 10, ry, pw - 20, rowH - 4);
            if (hover) {
                round(px + 10, ry, pw - 20, rowH - 4, 8, HOVER);
            }
            text(fit(f.getName().replaceAll("\\.sfr$", ""), 13, pw - 200), px + 22, ry + 6, 13, TEXT);
            text(date.format(new Date(f.lastModified())) + "  ·  " + Math.max(1, f.length() / 1024) + " KB", px + 22, ry + 22, 11, MUTED);
            String add = "Add";
            text(add, px + pw - 30 - width(add, 13), ry + 12, 13, hover ? TEXT : MUTED);
            hit(px + 10, ry, pw - 20, rowH - 4, () -> {
                picker = false;
                Studio.add(f);
                zoomed = false;
            });
        }
    }

    private void showInFolder(File f) {
        try {
            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                new ProcessBuilder("explorer.exe", "/select,", f.getAbsolutePath()).start();
            } else {
                boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
                new ProcessBuilder(mac ? "open" : "xdg-open", f.getParentFile().getAbsolutePath()).start();
            }
        } catch (Throwable t) {
            Studio.say("The video is in " + f.getParentFile().getAbsolutePath());
        }
    }

    // ---- input ----

    private boolean lookingAround() {
        return Freecam.on() && !Freecam.cursorFree();
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        layout();
        mx = unitsX(x);
        my = unitsY(y);
        if (lookingAround() || hidden) {
            if (button == 1 && lookingAround()) {
                Freecam.rightClick();
            } else if (button == 2 && lookingAround()) {
                Freecam.middleClick();
            }
            return;
        }
        if (button != 0) {
            return;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x && mx < h.x + h.w && my >= h.y && my < h.y + h.h) {
                if (h.action != null) {
                    h.action.run();
                    // render settings and the like are kept with the timeline
                    Studio.save();
                }
                return;
            }
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long timeSinceLastClick) {
        layout();
        mx = unitsX(x);
        my = unitsY(y);
        if (drag != Drag.NONE) {
            dragTo();
        }
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (drag != Drag.NONE && drag != Drag.SCRUB && dragMoved) {
            Studio.changed();
        }
        drag = Drag.NONE;
        dragClip = null;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || lookingAround()) {
            return;
        }
        if (people != null) {
            peopleScroll -= Math.signum(wheel) * 56;
            return;
        }
        if (picker) {
            pickerScroll -= Math.signum(wheel) * 80;
            return;
        }
        if (my > H - BOTTOM_H && pps > 0) {
            // zoom around the pointer, so the moment under it stays put
            double anchor = toT(Math.max(tlX0(), mx));
            pps = Math.max(0.5, Math.min(2000, wheel > 0 ? pps * 1.25 : pps / 1.25));
            zoomed = true;
            viewStart = Math.max(0, anchor - (mx - tlX0()) / pps);
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        boolean ctrl = isCtrlKeyDown(), shift = isShiftKeyDown();
        if (people != null) {
            typePeople(c, key);
            return;
        }
        if (key == Keyboard.KEY_ESCAPE && soundPanel) {
            soundPanel = false;
            Studio.save();
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (picker) {
                picker = false;
            } else if (lookingAround()) {
                Freecam.toggleCursor();
            } else if (Studio.selected >= 0) {
                Studio.selected = -1;
            } else {
                Studio.close();
            }
            return;
        }
        if (key == Keyboard.KEY_H) {
            hidden = !hidden;
            return;
        }
        if (picker || hidden) {
            return;
        }
        double tick = 0.05, sec = 1;
        if (key == Keyboard.KEY_SPACE) {
            Studio.togglePlay();
        } else if (key == Keyboard.KEY_S && !ctrl) {
            Studio.split();
        } else if (key == Keyboard.KEY_DELETE || key == Keyboard.KEY_BACK) {
            Studio.deleteSelected();
        } else if (key == Keyboard.KEY_Z && ctrl) {
            if (shift) {
                Studio.redo();
            } else {
                Studio.undo();
            }
        } else if (key == Keyboard.KEY_Y && ctrl) {
            Studio.redo();
        } else if (key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT) {
            Studio.playing = false;
            Studio.seek(Studio.playhead + (key == Keyboard.KEY_LEFT ? -1 : 1) * (shift ? sec : tick));
        } else if (key == Keyboard.KEY_HOME) {
            Studio.seek(0);
        } else if (key == Keyboard.KEY_END) {
            Studio.seek(Studio.length());
        } else if (key == Keyboard.KEY_F) {
            Freecam.toggle();
        } else if (key == Keyboard.KEY_TAB) {
            Freecam.toggleCursor();
        } else if (key == Keyboard.KEY_EQUALS || key == Keyboard.KEY_ADD) {
            pps = Math.min(2000, pps * 1.25);
            zoomed = true;
        } else if (key == Keyboard.KEY_MINUS || key == Keyboard.KEY_SUBTRACT) {
            pps = Math.max(0.5, pps / 1.25);
            zoomed = true;
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
