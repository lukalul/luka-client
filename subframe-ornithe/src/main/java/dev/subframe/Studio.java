package dev.subframe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.Minecraft;

/**
 * The replay studio: several recordings cut into one video on a timeline, previewed in the game and rendered by the
 * background render game ({@link BackgroundRender}). The same model as idek's studio: a clip has a place on the timeline
 * ({@code at}, seconds), a track, the part of its file it shows ({@code in}..{@code out}, seconds of the recording) and a
 * speed. Where clips overlap, the highest track wins, and on one track the later clip. The timeline is kept in
 * {@code subframe/studio/timeline.properties}, so it is there again next time.
 *
 * <p>The preview is SubFrame's own viewer ({@link Replay} in preview mode) under {@link StudioScreen}. The playhead follows
 * the replay while it plays; at the end of a clip it moves to the next one: a seek in the same recording, or the replay
 * closes and the next recording opens at the right moment.
 */
final class Studio {
    static final int TRACKS = 3;
    static final double[] SPEEDS = {0.25, 0.5, 0.75, 1, 1.5, 2};
    static final String[] SIZES = {"720p", "1080p", "1440p", "Window", "4K"};
    static final int[][] SIZE_PX = {{1280, 720}, {1920, 1080}, {2560, 1440}, {0, 0}, {3840, 2160}};
    static final int[] BLUR = {1, 2, 4, 8};
    static final String[] HUD = {"Full", "Off"};

    static final class Clip {
        File file;
        int track;
        double at, in, out, speed = 1;
        /** Other names and skins, people that are not shown. */
        Cast cast = new Cast();
        /** Time of day (0..23999), -1 as recorded; no rain. */
        int time = -1;
        /** -1 as recorded, else {@link RenderLook#WEATHERS}. */
        int weather = -1;
        int id;
        /** The end is a guess until the recording's length is known (then it becomes the whole recording). */
        boolean placeholder;

        double length() {
            return (out - in) / speed;
        }

        double end() {
            return at + length();
        }

        Clip copy() {
            Clip c = new Clip();
            c.file = file;
            c.track = track;
            c.at = at;
            c.in = in;
            c.out = out;
            c.speed = speed;
            c.id = id;
            c.placeholder = placeholder;
            c.cast = cast.copy();
            c.time = time;
            c.weather = weather;
            return c;
        }

        String name() {
            return file.getName().replaceAll("\\.sfr$", "");
        }
    }

    /** A stretch of the timeline and the clip shown in it (null: nothing, black in the video). */
    static final class Part {
        final double a, b;
        final Clip clip;

        Part(double a, double b, Clip clip) {
            this.a = a;
            this.b = b;
            this.clip = clip;
        }
    }

    static boolean open;
    /** This timeline's volumes (0..2) of the game sound, desktop audio and microphone. */
    static volatile float volGame = 1f, volDesktop = 1f, volMic = 1f;
    static final List<Clip> clips = new ArrayList<>();
    static int selected = -1;
    static double playhead;
    static boolean playing;
    static int size = 1, blur, hud;
    /** The frame rate asked for, 1 to 1,000,000; {@link #outputFps} is what a video gets. */
    static int rate = 60;

    /** The video's frame rate: with motion blur 30 or 60, as on the export page. */
    static int outputFps() {
        return BLUR[blur] == 1 ? rate : rate <= 30 ? 30 : 60;
    }

    /** What to ask before a very big export, or null. */
    static String[] bigRender() {
        Minecraft mc = Minecraft.getMinecraft();
        int[] px = SIZE_PX[size][0] == 0 ? new int[] {mc.displayWidth, mc.displayHeight} : SIZE_PX[size];
        double seconds = 0;
        for (Part p : parts()) {
            seconds += p.clip == null ? 0 : p.b - p.a;
        }
        return ReplayMenuScreen.bigRender(seconds, px[0], px[1], outputFps(), BLUR[blur]);
    }
    static String message = "";
    private static long messageAt;
    private static int nextId = 1;
    private static final List<List<Clip>> undo = new ArrayList<>(), redo = new ArrayList<>();
    /** Recording lengths in seconds, read once per file on a worker thread. */
    private static final Map<String, Double> lengths = Collections.synchronizedMap(new HashMap<String, Double>());
    private static boolean loaded;
    /** The moment the preview has to show next (set by seeks, carried out once the right recording plays). */
    private static double want = -1;
    private static long switchAt;
    // the render in progress
    static File renderStatus, renderOut;
    static String renderState = "";
    static double renderProgress;

    private Studio() {
    }

    // ---- opening and closing ----

    /** Opens the editor with this recording on its timeline: at the end, unless it is there already. */
    static void edit(File f) {
        load();
        boolean there = false;
        for (Clip c : clips) {
            there |= f.equals(c.file);
        }
        if (!there && !clips.isEmpty()) {
            addCut(f);
        }
        openStudio(f);
    }

    /** Opens the editor; with an empty timeline the recording picked in the list (if any) is put on it. */
    static void openStudio(File picked) {
        Minecraft mc = Minecraft.getMinecraft();
        load();
        open = true;
        if (clips.isEmpty() && picked != null && picked.isFile()) {
            add(picked);
            undo.clear();
        }
        if (Replay.active != null) {
            return;
        }
        mc.displayGuiScreen(new StudioScreen());
        Clip c = top(playhead);
        if (c != null) {
            seek(playhead);
        }
    }

    static void close() {
        Minecraft mc = Minecraft.getMinecraft();
        save();
        StudioThumbs.clear();
        open = false;
        playing = false;
        Replay.previewSpeed = 1;
        shown(null);
        Replay r = Replay.active;
        Replay.returnToManager = true;
        if (r != null) {
            r.quit();
        } else {
            Replay.returnToManager = false;
            mc.displayGuiScreen(new ReplayManagerScreen(new net.minecraft.client.gui.GuiMainMenu()));
        }
    }

    static void say(String text) {
        message = text;
        messageAt = System.currentTimeMillis();
    }

    static String message() {
        return System.currentTimeMillis() - messageAt < 6000 ? message : "";
    }

    // ---- the timeline ----

    static double length() {
        double end = 0;
        for (Clip c : clips) {
            end = Math.max(end, c.end());
        }
        return end;
    }

    /** The clip shown at a moment: the highest track, and on one track the later clip. */
    static Clip top(double t) {
        Clip best = null;
        for (Clip c : clips) {
            if (t >= c.at - 1e-9 && t < c.end() - 1e-9) {
                if (best == null || c.track > best.track || c.track == best.track && c.at >= best.at) {
                    best = c;
                }
            }
        }
        return best;
    }

    /** The timeline cut where clips start and end; neighbouring stretches of one clip joined. */
    static List<Part> parts() {
        List<Double> cuts = new ArrayList<>();
        cuts.add(0.0);
        for (Clip c : clips) {
            cuts.add(c.at);
            cuts.add(c.end());
        }
        Collections.sort(cuts);
        List<Part> out = new ArrayList<>();
        for (int i = 0; i + 1 < cuts.size(); i++) {
            double a = cuts.get(i), b = cuts.get(i + 1);
            if (b - a < 1e-6) {
                continue;
            }
            Clip c = top((a + b) / 2);
            Part last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.clip == c) {
                out.set(out.size() - 1, new Part(last.a, b, c));
            } else {
                out.add(new Part(a, b, c));
            }
        }
        return out;
    }

    static Clip selectedClip() {
        return selected >= 0 && selected < clips.size() ? clips.get(selected) : null;
    }

    /** Before a change: the timeline as it was goes on the undo list. */
    static void remember() {
        List<Clip> copy = new ArrayList<>();
        for (Clip c : clips) {
            copy.add(c.copy());
        }
        undo.add(copy);
        if (undo.size() > 200) {
            undo.remove(0);
        }
        redo.clear();
    }

    static void undo() {
        swap(undo, redo, "Undone");
    }

    static void redo() {
        swap(redo, undo, "Redone");
    }

    private static void swap(List<List<Clip>> from, List<List<Clip>> to, String what) {
        if (from.isEmpty()) {
            return;
        }
        List<Clip> now = new ArrayList<>();
        for (Clip c : clips) {
            now.add(c.copy());
        }
        to.add(now);
        clips.clear();
        clips.addAll(from.remove(from.size() - 1));
        selected = Math.min(selected, clips.size() - 1);
        say(what);
        changed();
    }

    static void changed() {
        save();
        // the clip under the playhead may be another one now
        if (!playing) {
            seek(playhead);
        }
    }

    /** Puts a clip cut in the viewer on the timeline (loads the saved timeline first when the studio was not open yet). */
    static void addCut(File file) {
        load();
        add(file);
    }

    /** Adds a recording after the last clip on the first track (its whole length once that is known). */
    static void add(File file) {
        remember();
        Clip c = new Clip();
        c.file = file;
        c.id = nextId++;
        c.track = 0;
        double end = 0;
        for (Clip o : clips) {
            if (o.track == 0) {
                end = Math.max(end, o.end());
            }
        }
        c.at = end;
        c.in = 0;
        Double len = lengthOf(file);
        c.placeholder = len == null || len <= 0;
        c.out = c.placeholder ? 10 : len;
        clips.add(c);
        selected = clips.size() - 1;
        say("Added " + c.name());
        playhead = c.at;
        changed();
    }

    /** Cuts every clip under the playhead in two there. */
    static void split() {
        double t = playhead;
        List<Clip> hit = new ArrayList<>();
        for (Clip c : clips) {
            if (t > c.at + 0.05 && t < c.end() - 0.05) {
                hit.add(c);
            }
        }
        if (hit.isEmpty()) {
            say("No clip under the playhead to split");
            return;
        }
        remember();
        for (Clip c : hit) {
            Clip b = c.copy();
            b.id = nextId++;
            double cut = c.in + (t - c.at) * c.speed;
            c.out = cut;
            b.in = cut;
            b.at = t;
            clips.add(b);
        }
        say("Split " + hit.size() + (hit.size() == 1 ? " clip" : " clips"));
        changed();
    }

    static void deleteSelected() {
        Clip c = selectedClip();
        if (c == null) {
            return;
        }
        remember();
        clips.remove(c);
        selected = -1;
        say("Deleted " + c.name());
        changed();
    }

    static void setSpeed(Clip c, double speed) {
        remember();
        // the clip keeps its start; its length on the timeline follows the speed
        c.speed = speed;
        changed();
    }

    // ---- recording lengths ----

    static Double lengthOf(final File f) {
        Double s = lengths.get(f.getAbsolutePath());
        if (s == null && (s = RecordingLength.of(f)) != null) {
            lengths.put(f.getAbsolutePath(), s);
        }
        return s;
    }

    // ---- recordings that move or go ----

    /** Clips whose recording is not there now (a drive that is not plugged in): kept in the timeline file as they are. */
    private static final List<Properties> away = new ArrayList<>();

    /** A recording got another name: its clips follow. */
    static void moved(File from, File to) {
        load(from, to);
        boolean any = false;
        for (Clip c : clips) {
            File f = c.file.getAbsoluteFile();
            if (f.equals(from.getAbsoluteFile()) || f.equals(to.getAbsoluteFile())) {
                c.file = to;
                any = true;
            }
        }
        for (Properties p : away) {
            if (new File(p.getProperty("file")).equals(from.getAbsoluteFile())) {
                p.setProperty("file", to.getAbsolutePath());
                any = true;
            }
        }
        if (any) {
            save();
        }
    }

    /** A recording was deleted here: its clips go too, instead of waiting for it to come back. */
    static void deleted(File f) {
        load();
        boolean any = clips.removeIf(c -> c.file.getAbsoluteFile().equals(f.getAbsoluteFile()));
        any |= away.removeIf(p -> new File(p.getProperty("file")).equals(f.getAbsoluteFile()));
        if (any) {
            selected = -1;
            save();
        }
    }

    /** Clips added before their recording's length was known get their whole length (or lose a too long end). */
    private static void fixLengths() {
        boolean any = false;
        for (Clip c : clips) {
            Double len = lengths.get(c.file.getAbsolutePath());
            if (len == null) {
                lengthOf(c.file);
                continue;
            }
            if (len <= 0) {
                continue;
            }
            if (c.placeholder) {
                c.placeholder = false;
                c.out = len;
                any = true;
            } else if (c.out > len + 1e-6) {
                c.out = len;
                c.in = Math.min(c.in, Math.max(0, len - 0.1));
                any = true;
            }
        }
        if (any) {
            save();
        }
    }

    static double fileLength(Clip c) {
        Double len = lengths.get(c.file.getAbsolutePath());
        return len != null && len > 0 ? len : Math.max(c.out, 1);
    }

    // ---- the preview ----

    /** Moves the playhead (and the preview) to a moment of the timeline. */
    static void seek(double t) {
        playhead = Math.max(0, t);
        want = playhead;
    }

    /** The clip on screen: its people and its sky (null: as recorded). */
    private static void shown(Clip c) {
        Cast.use(c == null ? null : c.cast);
        RenderLook.time = c == null ? -1 : c.time;
        RenderLook.weather = c == null ? -1 : c.weather;
    }

    private static void sky(Clip c, Properties p, String k) {
        if (c.time >= 0) {
            p.setProperty(k + "time", String.valueOf(c.time));
        }
        if (c.weather >= 0) {
            p.setProperty(k + "weather", RenderLook.WEATHERS[c.weather]);
        }
    }

    /** The other clips of the same recording get this clip's people. */
    static void castForAll(Clip c) {
        remember();
        int n = 0;
        for (Clip o : clips) {
            if (o != c && o.file.equals(c.file)) {
                o.cast = c.cast.copy();
                n++;
            }
        }
        say(n == 0 ? "This is the only clip of this recording" : "Set for " + n + (n == 1 ? " more clip" : " more clips"));
        changed();
    }

    /** Once per drawn frame of the studio screen: the preview follows the playhead, and the playhead the preview. */
    static void frame() {
        fixLengths();
        shown(top(want >= 0 ? want : playhead));
        pollRender();
        Minecraft mc = Minecraft.getMinecraft();
        Replay r = Replay.active;
        if (want >= 0) {
            Clip c = top(want);
            if (c == null) {
                // a gap: nothing to show; playing moves on to the next clip
                if (r != null) {
                    r.setPaused(true);
                }
                want = -1;
                return;
            }
            long ns = (long) ((c.in + (want - c.at) * c.speed) * 1e9);
            if (r != null && r.file().equals(c.file)) {
                if (!r.playing()) {
                    return;
                }
                r.seekRel(ns);
                r.setPaused(!playing);
                Replay.previewSpeed = c.speed;
                want = -1;
            } else if (r != null) {
                // another recording: close this one (the studio screen comes back), then open that one
                if (System.currentTimeMillis() - switchAt > 500) {
                    switchAt = System.currentTimeMillis();
                    r.quit();
                }
            } else if (mc.theWorld != null) {
                // in a game (not a replay): previews start from the main menu
                say("Leave the world to preview replays; rendering still works");
                want = -1;
                playing = false;
            } else if (System.currentTimeMillis() - switchAt > 300) {
                switchAt = System.currentTimeMillis();
                say("Loading " + ReplayGrid.title(c.file));
                Replay.previewSpeed = c.speed;
                Replay.startPreviewAt(c.file, ns);
                if (Replay.active == null) {
                    say("Could not open " + c.name());
                    want = -1;
                    playing = false;
                }
            }
            return;
        }
        if (!playing) {
            if (r != null && r.playing() && !r.isPaused()) {
                r.setPaused(true);
            }
            return;
        }
        Clip c = top(playhead);
        if (r == null || !r.playing() || c == null || !r.file().equals(c.file)) {
            // between clips, or the preview is not on this clip yet
            Clip next = c != null ? c : nextAfter(playhead);
            if (next == null) {
                playing = false;
                say("End of the timeline");
                return;
            }
            seek(Math.max(playhead, next.at));
            return;
        }
        if (r.isPaused()) {
            r.setPaused(false);
        }
        Replay.previewSpeed = c.speed;
        double fileSec = r.posNs() / 1e9;
        double t = c.at + (fileSec - c.in) / c.speed;
        // the part of the timeline this clip shows ends at its own end or where a higher clip starts
        double partEnd = c.end();
        for (Part p : parts()) {
            if (p.clip == c && playhead >= p.a - 1e-6 && playhead < p.b) {
                partEnd = p.b;
            }
        }
        // at the end of the recording the preview holds (Replay.previewStep): posNs stops just short of the length
        if (t >= partEnd - 1e-3 || fileSec >= Math.min(c.out, fileLength(c)) - 0.02) {
            seek(partEnd + 1e-4);
            return;
        }
        playhead = Math.max(c.at, t);
    }

    private static Clip nextAfter(double t) {
        Clip best = null;
        for (Clip c : clips) {
            if (c.at >= t - 1e-6 && (best == null || c.at < best.at)) {
                best = c;
            }
        }
        return best;
    }

    static void togglePlay() {
        if (clips.isEmpty()) {
            return;
        }
        playing = !playing;
        if (playing && playhead >= length() - 1e-3) {
            playhead = 0;
        }
        seek(playhead);
    }

    /** Client tick (also while the studio is closed): nothing to do yet; the heartbeat runs on its own thread. */
    static void tick() {
    }

    // ---- render ----

    static boolean rendering() {
        return renderStatus != null && !"done".equals(renderState) && !"error".equals(renderState);
    }

    /** Writes the timeline as a render job for the background render game. */
    static void render() {
        List<Part> parts = parts();
        Properties job = new Properties();
        int n = 0;
        boolean gaps = false;
        for (Part p : parts) {
            if (p.clip == null) {
                gaps |= p.a < length();
                continue;
            }
            Clip c = p.clip;
            job.setProperty("clip." + n + ".file", c.file.getAbsolutePath());
            job.setProperty("clip." + n + ".start", fmt(c.in + (p.a - c.at) * c.speed));
            job.setProperty("clip." + n + ".end", fmt(c.in + (p.b - c.at) * c.speed));
            job.setProperty("clip." + n + ".speed", fmt(c.speed));
            sky(c, job, "clip." + n + ".");
            c.cast.write(job, "clip." + n + ".");
            n++;
        }
        if (n == 0) {
            say("Add a replay first");
            return;
        }
        File renders = SubFrameMod.videoDirFor(new File(ReplayManagerScreen.dir(), "x.sfr"));
        renders.mkdirs();
        String name = "studio-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        File out = new File(renders, name + ".mp4");
        File status = new File(BackgroundRender.dir(), name + ".status");
        status.delete();
        job.setProperty("clips", String.valueOf(n));
        job.setProperty("volume.game", String.valueOf(volGame));
        job.setProperty("volume.desktop", String.valueOf(volDesktop));
        job.setProperty("volume.mic", String.valueOf(volMic));
        job.setProperty("output", out.getAbsolutePath());
        job.setProperty("status", status.getAbsolutePath());
        job.setProperty("fps", String.valueOf(outputFps()));
        job.setProperty("width", String.valueOf(SIZE_PX[size][0]));
        job.setProperty("height", String.valueOf(SIZE_PX[size][1]));
        job.setProperty("scale", String.valueOf(SubFrameMod.renderScale));
        boolean blend = BLUR[blur] > 1;
        job.setProperty("blend", String.valueOf(blend));
        job.setProperty("subframes", String.valueOf(BLUR[blur]));
        if (hud == 1) {
            job.setProperty("hide.hud", "true");
        }
        if (BackgroundRender.submit(job) == null) {
            say(BackgroundRender.failure() != null ? BackgroundRender.failure() : "Could not start the export");
            return;
        }
        renderStatus = status;
        renderOut = out;
        renderState = "queued";
        renderProgress = 0;
        say("Exporting in the background" + (gaps ? " (gaps between clips are left out)" : ""));
        SubFrameMod.LOG.info("[studio] render of " + n + " part(s) to " + out.getName());
    }

    private static long lastPoll;

    private static void pollRender() {
        if (renderStatus == null || System.currentTimeMillis() - lastPoll < 500) {
            return;
        }
        lastPoll = System.currentTimeMillis();
        Properties p = BackgroundRender.read(renderStatus);
        String state = p.getProperty("state", "");
        if (state.isEmpty()) {
            String server = BackgroundRender.state();
            renderState = !BackgroundRender.running() && !"done".equals(renderState) ? "error" : server.isEmpty() || server.equals("starting") ? "starting" : "queued";
            if ("error".equals(renderState)) {
                say("The export stopped before it started, see subframe/.studio-render/render-game.log");
            }
            return;
        }
        renderState = state;
        int clip = parseInt(p.getProperty("clip"), 1), count = Math.max(1, parseInt(p.getProperty("clips"), 1));
        double progress = parseDouble(p.getProperty("progress"), 0);
        renderProgress = "done".equals(state) ? 1 : Math.max(0, Math.min(1, (clip - 1 + progress) / count));
        if ("error".equals(state)) {
            say("The export failed: " + p.getProperty("message", "see subframe/.studio-render/render-game.log"));
        } else if ("done".equals(state)) {
            say("Saved " + renderOut.getName());
        }
    }

    private static int parseInt(String s, int or) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return or;
        }
    }

    private static double parseDouble(String s, double or) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Throwable t) {
            return or;
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    // ---- saving ----

    private static File file() {
        return new File(ReplayManagerScreen.dir(), "studio/timeline.properties");
    }

    static void save() {
        Properties p = new Properties();
        for (int i = 0; i < clips.size(); i++) {
            Clip c = clips.get(i);
            String k = "clip." + i + ".";
            p.setProperty(k + "file", c.file.getAbsolutePath());
            p.setProperty(k + "track", String.valueOf(c.track));
            p.setProperty(k + "at", fmt(c.at));
            p.setProperty(k + "in", fmt(c.in));
            p.setProperty(k + "out", fmt(c.out));
            p.setProperty(k + "speed", fmt(c.speed));
            p.setProperty(k + "placeholder", String.valueOf(c.placeholder));
            sky(c, p, k);
            c.cast.write(p, k);
        }
        p.setProperty("clips", String.valueOf(clips.size() + away.size()));
        for (int i = 0; i < away.size(); i++) {
            for (String name : away.get(i).stringPropertyNames()) {
                p.setProperty("clip." + (clips.size() + i) + "." + name, away.get(i).getProperty(name));
            }
        }
        p.setProperty("size", String.valueOf(size));
        p.setProperty("rate", String.valueOf(rate));
        p.setProperty("blur", String.valueOf(blur));
        p.setProperty("hud", String.valueOf(hud));
        p.setProperty("volume.game", String.valueOf(volGame));
        p.setProperty("volume.desktop", String.valueOf(volDesktop));
        p.setProperty("volume.mic", String.valueOf(volMic));
        p.setProperty("playhead", fmt(playhead));
        File f = file();
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            p.store(o, "luka studio timeline");
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[studio] could not save the timeline: " + t);
            return;
        }
        try {
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            SubFrameMod.LOG.warn("[studio] could not save the timeline: " + e);
        }
    }

    private static void load() {
        load(null, null);
    }

    /** Reads the saved timeline once. {@code from} was just renamed to {@code to}: its clips are not missing ones. */
    private static void load(File from, File to) {
        if (loaded) {
            return;
        }
        loaded = true;
        Properties p = BackgroundRender.read(file());
        int n = parseInt(p.getProperty("clips"), 0);
        for (int i = 0; i < n; i++) {
            String k = "clip." + i + ".";
            String path = p.getProperty(k + "file");
            if (path == null) {
                continue;
            }
            if (from != null && new File(path).equals(from.getAbsoluteFile())) {
                path = to.getAbsolutePath();
            }
            if (!new File(path).isFile()) {
                Properties clip = new Properties();
                for (String name : p.stringPropertyNames()) {
                    if (name.startsWith(k)) {
                        clip.setProperty(name.substring(k.length()), p.getProperty(name));
                    }
                }
                away.add(clip);
                continue;
            }
            Clip c = new Clip();
            c.file = new File(path);
            c.id = nextId++;
            c.track = Math.max(0, Math.min(TRACKS - 1, parseInt(p.getProperty(k + "track"), 0)));
            c.at = Math.max(0, parseDouble(p.getProperty(k + "at"), 0));
            c.in = Math.max(0, parseDouble(p.getProperty(k + "in"), 0));
            c.out = Math.max(c.in + 0.1, parseDouble(p.getProperty(k + "out"), c.in + 10));
            c.speed = Math.max(0.05, Math.min(20, parseDouble(p.getProperty(k + "speed"), 1)));
            c.placeholder = Boolean.parseBoolean(p.getProperty(k + "placeholder", "false"));
            c.time = Math.min(23999, parseInt(p.getProperty(k + "time"), -1));
            c.weather = RenderLook.weather(p.getProperty(k + "weather"));
            c.cast = Cast.read(p, k);
            clips.add(c);
            lengthOf(c.file);
        }
        size = clamp(parseInt(p.getProperty("size"), 1), SIZES.length);
        // before there were typed rates: the place in a list
        int[] old = {30, 60, 120, 240, 480, 960};
        rate = Math.max(1, Math.min(ReplayMenuScreen.MAX_FPS, parseInt(p.getProperty("rate"), old[clamp(parseInt(p.getProperty("fps"), 1), old.length)])));
        volGame = (float) Math.max(0, Math.min(2, parseDouble(p.getProperty("volume.game"), 1)));
        volDesktop = (float) Math.max(0, Math.min(2, parseDouble(p.getProperty("volume.desktop"), 1)));
        volMic = (float) Math.max(0, Math.min(2, parseDouble(p.getProperty("volume.mic"), 1)));
        blur = clamp(parseInt(p.getProperty("blur"), 0), BLUR.length);
        hud = clamp(parseInt(p.getProperty("hud"), 0), HUD.length);
        playhead = Math.max(0, parseDouble(p.getProperty("playhead"), 0));
        if (!away.isEmpty()) {
            say(away.size() + (away.size() == 1 ? " clip is" : " clips are") + " left out: the recording is not there right now");
        }
    }

    private static int clamp(int v, int n) {
        return Math.max(0, Math.min(n - 1, v));
    }
}
