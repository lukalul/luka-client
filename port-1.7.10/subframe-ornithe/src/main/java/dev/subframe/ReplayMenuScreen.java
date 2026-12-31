package dev.subframe;

import java.io.File;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * The export page: turns a replay into a video. The choices most videos need are in plain sight (the part, the motion
 * blur, the resolution, the frame rate, the quality), the rest is under More. Opened from the replay list and from the
 * viewer. Every change is saved at once.
 */
final class ReplayMenuScreen extends UiScreen {
    static final int[] FPS = {30, 60, 120, 240, 480, 960};
    /** Same bounds as {@code outputFps} in subframe.properties. */
    static final int MIN_FPS = 1, MAX_FPS = 1_000_000;
    static final int[] SUBFRAMES = {1, 4, 8, 16, 32, 64, 128};

    /** Blur length presets (the intensity / shutter: share of the gap to the next frame that each frame blurs). */
    static final double[] INTENSITIES = {0.25, 0.5, 0.75, 1.0, 1.5, 2.0};

    /** Render size presets (0 x 0 = the window's size); any other size is typed into the box beside them. */
    static final int[][] SIZES = {{0, 0}, {1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {1080, 1920}};
    static final String[] SIZE_NAMES = {"Window", "720p", "1080p", "1440p", "4K", "9:16"};
    /** Same bounds as renderWidth/renderHeight in subframe.properties. */
    static final int MIN_SIZE = 16, MAX_W = 7680, MAX_H = 4320;

    /** "Smooth" is the default (64 moments a frame, an even 0.5 blur), "Cinematic" a long, camera-like blur, "Off" plain frames at any frame rate. */
    static final String[] PRESET_NAMES = {"Smooth", "Cinematic", "Off"};
    private static final int[] P_FPS = {60, 60, 240};
    private static final boolean[] P_BLEND = {true, true, false};
    private static final int[] P_SUB = {64, 64, 0};
    private static final double[] P_LENGTH = {0.5, 1.5, 0};
    private static final String[] P_STYLE = {"equal", "gaussian_sym", null};

    /** Whether the settings under More show; kept while the game runs. */
    private static boolean more;

    private final GuiScreen back;
    private final File file;
    private final CameraPath path;
    private final RenderRange range;
    private final Ui.Scroll scroll = new Ui.Scroll();
    private String status = "";
    /** What to say before a very big export, or null. */
    private String[] big;

    ReplayMenuScreen(GuiScreen back, File file) {
        this.back = back;
        this.file = file;
        Replay r = viewed();
        path = r != null ? r.cameraPath() : CameraPath.load(file);
        range = RenderRange.load(file);
    }

    /** The viewer that shows this recording, or null (the page was opened from the list). */
    private Replay viewed() {
        Replay r = Replay.active;
        return r != null && r.isPreview() && r.recordingFile().equals(file) ? r : null;
    }

    // ---- values ----

    static String intensityText(double v) {
        String t = String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
        return t.endsWith(".") ? t.substring(0, t.length() - 1) : t;
    }

    /** A blur shape (weighting) in plain words. */
    static String shapeName(String weighting) {
        switch (BlendPlan.normalizeName(weighting)) {
            case "ascending": return "Trailing";
            case "descending": return "Leading";
            case "pyramid": return "Centred";
            case "gaussian": return "Soft trailing";
            case "gaussian_sym": return "Camera-like";
            case "gaussian_reverse": return "Soft leading";
            default: return "Even";
        }
    }

    // ---- presets ----

    /** The preset the current settings match, or -1 for Custom. */
    static int currentPreset() {
        for (int i = 0; i < PRESET_NAMES.length; i++) {
            if (SubFrameMod.blend != P_BLEND[i]) {
                continue;
            }
            if (!P_BLEND[i]) {
                return i; // raw frames: any fps
            }
            if (SubFrameMod.subframes == P_SUB[i] && Math.abs(SubFrameMod.shutter - P_LENGTH[i]) < 1e-6
                    && BlendPlan.normalizeName(SubFrameMod.weighting).equals(P_STYLE[i])
                    && (SubFrameMod.outputFps == 30 || SubFrameMod.outputFps == 60)) {
                return i;
            }
        }
        return -1;
    }

    /** Sets a preset; the fps the player chose is kept (30 or 60 with blur, the raw frames' own fps without). */
    static void applyPreset(int i) {
        boolean blurBefore = SubFrameMod.blend;
        int fps = SubFrameMod.outputFps;
        SubFrameMod.blend = P_BLEND[i];
        if (P_BLEND[i]) {
            SubFrameMod.outputFps = fps == 30 ? 30 : 60;
            SubFrameMod.subframes = P_SUB[i];
            SubFrameMod.shutter = P_LENGTH[i];
            SubFrameMod.weighting = P_STYLE[i];
        } else {
            SubFrameMod.outputFps = blurBefore ? P_FPS[i] : fps;
        }
    }

    /** A blur picked by name; one's own values are kept first, "Own" brings them back. */
    static void pickPreset(int i) {
        if (currentPreset() < 0) {
            SubFrameMod.customPreset = customSnapshot();
        }
        if (i < PRESET_NAMES.length) {
            applyPreset(i);
        } else {
            restoreCustom();
        }
        SubFrameMod.saveConfig();
    }

    private static String customSnapshot() {
        return SubFrameMod.outputFps + ";" + SubFrameMod.blend + ";" + SubFrameMod.subframes + ";" + SubFrameMod.shutter + ";" + SubFrameMod.weighting;
    }

    /** Puts back the player's own values kept by {@link #customSnapshot()}; false when there are none (or they are unreadable). */
    private static boolean restoreCustom() {
        String[] v = SubFrameMod.customPreset == null ? new String[0] : SubFrameMod.customPreset.split(";");
        if (v.length != 5) {
            return false;
        }
        try {
            int fps = Integer.parseInt(v[0].trim());
            int sub = Integer.parseInt(v[2].trim());
            double length = Double.parseDouble(v[3].trim());
            if (fps < MIN_FPS || fps > MAX_FPS || sub < 1 || sub > 4096) {
                return false;
            }
            SubFrameMod.outputFps = fps;
            SubFrameMod.blend = Boolean.parseBoolean(v[1].trim());
            SubFrameMod.outputFps = SubFrameMod.allowedFps(SubFrameMod.outputFps);
            SubFrameMod.subframes = sub;
            SubFrameMod.shutter = BlendPlan.clampIntensity(length);
            SubFrameMod.weighting = BlendPlan.normalizeName(v[4]);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }


    static int renderWidth(net.minecraft.client.Minecraft mc) {
        return SubFrameMod.renderWidth > 0 ? SubFrameMod.renderWidth : mc.displayWidth;
    }

    static int renderHeight(net.minecraft.client.Minecraft mc) {
        return SubFrameMod.renderHeight > 0 ? SubFrameMod.renderHeight : mc.displayHeight;
    }

    /** "2560x1080" (also "2560 x 1080" or "2560*1080") as {width, height}, both even and in range; null when it is not a size. */
    static int[] parseSize(String text) {
        String[] parts = text.trim().toLowerCase(Locale.ROOT).split("\\s*[x*]\\s*");
        if (parts.length != 2) {
            return null;
        }
        try {
            int w = Integer.parseInt(parts[0].trim()) / 2 * 2, h = Integer.parseInt(parts[1].trim()) / 2 * 2;
            return w >= MIN_SIZE && h >= MIN_SIZE && w <= MAX_W && h <= MAX_H ? new int[]{w, h} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** A typed frame rate, or -1 when it is not one. */
    static int parseFps(String text) {
        try {
            long fps = Long.parseLong(text.trim().replaceAll("[ ,._']|fps", ""));
            return fps >= MIN_FPS && fps <= MAX_FPS ? (int) fps : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Rough time to draw one subframe and hand it to the encoder at 1080p, from render logs (about 7.6 ms). */
    private static final double MS_PER_SUBFRAME_1080P = 8.0;

    /** As {@link #bigRender(double, int, int, int, int)} for what is open in the viewer with the current settings. */
    static String[] bigRender(Replay r, int w, int h) {
        return bigRender((r.rangeActive() ? r.outNs() - r.inNs() : r.totalNs()) / 1e9, w, h, SubFrameMod.outputFps, SubFrameMod.blend ? Math.max(1, SubFrameMod.subframes) : 1);
    }

    /**
     * What an export will produce, when it is big enough to be worth a look first (over 1,000 fps, over 5 GB, or more
     * than half the free space): the lines of the question, else null. The size is a rough estimate: how well frames
     * compress depends on the scene and on how alike neighbouring frames are (very alike at high frame rates).
     */
    static String[] bigRender(double seconds, int w, int h, int fps, int subframes) {
        if (SubFrameMod.maxSeconds > 0) {
            seconds = Math.min(seconds, SubFrameMod.maxSeconds);
        }
        long frames = (long) Math.ceil(seconds * fps);
        // subframes drawn per output frame: an intensity over 1 shares subframes between neighbouring frames
        BlendPlan plan = new BlendPlan(subframes, SubFrameMod.shutter, SubFrameMod.weighting);
        int draws = subframes > 1 ? Math.min(plan.n, plan.perFrame) : 1;
        double bytesPerPixel;
        if (SubFrameMod.outputPng) {
            bytesPerPixel = 0.6; // measured 0.3 on a flat test world; busier scenes compress worse
        } else if (Encoders.gpuMaxFps("h264_nvenc", w, h) < fps && SubFrameMod.hevcLossless) {
            bytesPerPixel = Math.min(0.4, 0.016 * Math.sqrt(5000.0 / fps)); // measured 0.016 at 5,000 fps, 1080p, lossless
        } else {
            bytesPerPixel = 0.065 * Math.sqrt(60.0 / Math.max(60, fps));
        }
        long bytes = (long) (frames * (double) w * h * bytesPerPixel);
        File dir = new File(Minecraft.getMinecraft().mcDataDir, "subframe");
        long free = (dir.isDirectory() ? dir : dir.getParentFile()).getUsableSpace();
        if (fps <= 1000 && bytes <= (5L << 30) && (free <= 0 || bytes <= free / 2)) {
            return null;
        }
        double minutes = frames * draws * MS_PER_SUBFRAME_1080P * ((double) w * h / (1920.0 * 1080.0)) / 60000.0;
        return new String[] {
                String.format(Locale.ROOT, "%,d frames: %.1f s at %,d FPS", frames, seconds, fps),
                "About " + size(bytes) + (bytes > free ? ", and only " : ", with ") + size(free) + " free",
                "Takes about " + (minutes < 1 ? "a minute" : minutes < 90 ? String.format(Locale.ROOT, "%.0f minutes", minutes) : String.format(Locale.ROOT, "%.0f hours", minutes / 60))};
    }

    private static String size(long bytes) {
        if (bytes >= (1L << 30)) {
            return String.format("%.1f GB", bytes / (double) (1L << 30));
        }
        return String.format("%.0f MB", Math.max(1, bytes / (double) (1L << 20)));
    }

    static String weightingHint(String weighting) {
        switch (BlendPlan.normalizeName(weighting)) {
            case "ascending": return "Newest moments count most: the trail fades out behind the motion";
            case "descending": return "Oldest moments count most: the trail runs ahead of the motion";
            case "pyramid": return "Middle moments count most, soft at both ends";
            case "gaussian": return "Newest moments count most, with a smooth fade (a softer Trailing)";
            case "gaussian_sym": return "Middle moments count most, smooth bell curve: the most camera-like";
            case "gaussian_reverse": return "Oldest moments count most, with a smooth fade";
            default: return "Every moment counts the same: an even smear";
        }
    }

    // ---- starting it ----

    private void export() {
        ui.commit();
        double seconds = seconds();
        if (big == null) {
            big = bigRender(seconds, renderWidth(mc), renderHeight(mc), SubFrameMod.outputFps, SubFrameMod.blend ? Math.max(1, SubFrameMod.subframes) : 1);
            if (big != null) {
                return;
            }
        }
        big = null;
        boolean needsFfmpeg = SubFrameMod.exportVideo && !SubFrameMod.outputPng;
        if (!needsFfmpeg || FfmpegInstaller.ready()) {
            start();
        } else {
            mc.displayGuiScreen(new FfmpegInstaller.Screen(this, this::start));
        }
    }

    private void start() {
        Replay r = viewed();
        if (r != null) {
            mc.displayGuiScreen(r.screen());
            r.startRender();
            return;
        }
        Replay.returnToManager = true;
        Replay.start(file);
        if (Replay.active == null) {
            Replay.returnToManager = false;
            status = "Could not start, see the game log.";
        }
    }

    private double seconds() {
        if (range.isSet()) {
            return range.end - range.start;
        }
        Replay r = viewed();
        Double s = r != null ? (Double) (r.totalNs() / 1e9) : RecordingLength.of(file);
        return s == null || s < 0 ? 0 : s;
    }

    @Override
    void back() {
        if (big != null) {
            big = null;
        } else {
            Replay r = viewed();
            mc.displayGuiScreen(r != null ? r.screen() : back);
        }
    }

    // ---- the page ----

    private static final float ROW = 50, H = Ui.H;
    private float x, w, at;

    @Override
    void paint() {
        w = Math.min(660, ui.sw - 32);
        float content = contentHeight(), h = Math.min(Ui.TOP + content + 58, ui.sh - 32);
        x = (ui.sw - w) / 2;
        float y = (ui.sh - h) / 2;
        ui.under(big != null);
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "share", "Export", ReplayGrid.title(file), null, this::back);
        float top = y + Ui.TOP + 2, view = h - Ui.TOP - 2 - 56;
        ui.scroll(scroll, x, top, w - 4, view, content);
        at = top - scroll.at;
        rows();
        ui.scrollEnd(scroll);
        ui.hair(x, y + h - 56, w);
        float bw = 118;
        String where = SubFrameMod.videoDirFor(file).getAbsolutePath();
        float room = w - 40 - bw - 12, lw = ui.width("Saved in ", 12.5f, false);
        if (status.isEmpty()) {
            ui.mid("Saved in ", x + 20, y + h - 28, 12.5f, false, Ui.faint);
            ui.mid(ui.fitEnd(where, 12.5f, false, room - lw), x + 20 + lw, y + h - 28, 12.5f, false, Ui.muted);
        } else {
            ui.mid(ui.fit(status, 12.5f, false, room), x + 20, y + h - 28, 12.5f, false, Ui.RED);
        }
        ui.button(x + w - 20 - bw, y + h - 46, bw, 36, "share", "Export", Ui.MAIN, this::export);
        if (big != null) {
            ui.over(() -> big = null);
            ui.rect(0, 0, ui.sw, ui.sh, 0x70000000);
            question(ui, "This is a big export", big, "Export anyway", this::export, () -> big = null);
        }
    }

    /** A question in the middle: a few lines, the button that goes on and one that goes back. */
    static void question(Ui ui, String title, String[] lines, String yes, Ui.Act go, Ui.Act no) {
        float w = Math.min(400, ui.sw - 32), h = Ui.TOP + 16 + lines.length * 21 + 14 + H + 16, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, null, title, null, null, no);
        float ly = y + Ui.TOP + 16 + 9;
        for (String s : lines) {
            ui.mid(ui.fit(s, 13.5f, false, w - 32), x + 16, ly, 13.5f, false, s.contains("only") ? Ui.RED : Ui.muted);
            ly += 21;
        }
        float bw = ui.buttonWidth(null, yes) + 8;
        ui.button(x + w - 16 - bw, y + h - 16 - H, bw, H, null, yes, Ui.MAIN, go);
        ui.button(x + w - 16 - bw - 8 - 84, y + h - 16 - H, 84, H, null, "Back", Ui.QUIET, no);
    }

    private float contentHeight() {
        int n = 5 + (path.size() >= 2 ? 1 : 0) + (SubFrameMod.discordOn() ? 1 : 0) + (more ? 8 : 0);
        return n * ROW + 40 + 4;
    }

    /** One line: its name at the left; what is chosen goes at the right, up to {@link #end()}. */
    private float row(String name, String small, float room) {
        if (at > -ROW * 2) {
            ui.label(x + 20, at, room, ROW, name, small);
        }
        float y = at + (ROW - H) / 2;
        at += ROW;
        ui.hair(x + 20, at, w - 40);
        return y;
    }

    private float end() {
        return x + w - 20;
    }

    private void saved(Ui.Act act) {
        act.run();
        SubFrameMod.saveConfig();
    }

    private void rows() {
        final Replay r = viewed();
        final float names = 178, room = w - 40 - names;
        // the part
        String part = range.isSet() ? RenderRange.format(range.start) + " to " + RenderRange.format(range.end) + " (" + Ui.seconds(range.end - range.start) + ")"
                : "The whole replay, " + ReplayControls.clock((long) (seconds() * 1e9));
        float y = row("Part", part, w - 40 - 236);
        float bx = end();
        if (r != null) {
            String s = range.isSet() ? "Change" : "Choose a part";
            float bw = ui.buttonWidth("clip", s);
            bx -= bw;
            ui.button(bx, y, bw, H, "clip", s, Ui.PLAIN, () -> {
                back();
                ReplayControls.showTray(ReplayControls.CLIP);
            });
            bx -= 6;
        }
        if (range.isSet()) {
            float bw = ui.buttonWidth(null, "Use all of it");
            ui.button(bx - bw, y, bw, H, null, "Use all of it", Ui.QUIET, () -> {
                range.start = range.end = -1;
                if (r != null) {
                    r.clearRange();
                } else {
                    range.save(file);
                }
            });
        }
        if (path.size() >= 2) {
            y = row("Camera", path.used ? "Moves along your " + path.size() + " points" : "As it was played", names + 40);
            ui.choice("camera", end(), y, room - 40, new String[] {"Camera points", "Player's view"}, path.used ? 0 : 1, null, true, i -> {
                path.used = i == 0;
                path.save(file);
            });
        }
        // the motion blur
        int preset = currentPreset();
        boolean blur = SubFrameMod.blend, video = !SubFrameMod.outputPng;
        String[] smalls = {"Light and even", "Long, like film", "Sharp frames, any frame rate"};
        boolean own = preset < 0 || SubFrameMod.customPreset != null && !SubFrameMod.customPreset.isEmpty();
        y = row("Motion blur", preset < 0 ? "Your own, set under More" : smalls[preset], names + 10);
        ui.choice("blur", end(), y, room - 10, own ? new String[] {PRESET_NAMES[0], PRESET_NAMES[1], PRESET_NAMES[2], "Own"} : PRESET_NAMES, preset < 0 ? 3 : preset, null, true,
                ReplayMenuScreen::pickPreset);
        // the resolution
        int size = -1;
        for (int i = 0; i < SIZES.length; i++) {
            if (SubFrameMod.renderWidth == SIZES[i][0] && SubFrameMod.renderHeight == SIZES[i][1]) {
                size = i;
            }
        }
        boolean phone = PhoneFrame.upright(SubFrameMod.renderWidth, SubFrameMod.renderHeight) && PhoneFrame.enabled();
        y = row("Resolution", phone ? "Upright, for phones" : renderWidth(mc) + " x " + renderHeight(mc), names);
        float fw = 92;
        ui.field("size", end() - fw, y, fw, H, size < 0 ? SubFrameMod.renderWidth + "x" + SubFrameMod.renderHeight : "", "Other", s -> {
            int[] v = parseSize(s);
            if (v != null) {
                SubFrameMod.renderWidth = v[0];
                SubFrameMod.renderHeight = v[1];
                SubFrameMod.saveConfig();
                status = "";
            } else if (!s.trim().isEmpty()) {
                status = "Type a size like 2560x1080, up to " + MAX_W + "x" + MAX_H;
            }
        }, null, 11);
        if (ui.hover(end() - fw, y, fw, H)) {
            ui.tip("Any size, like 2560x1080");
        }
        ui.choice("sizes", end() - fw - 8, y, room - fw - 8, SIZE_NAMES, size, SubFrameMod.renderWidth + "x" + SubFrameMod.renderHeight, true, i -> saved(() -> {
            SubFrameMod.renderWidth = SIZES[i][0];
            SubFrameMod.renderHeight = SIZES[i][1];
        }));
        // the frame rate
        final int[] rates = blur ? SubFrameMod.BLEND_FPS : FPS;
        y = row("Frame rate", blur ? "30 or 60 with motion blur" : "Up to 1,000,000", names);
        rates(ui, "fps", end(), y, room, rates, SubFrameMod.outputFps, !blur, v -> {
            SubFrameMod.outputFps = SubFrameMod.allowedFps(v);
            SubFrameMod.saveConfig();
            status = "";
        }, () -> status = "Type a frame rate from 1 to 1,000,000");
        // the quality
        int quality = SubFrameMod.discordOn() ? 2 : SubFrameMod.hevcLossless ? 0 : 1;
        y = row("Quality", !video ? "Every picture as it is" : quality == 0 ? "Best, big files" : quality == 1 ? "Looks the same, smaller files" : "Small enough to send", names + 20);
        ui.choice("quality", end(), y, room - 20, new String[] {"Lossless", "Smaller", "Discord"}, quality, null, video,
                SubFrameMod.discordFits() ? -1 : 2, "Discord takes up to " + SubFrameMod.DISCORD_FPS + " FPS", i -> saved(() -> {
            SubFrameMod.discord = i == 2;
            if (i < 2) {
                SubFrameMod.hevcLossless = i == 0;
            }
        }));
        if (SubFrameMod.discordOn()) {
            String[] mbs = new String[SubFrameMod.DISCORD_SIZES.length];
            int mb = -1;
            for (int i = 0; i < mbs.length; i++) {
                mbs[i] = SubFrameMod.DISCORD_SIZES[i] + " MB";
                mb = SubFrameMod.DISCORD_SIZES[i] == SubFrameMod.discordMb ? i : mb;
            }
            y = row("At most", blur ? "10 MB is the limit without Nitro" : "Only with motion blur", names + 30);
            ui.choice("mb", end(), y, room - 30, mbs, mb, SubFrameMod.discordMb + " MB", blur && video, i -> saved(() -> SubFrameMod.discordMb = SubFrameMod.DISCORD_SIZES[i]));
        }
        // the rest
        ui.row(x + 12, at + 4, w - 24, 32, more ? "up" : "down", more ? "Less" : "More", null, false, 0, () -> more = !more);
        at += 40;
        if (more) {
            others(names, room, blur, video);
        }
    }

    /** The frame rates offered and a box for any other; {@code any}: the box shows. The editor's export uses it too. */
    static void rates(Ui ui, String id, float right, float y, float room, final int[] rates, int now, boolean any, final Ui.Pick take, final Ui.Act wrong) {
        String[] names = new String[rates.length];
        int on = -1;
        for (int i = 0; i < rates.length; i++) {
            names[i] = Integer.toString(rates[i]);
            on = rates[i] == now ? i : on;
        }
        if (any) {
            float fw = 92;
            ui.field(id + " typed", right - fw, y, fw, H, on < 0 ? Integer.toString(now) : "", "Other", s -> {
                int v = parseFps(s);
                if (v > 0) {
                    take.run(v);
                } else if (!s.trim().isEmpty()) {
                    wrong.run();
                }
            }, null, 9);
            if (ui.hover(right - fw, y, fw, H)) {
                ui.tip("Any number from 1 to 1,000,000");
            }
            right -= fw + 8;
            room -= fw + 8;
        }
        ui.choice(id, right, y, room, names, on, Integer.toString(now), true, i -> take.run(rates[i]));
    }

    private void others(float names, float room, boolean blur, boolean video) {
        String[] subs = new String[SUBFRAMES.length];
        int on = -1;
        for (int i = 0; i < subs.length; i++) {
            subs[i] = Integer.toString(SUBFRAMES[i]);
            on = SUBFRAMES[i] == SubFrameMod.subframes ? i : on;
        }
        float y = row("Blur smoothness", "More looks smoother, takes longer", names + 40);
        ui.choice("subs", end(), y, room - 40, subs, on, Integer.toString(SubFrameMod.subframes), blur, i -> saved(() -> SubFrameMod.subframes = SUBFRAMES[i]));
        String[] lengths = new String[INTENSITIES.length];
        on = -1;
        for (int i = 0; i < lengths.length; i++) {
            lengths[i] = intensityText(INTENSITIES[i]);
            on = Math.abs(INTENSITIES[i] - SubFrameMod.shutter) < 1e-6 ? i : on;
        }
        y = row("Blur length", "In frames, 0.5 is like film", names + 20);
        ui.choice("length", end(), y, room - 20, lengths, on, intensityText(SubFrameMod.shutter), blur, i -> saved(() -> SubFrameMod.shutter = INTENSITIES[i]));
        String style = BlendPlan.normalizeName(SubFrameMod.weighting);
        final String[] styles = BlendPlan.WEIGHTINGS;
        String[] styleNames = new String[styles.length];
        on = -1;
        for (int i = 0; i < styles.length; i++) {
            styleNames[i] = shapeName(styles[i]);
            on = styles[i].equals(style) ? i : on;
        }
        y = row("Blur style", weightingHint(style), w - 40 - 170);
        ui.drop("style", end() - 154, y, 154, H, styleNames[Math.max(0, on)], styleNames, on, blur, i -> saved(() -> SubFrameMod.weighting = styles[i]));
        y = row("Render scale", SubFrameMod.renderScale > 1 ? "Drawn bigger, then shrunk: slower" : "Bigger makes smoother edges", names + 30);
        ui.choice("scale", end(), y, room - 30, new String[] {"1x", "2x", "3x", "4x"}, SubFrameMod.renderScale - 1, null, true, i -> saved(() -> SubFrameMod.renderScale = i + 1));
        y = row("Save as", video ? "One video file" : "One PNG for each frame, in a folder", names + 30);
        ui.choice("as", end(), y, room - 30, new String[] {"Video", "Pictures"}, video ? 0 : 1, null, true, i -> saved(() -> SubFrameMod.outputPng = i == 1));
        final String[] modes = {"auto", "cpu", "gpu"};
        y = row("Made by", "Auto: graphics card if it can", names + 40);
        ui.choice("encoder", end(), y, room - 40, new String[] {"Auto", "Processor", "Graphics card"}, Math.max(0, java.util.Arrays.asList(modes).indexOf(SubFrameMod.encoderMode)), null, video,
                i -> saved(() -> SubFrameMod.encoderMode = modes[i]));
        toggle("Show opened chests and inventories", null, SubFrameMod.showContainers, () -> SubFrameMod.showContainers = !SubFrameMod.showContainers);
        toggle("Crosshair", null, SubFrameMod.crosshairOverlay, () -> SubFrameMod.crosshairOverlay = !SubFrameMod.crosshairOverlay);
    }

    private void toggle(String name, String small, boolean on, Ui.Act act) {
        ui.hit(x + 20, at, w - 40, ROW, () -> saved(act));
        float y = row(name, small, w - 40 - 60);
        ui.toggle(end() - 38, y + 4, on, () -> saved(act));
    }

    // ---- checks ----

    /** What typing this into the frame rate box and pressing Enter does; returns the frame rate then. */
    static int rigTyped(String text) {
        int v = parseFps(text);
        if (v > 0) {
            SubFrameMod.outputFps = SubFrameMod.allowedFps(v);
        }
        return SubFrameMod.outputFps;
    }
}
