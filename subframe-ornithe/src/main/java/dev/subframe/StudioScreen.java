package dev.subframe;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * The replay editor's screen (see {@link Studio}): a top line with Add replay and Export, the game's own picture of the
 * moment, the picked clip's settings beside it, and the timeline (tracks T1 to T3, T3 on top) below. What belongs to the
 * video file is in the Export window.
 */
final class StudioScreen extends ReplayScreen {
    private static final float RULER_H = 20, LABEL_W = 30, GAP = 5;

    private enum Drag { NONE, SCRUB, MOVE, TRIM_IN, TRIM_OUT }

    private final Ui ui = controls.ui;
    // timeline view: seconds at the left edge and units per second
    private static double viewStart, pps = -1;
    /** The timeline length the view was last fitted to; the view refits when it changes, until it is zoomed. */
    private static double fittedTo = -1;
    private static boolean zoomed;
    /** H: the panels are hidden, the whole picture shows. */
    private static boolean hidden;
    private static boolean keys;
    private Drag drag = Drag.NONE;
    private Studio.Clip dragClip;
    private double grab;
    private boolean dragMoved;
    /** The window over the editor: the replays to add, the export. (The sound and the players have their own.) */
    private boolean picker, export;
    /** What to say before a very big export, or null. */
    private String[] big;
    private List<File> files = new ArrayList<>();
    private final ReplayGrid pictures = new ReplayGrid();
    private final Ui.Scroll pickerScroll = new Ui.Scroll(), sideScroll = new Ui.Scroll(), peopleScroll = new Ui.Scroll(), personScroll = new Ui.Scroll();
    private float trackH = 44, bottomH = 230, sideW = 250, sideC = 124;

    private static String time(double s) {
        s = Math.max(0, s);
        int m = (int) (s / 60);
        return String.format(Locale.ROOT, "%d:%05.2f", m, s - m * 60);
    }


    // ---- the screen ----

    @Override
    public void initGui() {
    }

    @Override
    public void onGuiClosed() {
        ui.forget();
    }

    private boolean window() {
        return picker || export || soundPanel || people != null;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        try {
            Studio.frame();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("[studio] preview step failed", t);
        }
        CastSource.poll();
        // the editor itself names people as recorded
        Cast.plainText = true;
        // the game's picture of this frame (the world and its HUD), taken before the editor covers the window
        boolean live = !hidden && mc.theWorld != null && Studio.top(Studio.playhead) != null && copyFrame();
        ui.begin(this, mouseX, mouseY);
        try {
            if (hidden) {
                // the whole window shows the game as it drew itself
                if (mc.theWorld == null || Studio.top(Studio.playhead) == null) {
                    ui.rect(0, 0, ui.sw, ui.sh, 0xFF050609);
                    ui.centred(emptyMessage(), ui.sw / 2, ui.sh / 2, 14, false, 0xFFB0B0B8);
                }
                ui.popup(12, ui.sh - 42, ui.width("H: show the editor", 12.5f, false) + 22, 30);
                ui.mid("H: show the editor", 23, ui.sh - 27, 12.5f, false, Ui.text);
                return;
            }
            trackH = Math.max(30, Math.min(52, (ui.sh * 0.42f - 44 - RULER_H - 16) / Studio.TRACKS - GAP));
            bottomH = 44 + RULER_H + 6 + Studio.TRACKS * (trackH + GAP) + 8;
            sideW = Math.max(226, Math.min(280, ui.sw * 0.2f));
            sideC = Math.max(124, Math.min(sideW - 88, ui.width("As recorded", 13.5f, false) + 44)); // room for its longest words in either font
            ui.under(window());
            preview(live);
            side();
            bottom();
            top();
            if (keys) {
                keyList();
            }
            String msg = Studio.message();
            if (!msg.isEmpty() && people == null) {
                msg = ui.fit(msg, 13.5f, false, ui.sw - 60);
                float w = ui.width(msg, 13.5f, false) + 28, x = (ui.sw - w) / 2, y = ui.sh - bottomH - 42;
                ui.popup(x, y, w, 32);
                ui.mid(msg, x + 14, y + 16, 13.5f, false, Ui.text);
            }
            if (window()) {
                ui.over(this::closeWindow);
                ui.rect(0, 0, ui.sw, ui.sh, 0x80000000);
                if (picker) {
                    pickerWindow();
                } else if (export) {
                    exportWindow();
                } else if (soundPanel) {
                    soundWindow();
                } else {
                    peopleWindow();
                }
            }
        } finally {
            Cast.plainText = false;
            ui.end();
        }
    }

    private void closeWindow() {
        ui.commit();
        if (big != null) {
            big = null;
            return;
        }
        picker = export = soundPanel = false;
        people = null;
        Studio.save();
    }

    // ---- the preview ----

    private String emptyMessage() {
        if (mc.theWorld != null) {
            return "No clip here";
        }
        return Studio.clips.isEmpty() ? "Add a replay to start" : Studio.top(Studio.playhead) == null ? "No clip here" : "Loading the replay...";
    }

    /** A copy of the frame the game drew (window sized), shown scaled down in the preview. */
    private static int frameTex, frameW, frameH;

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

    /** The whole frame, scaled down to fit between the panels with its shape kept, on a plain ground. */
    private void preview(boolean live) {
        float ay = Ui.TOP, aw = ui.sw - sideW, ah = ui.sh - bottomH - ay, pad = ui.sh < 520 ? 8 : 14;
        ui.rect(0, ay, aw, ah, Ui.light ? 0xFFDADAD6 : 0xFF050609);
        float aspect = mc.displayWidth / (float) Math.max(1, mc.displayHeight);
        float bw = Math.max(1, aw - 2 * pad), bh = Math.max(1, ah - 2 * pad), pw = bw, ph = bw / aspect;
        if (ph > bh) {
            ph = bh;
            pw = bh * aspect;
        }
        float px = snapped((aw - pw) / 2), py = snapped(ay + (ah - ph) / 2);
        pw = snapped(pw);
        ph = snapped(ph);
        ui.rect(px, py, pw, ph, 0xFF000000);
        if (live) {
            drawFrame(px, py, pw, ph);
        } else {
            ui.centred(emptyMessage(), px + pw / 2, py + ph / 2 - (Studio.clips.isEmpty() ? 18 : 0), 14, false, 0xFFB0B0B8);
            if (Studio.clips.isEmpty()) {
                float w = ui.buttonWidth("plus", "Add replay");
                ui.button(px + (pw - w) / 2, py + ph / 2, w, Ui.H, "plus", "Add replay", Ui.PLAIN, this::openPicker);
            }
        }
    }

    /** On a whole window pixel. */
    private float snapped(float v) {
        return Math.round(v * ui.k) / ui.k;
    }

    private void drawFrame(float x, float y, float w, float h) {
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
            GL11.glVertex2f(x, y);
            GL11.glTexCoord2f(0, 0);
            GL11.glVertex2f(x, y + h);
            GL11.glTexCoord2f(1, 0);
            GL11.glVertex2f(x + w, y + h);
            GL11.glTexCoord2f(1, 1);
            GL11.glVertex2f(x + w, y);
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    // ---- the top line ----

    private void top() {
        ui.rect(0, 0, ui.sw, Ui.TOP, 0xFF000000 | Ui.panel);
        int n = Studio.clips.size();
        String label = exportLabel();
        float ew = ui.buttonWidth("share", label), aw = ui.buttonWidth("plus", "Add replay"), x = ui.sw - 12 - ew;
        ui.topBar(0, 0, x - aw - 8, null, "Editor", n == 0 ? null : n + (n == 1 ? " clip, " : " clips, ") + time(Studio.length()), Studio::close, null);
        ui.hair(0, Ui.TOP, ui.sw);
        ui.button(x, 7, ew, Ui.H, "share", label, Ui.MAIN, () -> {
            export = true;
            Studio.say("");
            big = null;
        });
        ui.button(x - 8 - aw, 7, aw, Ui.H, "plus", "Add replay", Ui.PLAIN, this::openPicker);
    }

    private static String exportLabel() {
        return Studio.rendering() ? "Exporting " + Math.round(Studio.renderProgress * 100) + "%" : "Export";
    }

    // ---- the picked clip ----

    private static final String[] VIEWS = {"As recorded", "First person", "Behind", "In front"}, WEATHER = {"As recorded", "Clear", "Rain", "Snow"};

    private void side() {
        float x = ui.sw - sideW, y = Ui.TOP, h = ui.sh - bottomH - y;
        ui.rect(x, y, sideW, h, 0xFF000000 | Ui.panel);
        ui.hairDown(x, y, h);
        final Studio.Clip c = Studio.selectedClip();
        CameraPath path = c == null ? null : pathOf(c.file);
        boolean points = path != null && path.size() >= 2;
        int rows = c == null ? 3 : points ? 8 : 7;
        ui.scroll(sideScroll, x + 1, y + 1, sideW - 4, h - 1, (c == null ? 46 : 58) + rows * 36 + 8);
        float lx = x + 14, rx = ui.sw - 14, at = y + 10 - sideScroll.at;
        if (c == null) {
            ui.mid(Studio.clips.isEmpty() ? "No clips yet" : "Pick a clip to change it", lx, at + 14, 13.5f, false, Ui.muted);
            at += 36;
        } else {
            ui.mid(ui.fit(ReplayGrid.title(c.file), 14, true, rx - lx), lx, at + 9, 14, true, Ui.text);
            ui.mid(ui.fit(time(c.in) + " to " + time(c.out) + " of " + time(Studio.fileLength(c)), 12, false, rx - lx), lx, at + 28, 12, false, Ui.faint);
            at += 48;
            String[] speeds = new String[Studio.SPEEDS.length];
            int on = -1;
            for (int i = 0; i < speeds.length; i++) {
                speeds[i] = speedText(Studio.SPEEDS[i]);
                on = Math.abs(Studio.SPEEDS[i] - c.speed) < 1e-6 ? i : on;
            }
            at = pick("Speed", lx, rx, at, speedText(c.speed), speeds, on, i -> Studio.setSpeed(c, Studio.SPEEDS[i]));
            int n = c.cast.changed();
            ui.mid("Players", lx, at + 18, 13.5f, false, Ui.text);
            ui.button(rx - sideC, at + 3, sideC, Ui.H, null, n > 0 ? n + " changed" : c.cast.isEmpty() ? "As recorded" : "Some hidden", Ui.PLAIN, () -> openPeople(c));
            at += 36;
            at = pick("Time", lx, rx, at, TIMES[timeStep(c)], TIMES, timeStep(c), i -> {
                Studio.remember();
                c.time = TIME_AT[i];
                Studio.save();
            });
            at = pick("Weather", lx, rx, at, WEATHER[c.weather + 1], WEATHER, c.weather + 1, i -> {
                Studio.remember();
                c.weather = i - 1;
                Studio.save();
            });
            if (points) {
                final CameraPath p = path;
                at = sw("Camera points", lx, rx, at, p.used, "The clip's camera moves along its " + p.size() + " points", () -> usePoints(c, p));
            }
        }
        int view = Math.max(0, Math.min(3, Replay.viewerView + 1));
        at = pick("View", lx, rx, at, VIEWS[view], VIEWS, view, i -> {
            if (!Freecam.on()) {
                Replay.chooseView(i - 1);
            }
        });
        at = sw("Fly around", lx, rx, at, Freecam.on() && !moving(), "Look at the scene from anywhere (F)", this::toggleFree);
        ui.mid("Sound", lx, at + 18, 13.5f, false, Ui.text);
        ui.button(rx - sideC, at + 3, sideC, Ui.H, "sound", soundSummary(), Ui.PLAIN, () -> soundPanel = true);
        if (ui.hover(rx - sideC, at + 3, sideC, Ui.H)) {
            ui.tip("Volumes: game, desktop, microphone");
        }
        ui.scrollEnd(sideScroll);
    }

    private float pick(String name, float lx, float rx, float y, String shown, String[] options, int selected, Ui.Pick act) {
        ui.mid(name, lx, y + 18, 13.5f, false, Ui.text);
        ui.drop("side " + name, rx - sideC, y + 3, sideC, Ui.H, shown, options, selected, true, act);
        return y + 36;
    }

    private float sw(String name, float lx, float rx, float y, boolean on, String hint, Ui.Act act) {
        ui.mid(name, lx, y + 18, 13.5f, false, Ui.text);
        ui.hit(lx, y, rx - lx, 36, act);
        ui.toggle(rx - 38, y + 7, on, act);
        if (ui.hover(lx, y, rx - lx, 36)) {
            ui.tip(hint);
        }
        return y + 36;
    }

    /** The camera points of the picked clip's recording, read when it is picked. */
    private File pathFile;
    private CameraPath path;

    private CameraPath pathOf(File f) {
        Replay r = Replay.active;
        if (r != null && f.equals(r.recordingFile())) {
            return r.cameraPath();
        }
        if (!f.equals(pathFile)) {
            pathFile = f;
            path = CameraPath.load(f);
        }
        return path;
    }

    private void usePoints(Studio.Clip c, CameraPath p) {
        p.used = !p.used;
        p.save(c.file);
        Replay r = Replay.active;
        if (r != null && p == r.cameraPath()) {
            r.setPathOn(p.used);
            if (!p.used) {
                Freecam.exit();
            }
        }
    }

    private static boolean moving() {
        return Replay.active != null && Replay.active.pathOn();
    }

    /** The free camera on, or back to what the clip shows. */
    private void toggleFree() {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        if (moving()) {
            r.setPathOn(false);
            Freecam.start();
        } else if (Freecam.on()) {
            Freecam.exit();
            r.setPathOn(r.cameraPath().used);
        } else {
            Freecam.start();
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

    // ---- the bottom: the playhead's buttons and the timeline ----

    private float tlX0() {
        return 14 + LABEL_W;
    }

    private float tlX1() {
        return ui.sw - 14;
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
        return ui.sh - bottomH + 44 + RULER_H + 6 + (Studio.TRACKS - 1 - track) * (trackH + GAP);
    }

    private float tool(float x, float y, String icon, String label, String hint, boolean enabled, Ui.Act act) {
        float w = label == null ? 34 : ui.buttonWidth(icon, label);
        ui.button(x, y, w, Ui.H, icon, label, Ui.QUIET, enabled, act);
        if (ui.hover(x, y, w, Ui.H)) {
            ui.tip(hint);
        }
        return x + w + 2;
    }

    private void bottom() {
        if (pps <= 0 || !zoomed && (Math.abs(Studio.length() - fittedTo) > 1e-6 || Math.abs(toX(viewStart + Math.max(20, Studio.length() * 1.08)) - tlX1()) > 1)) {
            fitView();
        }
        float y = ui.sh - bottomH;
        ui.rect(0, y, ui.sw, bottomH, 0xFF000000 | Ui.panel);
        ui.hair(0, y, ui.sw);
        float x = 14, ty = y + 7;
        boolean words = ui.sw > 760, any = Studio.selectedClip() != null;
        ui.button(x, ty, 40, Ui.H, Studio.playing ? "pause!" : "play!", null, Ui.PLAIN, Studio::togglePlay);
        if (ui.hover(x, ty, 40, Ui.H)) {
            ui.tip(Studio.playing ? "Pause (Space)" : "Play (Space)");
        }
        x += 52;
        x += ui.mid(time(Studio.playhead), x, ty + 15, 14, true, Ui.text);
        x += ui.mid(" / " + time(Studio.length()), x, ty + 15, 14, false, Ui.faint) + 14;
        x = tool(x, ty, "split", words ? "Split" : null, "Cut the clip in two at the playhead (S)", !Studio.clips.isEmpty(), Studio::split);
        x = tool(x, ty, "trash", words ? "Delete" : null, "Take the picked clip off the timeline (Delete)", any, Studio::deleteSelected);
        x = tool(x, ty, "undo", null, "Undo (Ctrl+Z)", true, Studio::undo);
        x = tool(x, ty, "redo", null, "Make it again (Ctrl+Y)", true, Studio::redo);
        x = tool(x, ty, "fit", null, "Show the whole timeline", true, this::fitView);
        tool(ui.sw - 14 - 34, ty, "keys", null, "Keys", true, () -> keys = !keys);
        String help = "Drag a clip to move it, its ends to trim it";
        if (x + ui.width(help, 12.5f, false) + 60 < ui.sw) {
            ui.right(help, ui.sw - 56, ty + 15, 12.5f, false, Ui.faint);
        }
        // the ruler and the tracks
        float ry = y + 44, x0 = tlX0(), x1 = tlX1(), end = trackY(0) + trackH;
        ui.hair(0, ry, ui.sw);
        ui.hit(x0, ry, x1 - x0, RULER_H + 6, this::startScrub);
        for (int i = 0; i < Studio.TRACKS; i++) {
            float yy = trackY(i);
            ui.round(x0, yy, x1 - x0, trackH, Math.min(6, Ui.rs), Ui.card);
            ui.mid("T" + (i + 1), 14, yy + trackH / 2, 12, false, Ui.faint);
            if (ui.hover(0, yy, x0, trackH)) {
                ui.tip("A clip on a higher track covers the ones below");
            }
            ui.hit(x0, yy, x1 - x0, trackH, () -> {
                Studio.selected = -1;
                startScrub();
            });
        }
        // what is out of the view is cut at its edges
        ui.clip(x0, ry, x1 - x0, end - ry);
        double stepS = niceStep(70 / pps);
        for (double t = Math.floor(viewStart / stepS) * stepS; toX(t) < x1; t += stepS) {
            float tx = toX(t);
            ui.rect(toX(t + stepS / 2), ry + RULER_H - 3, 1 / ui.k, 4, Ui.alpha(Ui.text, 0x30));
            ui.rect(tx, ry + RULER_H - 7, 1 / ui.k, 8, Ui.alpha(Ui.text, 0x58));
            ui.mid(time(t).replaceAll("\\.00$", ""), tx + 4, ry + 10, 11, false, Ui.faint);
        }
        // clips, lower tracks first, so the higher ones are drawn over them and their hits win
        List<Studio.Clip> order = new ArrayList<>(Studio.clips);
        Collections.sort(order, (a, b) -> Integer.compare(a.track, b.track));
        for (final Studio.Clip c : order) {
            drawClip(c, x0, x1);
        }
        float px = snapped(toX(Studio.playhead));
        ui.rect(px - 1, ry + 4, 2, end - ry, Ui.light ? Ui.accent : 0xFFFFFFFF);
        ui.round(px - 4, ry + 3, 8, 13, 3, Ui.light ? Ui.accent : 0xFFFFFFFF);
        ui.unclip();
    }

    private void drawClip(final Studio.Clip c, float x0, float x1) {
        float sx0 = toX(c.at), sx1 = toX(c.end()), cw = Math.max(3, sx1 - sx0);
        sx1 = sx0 + cw;
        if (sx1 <= x0 || sx0 >= x1) {
            return;
        }
        float cy = trackY(c.track) + 2, ch = trackH - 4, vx0 = Math.max(x0, sx0), vx1 = Math.min(x1, sx1), r = Math.min(6, Ui.rs);
        boolean sel = Studio.selectedClip() == c, hover = drag == Drag.NONE && ui.hover(vx0, cy, vx1 - vx0, ch);
        int fill = Ui.mix(0xFF000000 | Ui.panel, Ui.accent, hover ? 0.4f : 0.3f);
        ui.round(sx0, cy, cw, ch, r, fill);
        if (!c.placeholder && cw > 8) {
            GlStateManager.pushMatrix();
            GlStateManager.scale(1 / ui.k, 1 / ui.k, 1);
            strip(c, sx0 + 1, cy + 1, cw - 2, ch - 2, r - 1, fill, x0, x1);
            GlStateManager.popMatrix();
            GlStateManager.enableBlend();
        }
        ui.outline(sx0, cy, cw, ch, r, sel ? 2 : 1, sel ? Ui.ink() : hover ? Ui.alpha(Ui.text, 0x90) : Ui.alpha(Ui.accent, 0x70));
        // trimming: a grip shows at the end under the pointer
        if (hover && cw > 24) {
            if (Math.abs(ui.mx - sx0) <= 7) {
                ui.round(sx0 + 3, cy + 6, 3, ch - 12, 1.5f, 0xFFFFFFFF);
            } else if (Math.abs(ui.mx - sx1) <= 7) {
                ui.round(sx1 - 6, cy + 6, 3, ch - 12, 1.5f, 0xFFFFFFFF);
            }
        }
        String label = ReplayGrid.title(c.file) + (c.speed != 1 ? "  " + speedText(c.speed) : "") + (c.placeholder ? "  (reading...)" : "");
        float lx = vx0 + 5, room = vx1 - lx - 5;
        if (room > 22) {
            String name = ui.fit(label, 11, false, room - 12);
            ui.round(lx, cy + 4, Math.min(room, ui.width(name, 11, false) + 12), 17, 5, 0xB8000000);
            ui.mid(name, lx + 6, cy + 12.5f, 11, false, 0xFFFFFFFF);
        }
        final int index = Studio.clips.indexOf(c);
        ui.hit(vx0, cy, vx1 - vx0, ch, () -> pressClip(index));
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
        net.minecraft.util.ResourceLocation cover = s.done ? null : StudioThumbs.meanwhile(c.file);
        if (s.count <= 0 && cover == null) {
            return;
        }
        int px0 = Math.round(x * ui.k), px1 = Math.round((x + w) * ui.k), py0 = Math.round(y * ui.k), py1 = Math.round((y + h) * ui.k);
        int th = py1 - py0;
        int vx0 = Math.max(px0, (int) Math.floor(viewX0 * ui.k)), vx1 = Math.min(px1, (int) Math.ceil(viewX1 * ui.k));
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
            double mid = c.in + ((a0 + tw / 2.0) / ui.k - start) / pps * c.speed;
            double at = Math.max(0, Math.min(c.out - 1e-3, mid));
            net.minecraft.util.ResourceLocation pic = s.done || at < s.count ? StudioThumbs.at(s, at) : cover;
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
        corners(px0, py0, px1, py1, Math.round(r * ui.k), under);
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

    private void startScrub() {
        drag = Drag.SCRUB;
        Studio.playing = false;
        Studio.seek(toT(ui.mx));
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
        if (Math.abs(ui.mx - cx0) <= edge) {
            drag = Drag.TRIM_IN;
        } else if (Math.abs(ui.mx - cx1) <= edge) {
            drag = Drag.TRIM_OUT;
        } else {
            drag = Drag.MOVE;
            grab = toT(ui.mx) - c.at;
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
            Studio.seek(toT(ui.mx));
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
        double t = toT(ui.mx);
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
                if (ui.my >= ty - 3 && ui.my < ty + trackH + 3) {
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

    private void keyList() {
        String[][] list = {
                {"Space", "Play, pause"},
                {"Left, Right", "A little back, on (Shift: 1 s)"},
                {"Home, End", "Go to the start, the end"},
                {"S", "Split at the playhead"},
                {"Delete", "Take the clip off"},
                {"Ctrl+Z, Ctrl+Y", "Undo, make again"},
                {"Shift", "While dragging: no snapping"},
                {"Wheel, + and -", "Zoom the timeline"},
                {"F", "Fly around, back"},
                {"Tab", "Steer with the mouse, or stop"},
                {"H", "Hide the editor"},
                {"Esc", "Back"}};
        ReplayControls.keyTable(ui, list, ui.sh - bottomH, () -> keys = false);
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
        pictures.files(files, Collections.<String>emptySet());
        pickerScroll.jump(0);
        picker = true;
    }

    private void pickerWindow() {
        float w = Math.min(520, ui.sw - 24), h = Math.min(480, ui.sh - 24), x = (ui.sw - w) / 2, y = (ui.sh - h) / 2, rowH = 52;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "plus", "Add replay", files.isEmpty() ? null : "It goes behind the last clip", null, this::closeWindow);
        if (files.isEmpty()) {
            ui.centred("No replays yet", ui.sw / 2, ui.sh / 2, 14, false, Ui.muted);
            return;
        }
        float top = y + Ui.TOP + 1, room = h - Ui.TOP - 2;
        ui.scroll(pickerScroll, x + 1, top, w - 4, room, files.size() * rowH + 12);
        for (int i = (int) (pickerScroll.at / rowH); i < files.size(); i++) {
            float ry = top + 6 + i * rowH - pickerScroll.at;
            if (ry > top + room) {
                break;
            }
            final File f = files.get(i);
            boolean hv = ui.hover(x + 8, ry, w - 24, rowH);
            if (hv) {
                ui.round(x + 8, ry, w - 24, rowH, Ui.rs, Ui.card);
            }
            pictures.picture(ui, f, x + 14, ry + 6, 71, 40);
            ui.mid(ui.fit(ReplayGrid.title(f), 14, false, w - 200), x + 98, ry + 18, 14, false, Ui.text);
            String len = pictures.length(f);
            ui.mid((len == null || len.isEmpty() ? "" : len + ", ") + pictures.lineOf(f), x + 98, ry + 36, 12, false, Ui.faint);
            ui.right("Add", x + w - 30, ry + rowH / 2, 13.5f, false, hv ? Ui.ink() : Ui.muted);
            ui.hit(x + 8, ry, w - 24, rowH, () -> {
                picker = false;
                Studio.add(f);
                Studio.save();
                zoomed = false;
            });
        }
        ui.scrollEnd(pickerScroll);
    }

    // ---- the video file ----

    private void exportWindow() {
        float row = 50, w = Math.min(600, ui.sw - 24), h = Ui.TOP + 4 * row + 4 + 56, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2, lx = x + 20, rx = x + w - 20;
        if (big != null) {
            ReplayMenuScreen.question(ui, "This is a big export", big, "Export anyway", this::startExport, () -> big = null);
            return;
        }
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "share", "Export", time(Studio.length()), null, this::closeWindow);
        float at = y + Ui.TOP + 2, room = w - 40 - 172;
        boolean blur = Studio.BLUR[Studio.blur] > 1;
        int[] order = {0, 1, 2, 4, 3};
        String[] names = new String[order.length];
        int on = 0;
        for (int i = 0; i < order.length; i++) {
            names[i] = Studio.SIZES[order[i]];
            on = order[i] == Studio.size ? i : on;
        }
        int[] px = Studio.SIZE_PX[Studio.size];
        ui.label(lx, at, 170, row, "Resolution", px[0] == 0 ? mc.displayWidth + " x " + mc.displayHeight : px[0] + " x " + px[1]);
        ui.choice("studio size", rx, at + 10, room, names, on, null, true, i -> {
            Studio.size = order[i];
            Studio.save();
        });
        at += row;
        ui.hair(lx, at, w - 40);
        ui.label(lx, at, 170, row, "Frame rate", blur ? "30 or 60 with motion blur" : "Up to 1,000,000");
        ReplayMenuScreen.rates(ui, "studio fps", rx, at + 10, room, blur ? SubFrameMod.BLEND_FPS : ReplayMenuScreen.FPS, Studio.outputFps(), !blur, v -> {
            Studio.rate = v;
            Studio.save();
        }, () -> Studio.say("Type a frame rate from 1 to 1,000,000"));
        at += row;
        ui.hair(lx, at, w - 40);
        ui.label(lx, at, 200, row, "Motion blur", blur ? "Moments in each frame" : "Sharp frames, any frame rate");
        String[] blurs = new String[Studio.BLUR.length];
        for (int i = 0; i < blurs.length; i++) {
            blurs[i] = Studio.BLUR[i] == 1 ? "Off" : String.valueOf(Studio.BLUR[i]);
        }
        ui.choice("studio blur", rx, at + 10, room - 30, blurs, Studio.blur, null, true, i -> {
            Studio.blur = i;
            Studio.save();
        });
        at += row;
        ui.hair(lx, at, w - 40);
        ui.label(lx, at, 300, row, "Show the HUD", "Hearts, items, chat and the crosshair");
        Ui.Act hud = () -> {
            Studio.hud = 1 - Studio.hud;
            Studio.save();
        };
        ui.hit(lx, at, w - 40, row, hud);
        ui.toggle(rx - 38, at + 14, Studio.hud == 0, hud);
        at += row + 2;
        ui.hair(x, at, w);
        float cy = at + 29, bw = 118;
        if (Studio.rendering()) {
            String s = Studio.renderState;
            String label = s.equals("starting") ? "Starting..." : s.equals("queued") ? "Waiting..." : s.equals("joining") ? "Joining the parts..." : "Exporting " + Math.round(Studio.renderProgress * 100) + "%";
            ui.mid(label, lx, cy - 9, 13.5f, false, Ui.text);
            ui.right("You can keep playing", rx, cy - 9, 12.5f, false, Ui.faint);
            ui.round(lx, cy + 7, w - 40, 6, 3, Ui.off);
            ui.round(lx, cy + 7, Math.max(6, (w - 40) * (float) Studio.renderProgress), 6, 3, Ui.accent);
            return;
        }
        boolean done = "done".equals(Studio.renderState) && Studio.renderOut != null;
        String said = Studio.message();
        String line = !said.isEmpty() ? said : done ? "Saved " + Studio.renderOut.getName() : "Runs in the background, you can keep playing";
        ui.button(rx - bw, cy - 18, bw, 36, "share", "Export", Ui.MAIN, !Studio.clips.isEmpty(), () -> {
            big = Studio.bigRender();
            if (big == null) {
                startExport();
            }
        });
        float end = rx - bw - 10;
        if (done) {
            ui.button(end - 90, cy - Ui.H / 2, 90, Ui.H, "folder", "Show", Ui.PLAIN, () -> showInFolder(Studio.renderOut));
            end -= 100;
        }
        ui.mid(ui.fit(line, 12.5f, false, end - lx), lx, cy, 12.5f, false, Ui.muted);
    }

    private void startExport() {
        big = null;
        Studio.save();
        Studio.render();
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
        return Studio.volGame == 1 && Studio.volDesktop == 1 && Studio.volMic == 1 ? "All 100%" : Studio.volGame + Studio.volDesktop + Studio.volMic <= 0 ? "Off" : "Changed";
    }

    private void volume(String name, float x, float y, float w, float v, Ui.Slide set) {
        ui.mid(name, x, y + 18, 14, false, Ui.text);
        ui.slider("studio " + name, x + 130, y + 7, w - 130 - 60, v / 2, f -> {
            float to = Math.round(f * 40) / 20f;
            set.run(Math.abs(to - 1f) < 0.06f ? 1f : to);
        }, Studio::save);
        ui.right(percent(v), x + w, y + 18, 13, false, Ui.muted);
    }

    private void soundWindow() {
        float w = Math.min(430, ui.sw - 24), h = Ui.TOP + 8 + 3 * 36 + 8 + 48, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2, lx = x + 20, lw = w - 40;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "sound", "Sound", "Here and in the video", null, this::closeWindow);
        float at = y + Ui.TOP + 6;
        volume("Game", lx, at, lw, Studio.volGame, v -> Studio.volGame = v);
        volume("Desktop", lx, at + 36, lw, Studio.volDesktop, v -> Studio.volDesktop = v);
        volume("Microphone", lx, at + 72, lw, Studio.volMic, v -> Studio.volMic = v);
        at = y + h - 48;
        ui.hair(x, at, w);
        // the picked clip's recording: its tracks can be deleted (for every timeline and the viewer)
        final Studio.Clip c = Studio.selectedClip();
        AudioTracks a = c == null ? null : AudioTracks.load(c.file);
        if (a == null) {
            ui.mid(ui.fit(c == null ? "Pick a clip to delete a sound from its replay" : "Desktop and microphone were not recorded", 12.5f, false, lw), lx, at + 24, 12.5f, false, Ui.faint);
            return;
        }
        float bx = lx;
        for (final String t : a.tracks) {
            final String key = c.file.getAbsolutePath() + "|" + t;
            final boolean armed = key.equals(armedDelete) && System.currentTimeMillis() - armedAt < 4000;
            String label = armed ? "Sure? Gone for good" : "Delete " + AudioTracks.label(t).toLowerCase(Locale.ROOT);
            float bw = Math.min(lw / 2 - 4, ui.buttonWidth("trash", label));
            ui.button(bx, at + 9, bw, Ui.H, "trash", label, armed ? Ui.BAD : Ui.PLAIN, () -> {
                if (armed) {
                    AudioTracks.deleteTrack(c.file, t);
                    AudioPlayer.reload();
                    armedDelete = null;
                    Studio.say(AudioTracks.label(t) + " deleted");
                } else {
                    armedDelete = key;
                    armedAt = System.currentTimeMillis();
                }
            });
            bx += bw + 8;
        }
    }

    // ---- the players of a clip ----

    /** The clip whose players window is open, null when it is closed. */
    private Studio.Clip people;
    /** The player picked in the list. */
    private String person;
    private String search = "", skinOf = "";

    private void openPeople(Studio.Clip c) {
        Studio.remember();
        people = c;
        person = null;
        search = skinOf = "";
        peopleScroll.jump(0);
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

    private void skinOfPlayer(final Studio.Clip c, final String who, String name) {
        name = name.trim().replaceAll("[^A-Za-z0-9_]", "");
        if (!name.isEmpty()) {
            CastSource.ofPlayer(name, (file, slim) -> setSkin(c, who, file, slim));
        }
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

    /** The names in the clip: the changed ones first, then who is around at this moment, then the rest. */
    private List<String> names(List<String> found) {
        List<String> rows = new ArrayList<>();
        for (java.util.Map.Entry<String, Cast.Change> e : people.cast.people.entrySet()) {
            if (!e.getValue().isEmpty()) {
                rows.add(e.getKey());
            }
        }
        if (found != null) {
            for (Object o : mc.theWorld == null ? Collections.emptyList() : mc.theWorld.playerEntities) {
                String n = ((net.minecraft.entity.player.EntityPlayer) o).getName();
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
        return rows;
    }

    private void peopleWindow() {
        float w = Math.min(640, ui.sw - 24), h = Math.min(500, ui.sh - 24), x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "people", "Players", "Only the video changes, nobody's account does", null, this::closeWindow);
        float lw = Math.min(220, w * 0.36f), top = y + Ui.TOP, foot = y + h - 48;
        ui.field("people search", x + 14, top + 12, lw - 28, Ui.H, search, "Search", null, s -> {
            search = s;
            peopleScroll.jump(0);
        }, 16);
        List<String> found = CastSource.people(people.file), rows = names(found);
        float ly = top + 12 + Ui.H + 8, room = foot - ly, rowH = 30;
        if (rows.isEmpty()) {
            ui.mid(found == null ? "Reading the replay..." : "Nobody found", x + 18, ly + 14, 12.5f, false, Ui.muted);
        }
        ui.scroll(peopleScroll, x + 1, ly, lw - 4, room, rows.size() * rowH + 6);
        for (int i = (int) (peopleScroll.at / rowH); i < rows.size(); i++) {
            float ry = ly + i * rowH - peopleScroll.at;
            if (ry > ly + room) {
                break;
            }
            final String n = rows.get(i);
            Cast.Change ch = people.cast.people.get(n);
            ui.row(x + 8, ry, lw - 22, rowH, null, n, ch == null || ch.isEmpty() ? null : ch.hide ? "hidden" : "changed", n.equals(person), 0, () -> {
                person = n;
                skinOf = "";
            });
        }
        ui.scrollEnd(peopleScroll);
        ui.hairDown(x + lw, top, foot - top);
        ui.hair(x, foot, w);
        personSide(x + lw, top + 1, w - lw, foot - top - 1);
        ui.button(x + 12, foot + 9, 90, Ui.H, null, "Reset all", Ui.QUIET, () -> {
            people.cast = new Cast();
            Cast.use(people.cast);
            Studio.save();
        });
        String all = "Use for all clips of this replay";
        ui.button(x + 108, foot + 9, Math.min(ui.buttonWidth(null, all), w - 108 - 100), Ui.H, null, all, Ui.QUIET, () -> {
            Studio.castForAll(people);
            Studio.save();
        });
        ui.button(x + w - 14 - 80, foot + 9, 80, Ui.H, null, "Done", Ui.MAIN, this::closeWindow);
    }

    /** The picked player's name, skin and whether they show; below it, who is shown at all. */
    private void personSide(float x, float y, float w, float h) {
        final Cast cast = people.cast;
        final Studio.Clip clip = people;
        final String who = person;
        final Cast.Change ch = who != null && cast.people.containsKey(who) ? cast.people.get(who) : new Cast.Change();
        float rowH = 38, lx = x + 18, rx = x + w - 20;
        int rows = who == null ? 4 : ch.skin == null ? 8 : 9;
        ui.scroll(personScroll, x + 1, y, w - 4, h, 16 + rows * rowH);
        float at = y + 6 - personScroll.at, fw = Math.min(190, (rx - lx) * 0.6f);
        if (who == null) {
            ui.mid("Pick a player to change their name or skin", lx, at + rowH / 2, 13, false, Ui.muted);
            at += rowH;
        } else {
            ui.mid("Name", lx, at + rowH / 2, 13.5f, false, Ui.text);
            ui.field("person name " + who, rx - fw, at + 4, fw, Ui.H, ch.name, who, null, s -> {
                change().name = s;
                peopleChanged();
            }, 40);
            at += rowH;
            ui.mid("Skin", lx, at + rowH / 2, 13.5f, false, Ui.text);
            String skin = ch.skin == null ? "As recorded" : ch.skin.getName().replaceAll("-[0-9a-f]{8}\\.png$", "");
            if (ch.skin != null) {
                ui.button(rx - 70, at + 4, 70, Ui.H, null, "Reset", Ui.QUIET, () -> {
                    change().skin = null;
                    change().slim = null;
                    peopleChanged();
                });
            }
            ui.right(ui.fit(skin, 13, false, rx - lx - 60 - (ch.skin == null ? 0 : 78)), rx - (ch.skin == null ? 0 : 78), at + rowH / 2, 13, false, Ui.muted);
            at += rowH;
            ui.field("person skin " + who, lx, at + 4, rx - lx - 52, Ui.H, skinOf, "Skin of a player: type a name", s -> {
                skinOf = s;
                skinOfPlayer(clip, who, s);
            }, s -> skinOf = s, 16);
            ui.button(rx - 46, at + 4, 46, Ui.H, null, "Get", Ui.PLAIN, () -> {
                if (ui.typing()) {
                    ui.commit();
                } else {
                    skinOfPlayer(clip, who, skinOf);
                }
            });
            at += rowH;
            ui.button(lx, at + 4, ui.buttonWidth("folder", "Choose a picture"), Ui.H, "folder", "Choose a picture", Ui.PLAIN, () -> CastSource.pick((file, slim) -> setSkin(clip, who, file, slim)));
            at += rowH;
            if (ch.skin != null) {
                ui.mid("Arms", lx, at + rowH / 2, 13.5f, false, Ui.text);
                ui.choice("arms", rx, at + 4, rx - lx - 60, new String[] {"Automatic", "Slim", "Wide"}, ch.slim == null ? 0 : ch.slim ? 1 : 2, null, true, i -> {
                    change().slim = i == 0 ? null : (Boolean) (i == 1);
                    peopleChanged();
                });
                at += rowH;
            }
            at = show("Show " + who, lx, rx, at, rowH, !ch.hide, () -> {
                change().hide = !change().hide;
                peopleChanged();
            });
        }
        ui.hair(lx, at, rx - lx);
        at = show("Show other players", lx, rx, at, rowH, !cast.hidePlayers, () -> cast.hidePlayers = !cast.hidePlayers);
        at = show("Show mobs", lx, rx, at, rowH, !cast.hideMobs, () -> cast.hideMobs = !cast.hideMobs);
        show("Show items on the ground", lx, rx, at, rowH, !cast.hideItems, () -> cast.hideItems = !cast.hideItems);
        ui.scrollEnd(personScroll);
    }

    private float show(String name, float lx, float rx, float y, float h, boolean on, Ui.Act act) {
        ui.mid(ui.fit(name, 13.5f, false, rx - lx - 50), lx, y + h / 2, 13.5f, false, Ui.text);
        ui.hit(lx, y, rx - lx, h, act);
        ui.toggle(rx - 38, y + h / 2 - 11, on, act);
        return y + h;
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
        ui.layout();
        ui.pointer(this, x, y);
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
        if (ui.click()) {
            // settings are kept with the timeline
            Studio.save();
        } else if (Freecam.on() && !moving() && !window() && ui.mx < ui.sw - sideW && ui.my > Ui.TOP && ui.my < ui.sh - bottomH) {
            Freecam.look(true);
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long timeSinceLastClick) {
        ui.layout();
        ui.pointer(this, x, y);
        if (drag != Drag.NONE) {
            dragTo();
        }
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        Freecam.look(false);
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
        if (wheel == 0 || lookingAround() || hidden || ui.wheel(wheel) || window()) {
            return;
        }
        if (ui.my > ui.sh - bottomH && pps > 0) {
            // zoom around the pointer, so the moment under it stays put
            double anchor = toT(Math.max(tlX0(), ui.mx));
            pps = Math.max(0.5, Math.min(2000, wheel > 0 ? pps * 1.25 : pps / 1.25));
            zoomed = true;
            viewStart = Math.max(0, anchor - (ui.mx - tlX0()) / pps);
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (ui.key(c, key)) {
            return;
        }
        boolean ctrl = isCtrlKeyDown(), shift = isShiftKeyDown();
        if (key == Keyboard.KEY_ESCAPE) {
            if (window()) {
                closeWindow();
            } else if (keys) {
                keys = false;
            } else if (lookingAround()) {
                Freecam.toggleCursor();
            } else if (Studio.selected >= 0) {
                Studio.selected = -1;
            } else {
                Studio.close();
            }
            return;
        }
        if (window()) {
            return;
        }
        if (key == Keyboard.KEY_H) {
            hidden = !hidden;
            return;
        }
        if (hidden) {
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
            toggleFree();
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
