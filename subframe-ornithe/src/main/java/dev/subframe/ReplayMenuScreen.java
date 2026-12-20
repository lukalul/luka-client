package dev.subframe;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Viewer menu: change game options while watching, pick the render quality, start the render. The render settings
 * column has two pages: the basic one (preset, fps, size, motion blur on/off and its style, lossless, chests) and the
 * advanced one (subframes, blur length and shape, output, encoder, crosshair). Every change is saved at once.
 */
final class ReplayMenuScreen extends GuiScreen {
    static final int[] FPS = {30, 60, 120, 240, 480, 960};
    /** Same bounds as {@code outputFps} in subframe.properties. */
    static final int MIN_FPS = 1, MAX_FPS = 1_000_000;
    static final int[] SUBFRAMES = {1, 4, 8, 16, 32, 64, 128};

    /** Blur length presets (the intensity / shutter: share of the gap to the next frame that each frame blurs). */
    static final double[] INTENSITIES = {0.25, 0.5, 0.75, 1.0, 1.5, 2.0};

    /** The blur styles offered on the basic page; the advanced page has all of {@link BlendPlan#WEIGHTINGS}. */
    private static final String[] BASIC_STYLES = {"equal", "gaussian_sym", "ascending"};

    /**
     * Render presets: motion blur on, subframes, blur length, blur style. "Smooth" is the default settings (64 subframes,
     * an even 0.5 blur); "Cinematic" a long, camera-like blur (64 subframes, length 1.5); both at 30 or 60 fps, whichever
     * was chosen. "Raw frames" plain frames at any fps (240 when coming from a blurred preset) for an editor or a blur
     * tool (subframes, length and style are left as they were).
     * Anything else is "Custom"; the player's own values are kept in {@link SubFrameMod#customPreset} when they pick a
     * preset, and picking Custom brings them back.
     */
    static final String[] PRESET_NAMES = {"Smooth", "Cinematic", "Raw frames"};
    private static final int[] P_FPS = {60, 60, 240};
    private static final boolean[] P_BLEND = {true, true, false};
    private static final int[] P_SUB = {64, 64, 0};
    private static final double[] P_LENGTH = {0.5, 1.5, 0};
    private static final String[] P_STYLE = {"equal", "gaussian_sym", null};

    private static final int RESUME = 0, OPTIONS = 1, FPS_BTN = 2, SUB_BTN = 3, RENDER = 4, QUIT = 5, BLEND_BTN = 6, OUT_BTN = 7, ENC_BTN = 8, GAME_MENU_BTN = 9,
            RES_BTN = 11, CONTAINERS_BTN = 12, WEIGHT_BTN = 13, INTENSITY_BTN = 14, LOSSLESS_BTN = 15, PRESET_BTN = 16, ADV_BTN = 17, CROSS_BTN = 18,
            STYLE_BTN = 19, DISCORD_BTN = 20, DISCORD_SIZE_BTN = 21, VOL_GAME = 22, VOL_DESKTOP = 23, VOL_MIC = 24, DEL_DESKTOP = 25, DEL_MIC = 26;
    /** The track delete waiting for its second click (DEL_DESKTOP / DEL_MIC) and when it was armed. */
    private int armedDelete = -1;
    private long armedAt;
    private GuiButton delDesktop, delMic;
    /** Rows of render settings (the right column), on either page. */
    private static final int RIGHT_ROWS = 8;
    /** Render size presets (0 x 0 = the window's size); any other size is typed into the box beside the button. */
    static final int[][] SIZES = {{0, 0}, {1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {1080, 1920}};
    /** Same bounds as renderWidth/renderHeight in subframe.properties. */
    static final int MIN_SIZE = 16, MAX_W = 7680, MAX_H = 4320;

    /** Which page of render settings is shown; kept while the game runs. */
    private static boolean advanced;

    private GuiButton presetButton, fpsButton, subButton, blendButton, styleButton, outButton, encButton, resButton, containersButton, weightButton,
            intensityButton, losslessButton, crossButton, advButton, discordButton, discordSizeButton;
    /** Where each render setting button of the shown page is: id -> {x, y, width} (hover help). */
    private final Map<Integer, int[]> where = new HashMap<Integer, int[]>();
    /** Layout: where the title, the two column headings and the hint line go (two columns when the screen is wide enough). */
    private int titleY, headY, hintY, leftX, rightX;
    private boolean twoColumns;
    /** Where the render settings column starts and its row pitch (hover help and self-test clicks). */
    private int setX, setY, setPitch;
    /** Render size typed in by hand ("2560x1080"); only on the basic page. */
    private GuiTextField resField;
    private int resX, resY;
    private static final int RES_W = 66;
    /** Any video fps typed in by hand; the button beside it still steps through the presets. Only on the basic page. */
    private GuiTextField fpsField;
    private int boxX, boxY;
    private static final int BOX_W = 48, BOX_H = 18;

    @Override
    public void initGui() {
        buttonList.clear();
        where.clear();
        Keyboard.enableRepeatEvents(true);
        // Two columns (replay on the left, render settings on the right) fit even the default GUI scale of a 720p window
        // (426 x 240); one column is only used when the screen is narrower than that, with tighter rows.
        twoColumns = width >= 420;
        int pitch = twoColumns || height >= 330 ? 24 : 22;
        int rightRows = RIGHT_ROWS;
        int block = rightRows * pitch - (pitch - 20);
        if (twoColumns) {
            leftX = width / 2 - 205;
            rightX = width / 2 + 5;
            int total = 14 + 12 + block + 14;
            titleY = Math.max(6, Math.min(height / 4 - 30, (height - total) / 2));
            headY = titleY + 14;
            int top = headY + 12;
            placeLeft(leftX, top, new int[]{0, pitch, 2 * pitch, 6 * pitch, 7 * pitch});
            placeVolumes(leftX, top + 3 * pitch, pitch);
            placeRight(rightX, top, pitch);
            hintY = top + block + 4;
        } else {
            leftX = width / 2 - 100;
            rightX = leftX;
            titleY = 4;
            headY = -100;
            int top = titleY + 14;
            placeLeft(leftX, top, new int[]{0, pitch, 2 * pitch, 3 * pitch + 10 + rightRows * pitch, 4 * pitch + 10 + rightRows * pitch});
            placeRight(rightX, top + 3 * pitch + 6, pitch);
            hintY = Math.min(height - 10, top + 5 * pitch + 12 + rightRows * pitch);
        }
        refreshLabels();
    }

    /** Back to replay, Options, Game menu, Render, Close: at {@code x}, rows {@code y + dy[i]}. */
    private void placeLeft(int x, int y, int[] dy) {
        buttonList.add(new GuiButton(RESUME, x, y + dy[0], 200, 20, "Back to replay"));
        buttonList.add(new GuiButton(OPTIONS, x, y + dy[1], 200, 20, "Options (video, packs, shaders)..."));
        buttonList.add(new GuiButton(GAME_MENU_BTN, x, y + dy[2], 200, 20, "Game menu (other mods' settings)..."));
        Replay active = Replay.active;
        String sel = active != null ? active.rangeLabel() : null;
        buttonList.add(new GuiButton(RENDER, x, y + dy[3], 200, 20, sel == null ? "Render video with these settings" : "Render " + sel + " with these settings"));
        buttonList.add(new GuiButton(QUIT, x, y + dy[4], 200, 20, "Close replay"));
    }

    /** Game sound, desktop audio and microphone volumes (and deleting a recorded track), three rows from {@code y}. */
    private void placeVolumes(int x, int y, int pitch) {
        Replay r = Replay.active;
        AudioTracks a = r == null ? null : AudioTracks.load(r.recordingFile());
        boolean desk = a != null && a.has(AudioTracks.DESKTOP), mic = a != null && a.has(AudioTracks.MIC);
        buttonList.add(new VolumeSlider(VOL_GAME, VolumeSlider.GAME, x, y, 200));
        VolumeSlider d = new VolumeSlider(VOL_DESKTOP, VolumeSlider.DESKTOP, x, y + pitch, desk ? 160 : 200);
        d.enabled = desk;
        d.label();
        buttonList.add(d);
        VolumeSlider m = new VolumeSlider(VOL_MIC, VolumeSlider.MIC, x, y + 2 * pitch, mic ? 160 : 200);
        m.enabled = mic;
        m.label();
        buttonList.add(m);
        delDesktop = delMic = null;
        if (desk) {
            buttonList.add(delDesktop = new GuiButton(DEL_DESKTOP, x + 164, y + pitch, 36, 20, "Del"));
        }
        if (mic) {
            buttonList.add(delMic = new GuiButton(DEL_MIC, x + 164, y + 2 * pitch, 36, 20, "Del"));
        }
        where.put(VOL_GAME, new int[]{x, y, 200});
        where.put(VOL_DESKTOP, new int[]{x, y + pitch, desk ? 160 : 200});
        where.put(VOL_MIC, new int[]{x, y + 2 * pitch, mic ? 160 : 200});
        if (desk) where.put(DEL_DESKTOP, new int[]{x + 164, y + pitch, 36});
        if (mic) where.put(DEL_MIC, new int[]{x + 164, y + 2 * pitch, 36});
    }

    /** The render settings of the shown page, one row every {@code pitch} from {@code y}. */
    private void placeRight(int x, int y, int pitch) {
        setX = x;
        setY = y;
        setPitch = pitch;
        // the boxes exist on both pages (their code runs either way) but are only drawn and used on the basic page
        fpsField = newField(boxX = x + 151, boxY = y + pitch + 1, BOX_W, BOX_H);
        fpsField.setMaxStringLength(7);
        fpsField.setText(Integer.toString(SubFrameMod.outputFps));
        resField = newField(resX = x + 134, resY = y + 2 * pitch + 1, RES_W, BOX_H);
        resField.setMaxStringLength(9);
        resetResField();
        presetButton = add(PRESET_BTN, x, y, 200, true);
        // basic page
        fpsButton = add(FPS_BTN, x, y + pitch, 146, !advanced);
        resButton = add(RES_BTN, x, y + 2 * pitch, 128, !advanced);
        blendButton = add(BLEND_BTN, x, y + 3 * pitch, 200, !advanced);
        styleButton = add(STYLE_BTN, x, y + 4 * pitch, 200, !advanced);
        losslessButton = add(LOSSLESS_BTN, x, y + 5 * pitch, 200, !advanced);
        // Discord row (2026-12-04): compatibility switch and the size a blended render aims under
        discordButton = add(DISCORD_BTN, x, y + 6 * pitch, 98, !advanced);
        discordSizeButton = add(DISCORD_SIZE_BTN, x + 102, y + 6 * pitch, 98, !advanced);
        // advanced page
        subButton = add(SUB_BTN, x, y + pitch, 98, advanced);
        intensityButton = add(INTENSITY_BTN, x + 102, y + pitch, 98, advanced);
        weightButton = add(WEIGHT_BTN, x, y + 2 * pitch, 200, advanced);
        outButton = add(OUT_BTN, x, y + 3 * pitch, 200, advanced);
        encButton = add(ENC_BTN, x, y + 4 * pitch, 200, advanced);
        crossButton = add(CROSS_BTN, x, y + 5 * pitch, 200, advanced);
        containersButton = add(CONTAINERS_BTN, x, y + 6 * pitch, 200, advanced);
        advButton = add(ADV_BTN, x, y + 7 * pitch, 200, true);
    }

    private GuiButton add(int id, int x, int y, int w, boolean shown) {
        GuiButton b = new GuiButton(id, x, y, w, 20, "");
        if (shown) {
            buttonList.add(b);
            where.put(id, new int[]{x, y, w});
        }
        return b;
    }

    /** Self-test: the screen size, the layout and whether every row, box and the hint line stay on the screen. */
    String layoutReport() {
        int bottom = Math.max(setY + RIGHT_ROWS * setPitch - (setPitch - 20), twoColumns ? 0 : leftBottom());
        int left = Math.min(leftX, rightX);
        int right = Math.max(leftX, rightX) + 200;
        boolean fits = titleY >= 0 && bottom <= height && hintY + 9 <= height && left >= 0 && right <= width;
        return width + "x" + height + (twoColumns ? " two columns" : " one column") + (advanced ? " advanced" : " basic") + " title=" + titleY
                + " bottom=" + bottom + " hint=" + hintY + " x=" + left + ".." + right + (fits ? " FITS" : " DOES NOT FIT");
    }

    private int leftBottom() {
        // Close replay: row 11 of the single column, which starts 3 rows and 6 px above the settings
        return setY + (RIGHT_ROWS + 1) * setPitch + 24;
    }

    /** Self-test: shows the basic or the advanced page. */
    void showAdvanced(boolean on) {
        setAdvanced(on);
    }

    private void setAdvanced(boolean on) {
        if (fpsField.isFocused()) {
            commitTypedFps();
        }
        if (resField.isFocused()) {
            commitTypedSize();
        }
        advanced = on;
        initGui();
    }

    /** Centres of the Blur length and Blur shape buttons on the advanced page (self-test clicks). */
    int[] intensityPoint() {
        return new int[]{setX + 102 + 49, setY + setPitch + 10};
    }

    int[] weightPoint() {
        return new int[]{setX + 100, setY + 2 * setPitch + 10};
    }

    /** Where to click in the fps box, and on the fps preset button (self-test; basic page). */
    int[] fpsBoxPoint() {
        return new int[]{boxX + BOX_W / 2, boxY + BOX_H / 2};
    }

    int[] fpsPresetPoint() {
        return new int[]{setX + 10, setY + setPitch + 5};
    }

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

    /** A preset picked in the replay menu; the player's own values are kept first, as the preset button does. */
    static void pickPreset(int i) {
        if (currentPreset() < 0) {
            SubFrameMod.customPreset = customSnapshot();
        }
        applyPreset(i);
        SubFrameMod.saveConfig();
    }

    /** Make video: asks first when the render would be very big, then starts it (fetching ffmpeg when needed). */
    static void renderNow(net.minecraft.client.Minecraft mc, Replay r, GuiScreen back) {
        String[] big = bigRender(r, renderWidth(mc), renderHeight(mc));
        if (big != null) {
            mc.displayGuiScreen(new BigRenderScreen(back, big));
        } else {
            startChecked(mc, r, back);
        }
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

    /** Preset button: Smooth 60 -> Cinematic -> Raw frames -> Custom (the player's own values, when there are any) -> ... */
    static void nextPreset() {
        int cur = currentPreset();
        if (cur < 0) {
            SubFrameMod.customPreset = customSnapshot();
            applyPreset(0);
        } else if (cur + 1 < PRESET_NAMES.length) {
            applyPreset(cur + 1);
        } else if (!restoreCustom() || currentPreset() >= 0) {
            applyPreset(0);
        }
    }

    private void refreshLabels() {
        int preset = currentPreset();
        presetButton.displayString = "Preset: " + (preset < 0 ? "Custom" : PRESET_NAMES[preset]);
        fpsButton.displayString = "Video fps: " + SubFrameMod.outputFps;
        blendButton.displayString = "Motion blur: " + (SubFrameMod.blend ? "ON" : "OFF (raw frames)");
        String style = BlendPlan.normalizeName(SubFrameMod.weighting);
        styleButton.displayString = "Blur style: " + (SubFrameMod.blend ? shapeName(style) : "n/a (blur off)");
        styleButton.enabled = SubFrameMod.blend;
        subButton.displayString = "Subframes: " + (SubFrameMod.blend ? Integer.toString(SubFrameMod.subframes) : "n/a");
        subButton.enabled = SubFrameMod.blend;
        intensityButton.displayString = "Blur length: " + (SubFrameMod.blend ? intensityText(SubFrameMod.shutter) : "n/a");
        intensityButton.enabled = SubFrameMod.blend;
        weightButton.displayString = "Blur shape: " + (SubFrameMod.blend ? shapeName(style) : "n/a (blur off)");
        weightButton.enabled = SubFrameMod.blend;
        encButton.displayString = "Encoder: " + Encoders.label();
        outButton.displayString = "Output: " + (SubFrameMod.outputPng ? "PNG images" : "video file");
        containersButton.displayString = "Show opened chests: " + (SubFrameMod.showContainers ? "ON" : "OFF");
        losslessButton.displayString = SubFrameMod.discord ? "Lossless: n/a (Discord)"
                : "Lossless: " + (SubFrameMod.hevcLossless ? "ON (big files)" : "OFF (smaller files)");
        losslessButton.enabled = !SubFrameMod.discord;
        discordButton.displayString = "Discord: " + (SubFrameMod.discord ? "ON" : "OFF");
        // raw frames keep their quality: no size to choose
        boolean sizeApplies = SubFrameMod.discord && SubFrameMod.blend;
        discordSizeButton.displayString = sizeApplies ? "Max " + SubFrameMod.discordMb + " MB" : SubFrameMod.discord ? "Size: n/a (raw)" : "Size: n/a";
        discordSizeButton.enabled = sizeApplies;
        crossButton.displayString = "Crosshair in video: " + (SubFrameMod.crosshairOverlay ? "ON" : "OFF");
        resButton.displayString = "Size: " + (SubFrameMod.renderWidth > 0 ? SubFrameMod.renderWidth + "x" + SubFrameMod.renderHeight
                : "window " + mc.displayWidth + "x" + mc.displayHeight);
        advButton.displayString = advanced ? "< Back to basic settings" : "Advanced settings...";
    }

    /** After any setting changed: new labels, and the settings file written. */
    private void changed() {
        refreshLabels();
        SubFrameMod.saveConfig();
    }

    /** The size a render will have: the one chosen here, or the game window's. */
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

    private void commitTypedSize() {
        int[] size = parseSize(resField.getText());
        if (size != null && (size[0] != SubFrameMod.renderWidth || size[1] != SubFrameMod.renderHeight)) {
            SubFrameMod.renderWidth = size[0];
            SubFrameMod.renderHeight = size[1];
            changed();
        }
        resetResField();
    }

    private void resetResField() {
        resField.setText(renderWidth(mc) + "x" + renderHeight(mc));
        resField.setTextColor(0xE0E0E0);
    }

    /** The size box's text (self-test). */
    String sizeText() {
        return resField.getText();
    }

    /** Red while the typed text is not a usable fps. */
    private void colourTypedFps() {
        fpsField.setTextColor(parseFps(fpsField.getText()) > 0 ? 0xE0E0E0 : 0xFF5555);
    }

    /** Takes the typed fps (Enter, a click elsewhere, leaving the menu); anything invalid goes back to the fps in use. */
    private void commitTypedFps() {
        int fps = parseFps(fpsField.getText());
        if (fps > 0) fps = SubFrameMod.allowedFps(fps); // with Motion blur on only 30 or 60 (SubFrameMod.BLEND_FPS)
        if (fps > 0 && fps != SubFrameMod.outputFps) {
            SubFrameMod.outputFps = fps;
            changed();
        }
        resetField();
    }

    private GuiTextField newField(int x, int y, int w, int h) {
        return new GuiTextField(10, fontRendererObj, x, y, w, h);
    }

    /** The fps box's text (self-test). */
    String fpsText() {
        return fpsField.getText();
    }

    private static int parseFps(String text) {
        try {
            int fps = Integer.parseInt(text.trim());
            return fps >= MIN_FPS && fps <= MAX_FPS ? fps : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Puts the box back to the fps in use (after a preset click, or when it is left with something invalid in it). */
    private void resetField() {
        fpsField.setText(Integer.toString(SubFrameMod.outputFps));
        fpsField.setTextColor(0xE0E0E0);
    }

    /** Rough time to draw one subframe and hand it to the encoder at 1080p, from render logs (about 7.6 ms). */
    private static final double MS_PER_SUBFRAME_1080P = 8.0;

    /**
     * What a render with the current settings will produce, when it is big enough to be worth a look first (over 1,000
     * fps, over 5 GB, or more than half the free space): the lines of the check screen, else null. The size is a rough
     * estimate: how well frames compress depends on the scene and on how alike neighbouring frames are (very alike at
     * high frame rates).
     */
    static String[] bigRender(Replay r, int w, int h) {
        double seconds = (r.rangeActive() ? r.outNs() - r.inNs() : r.totalNs()) / 1e9;
        if (SubFrameMod.maxSeconds > 0) {
            seconds = Math.min(seconds, SubFrameMod.maxSeconds);
        }
        int fps = SubFrameMod.outputFps;
        long frames = (long) Math.ceil(seconds * fps);
        int subframes = SubFrameMod.blend ? Math.max(1, SubFrameMod.subframes) : 1;
        // subframes drawn per output frame: an intensity over 1 shares subframes between neighbouring frames
        BlendPlan plan = new BlendPlan(subframes, SubFrameMod.shutter, SubFrameMod.weighting);
        int draws = subframes > 1 ? Math.min(plan.n, plan.perFrame) : 1;
        double bytesPerPixel;
        String kind;
        if (SubFrameMod.outputPng) {
            bytesPerPixel = 0.6; // measured 0.3 on a flat test world; busier scenes compress worse
            kind = "PNG images";
        } else if (Encoders.gpuMaxFps("h264_nvenc", w, h) < fps && SubFrameMod.hevcLossless) {
            bytesPerPixel = Math.min(0.4, 0.016 * Math.sqrt(5000.0 / fps)); // measured 0.016 at 5,000 fps, 1080p, lossless
            kind = "lossless HEVC video";
        } else {
            bytesPerPixel = 0.065 * Math.sqrt(60.0 / Math.max(60, fps));
            kind = "video";
        }
        long bytes = (long) (frames * (double) w * h * bytesPerPixel);
        java.io.File dir = new java.io.File(net.minecraft.client.Minecraft.getMinecraft().mcDataDir, "subframe");
        long free = (dir.isDirectory() ? dir : dir.getParentFile()).getUsableSpace();
        boolean big = fps > 1000 || bytes > (5L << 30) || (free > 0 && bytes > free / 2);
        if (!big) {
            return null;
        }
        double minutes = frames * draws * MS_PER_SUBFRAME_1080P * ((double) w * h / (1920.0 * 1080.0)) / 60000.0;
        return new String[]{
                String.format("%,d frames: %.1f s at %,d fps, %d x %d", frames, seconds, fps, w, h),
                "Estimated size: about " + size(bytes) + " of " + kind + " (could be half or twice that)",
                "Free space on that drive: " + size(free) + (bytes > free ? "  - probably not enough" : ""),
                "Render time: about " + (minutes < 1 ? "a minute" : String.format("%.0f minutes", minutes)) + (subframes > 1 ? " (" + subframes + " subframes per frame)" : ""),
        };
    }

    private static String size(long bytes) {
        if (bytes >= (1L << 30)) {
            return String.format("%.1f GB", bytes / (double) (1L << 30));
        }
        return String.format("%.0f MB", Math.max(1, bytes / (double) (1L << 20)));
    }

    /** "Large render" check before a render the player may not expect to be this big or this slow. */
    private static final class BigRenderScreen extends GuiScreen {
        private final GuiScreen back;
        private final String[] lines;

        BigRenderScreen(GuiScreen back, String[] lines) {
            this.back = back;
            this.lines = lines;
        }

        @Override
        public void initGui() {
            buttonList.clear();
            int y = height / 2 + 30;
            buttonList.add(new GuiButton(0, width / 2 - 102, y, 100, 20, "Render"));
            buttonList.add(new GuiButton(1, width / 2 + 2, y, 100, 20, "Back"));
        }

        @Override
        protected void actionPerformed(GuiButton b) {
            Replay r = Replay.active;
            if (b.id == 0 && r != null) {
                startChecked(mc, r, back);
            } else {
                mc.displayGuiScreen(back);
            }
        }

        @Override
        protected void keyTyped(char typedChar, int keyCode) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                mc.displayGuiScreen(back);
            }
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            int y = height / 2 - 60;
            drawCenteredString(fontRendererObj, "Large render", width / 2, y, 0xFFFFFF);
            for (int i = 0; i < lines.length; i++) {
                drawCenteredString(fontRendererObj, lines[i], width / 2, y + 20 + i * 12, i == 2 && lines[i].contains("not enough") ? 0xFF5555 : 0xC0C0C0);
            }
            super.drawScreen(mouseX, mouseY, partialTicks);
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }
    }

    private static int next(int[] values, int current) {
        for (int v : values) {
            if (v > current) {
                return v;
            }
        }
        return values[0];
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        switch (b.id) {
            case DEL_DESKTOP:
            case DEL_MIC:
                if (armedDelete == b.id && System.currentTimeMillis() - armedAt < 4000) {
                    String track = b.id == DEL_DESKTOP ? AudioTracks.DESKTOP : AudioTracks.MIC;
                    AudioTracks.deleteTrack(r.recordingFile(), track);
                    AudioPlayer.reload();
                    armedDelete = -1;
                    initGui();
                } else {
                    armedDelete = b.id;
                    armedAt = System.currentTimeMillis();
                    b.displayString = "\u00a7cSure?";
                }
                return;
            case RESUME:
                mc.displayGuiScreen(r.screen());
                break;
            case OPTIONS:
                mc.displayGuiScreen(new GuiOptions(this, mc.gameSettings));
                break;
            case PRESET_BTN:
                nextPreset();
                resetField();
                changed();
                break;
            case ADV_BTN:
                setAdvanced(!advanced);
                break;
            case FPS_BTN:
                SubFrameMod.outputFps = next(SubFrameMod.blend ? SubFrameMod.BLEND_FPS : FPS, SubFrameMod.outputFps);
                resetField();
                changed();
                break;
            case SUB_BTN:
                SubFrameMod.subframes = next(SUBFRAMES, SubFrameMod.subframes);
                changed();
                break;
            case INTENSITY_BTN: {
                double nextIntensity = INTENSITIES[0];
                for (double v : INTENSITIES) {
                    if (v > SubFrameMod.shutter + 1e-9) {
                        nextIntensity = v;
                        break;
                    }
                }
                SubFrameMod.shutter = nextIntensity;
                changed();
                break;
            }
            case WEIGHT_BTN:
                SubFrameMod.weighting = BlendPlan.nextWeighting(SubFrameMod.weighting);
                changed();
                break;
            case STYLE_BTN: {
                String now = BlendPlan.normalizeName(SubFrameMod.weighting);
                String nextStyle = BASIC_STYLES[0];
                for (int i = 0; i < BASIC_STYLES.length; i++) {
                    if (BASIC_STYLES[i].equals(now)) {
                        nextStyle = BASIC_STYLES[(i + 1) % BASIC_STYLES.length];
                    }
                }
                SubFrameMod.weighting = nextStyle;
                changed();
                break;
            }
            case BLEND_BTN:
                SubFrameMod.blend = !SubFrameMod.blend;
                SubFrameMod.outputFps = SubFrameMod.allowedFps(SubFrameMod.outputFps); // blur on: 30 or 60 only
                resetField();
                changed();
                break;
            case OUT_BTN:
                SubFrameMod.outputPng = !SubFrameMod.outputPng;
                changed();
                break;
            case LOSSLESS_BTN:
                SubFrameMod.hevcLossless = !SubFrameMod.hevcLossless;
                changed();
                break;
            case CONTAINERS_BTN:
                SubFrameMod.showContainers = !SubFrameMod.showContainers;
                changed();
                break;
            case DISCORD_BTN:
                SubFrameMod.discord = !SubFrameMod.discord;
                changed();
                break;
            case DISCORD_SIZE_BTN: {
                int[] sizes = SubFrameMod.DISCORD_SIZES;
                int next = sizes[0];
                for (int i = 0; i < sizes.length; i++) {
                    if (sizes[i] > SubFrameMod.discordMb) {
                        next = sizes[i];
                        break;
                    }
                }
                SubFrameMod.discordMb = next;
                changed();
                break;
            }
            case CROSS_BTN:
                SubFrameMod.crosshairOverlay = !SubFrameMod.crosshairOverlay;
                changed();
                break;
            case GAME_MENU_BTN:
                mc.displayGuiScreen(new ReplayPauseMenu());
                break;
            case ENC_BTN:
                SubFrameMod.encoderMode = Encoders.nextMode();
                changed();
                break;
            case RES_BTN: {
                int i = 0;
                while (i < SIZES.length && !(SIZES[i][0] == SubFrameMod.renderWidth && SIZES[i][1] == SubFrameMod.renderHeight)) {
                    i++;
                }
                int[] nextSize = SIZES[i < SIZES.length ? (i + 1) % SIZES.length : 0];
                SubFrameMod.renderWidth = nextSize[0];
                SubFrameMod.renderHeight = nextSize[1];
                resetResField();
                changed();
                break;
            }
            case RENDER: {
                String[] big = bigRender(r, renderWidth(mc), renderHeight(mc));
                if (big != null) {
                    mc.displayGuiScreen(new BigRenderScreen(this, big));
                    break;
                }
                startChecked(mc, r, this);
                break;
            }
            case QUIT:
                r.quit();
                break;
            default:
                break;
        }
    }

    /** Starts the render, first fetching ffmpeg when a video is wanted and none runs (FfmpegInstaller). */
    static void startChecked(net.minecraft.client.Minecraft mc, Replay r, net.minecraft.client.gui.GuiScreen back) {
        Runnable go = () -> {
            mc.displayGuiScreen(r.screen());
            r.startRender();
        };
        boolean needsFfmpeg = SubFrameMod.exportVideo && !SubFrameMod.outputPng;
        if (!needsFfmpeg || FfmpegInstaller.ready()) {
            go.run();
        } else {
            mc.displayGuiScreen(new FfmpegInstaller.Screen(back, go));
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (!advanced && resField.isFocused() && keyCode != Keyboard.KEY_ESCAPE) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitTypedSize();
                resField.setFocused(false);
                return;
            }
            String name = Keyboard.getKeyName(keyCode);
            char c = typedChar == 0 && name != null && name.length() == 1 ? Character.toLowerCase(name.charAt(0)) : typedChar;
            if (Character.isDigit(c) || c == 'x' || c == 'X' || c == '*' || c < ' ') {
                resField.textboxKeyTyped(c, keyCode);
                resField.setTextColor(parseSize(resField.getText()) != null ? 0xE0E0E0 : 0xFF5555);
            }
            return;
        }
        if (!advanced && fpsField.isFocused() && keyCode != Keyboard.KEY_ESCAPE) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitTypedFps();
                fpsField.setFocused(false);
                return;
            }
            // some clients deliver the key without its character: digits only need the key's name
            String name = Keyboard.getKeyName(keyCode);
            char c = typedChar == 0 && name != null && name.length() == 1 && Character.isDigit(name.charAt(0)) ? name.charAt(0) : typedChar;
            if (Character.isDigit(c) || c < ' ') {
                fpsField.textboxKeyTyped(c, keyCode);
                colourTypedFps();
            }
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (fpsField.isFocused()) {
                commitTypedFps();
            }
            if (resField.isFocused()) {
                commitTypedSize();
            }
            Replay r = Replay.active;
            if (r != null) {
                mc.displayGuiScreen(r.screen());
            }
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        boolean inBox = mouseX >= boxX && mouseX < boxX + BOX_W && mouseY >= boxY && mouseY < boxY + BOX_H;
        if (fpsField.isFocused() && !inBox) {
            // before the buttons see the click, so Render (or the preset button) works from the typed fps
            commitTypedFps();
        }
        boolean inRes = mouseX >= resX && mouseX < resX + RES_W && mouseY >= resY && mouseY < resY + BOX_H;
        if (resField.isFocused() && !inRes) {
            commitTypedSize();
        }
        super.mouseClicked(mouseX, mouseY, button);
        if (advanced || mc.currentScreen != this) {
            return;
        }
        boolean wasRes = resField.isFocused();
        resField.mouseClicked(mouseX, mouseY, button);
        if (!wasRes && resField.isFocused()) {
            resField.setCursorPositionEnd();
            resField.setSelectionPos(0);
        }
        boolean was = fpsField.isFocused();
        fpsField.mouseClicked(mouseX, mouseY, button);
        if (!was && fpsField.isFocused()) {
            // select the whole value, so typing replaces it instead of landing beside the digit that was clicked
            fpsField.setCursorPositionEnd();
            fpsField.setSelectionPos(0);
        }
    }

    @Override
    public void updateScreen() {
        fpsField.updateCursorCounter();
        resField.updateCursorCounter();
    }

    @Override
    public void onGuiClosed() {
        if (fpsField.isFocused()) {
            commitTypedFps();
        }
        if (resField.isFocused()) {
            commitTypedSize();
        }
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "SubFrame replay", width / 2, titleY, 0xFFFFFF);
        if (twoColumns) {
            drawCenteredString(fontRendererObj, "Replay", leftX + 100, headY, 0xA0A0A0);
            drawCenteredString(fontRendererObj, advanced ? "Render settings (advanced)" : "Render settings", rightX + 100, headY, 0xA0A0A0);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (!advanced) {
            fpsField.drawTextBox();
            resField.drawTextBox();
        }
        String hint = hintAt(mouseX, mouseY);
        if (hint != null) {
            drawCenteredString(fontRendererObj, hint, width / 2, hintY, 0xA0A0A0);
        }
    }

    /** The help line for what the mouse is over (or the box being typed in), else null. */
    String hintAt(int mouseX, int mouseY) {
        if (!advanced) {
            if (mouseX >= resX && mouseX < resX + RES_W && mouseY >= resY && mouseY < resY + BOX_H || resField.isFocused()) {
                return "Type any size, like 3840x2160 (up to " + MAX_W + "x" + MAX_H + "), Enter to set";
            }
            if (mouseX >= boxX && mouseX < boxX + BOX_W && mouseY >= boxY && mouseY < boxY + BOX_H || fpsField.isFocused()) {
                return "Type any fps (" + MIN_FPS + "-" + MAX_FPS + "), Enter to set";
            }
        }
        int id = -1;
        for (Map.Entry<Integer, int[]> e : where.entrySet()) {
            int[] g = e.getValue();
            if (over(g[0], g[1], g[2], mouseX, mouseY)) {
                id = e.getKey();
            }
        }
        boolean blur = SubFrameMod.blend;
        switch (id) {
            case PRESET_BTN:
                return presetHint(currentPreset());
            case FPS_BTN:
                return blur ? "Frames per second of the video: 30 or 60 with Motion blur on (turn it off for more)"
                        : "Frames per second of the video";
            case RES_BTN:
                return "Video size: the game window's, or a fixed one";
            case BLEND_BTN:
                return blur ? "Each frame mixes several moments: real motion blur" : "Plain frames, no blur (to blend in an editor or blur tool)";
            case STYLE_BTN:
            case WEIGHT_BTN:
                return blur ? weightingHint(SubFrameMod.weighting) : null;
            case SUB_BTN:
                return blur ? "Moments mixed into each frame: more = smoother blur, longer render" : null;
            case INTENSITY_BTN:
                return blur ? "Blur length, in frames: 0.5 film, 1 smooth, 2 heavy" : null;
            case LOSSLESS_BTN:
                return SubFrameMod.hevcLossless ? "Every pixel kept (NVIDIA): best for editing, very big files"
                        : "Near-lossless at Quality " + SubFrameMod.gpuQp + " (lower = better): about 5x smaller";
            case CONTAINERS_BTN:
                return "Draw the chests and inventories the player opened";
            case DISCORD_BTN:
                return SubFrameMod.discord ? "Plays inside Discord: H.264 video, normal colours" : "Make a video Discord plays in the app (H.264)";
            case DISCORD_SIZE_BTN:
                return !SubFrameMod.discord ? "Turn Discord on first"
                        : !SubFrameMod.blend ? "Raw frames keep their quality: no size target"
                        : "The video is made to fit under this size (10 MB = Discord without Nitro)";
            case OUT_BTN:
                return SubFrameMod.outputPng ? "One PNG picture per frame, in a folder" : "One video file (needs ffmpeg)";
            case ENC_BTN:
                return "Auto: graphics card when it can, else processor. CPU / GPU: force one";
            case CROSS_BTN:
                return "Draw the crosshair on the rendered video";
            case ADV_BTN:
                return advanced ? "Back to the basic settings" : "Subframes, blur length and shape, output, encoder, crosshair";
            case VOL_GAME:
                return "The game's own sounds, here and in the video";
            case VOL_DESKTOP:
                return delDesktop != null ? "Other programs' sound recorded with this replay (Discord, music)" : "Turn on Desktop audio in Replays > Settings to record it";
            case VOL_MIC:
                return delMic != null ? "Your microphone, recorded with this replay" : "Pick a microphone in Replays > Settings to record it";
            case DEL_DESKTOP:
            case DEL_MIC:
                return "Delete this track from the recording (click twice)";
            default:
                return null;
        }
    }

    static String presetHint(int preset) {
        switch (preset) {
            case 0: return "Light, even motion blur at 30 or 60 fps (the default)";
            case 1: return "Long, camera-like motion blur at 30 or 60 fps";
            case 2: return "Plain frames without blur at any fps: for an editor or a frame-blending tool";
            default: return "Your own settings; click for the presets (Custom comes back after them)";
        }
    }

    private static boolean over(int bx, int by, int bw, int x, int y) {
        return x >= bx && y >= by && x < bx + bw && y < by + 20;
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

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
