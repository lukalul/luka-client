package dev.subframe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The replay viewer's controls: one bar at the bottom with the timeline, play, the speed and Export, and a tray over it
 * while the camera or a clip is worked on. The camera's points are numbered marks on the timeline and in the world. The
 * replay menu (Esc), the tour and the list of keys are drawn over the viewer.
 */
final class ReplayControls {
    static final double[] SPEEDS = {0.25, 0.5, 1, 2, 4, 8};
    private static final String[] SPEED_NAMES = {"0.25x", "0.5x", "1x", "2x", "4x", "8x"};
    private static final long MIN_VIEW_NS = 2_000_000_000L, SHOW_NS = 2_500_000_000L, MIN_RANGE_NS = 200_000_000L;

    private enum Drag { NONE, SEEK, IN, OUT, POINT }

    /** Every viewer key in a panel over the bar (H); kept while the game runs. */
    static boolean showKeys;
    /** The viewer's speed, for the replay it was chosen in. */
    private static double speed = 1;
    private static Replay speedOwner;

    /** What is open over the bar: nothing, the camera's points, the part that is cut out. */
    static final int CAMERA = 1, CLIP = 2;
    private static int tray;

    private final GuiScreen screen;
    private final Minecraft mc = Minecraft.getMinecraft();
    final Ui ui = new Ui();
    private float lastMx = -1, lastMy = -1;
    /**
     * The viewer makes a new screen when it re-joins the recording (a seek back), so what has to outlast that is kept
     * here, for the replay it belongs to: how far the bar is shown (0 hidden to 1 shown), when the pointer moved or a
     * key was used last, the message, the timeline's zoom and where the camera's move ends while it plays.
     */
    private static Replay stateFor;
    private static float appear;
    private static long lastMove, lastKey, messageAt;
    private static String message;
    private static long viewStart, viewLen = -1, moveEnd = -1;
    private long lastFrame;
    /** The timeline's box, last drawn: x, y, width (the track itself). */
    private float tx, ty, tw;
    /** Where the bar begins, last drawn. */
    private float top = 10000;
    private Drag drag = Drag.NONE;
    private long dragNs;
    private float dragFrom;
    private boolean dragMoved;
    private CameraPath.Key dragKey;

    ReplayControls(GuiScreen screen) {
        this.screen = screen;
    }

    static double speedFor(Replay r) {
        return r != null && r == speedOwner ? speed : 1;
    }

    static void showTray(int which) {
        tray = which;
    }

    /** The pointer moves over the controls (it does not steer the camera and holds nothing). */
    private boolean hover(float x, float y, float w, float h) {
        return Freecam.cursorFree() && drag == Drag.NONE && ui.hover(x, y, w, h);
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
        poke();
    }

    void setIn(Replay r) {
        tray = CLIP;
        r.setRange(r.posNs(), r.rangeActive() ? Math.max(r.outNs(), r.posNs() + MIN_RANGE_NS) : r.totalNs());
        say("Starts at " + precise(r.inNs()));
    }

    void setOut(Replay r) {
        tray = CLIP;
        r.setRange(r.rangeActive() ? Math.min(r.inNs(), r.posNs() - MIN_RANGE_NS) : 0, r.posNs());
        say("Ends at " + precise(r.outNs()));
    }

    // shared by all viewers: jumping back in a replay opens a new one while the clip is still being written
    private static volatile boolean cutting;
    private static volatile java.io.File cutDone;
    private static volatile String cutFail;

    /** Saves the In..Out part as a recording of its own and puts it on the editor's timeline. */
    void saveCut(final Replay r) {
        if (!r.rangeActive()) {
            say("Choose the part first: its start and its end");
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

    /** Main thread, every drawn frame: a clip saved by {@link #saveCut} goes on the editor's timeline. */
    private void pollCut() {
        java.io.File f = cutDone;
        if (f != null) {
            cutDone = null;
            Studio.addCut(f);
            say("Saved " + f.getName() + ", it is in the editor too");
        }
        String e = cutFail;
        if (e != null) {
            cutFail = null;
            say("Could not save the clip: " + e);
        }
    }

    void clearRange(Replay r) {
        r.clearRange();
        say("The whole replay is used");
    }

    void toggleLoop(Replay r) {
        r.toggleLoop();
        say(r.isLooping() ? "Plays the part over and over" : "Loop is off");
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

    // ---- the camera ----

    /** F: the free camera, steered at once; again: back to the player's view. */
    void toggleFree(Replay r) {
        stopMove(r, false);
        Freecam.toggle();
        tray = Freecam.on() ? CAMERA : tray == CAMERA ? 0 : tray;
    }

    /** The Camera button: the free camera with its tray; the pointer stays free, dragging on the world turns the view. */
    private void toggleCamera(Replay r) {
        if (tray == CAMERA) {
            leaveCamera(r);
        } else {
            tray = CAMERA;
            if (!r.pathOn()) {
                Freecam.start();
            }
        }
    }

    private void leaveCamera(Replay r) {
        stopMove(r, false);
        Freecam.exit();
        r.cameraPath().picked = null;
        tray = 0;
    }

    private static int number(Replay r, CameraPath.Key k) {
        return r.cameraPath().keys.indexOf(k) + 1;
    }

    /** N and the big button: the camera as it is now becomes a camera point. */
    void addPathKey(Replay r) {
        tray = CAMERA;
        if (r.pathOn()) {
            stopMove(r, true);
        }
        if (!Freecam.on()) {
            Freecam.start(); // the view it is at now, so the first point is what is seen
        }
        CameraPath p = r.cameraPath();
        int here = p.nearest(r.ticksNow(), 0.5);
        double[] v = Freecam.view();
        if (here >= 0 && v != null) {
            CameraPath.Key k = p.keys.get(here);
            if (Math.abs(k.x - v[0]) + Math.abs(k.y - v[1]) + Math.abs(k.z - v[2]) < 0.05 && Math.abs(k.yaw - v[3]) + Math.abs(k.pitch - v[4]) < 0.2) {
                p.picked = k;
                say("Point " + (here + 1) + " is already here. Fly to the next spot first.");
                return;
            }
        }
        CameraPath.Key k = r.addPathKey();
        if (k == null) {
            say(v == null ? "No camera yet" : "The replay ends here. Go back a little for another point.");
            return;
        }
        p.picked = null;
        double later = k.t - r.ticksNow();
        if (later > 0.5) {
            r.seekRel(r.nsAtTicks(k.t));
            say(String.format(Locale.ROOT, "Point %d added, %.1f s after point %d", number(r, k), later / 20, number(r, k) - 1));
        } else {
            say("Point " + number(r, k) + " added at " + precise(r.nsAtTicks(k.t)));
        }
    }

    /** M: the picked point, or the one nearest to this moment, goes; Shift+M: all of them. */
    void removePathKey(Replay r, boolean all) {
        CameraPath p = r.cameraPath();
        tray = CAMERA;
        if (p.size() == 0) {
            say("No camera points yet");
        } else if (all) {
            r.clearPath();
            say("All points deleted. Ctrl+Z brings them back.");
        } else {
            delete(r, p.picked != null ? p.picked : p.keys.get(p.nearest(r.ticksNow(), Double.MAX_VALUE)));
        }
    }

    /** Delete: the picked point goes, when one is picked. */
    void deletePicked(Replay r) {
        if (r.cameraPath().picked != null) {
            removePathKey(r, false);
        }
    }

    private void delete(Replay r, CameraPath.Key k) {
        int n = number(r, k);
        r.dropPathKey(k);
        say("Point " + n + " deleted. Ctrl+Z brings it back.");
    }

    private void replace(Replay r, CameraPath.Key k) {
        int n = number(r, k);
        say(r.replacePathKey(k) ? "Point " + n + " has this view now" : "No camera yet");
    }

    void undo(Replay r, boolean again) {
        tray = CAMERA;
        say(r.undoPath(again) ? again ? "Made again" : "Undone" : again ? "Nothing to make again" : "Nothing to undo");
    }

    /** The replay goes to a point's moment and the camera to its view. */
    private void jump(Replay r, CameraPath.Key k) {
        stopMove(r, true);
        tray = CAMERA;
        r.cameraPath().picked = k;
        r.setPaused(true);
        Freecam.follow(k.x, k.y, k.z, k.yaw, k.pitch);
        Freecam.setFov(k.fov);
        Freecam.setAim(k.aim);
        r.seekRel(r.nsAtTicks(k.t));
        poke();
    }

    /** P and Play camera: the camera's whole move from its first point to its last, or stop it. */
    void playMove(Replay r) {
        CameraPath p = r.cameraPath();
        tray = CAMERA;
        if (r.pathOn()) {
            stopMove(r, true);
            say("Stopped");
            return;
        }
        if (p.size() < 2) {
            say(p.size() == 0 ? "Fly somewhere and add a point first" : "Fly to the next spot and add another point first");
            return;
        }
        p.picked = null;
        r.setPathOn(true);
        r.seekRel(r.nsAtTicks(p.keys.get(0).t));
        r.setPaused(false);
        moveEnd = r.nsAtTicks(p.keys.get(p.size() - 1).t);
    }

    /** Shift+P: the camera follows its points from here on, or flies free again from where they had it. */
    void togglePath(Replay r) {
        if (!r.pathOn() && r.cameraPath().size() < 2) {
            playMove(r);
            return;
        }
        moveEnd = -1;
        r.setPathOn(!r.pathOn());
        say(r.pathOn() ? "The camera follows its points" : "Free camera");
    }

    /** The camera leaves its points and stays where they had it. */
    private void stopMove(Replay r, boolean pause) {
        moveEnd = -1;
        if (r.pathOn()) {
            r.setPathOn(false);
            if (pause) {
                r.setPaused(true);
            }
        }
    }

    /** The point whose mark is under the pointer (on the timeline, or its number in the world), or null. */
    private CameraPath.Key pointAt(Replay r, boolean world) {
        List<CameraPath.Key> keys = r.cameraPath().keys;
        CameraPath.Key best = null;
        float bestD = 10;
        if (tw > 0 && ui.my >= ty - 24 && ui.my < ty - 3) {
            for (CameraPath.Key k : keys) {
                long ns = r.nsAtTicks(k.t);
                float d = Math.abs(ui.mx - toX(ns));
                if (ns >= viewStart && ns <= viewStart + viewLen && d <= bestD) {
                    best = k;
                    bestD = d;
                }
            }
        } else if (world && ui.my < top) {
            float[] at = CameraPath.spots;
            for (int i = 0; i < keys.size() && i * 2 + 1 < at.length; i++) {
                float dx = ui.mx - at[i * 2] / ui.k, dy = ui.my - (at[i * 2 + 1] / ui.k - 22);
                if (dx * dx + dy * dy <= 121) {
                    best = keys.get(i);
                }
            }
        }
        return best;
    }

    /** A right click on a point's mark deletes it; true when it did. */
    boolean rightClickKey(int x, int y) {
        Replay r = Replay.active;
        if (r == null || !r.isPreview() || overlay() || !Freecam.cursorFree() || appear < 0.5f) {
            return false;
        }
        ui.layout();
        ui.pointer(screen, x, y);
        CameraPath.Key k = pointAt(r, true);
        if (k == null) {
            return false;
        }
        delete(r, k);
        return true;
    }

    /** True while the viewer's controls show for this replay. */
    static boolean shown(Replay r) {
        return r != null && stateFor == r && appear > 0;
    }

    /** True while the camera's way is drawn in the world: while the camera is worked on. */
    static boolean showsWay(Replay r) {
        return shown(r) && !overlay() && (tray == CAMERA || Freecam.on());
    }

    private void setSpeed(Replay r, double s) {
        speed = s;
        speedOwner = r;
        poke();
    }

    // ---- the replay menu and the tour, drawn over the viewer ----

    /** The replay menu (Esc): a card over the viewer, kept while the viewer re-joins the recording. */
    static boolean menuOpen;
    /** The tour's step, -1 when it is not shown. */
    static int tour = -1;
    /** Whether the replay was playing when the menu or the tour opened (it is held meanwhile and plays again after). */
    private static boolean resumeAfter;
    /** Parts of the bar, last drawn ({x, y, w, h}), for the tour to point at; null when not shown. */
    private float[] rTimeline, rPlay, rCamera, rClip, rExport, rHelp;

    /** The tour: what each step points at, its title and its text. */
    private static final String[][] TOUR = {
            {"", "Your replay", "Watch it from anywhere, cut out a part, make a video of it."},
            {"timeline", "Timeline", "Click anywhere to go there. Green marks are kills. The wheel zooms in."},
            {"play", "Play", "Space plays and pauses, the arrow keys skip 5 seconds."},
            {"camera", "Camera", "Fly to a spot and add a point, then to the next one. The camera moves from point to point."},
            {"clip", "Clip", "Choose where a part starts and ends. Export and Save clip use only that part."},
            {"export", "Export", "Makes a video file. If you set a clip or camera points, it uses them."},
            {"help", "Help", "This button shows the tour again, H lists every key."}};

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

    /** The replay menu, as Esc opens it. */
    void openMenu() {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        holdReplay(r);
        menuOpen = true;
        poke();
    }

    void closeMenu() {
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

    /** The export page, for this replay. */
    private void export(Replay r) {
        stopMove(r, false);
        menuOpen = false;
        if (Freecam.on()) {
            Freecam.freeCursor();
        }
        mc.displayGuiScreen(new ReplayMenuScreen(screen, r.recordingFile()));
    }

    /** A key while a list, the menu or the tour shows: they take every key. False when none shows. */
    boolean overlayKey(char typed, int keyCode) {
        if (ui.key(typed, keyCode)) {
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
                closeMenu();
            }
            return true;
        }
        return false;
    }

    /** A track delete waiting for its second click, and when it was armed. */
    private String armedTrack;
    private long armedTrackAt;

    private static float volumeAt(float p) {
        float v = Math.round(Math.max(0f, Math.min(1f, p)) * 40) / 20f;
        return Math.abs(v - 1f) < 0.06f ? 1f : v;
    }

    /** A volume: its name, a slider up to 200 %, its value, and for a track of its own a bin (two clicks). */
    private void volume(final Replay r, float x, float y, float w, final int which, boolean has, final String track) {
        float cy = y + 15;
        ui.mid(which == VolumeSlider.GAME ? "Game" : which == VolumeSlider.DESKTOP ? "Desktop" : "Mic", x, cy, 13.5f, false, has ? Ui.text : Ui.faint);
        if (!has) {
            ui.mid("Not recorded", x + 70, cy, 12.5f, false, Ui.faint);
            return;
        }
        float bw = w - 70 - 82, v = VolumeSlider.get(which);
        ui.slider("volume " + which, x + 78, y + 4, bw - 8, v / 2, f -> VolumeSlider.set(which, volumeAt(f)), SubFrameMod::saveConfig);
        final boolean armed = track != null && track.equals(armedTrack) && System.currentTimeMillis() - armedTrackAt < 4000;
        if (armed) {
            ui.right("Sure?", x + w - 32, cy, 12.5f, false, Ui.RED);
        } else {
            ui.right(v <= 0f ? "Off" : Math.round(v * 100) + "%", x + w - 32, cy, 12.5f, false, Ui.muted);
        }
        if (track != null) {
            ui.iconButton(x + w - 26, y + 2, 26, "trash", false, armed ? "Click again: gone for good" : "Delete this sound from the replay", () -> {
                if (armed) {
                    AudioTracks.deleteTrack(r.recordingFile(), track);
                    AudioPlayer.reload();
                    armedTrack = null;
                } else {
                    armedTrack = track;
                    armedTrackAt = System.currentTimeMillis();
                }
            });
        }
    }

    private void menu(final Replay r) {
        float rowH = ui.sh < 470 ? 29 : 33, w = 340, h = Ui.TOP + 8 + rowH * 7 + 17 + 90 + 17 + 8;
        float x = (ui.sw - w) / 2, y = Math.max(8, (ui.sh - h) / 2);
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        String name = r.playerName();
        ui.topBar(x, y, w, "film", name == null || name.isEmpty() ? "Replay" : name, clock(total(r)), null, this::closeMenu);
        float lx = x + 8, lw = w - 16, at = y + Ui.TOP + 8;
        ui.row(lx, at, lw, rowH, "play!", "Back to the replay", "Esc", false, 0, this::closeMenu);
        at += rowH;
        ui.row(lx, at, lw, rowH, "share", "Export a video", null, false, Ui.ink(), () -> {
            menuOpen = false;
            releaseReplay();
            export(r);
        });
        at += rowH + 8;
        ui.hair(x, at, w);
        at += 9;
        AudioTracks a = AudioTracks.load(r.recordingFile());
        volume(r, x + 18, at, w - 32, VolumeSlider.GAME, true, null);
        volume(r, x + 18, at + 30, w - 32, VolumeSlider.DESKTOP, a != null && a.has(AudioTracks.DESKTOP), AudioTracks.DESKTOP);
        volume(r, x + 18, at + 60, w - 32, VolumeSlider.MIC, a != null && a.has(AudioTracks.MIC), AudioTracks.MIC);
        at += 98;
        ui.hair(x, at, w);
        at += 9;
        ui.row(lx, at, lw, rowH, "gear", "Game options", null, false, 0, () -> mc.displayGuiScreen(new GuiOptions(screen, mc.gameSettings)));
        ui.row(lx, at += rowH, lw, rowH, "list", "Other mods' menu", null, false, 0, () -> mc.displayGuiScreen(new ReplayPauseMenu()));
        ui.row(lx, at += rowH, lw, rowH, "help", "How replays work", null, false, 0, this::startTour);
        ui.row(lx, at += rowH, lw, rowH, "keys", "All keys", "H", false, 0, () -> {
            showKeys = true;
            closeMenu();
        });
        ui.row(lx, at += rowH, lw, rowH, "close", "Close the replay", null, false, 0, () -> {
            menuOpen = false;
            tour = -1;
            resumeAfter = false;
            tray = 0;
            r.quit();
        });
    }

    private float[] tourTarget(String which) {
        switch (which) {
            case "timeline": return rTimeline;
            case "play": return rPlay;
            case "camera": return rCamera;
            case "clip": return rClip;
            case "export": return rExport;
            case "help": return rHelp;
            default: return null;
        }
    }

    /** One step of the tour: the screen darker except the part it is about, and a card beside that part. */
    private void tourCard() {
        if (tour >= TOUR.length) {
            endTour();
            return;
        }
        String[] step = TOUR[tour];
        float[] t = tourTarget(step[0]);
        int shade = 0x90000000;
        if (t == null) {
            ui.rect(0, 0, ui.sw, ui.sh, shade);
        } else {
            float ax = t[0] - 5, ay = t[1] - 5, aw = t[2] + 10, ah = t[3] + 10;
            ui.rect(0, 0, ui.sw, ay, shade);
            ui.rect(0, ay + ah, ui.sw, ui.sh - ay - ah, shade);
            ui.rect(0, ay, ax, ah, shade);
            ui.rect(ax + aw, ay, ui.sw - ax - aw, ah, shade);
            ui.outline(ax, ay, aw, ah, Ui.rs + 2, 2, Ui.accent);
        }
        float w = 330;
        List<String> lines = ui.wrap(step[2], 13.5f, w - 32);
        float h = 16 + 20 + 8 + lines.size() * 19 + 14 + Ui.H + 14;
        float x = t == null ? (ui.sw - w) / 2 : Math.max(12, Math.min(ui.sw - w - 12, t[0] + t[2] / 2 - w / 2));
        float y = t == null ? (ui.sh - h) / 2 - 30 : Math.max(8, t[1] - 18 - h);
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.mid(step[1], x + 16, y + 26, 15, true, Ui.text);
        ui.right(tour + 1 + " / " + TOUR.length, x + w - 16, y + 26, 12, false, Ui.faint);
        float at = y + 44;
        for (String line : lines) {
            ui.mid(line, x + 16, at + 9, 13.5f, false, Ui.muted);
            at += 19;
        }
        at = y + h - 14 - Ui.H;
        boolean last = tour == TOUR.length - 1;
        ui.button(x + w - 16 - 84, at, 84, Ui.H, null, last ? "Done" : "Next", Ui.MAIN, this::nextStep);
        if (tour > 0) {
            ui.button(x + w - 16 - 84 - 6 - 64, at, 64, Ui.H, null, "Back", Ui.QUIET, () -> tour = Math.max(0, tour - 1));
        }
        if (!last) {
            ui.button(x + 8, at, 64, Ui.H, null, "Skip", Ui.QUIET, this::endTour);
        }
    }

    // ---- drawing ----

    void draw(FontRenderer font, int mouseX, int mouseY) {
        pollCut();
        Replay r = Replay.active;
        if (r == null || !r.isPreview()) {
            return;
        }
        if (stateFor != r) {
            stateFor = r;
            appear = 0;
            viewLen = -1;
            viewStart = 0;
            moveEnd = -1;
            message = null;
            tray = 0;
            // shown for a moment as the replay starts
            lastKey = System.nanoTime();
            menuOpen = false;
            tour = -1;
            resumeAfter = false;
            if (!SubFrameMod.replayTourSeen) {
                startTour();
            }
        }
        long now = System.nanoTime();
        if (moveEnd >= 0 && r.pathOn() && r.playing() && r.posNs() >= moveEnd) {
            stopMove(r, true);
        }
        ui.layout();
        ui.pointer(screen, mouseX, mouseY);
        if (Math.abs(ui.mx - lastMx) > 0.5f || Math.abs(ui.my - lastMy) > 0.5f) {
            if (lastMx >= 0) {
                lastMove = now;
            }
            lastMx = ui.mx;
            lastMy = ui.my;
        }
        boolean free = Freecam.cursorFree();
        boolean want = drag != Drag.NONE || overlay() || r.isPaused() || showKeys || now - lastKey < SHOW_NS || tray != 0 && free && !r.pathOn()
                || free && (now - lastMove < SHOW_NS || ui.my > ui.sh - 120);
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        appear = want ? Math.min(1, appear + dt / 0.18f) : Math.max(0, appear - dt / 0.25f);
        if (appear <= 0) {
            ui.nothing();
            tw = 0;
            return;
        }
        ui.begin(screen, mouseX, mouseY);
        try {
            ui.fade = appear;
            ui.under(overlay());
            numbers(r);
            bar(r, now);
            if (overlay()) {
                ui.over(tour >= 0 ? null : (Ui.Act) this::closeMenu);
                if (tour >= 0) {
                    tourCard();
                } else {
                    ui.rect(0, 0, ui.sw, ui.sh, 0x70000000);
                    menu(r);
                }
            }
        } finally {
            ui.end();
        }
    }

    /** A point's number on a small disc. */
    private void disc(float x, float y, int n, boolean picked, boolean lit) {
        ui.circle(x, y, 10, Ui.light ? 0xFFFFFFFF : 0xFF000000 | Ui.panel);
        ui.circle(x, y, 8.8f, picked ? Ui.text : lit ? Ui.mix(Ui.primary, 0xFFFFFFFF, 0.2f) : Ui.primary);
        ui.centred(String.valueOf(n), x, y, n > 9 ? 10 : 11.5f, true, picked ? 0xFF000000 | Ui.panel : Ui.primaryText);
    }

    /** The points' numbers beside their cameras in the world. */
    private void numbers(final Replay r) {
        float[] at = CameraPath.spots;
        CameraPath p = r.cameraPath();
        if (!showsWay(r) || r.pathOn() || at.length != p.size() * 2) {
            return;
        }
        for (int i = 0; i < p.size(); i++) {
            float x = at[i * 2] / ui.k, y = at[i * 2 + 1] / ui.k - 22;
            if (x > 8 && x < ui.sw - 8 && y > 8 && y < ui.sh - 8) {
                boolean hv = hover(x - 11, y - 11, 22, 22) && ui.my < top;
                disc(x, y, i + 1, p.keys.get(i) == p.picked, hv);
                if (hv) {
                    ui.tip("Point " + (i + 1) + ": click to go there");
                }
            }
        }
    }

    private void bar(final Replay r, long now) {
        float ease = 1 - (1 - appear) * (1 - appear);
        float w = Math.min(ui.sw - 24, 980), h = 88, x = (ui.sw - w) / 2, y = ui.sh - h - 12 + (1 - ease) * 14;
        top = y;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        fitView(r);
        timeline(r, x, y, w);

        // the buttons: from the right first, so the left side knows where to stop
        float ry = y + h - 40, cy = ry + Ui.H / 2, inner = w - 24, end = x + w - 12;
        boolean words = inner > 700;
        rHelp = new float[] {end - 30, ry, 30, 30};
        button(end - 30, ry, "help", false, "How replays work", this::startTour);
        button(end - 62, ry, "menu", false, "Menu (Esc)", this::openMenu);
        end -= 70;
        float bw = ui.buttonWidth("share", "Export");
        end -= bw;
        rExport = new float[] {end, ry, bw, Ui.H};
        act(end, ry, bw, "share", "Export", tray == 0 ? Ui.MAIN : Ui.PLAIN, "Make a video file", () -> export(r));
        end -= 6;
        bw = words ? ui.buttonWidth("clip", "Clip") : 38;
        end -= bw;
        rClip = new float[] {end, ry, bw, Ui.H};
        act(end, ry, bw, "clip", words ? "Clip" : null, tray == CLIP || tray == 0 && r.rangeActive() ? Ui.LIT : Ui.PLAIN, words ? "Cut out a part" : "Clip: cut out a part", () -> tray = tray == CLIP ? 0 : CLIP);
        end -= 6;
        bw = words ? ui.buttonWidth("camera", "Camera") : 38;
        end -= bw;
        rCamera = new float[] {end, ry, bw, Ui.H};
        act(end, ry, bw, "camera", words ? "Camera" : null, tray == CAMERA || tray == 0 && Freecam.on() ? Ui.LIT : Ui.PLAIN, words ? "Fly around and make camera moves" : "Camera: fly and make camera moves",
                () -> toggleCamera(r));
        end -= 10;

        // play, five seconds back and on, the time
        float at = x + 12;
        rPlay = new float[] {at, ry, 118, Ui.H};
        act(at, ry, 38, r.isPaused() ? "play!" : "pause!", null, Ui.PLAIN, r.isPaused() ? "Play (Space)" : "Pause (Space)", () -> {
            r.togglePause();
            poke();
        });
        at += 42;
        act(at, ry, 36, null, "-5s", Ui.QUIET, "5 seconds back (Left)", () -> step(r, -5_000_000_000L));
        act(at + 38, ry, 36, null, "+5s", Ui.QUIET, "5 seconds on (Right)", () -> step(r, 5_000_000_000L));
        at += 84;
        long pos = drag == Drag.SEEK ? dragNs : r.posNs();
        float now1 = ui.mid(clock(pos), at, cy, 14, true, Ui.text);
        ui.mid(" / " + clock(total(r)), at + now1, cy, 14, false, Ui.faint);
        at += Math.max(now1 + ui.width(" / " + clock(total(r)), 14, false), ui.width("00:00 / 00:00", 14, false)) + 14;
        double speedNow = speedFor(r);
        int on = -1;
        for (int i = 0; i < SPEEDS.length; i++) {
            on = Math.abs(SPEEDS[i] - speedNow) < 1e-3 ? i : on;
        }
        if (at + 78 <= end) {
            ui.drop("speed", at, ry, 78, Ui.H, SPEED_NAMES[Math.max(0, on)], SPEED_NAMES, on, Freecam.cursorFree(), i -> setSpeed(r, SPEEDS[i]));
            if (hover(at, ry, 78, Ui.H)) {
                ui.tip("Speed");
            }
            at += 88;
        }
        float kw = words ? ui.width("Kills", 13, false) + 8 : 0;
        if (!r.kills().isEmpty() && at + 56 + kw <= end) {
            button(at, ry, "prev", false, "Kill before this (J)", () -> killJump(r, false));
            if (kw > 0) {
                ui.mid("Kills", at + 32, cy, 13, false, Ui.muted);
            }
            button(at + 28 + kw, ry, "next", false, "Next kill (K)", () -> killJump(r, true));
            at += 66 + kw;
        }
        if (zoomed(r) && at + 30 <= end) {
            button(at, ry, "fit", false, "Show the whole timeline", () -> viewLen = -1);
        }

        float up = y;
        if (tray != 0) {
            float trayW = Math.min(w, 640), trayH = 90;
            up = y - trayH - 8;
            top = up;
            float trayX = (ui.sw - trayW) / 2;
            ui.hit(trayX, up, trayW, trayH, () -> { });
            ui.panel(trayX, up, trayW, trayH);
            if (tray == CAMERA) {
                cameraTray(r, trayX + 12, up + 11, trayW - 24);
            } else {
                clipTray(r, trayX + 12, up + 11, trayW - 24);
            }
        }
        if (message != null) {
            float age = (now - messageAt) / 1e9f;
            if (age < 4) {
                String s = ui.fit(message, 13.5f, false, ui.sw - 60);
                float mw = ui.width(s, 13.5f, false) + 28, was = ui.fade;
                ui.fade = was * Math.min(4 - age, 1);
                ui.popup((ui.sw - mw) / 2, up - 40, mw, 32);
                ui.centred(s, ui.sw / 2, up - 24, 13.5f, false, Ui.text);
                ui.fade = was;
            } else {
                message = null;
            }
        }
        if (showKeys) {
            keyList(up);
        }
    }

    private void button(float x, float y, String icon, boolean on, String hint, final Ui.Act a) {
        ui.iconButton(x, y, 28, icon, on, hint, a);
    }

    private void act(float x, float y, float w, String icon, String label, int kind, String hint, final Ui.Act a) {
        act(x, y, w, icon, label, kind, true, hint, a);
    }

    private void act(float x, float y, float w, String icon, String label, int kind, boolean enabled, String hint, final Ui.Act a) {
        ui.button(x, y, w, Ui.H, icon, label, kind, enabled, a);
        if (hint != null && hover(x, y, w, Ui.H)) {
            ui.tip(hint);
        }
    }

    /** The track with the playhead, the part that is cut out, the kills and the camera's numbered points. */
    private void timeline(final Replay r, float x, float y, float w) {
        tx = x + 18;
        ty = y + 29;
        tw = w - 36;
        long pos = drag == Drag.SEEK ? dragNs : r.posNs();
        if (drag == Drag.NONE && !r.isPaused() && zoomed(r)) {
            // keep the playhead in view while playing
            if (pos > viewStart + viewLen - viewLen / 20 || pos < viewStart) {
                viewStart = Math.max(0, Math.min(total(r) - viewLen, pos - viewLen / 10));
            }
        }
        ui.mark("track", tx, ty, tw, 5);
        rTimeline = new float[] {tx - 6, ty - 24, tw + 12, 38};
        boolean over = hover(tx - 6, ty - 24, tw + 12, 38), track = over && ui.my >= ty - 6;
        CameraPath.Key hoverPoint = over ? pointAt(r, false) : null;
        ui.round(tx, ty, tw, 5, 2.5f, Ui.off);
        long in = drag == Drag.IN ? dragNs : r.inNs(), out = drag == Drag.OUT ? dragNs : r.outNs();
        boolean part = r.rangeActive() || drag == Drag.IN || drag == Drag.OUT;
        float px = clampX(toX(pos));
        if (px > tx) {
            ui.round(tx, ty, px - tx, 5, 2.5f, Ui.accent);
        }
        if (part) {
            float ix = clampX(toX(in)), ox = clampX(toX(out));
            ui.round(ix, ty - 4, Math.max(2, ox - ix), 13, 4, Ui.alpha(Ui.accent, 0x34));
            ui.outline(ix, ty - 4, Math.max(2, ox - ix), 13, 4, 1, Ui.alpha(Ui.accent, 0x80));
            for (int i = 0; i < 2; i++) {
                float ex = i == 0 ? ix : ox;
                boolean held = drag == (i == 0 ? Drag.IN : Drag.OUT) || track && Math.abs(ui.mx - ex) <= 6;
                ui.round(ex - 2, ty - 6, 4, 17, 2, held ? Ui.text : Ui.ink());
            }
        }
        KillMarks.Kill hoverKill = null;
        for (KillMarks.Kill kill : r.kills()) {
            if (kill.ns < viewStart || kill.ns > viewStart + viewLen) {
                continue;
            }
            float kx = toX(kill.ns);
            boolean on = hoverKill == null && track && Math.abs(ui.mx - kx) <= 5;
            hoverKill = on ? kill : hoverKill;
            ui.round(kx - 1.5f, ty - (on ? 4 : 3), 3, on ? 13 : 11, 1.5f, Ui.GREEN);
        }
        ui.round(px - 4, ty - 6, 8, 17, 4, Ui.light ? Ui.accent : 0xFFFFFFFF);
        CameraPath p = r.cameraPath();
        for (int i = 0; i < p.size(); i++) {
            CameraPath.Key k = p.keys.get(i);
            long ns = drag == Drag.POINT && k == dragKey && dragMoved ? dragNs : r.nsAtTicks(k.t);
            if (ns < viewStart || ns > viewStart + viewLen) {
                continue;
            }
            float kx = toX(ns);
            ui.rect(kx - 0.75f, ty - 6, 1.5f, 10, k == p.picked ? Ui.text : Ui.ink());
            disc(kx, ty - 13, i + 1, k == p.picked, k == hoverPoint || k == dragKey && drag == Drag.POINT);
        }
        ui.hit(tx - 6, ty - 24, tw + 12, 38, () -> pressTrack(r));
        if (!over && drag == Drag.NONE) {
            return;
        }
        // what is under the pointer, over the track
        long t = drag == Drag.POINT && !dragMoved ? r.nsAtTicks(dragKey.t) : drag != Drag.NONE ? dragNs : hoverPoint != null ? r.nsAtTicks(hoverPoint.t) : hoverKill != null ? hoverKill.ns : toNs(r, ui.mx);
        String label = drag == Drag.NONE && hoverPoint != null ? "Point " + number(r, hoverPoint) + ", " + precise(t) + ": click to go there, drag to move it"
                : hoverKill != null ? "Kill: " + hoverKill.victim + ", " + clock(t) : zoomed(r) || drag == Drag.POINT ? precise(t) : clock(t);
        float lw = ui.width(label, 12.5f, false) + 16, bx = Math.max(x + 2, Math.min(x + w - lw - 2, clampX(toX(t)) - lw / 2)), by = ty + 14;
        ui.popup(bx, by, lw, 23);
        ui.mid(label, bx + 8, by + 11.5f, 12.5f, false, hoverKill != null ? Ui.GREEN : Ui.text);
    }

    private float clampX(float v) {
        return Math.max(tx, Math.min(tx + tw, v));
    }

    /** Making a camera move: the button that adds a point, what to do next, the picked point's buttons, and playing it. */
    private void cameraTray(final Replay r, float x, float y, float w) {
        final CameraPath p = r.cameraPath();
        final CameraPath.Key picked = p.picked;
        boolean moves = r.pathOn();
        float bw = ui.buttonWidth("plus", "Add camera point (N)");
        act(x, y, bw, "plus", "Add camera point (N)", Ui.MAIN, !moves, "Keeps this view for this moment (a keyframe)", () -> addPathKey(r));
        float end = x + w;
        button(end - 28, y + 1, "close", false, "Leave the camera (F)", () -> leaveCamera(r));
        if (p.canRedo()) {
            button(end - 88, y + 1, "undo", false, "Undo (Ctrl+Z)", () -> undo(r, false));
            button(end - 58, y + 1, "redo", false, "Make it again (Ctrl+Y)", () -> undo(r, true));
            end -= 94;
        } else if (p.canUndo()) {
            button(end - 58, y + 1, "undo", false, "Undo (Ctrl+Z)", () -> undo(r, false));
            end -= 64;
        } else {
            end -= 34;
        }
        int n = p.size();
        String line = moves ? "The camera is moving" : n == 0 ? "Fly somewhere and add a point" : n == 1 ? "Now fly to the next spot and add another"
                : n + " points" + (p.used ? ", videos follow them" : ", not used in videos");
        ui.mid(ui.fit(line, 13.5f, false, end - x - bw - 12), x + bw + 12, y + Ui.H / 2, 13.5f, false, n < 2 && !moves ? Ui.text : Ui.muted);

        y += Ui.H + 8;
        end = x + w;
        float pw = ui.buttonWidth("play!", "Play camera (P)");
        act(end - pw, y, pw, moves ? "stop!" : "play!", moves ? "Stop (P)" : "Play camera (P)", Ui.PLAIN, n >= 2, null, () -> playMove(r));
        end -= pw + 8;
        end = ui.choice("way", end, y, 200, new String[] {"Smooth", "Straight"}, p.straight ? 1 : 0, null, !moves, i -> {
            if (p.straight != (i == 1)) {
                p.remember();
                p.straight = i == 1;
                p.save(r.recordingFile());
            }
        }) - 10;
        if (picked != null && !moves) {
            String name = "Point " + number(r, picked);
            ui.mid(name, x, y + Ui.H / 2, 13.5f, true, Ui.text);
            float at = x + ui.width(name, 13.5f, true) + 10, dw = 34;
            boolean whole = end - at - dw - 6 > ui.buttonWidth(null, "Replace with this view");
            String rl = whole ? "Replace with this view" : "Replace";
            float rw = Math.min(ui.buttonWidth(null, rl), end - at - dw - 6);
            act(at, y, rw, null, rl, Ui.PLAIN, "Point " + number(r, picked) + " takes the view you have now", () -> replace(r, picked));
            act(at + rw + 6, y, dw, "trash", null, Ui.PLAIN, "Delete this point (Delete)", () -> delete(r, picked));
        } else {
            String f = Freecam.on() && !Freecam.cursorFree() ? "Tab: get the pointer back" : !Freecam.describe().isEmpty() && Freecam.special() ? Freecam.describe()
                    : flyKeys() + " to fly, drag to look";
            if (!moves) {
                ui.mid(ui.fit(f, 12.5f, false, end - x), x, y + Ui.H / 2, 12.5f, false, Ui.faint);
            }
        }
    }

    /** "WASD", or the four walk keys as they are set. */
    private String flyKeys() {
        String s = "";
        net.minecraft.client.settings.KeyBinding[] keys = {mc.gameSettings.keyBindForward, mc.gameSettings.keyBindLeft, mc.gameSettings.keyBindBack, mc.gameSettings.keyBindRight};
        for (net.minecraft.client.settings.KeyBinding k : keys) {
            String n = keyLabel(k.getKeyCode(), "?");
            s += n.length() == 1 ? n : " " + n + " ";
        }
        return s.trim();
    }

    /** Cutting a part out: where it starts and ends, and what is done with it. */
    private void clipTray(final Replay r, float x, float y, float w) {
        boolean set = r.rangeActive();
        float sw = ui.buttonWidth(null, "Start here (I)"), ew = ui.buttonWidth(null, "End here (O)");
        act(x, y, sw, null, "Start here (I)", set ? Ui.PLAIN : Ui.MAIN, "The part starts at this moment", () -> setIn(r));
        act(x + sw + 6, y, ew, null, "End here (O)", Ui.PLAIN, "The part ends at this moment", () -> setOut(r));
        button(x + w - 28, y + 1, "close", false, "Close", () -> tray = 0);
        float at = x + sw + ew + 20;
        String line = set ? precise(r.inNs()) + " to " + precise(r.outNs()) + String.format(Locale.ROOT, "  (%.1f s)", (r.outNs() - r.inNs()) / 1e9) : "Go to where it starts";
        ui.mid(ui.fit(line, 13.5f, false, x + w - 34 - at), at, y + Ui.H / 2, 13.5f, false, Ui.text);
        y += Ui.H + 8;
        float end = x + w, bw = ui.buttonWidth("film", "Save clip (C)");
        end -= bw;
        act(end, y, bw, "film", cutting ? "Saving..." : "Save clip (C)", set ? Ui.MAIN : Ui.PLAIN, set && !cutting, "A replay of its own, in the list and the editor", () -> saveCut(r));
        end -= 6;
        bw = ui.buttonWidth("loop", "Loop (L)");
        end -= bw;
        act(end, y, bw, "loop", "Loop (L)", set && r.isLooping() ? Ui.LIT : Ui.PLAIN, set, "Play the part over and over", () -> toggleLoop(r));
        end -= 6;
        bw = ui.buttonWidth(null, "Whole replay (X)");
        end -= bw;
        act(end, y, bw, null, "Whole replay (X)", Ui.QUIET, set, "Forget the part", () -> clearRange(r));
        ui.mid(ui.fit(set ? "Export uses only this part" : "", 12.5f, false, end - x - 8), x, y + Ui.H / 2, 12.5f, false, Ui.faint);
    }

    /** A key's name for the help ("F5"), or {@code fallback} when it is unbound or a mouse button. */
    private static String keyLabel(int code, String fallback) {
        String name = code > 0 && code < 256 ? Keyboard.getKeyName(code) : null;
        return name == null || name.isEmpty() || "NONE".equals(name) ? fallback : name;
    }

    /** Every viewer key over the bar, in two columns. The keys are fixed, except the view and luka menu keys. */
    private void keyList(float bottom) {
        String view = keyLabel(mc.gameSettings.keyBindTogglePerspective.getKeyCode(), "F5");
        String menu = keyLabel(SubFrameMod.clientMenuKey, "RSHIFT");
        String[][] keys = {
                {"Space", "Play, pause"},
                {"Left, Right", "5 s back, on (Shift: 1 s)"},
                {"Home", "Go to the start"},
                {"R", "Play from the start"},
                {"J, K", "Kill before, next kill"},
                {"Wheel", "Zoom the timeline (over it)"},
                {"I, O", "Clip starts here, ends here"},
                {"X", "Forget the clip's part"},
                {"L", "Loop the part"},
                {"C", "Save the part as a clip"},
                {view, "First, third person"},
                {menu, "luka menu"},
                {"F", "Camera on, off"},
                {"Tab", "Steer with the mouse, or stop"},
                {"N", "Add a camera point"},
                {"M", "Delete a point (Shift: all)"},
                {"Ctrl+Z, Ctrl+Y", "Undo, make again"},
                {"P", "Play camera (Shift: from here)"},
                {"Right click", "See through that player's eyes"},
                {"Middle click", "Keep looking at that player"},
                {"Wheel", "Fly faster, slower (steering)"},
                {"Ctrl+wheel", "Zoom the camera (steering)"},
                {"Esc", "Menu"},
                {"H", "Hide this list"}};
        keyTable(ui, keys, bottom, () -> showKeys = false);
    }

    /** Keys and what they do in a panel with two columns, its lower edge over {@code bottom}. */
    static void keyTable(Ui ui, String[][] keys, float bottom, Ui.Act close) {
        int half = (keys.length + 1) / 2;
        float w = Math.min(ui.sw - 24, 700), rowH = Math.min(21, (bottom - 16 - Ui.TOP - 14) / half), h = Ui.TOP + 14 + half * rowH;
        if (rowH < 15) {
            bottom = ui.sh; // a small window: over the bar as well
            rowH = Math.min(21, (bottom - 24 - Ui.TOP - 14) / half);
            h = Ui.TOP + 14 + half * rowH;
        }
        float x = (ui.sw - w) / 2, y = Math.max(8, bottom - h - 10), col = (w - 56) / 2; // 16 left, 16 between, 24 right
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "keys", "Keys", null, null, close);
        for (int i = 0; i < keys.length; i++) {
            float kx = x + 16 + i / half * (col + 16), cy = y + Ui.TOP + 7 + (i % half + 0.5f) * rowH;
            ui.mid(ui.fit(keys[i][0], 12.5f, true, 106), kx, cy, 12.5f, true, Ui.text);
            ui.mid(ui.fit(keys[i][1], 12.5f, false, col - 112), kx + 112, cy, 12.5f, false, Ui.muted);
        }
    }

    // ---- input ----

    /** A press; true when the controls took it. */
    boolean mouseClicked(int x, int y, int button) {
        Replay r = Replay.active;
        if (r == null || !r.isPreview()) {
            return false;
        }
        ui.layout();
        ui.pointer(screen, x, y);
        if (overlay()) {
            // the menu and the tour take every click
            if (button == 0) {
                ui.click();
            }
            return true;
        }
        if (button != 0 || !Freecam.cursorFree() || appear < 0.5f) {
            return false;
        }
        lastMove = System.nanoTime();
        if (ui.click()) {
            return true;
        }
        CameraPath.Key k = showsWay(r) && !r.pathOn() ? pointAt(r, true) : null;
        if (k != null) {
            jump(r, k);
            return true;
        }
        return false;
    }

    private void pressTrack(Replay r) {
        fitView(r);
        dragMoved = false;
        dragFrom = ui.mx;
        CameraPath.Key k = pointAt(r, false);
        if (k != null) {
            drag = Drag.POINT;
            dragKey = k;
            dragNs = r.nsAtTicks(k.t);
            return;
        }
        for (KillMarks.Kill kill : r.kills()) {
            if (kill.ns >= viewStart && kill.ns <= viewStart + viewLen && Math.abs(ui.mx - toX(kill.ns)) <= 5) {
                r.seekRel(Math.max(0, kill.ns - 3_000_000_000L));
                say("Kill: " + kill.victim);
                return;
            }
        }
        if (r.rangeActive() && Math.abs(ui.mx - clampX(toX(r.inNs()))) <= 6) {
            drag = Drag.IN;
            dragNs = r.inNs();
        } else if (r.rangeActive() && Math.abs(ui.mx - clampX(toX(r.outNs()))) <= 6) {
            drag = Drag.OUT;
            dragNs = r.outNs();
        } else {
            drag = Drag.SEEK;
            dragNs = toNs(r, ui.mx);
        }
    }

    void mouseDragged(int x, int y) {
        Replay r = Replay.active;
        if (r == null || drag == Drag.NONE) {
            return;
        }
        ui.layout();
        ui.pointer(screen, x, y);
        dragMoved |= Math.abs(ui.mx - dragFrom) > 3;
        dragNs = toNs(r, ui.mx);
        if (drag == Drag.IN) {
            dragNs = Math.min(dragNs, r.outNs() - MIN_RANGE_NS);
        } else if (drag == Drag.OUT) {
            dragNs = Math.max(dragNs, r.inNs() + MIN_RANGE_NS);
        }
    }

    /** Letting go: the seek (or the part's end, or the point) happens where the pointer let go. */
    void mouseReleased() {
        Freecam.look(false);
        Replay r = Replay.active;
        Drag d = drag;
        drag = Drag.NONE;
        if (r == null || d == Drag.NONE) {
            return;
        }
        if (d == Drag.SEEK) {
            stopMove(r, false);
            r.cameraPath().picked = null;
            r.seekRel(dragNs);
        } else if (d == Drag.IN) {
            r.setRange(dragNs, r.outNs());
        } else if (d == Drag.OUT) {
            r.setRange(r.inNs(), dragNs);
        } else if (!dragMoved) {
            jump(r, dragKey);
        } else {
            tray = CAMERA;
            CameraPath.Key k = r.movePathKey(dragKey, dragNs);
            r.cameraPath().picked = k;
            say("Point " + number(r, k) + " is at " + precise(r.nsAtTicks(k.t)) + " now");
        }
    }

    /** The left button on the world while the camera flies with a free pointer: dragging turns the view. */
    void pressWorld(Replay r) {
        if (Freecam.on() && Freecam.cursorFree() && !r.pathOn()) {
            r.cameraPath().picked = null;
            Freecam.look(true);
        }
    }

    /** The wheel zooms the timeline around the pointer, so what is under it stays put. */
    void wheel(int wheel, int guiX) {
        Replay r = Replay.active;
        if (wheel == 0 || r == null || !r.isPreview() || !Freecam.cursorFree() || tw <= 0) {
            return;
        }
        if (ui.wheel(wheel)) {
            return;
        }
        ui.layout();
        ui.pointer(screen, guiX, 0);
        lastMove = System.nanoTime();
        fitView(r);
        long anchor = toNs(r, clampX(ui.mx));
        double f = (anchor - viewStart) / (double) viewLen;
        viewLen = wheel > 0 ? (long) (viewLen * 0.8) : (long) (viewLen * 1.25);
        fitView(r);
        viewStart = anchor - (long) (f * viewLen);
        fitView(r);
    }
}
