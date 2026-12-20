package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSlot;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists every recording in the game's subframe folder: watch it, render it, rename it, delete it, open the folder.
 * Opened from a button on the main menu or with the manager key.
 */
final class ReplayManagerScreen extends GuiScreen {
    private static final int WATCH = 1, RENDER = 2, RENAME = 3, DELETE = 4, FOLDER = 5, DONE = 6, SETTINGS = 9, STUDIO = 10;

    /** Duration and frame count are read from the file in the background the first time an entry is selected. */
    private static final Map<String, String> INFO = new HashMap<String, String>();
    private static final Map<String, Long> INFO_STAMP = new HashMap<String, Long>();

    private final GuiScreen parent;
    private final List<File> files = new ArrayList<File>();
    private ReplayList list;
    private int selected = -1;
    /** Where the list was and which recording was picked, kept across the viewer, the delete question and reopening. */
    private static String lastName;
    private static int lastScroll;
    private GuiButton watchButton, renderButton, renameButton, deleteButton;
    private String status = "";

    ReplayManagerScreen(GuiScreen parent) {
        this.parent = parent;
    }

    static File dir() {
        return new File(Minecraft.getMinecraft().mcDataDir, "subframe");
    }

    /** Opens the manager over whatever screen is showing now. */
    static void open() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen instanceof ReplayManagerScreen || Replay.active != null) {
            return;
        }
        mc.displayGuiScreen(new ReplayManagerScreen(mc.currentScreen));
    }

    private void reload(String keepName) {
        files.clear();
        File[] all = dir().listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.isFile() && f.getName().endsWith(".sfr")) {
                    files.add(f);
                }
            }
        }
        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        selected = -1;
        rowInfo();
        if (keepName != null) {
            for (int i = 0; i < files.size(); i++) {
                if (files.get(i).getName().equals(keepName)) {
                    selected = i;
                }
            }
        }
        if (selected >= 0) {
            loadInfo(files.get(selected));
        }
    }

    /** Each row's second line, made once per reload: drawing it used to list the whole folder for every row, every frame. */
    private final java.util.HashMap<String, String> rowLines = new java.util.HashMap<String, String>();
    /** The selected recording's two detail lines, made when it is picked (they read the folder and the range file). */
    private String detailFor, detail1, detail2;

    private void rowInfo() {
        rowLines.clear();
        detailFor = null;
        java.util.HashSet<String> rendered = new java.util.HashSet<String>();
        java.util.ArrayList<String> names = new java.util.ArrayList<String>();
        String[] here = dir().list();
        if (here != null) {
            names.addAll(java.util.Arrays.asList(here));
        }
        File videos = SubFrameMod.videoDirFor(new File(dir(), "x.sfr"));
        if (!videos.equals(dir())) {
            String[] there = videos.list();
            if (there != null) {
                names.addAll(java.util.Arrays.asList(there));
            }
        }
        {
            for (String n : names) {
                // base.mp4, base-2.mp4, base-frames, base-2-frames (a base itself ends in digits: keep both forms)
                String stem = n.endsWith(".mp4") ? n.substring(0, n.length() - 4) : n.endsWith("-frames") ? n.substring(0, n.length() - 7) : null;
                if (stem != null) {
                    rendered.add(stem);
                    rendered.add(stem.replaceAll("-\\d+$", ""));
                }
            }
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
        for (File f : files) {
            rowLines.put(f.getName(), fmt.format(new Date(f.lastModified())) + "   " + bytes(f.length())
                    + (rendered.contains(baseName(f)) ? "   video rendered" : ""));
        }
    }

    private void detailLines(File f) {
        if (f.getName().equals(detailFor)) {
            return;
        }
        detailFor = f.getName();
        List<File> vids = videosOf(f);
        long vs = 0;
        for (File v : vids) {
            vs += sizeOf(v);
        }
        detail1 = "Recording " + bytes(f.length()) + ", " + vids.size() + " rendered video" + (vids.size() == 1 ? "" : "s")
                + (vids.isEmpty() ? "" : " (" + bytes(vs) + ")");
        RenderRange rr = RenderRange.load(f);
        detail2 = rr.isSet() ? "Render range " + RenderRange.format(rr.start) + " - " + RenderRange.format(rr.end)
                + " (set in the viewer with I and O)" : "Renders the whole recording (choose a range in the viewer with I and O)";
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(false);
        String keep = selected >= 0 && selected < files.size() ? files.get(selected).getName() : lastName;
        reload(keep);
        buttonList.clear();
        int bw = Math.min(98, (width - 30) / 5);
        int total = bw * 4 + 12;
        int x = width / 2 - total / 2;
        int y = height - 52;
        watchButton = new GuiButton(WATCH, x, y, bw, 20, "Watch");
        renderButton = new GuiButton(RENDER, x + bw + 4, y, bw, 20, "Render");
        renameButton = new GuiButton(RENAME, x + 2 * (bw + 4), y, bw, 20, "Rename");
        deleteButton = new GuiButton(DELETE, x + 3 * (bw + 4), y, bw, 20, "Delete");
        buttonList.add(watchButton);
        buttonList.add(renderButton);
        buttonList.add(renameButton);
        buttonList.add(deleteButton);
        buttonList.add(new GuiButton(FOLDER, width / 2 - 206, height - 28, 100, 20, "Open folder"));
        buttonList.add(new GuiButton(STUDIO, width / 2 - 102, height - 28, 100, 20, "Studio..."));
        buttonList.add(new GuiButton(SETTINGS, width / 2 + 2, height - 28, 100, 20, "Settings..."));
        buttonList.add(new GuiButton(DONE, width / 2 + 106, height - 28, 100, 20, "Done"));
        list = new ReplayList();
        list.registerScrollButtons(7, 8);
        if (lastScroll > 0) {
            list.scrollBy(lastScroll);
        }
        updateButtons();
    }

    private void updateButtons() {
        boolean has = selected >= 0 && selected < files.size();
        boolean idle = mc.theWorld == null && Replay.active == null;
        watchButton.enabled = has && idle;
        renderButton.enabled = has && idle;
        renameButton.enabled = has;
        deleteButton.enabled = has;
    }

    private File current() {
        return selected >= 0 && selected < files.size() ? files.get(selected) : null;
    }

    private static String baseName(File f) {
        return f.getName().replaceAll("\\.sfr$", "");
    }

    /** The mp4 files and PNG folders a recording's renders produced. */
    private static List<File> videosOf(File f) {
        List<File> out = new ArrayList<File>();
        String base = baseName(f);
        java.util.LinkedHashSet<File> folders = new java.util.LinkedHashSet<File>();
        folders.add(f.getParentFile());
        folders.add(SubFrameMod.videoDirFor(f));
        for (File folder : folders) {
            File[] all = folder.listFiles();
            if (all == null) {
                continue;
            }
            for (File v : all) {
                String n = v.getName();
                boolean mp4 = v.isFile() && (n.equals(base + ".mp4") || n.matches(java.util.regex.Pattern.quote(base) + "-\\d+\\.mp4"));
                boolean png = v.isDirectory() && n.matches(java.util.regex.Pattern.quote(base) + "(-\\d+)?-frames");
                if (mp4 || png) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static long sizeOf(File f) {
        if (f.isFile()) {
            return f.length();
        }
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                n += sizeOf(k);
            }
        }
        return n;
    }

    static String bytes(long b) {
        if (b < 1024) {
            return b + " B";
        }
        if (b < 1024L * 1024) {
            return String.format(Locale.ROOT, "%.0f KB", b / 1024.0);
        }
        if (b < 1024L * 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f MB", b / 1048576.0);
        }
        return String.format(Locale.ROOT, "%.2f GB", b / 1073741824.0);
    }

    private void loadInfo(final File f) {
        final String key = f.getName();
        Long stamp = INFO_STAMP.get(key);
        if (stamp != null && stamp == f.lastModified()) {
            return;
        }
        synchronized (INFO) {
            INFO_STAMP.put(key, f.lastModified());
            INFO.put(key, "reading...");
        }
        final long modified = f.lastModified();
        Thread t = new Thread("SubFrame replay info") {
            @Override
            public void run() {
                String text;
                try {
                    Recording r = Recording.loadShared(f);
                    double secs = (r.endTime() - r.startTime()) / 1e9;
                    text = String.format(Locale.ROOT, "%.1f s, %d frames recorded (%.0f per second), player %s",
                            secs, r.liveFrameCount(), r.liveFrameCount() / Math.max(0.001, secs), r.playerName == null ? "?" : r.playerName);
                } catch (Throwable e) {
                    text = "could not read: " + e.getMessage();
                }
                synchronized (INFO) {
                    if (INFO_STAMP.get(key) != null && INFO_STAMP.get(key) == modified) {
                        INFO.put(key, text);
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        File f = current();
        switch (b.id) {
            case WATCH:
                if (f != null && watchButton.enabled) {
                    Replay.returnToManager = true;
                    Replay.startPreview(f);
                    if (Replay.active == null) {
                        Replay.returnToManager = false;
                        status = "Could not start the replay, see the game log.";
                    }
                }
                break;
            case RENDER:
                if (f != null && renderButton.enabled) {
                    Replay.returnToManager = true;
                    Replay.start(f);
                    if (Replay.active == null) {
                        Replay.returnToManager = false;
                        status = "Could not start the render, see the game log.";
                    }
                }
                break;
            case RENAME:
                if (f != null) {
                    mc.displayGuiScreen(new RenameScreen(this, f));
                }
                break;
            case DELETE:
                if (f != null) {
                    mc.displayGuiScreen(new DeleteScreen(this, f));
                }
                break;
            case FOLDER:
                openFolder();
                break;
            case SETTINGS:
                mc.displayGuiScreen(new SettingsScreen(this));
                break;
            case STUDIO:
                Studio.openStudio(f);
                break;
            case DONE:
                mc.displayGuiScreen(parent);
                break;
            default:
                break;
        }
    }

    private void openFolder() {
        File d = dir();
        d.mkdirs();
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(d);
                return;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String[] cmd = os.contains("win") ? new String[]{"explorer", d.getAbsolutePath()}
                    : os.contains("mac") ? new String[]{"open", d.getAbsolutePath()} : new String[]{"xdg-open", d.getAbsolutePath()};
            new ProcessBuilder(cmd).start();
        } catch (Throwable t) {
            status = "Could not open the folder: " + d.getAbsolutePath();
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (key == Keyboard.KEY_DELETE && current() != null) {
            mc.displayGuiScreen(new DeleteScreen(this, current()));
            return;
        }
        if (key == Keyboard.KEY_R && current() != null) {
            mc.displayGuiScreen(new RenameScreen(this, current()));
            return;
        }
        if (key == Keyboard.KEY_UP && selected > 0) {
            select(selected - 1);
        } else if (key == Keyboard.KEY_DOWN && selected < files.size() - 1) {
            select(selected + 1);
        } else if (key == Keyboard.KEY_RETURN && watchButton.enabled) {
            actionPerformed(watchButton);
        }
    }

    private void select(int i) {
        selected = i;
        File f = current();
        if (f != null) {
            loadInfo(f);
        }
        updateButtons();
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        list.handleMouseInput();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        updateButtons();
        list.drawScreen(mouseX, mouseY, partialTicks);
        drawCenteredString(fontRendererObj, "SubFrame Replays", width / 2, 12, 0xFFFFFF);
        String where = dir().getPath();
        drawCenteredString(fontRendererObj, files.size() + " recording" + (files.size() == 1 ? "" : "s") + " in " + where, width / 2, 24, 0xA0A0A0);
        if (files.isEmpty()) {
            drawCenteredString(fontRendererObj, "No recordings yet. Press the start key in a world, then stop it to save one.", width / 2, height / 2 - 20, 0xC0C0C0);
        }
        File f = current();
        int y = height - 98;
        if (f != null) {
            String info;
            synchronized (INFO) {
                info = INFO.get(f.getName());
            }
            detailLines(f);
            drawString(fontRendererObj, trim(baseName(f) + "  -  " + (info == null ? "" : info), width - 20), 10, y, 0xFFFFFF);
            drawString(fontRendererObj, detail1, 10, y + 11, 0xA0A0A0);
            drawString(fontRendererObj, detail2, 10, y + 22, 0xA0A0A0);
        }
        if (mc.theWorld != null) {
            drawCenteredString(fontRendererObj, "Leave the world to watch or render a replay.", width / 2, height - 66, 0xFFAA55);
        } else if (!status.isEmpty()) {
            drawCenteredString(fontRendererObj, status, width / 2, height - 66, 0xFF7777);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private String trim(String s, int px) {
        FontRenderer fr = fontRendererObj;
        return fr.getStringWidth(s) <= px ? s : fr.trimStringToWidth(s, px - 8) + "...";
    }

    /** Called by the sub-screens when something on disk changed. */
    /** Rig: scroll the list, pick a row, or delete the picked recording as the Delete question would. */
    String rigState() {
        return "scroll " + (list == null ? -1 : list.getAmountScrolled()) + " selected " + selected + " " + (current() == null ? "-" : current().getName()) + " of " + files.size();
    }

    void rigScrollPick(int px, int row) {
        list.scrollBy(px);
        select(row);
    }

    void rigDelete() {
        DeleteScreen d = new DeleteScreen(this, current());
        mc.displayGuiScreen(d);
        d.actionPerformed(new GuiButton(0, 0, 0, ""));
    }

    void changed(String selectName) {
        int was = selected;
        reload(selectName);
        if (selectName == null && was >= 0 && !files.isEmpty()) {
            // after a delete: the recording that took its place, so going down the list needs no hunting
            select(Math.min(was, files.size() - 1));
        }
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        if (list != null) {
            lastScroll = list.getAmountScrolled();
        }
        lastName = selected >= 0 && selected < files.size() ? files.get(selected).getName() : null;
    }

    // ---------------------------------------------------------------------------------------------------------

    private final class ReplayList extends GuiSlot {
        ReplayList() {
            super(ReplayManagerScreen.this.mc, ReplayManagerScreen.this.width, ReplayManagerScreen.this.height, 38, ReplayManagerScreen.this.height - 104, 26);
        }

        @Override
        protected int getSize() {
            return files.size();
        }

        @Override
        protected void elementClicked(int index, boolean doubleClick, int mouseX, int mouseY) {
            // GuiSlot reports a click on every mouse event while the button is held; act on a change of selection
            // or on the double-click flag it works out itself
            boolean wasSelected = index == selected;
            select(index);
            if (doubleClick && wasSelected && watchButton.enabled) {
                ReplayManagerScreen.this.actionPerformed(watchButton);
            }
        }

        @Override
        public int getListWidth() {
            return Math.max(200, Math.min(ReplayManagerScreen.this.width - 60, 460));
        }

        @Override
        protected int getScrollBarX() {
            return ReplayManagerScreen.this.width / 2 + getListWidth() / 2 + 6;
        }

        @Override
        protected boolean isSelected(int index) {
            return index == selected;
        }

        @Override
        protected void drawBackground() {
            ReplayManagerScreen.this.drawDefaultBackground();
        }

        @Override
        protected void drawSlot(int index, int x, int y, int h, int mouseX, int mouseY) {
            // the game's list calls this for every row, also the ones scrolled out of view: draw only the visible ones
            if (index < 0 || index >= files.size() || y > bottom || y + h < top) {
                return;
            }
            File f = files.get(index);
            FontRenderer fr = ReplayManagerScreen.this.fontRendererObj;
            String line = rowLines.get(f.getName());
            ReplayManagerScreen.this.drawString(fr, trim(baseName(f), getListWidth() - 12), x + 2, y + 2, 0xFFFFFF);
            ReplayManagerScreen.this.drawString(fr, line == null ? "" : line, x + 2, y + 13, 0x909090);
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    /**
     * Recording and render settings that are not in the viewer's menu: record automatically, the REC indicator, the
     * crosshair in videos and where ffmpeg is ("Find ffmpeg" checks it, falls back to luka's own copy, or offers the
     * download). Each change is written to subframe.properties at once.
     */
    static final class SettingsScreen extends GuiScreen {
        private static final int AUTO = 0, INDICATOR = 1, CROSSHAIR = 2, FIND = 3, BACK = 4, VIDEOS = 6, VIDEOS_RESET = 7, DESKTOP_AUDIO = 8, MIC = 9;
        private GuiButton desktopButton, micButton;
        /** With luka, the desktop sound and microphone are set on its Instant Replay card instead. */
        private static final boolean LUKA_CARD = lukaCard();

        private static boolean lukaCard() {
            try {
                Class.forName("dev.cbui.feature.instantreplay.InstantReplayModule", false, SettingsScreen.class.getClassLoader());
                return true;
            } catch (Throwable missing) {
                return false;
            }
        }
        private GuiButton videosButton;
        /** Set by the folder picker thread, read on the game thread. */
        private volatile String picked;
        private volatile boolean picking;
        private final GuiScreen back;
        private GuiButton autoButton, indicatorButton, crosshairButton, findButton;
        private GuiTextField pathField;
        private int top, fieldX, fieldY;
        private static final int FIELD_W = 136;
        private String status = "";
        private int statusColor = 0xA0A0A0;
        /** Set by the check thread: true = found, false = not found; read on the game thread. */
        private volatile Boolean checked;

        SettingsScreen(GuiScreen back) {
            this.back = back;
        }

        @Override
        public void initGui() {
            Keyboard.enableRepeatEvents(true);
            buttonList.clear();
            int x = width / 2 - 100;
            top = Math.max(32, height / 2 - 104);
            AudioTracks.refreshMics();
            autoButton = new GuiButton(AUTO, x, top, 200, 20, "");
            indicatorButton = new GuiButton(INDICATOR, x, top + 24, 200, 20, "");
            crosshairButton = new GuiButton(CROSSHAIR, x, top + 48, 200, 20, "");
            findButton = new GuiButton(FIND, x + FIELD_W + 4, top + 144, 200 - FIELD_W - 4, 20, "Find ffmpeg");
            desktopButton = new GuiButton(DESKTOP_AUDIO, x, top + 96, 98, 20, "");
            micButton = new GuiButton(MIC, x + 102, top + 96, 98, 20, "");
            desktopButton.enabled = micButton.enabled = AudioTracks.WINDOWS;
            if (!LUKA_CARD) {
                buttonList.add(desktopButton);
                buttonList.add(micButton);
            }
            videosButton = new GuiButton(VIDEOS, x, top + 72, 150, 20, "");
            buttonList.add(videosButton);
            buttonList.add(new GuiButton(VIDEOS_RESET, x + 154, top + 72, 46, 20, "Reset"));
            buttonList.add(autoButton);
            buttonList.add(indicatorButton);
            buttonList.add(crosshairButton);
            buttonList.add(findButton);
            buttonList.add(new GuiButton(BACK, width / 2 - 50, Math.min(height - 28, top + 198), 100, 20, "Done"));
            String text = pathField != null ? pathField.getText() : SubFrameMod.ffmpegPath;
            pathField = new GuiTextField(5, fontRendererObj, fieldX = x, fieldY = top + 144, FIELD_W, 20);
            pathField.setMaxStringLength(400);
            pathField.setText(text);
            pathField.setCursorPositionZero();
            labels();
        }

        private void labels() {
            autoButton.displayString = "Record automatically: " + (SubFrameMod.autoRecord ? "ON" : "OFF");
            indicatorButton.displayString = "Recording indicator: " + (SubFrameMod.showIndicator ? "ON" : "OFF");
            crosshairButton.displayString = "Crosshair in videos: " + (SubFrameMod.crosshairOverlay ? "ON" : "OFF");
            desktopButton.displayString = "Desktop: " + (SubFrameMod.recordDesktop ? "ON" : "OFF");
            micButton.displayString = trimTo("Mic: " + AudioTracks.micName(SubFrameMod.micDevice), 92);
            String d = SubFrameMod.videoDir == null ? "" : SubFrameMod.videoDir.trim();
            videosButton.displayString = picking ? "Choosing..." : trimTo("Videos: " + (d.isEmpty() ? "replay folder" : new File(d).getName()), 142);
        }

        /** Takes the typed ffmpeg path (empty = "ffmpeg" from PATH); a new one is checked again on the next render. */
        private void commitPath() {
            String path = pathField.getText().trim();
            if (path.length() > 1 && path.startsWith("\"") && path.endsWith("\"")) {
                path = path.substring(1, path.length() - 1).trim(); // pasted with quotes from Explorer
            }
            if (path.isEmpty()) {
                path = "ffmpeg";
            }
            if (!path.equals(SubFrameMod.ffmpegPath)) {
                SubFrameMod.ffmpegPath = path;
                FfmpegInstaller.forget();
                SubFrameMod.saveConfig();
            }
            pathField.setText(path);
        }

        private void find() {
            commitPath();
            status = "Looking for ffmpeg...";
            statusColor = 0xA0A0A0;
            checked = null;
            findButton.enabled = false;
            FfmpegInstaller.forget();
            Thread t = new Thread("SubFrame ffmpeg check") {
                @Override
                public void run() {
                    boolean ok;
                    try {
                        ok = FfmpegInstaller.ready();
                    } catch (Throwable e) {
                        ok = false;
                    }
                    checked = ok;
                }
            };
            t.setDaemon(true);
            t.start();
        }

        /** Runs on the game thread once the check thread is done. */
        private void afterCheck() {
            Boolean ok = checked;
            if (ok == null) {
                return;
            }
            checked = null;
            findButton.enabled = true;
            pathField.setText(SubFrameMod.ffmpegPath);
            pathField.setCursorPositionZero();
            if (ok) {
                status = "ffmpeg works: " + SubFrameMod.ffmpegPath;
                statusColor = 0x77DD77;
                SubFrameMod.saveConfig();
            } else {
                status = "ffmpeg was not found there.";
                statusColor = 0xFF7777;
                final SettingsScreen self = this;
                mc.displayGuiScreen(new FfmpegInstaller.Screen(this, new Runnable() {
                    @Override
                    public void run() {
                        self.status = "ffmpeg downloaded: " + SubFrameMod.ffmpegPath;
                        self.statusColor = 0x77DD77;
                        self.pathField = null; // initGui shows the new path
                        mc.displayGuiScreen(self);
                    }
                }));
            }
        }

        @Override
        protected void actionPerformed(GuiButton b) {
            switch (b.id) {
                case AUTO:
                    SubFrameMod.autoRecord = !SubFrameMod.autoRecord;
                    break;
                case INDICATOR:
                    SubFrameMod.showIndicator = !SubFrameMod.showIndicator;
                    break;
                case CROSSHAIR:
                    SubFrameMod.crosshairOverlay = !SubFrameMod.crosshairOverlay;
                    break;
                case DESKTOP_AUDIO:
                    SubFrameMod.recordDesktop = !SubFrameMod.recordDesktop;
                    Recorder.audioSettingsChanged();
                    break;
                case MIC:
                    SubFrameMod.micDevice = AudioTracks.nextMic(SubFrameMod.micDevice);
                    SubFrameMod.micName = SubFrameMod.micDevice.isEmpty() || "default".equals(SubFrameMod.micDevice) ? "" : AudioTracks.micName(SubFrameMod.micDevice);
                    Recorder.audioSettingsChanged();
                    break;
                case FIND:
                    find();
                    return;
                case VIDEOS:
                    pickFolder();
                    labels();
                    return;
                case VIDEOS_RESET:
                    SubFrameMod.videoDir = "";
                    break;
                case BACK:
                    commitPath();
                    mc.displayGuiScreen(back);
                    return;
                default:
                    return;
            }
            SubFrameMod.saveConfig();
            labels();
        }

        @Override
        protected void keyTyped(char c, int key) {
            if (key == Keyboard.KEY_ESCAPE) {
                commitPath();
                mc.displayGuiScreen(back);
                return;
            }
            if (pathField.isFocused()) {
                if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                    commitPath();
                    pathField.setFocused(false);
                    return;
                }
                pathField.textboxKeyTyped(c == 0 ? RenameScreen.charFor(key) : c, key);
            }
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            boolean inField = x >= fieldX && x < fieldX + FIELD_W && y >= fieldY && y < fieldY + 20;
            if (pathField.isFocused() && !inField) {
                commitPath();
            }
            super.mouseClicked(x, y, button);
            if (mc.currentScreen == this) {
                pathField.mouseClicked(x, y, button);
            }
        }

        @Override
        public void updateScreen() {
            pathField.updateCursorCounter();
        }

        @Override
        public void onGuiClosed() {
            Keyboard.enableRepeatEvents(false);
        }

        /** A folder chooser on its own thread (the game keeps drawing); the answer is taken in drawScreen. */
        private void pickFolder() {
            if (picking) {
                return;
            }
            picking = true;
            final String start = SubFrameMod.videoDirFor(new File(dir(), "x.sfr")).getAbsolutePath();
            Thread t = new Thread("SubFrame video folder") {
                @Override
                public void run() {
                    String out = null;
                    javax.swing.JFrame owner = null;
                    try {
                        String desktop = desktopPick(start);
                        if (desktop != null) {
                            out = desktop.isEmpty() ? null : desktop;
                            return;
                        }
                        try {
                            javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName());
                        } catch (Throwable ignored) {
                            // the default look
                        }
                        owner = new javax.swing.JFrame();
                        owner.setUndecorated(true);
                        owner.setAlwaysOnTop(true);
                        owner.setLocationRelativeTo(null);
                        owner.setVisible(true);
                        javax.swing.JFileChooser chooser = new javax.swing.JFileChooser(start);
                        chooser.setDialogTitle("Folder for rendered videos");
                        chooser.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
                        chooser.setAcceptAllFileFilterUsed(false);
                        if (chooser.showOpenDialog(owner) == javax.swing.JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
                            out = chooser.getSelectedFile().getAbsolutePath();
                        }
                    } catch (Throwable e) {
                        SubFrameMod.LOG.warn("The folder chooser could not open: " + e);
                        out = "";
                    } finally {
                        if (owner != null) {
                            owner.dispose();
                        }
                        picked = out;
                        picking = false;
                    }
                }
            };
            t.setDaemon(true);
            t.start();
        }

        /**
         * Linux: the desktop's own folder dialog (zenity, else kdialog). The chosen folder, "" when cancelled, or null when
         * neither is installed (then the Swing chooser is used).
         */
        private String desktopPick(String start) {
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("linux")) {
                return null;
            }
            String[][] tries = {
                    {"zenity", "--file-selection", "--directory", "--title=Folder for rendered videos", "--filename=" + start + File.separator},
                    {"kdialog", "--getexistingdirectory", start, "--title", "Folder for rendered videos"}};
            for (String[] cmd : tries) {
                try {
                    Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
                    p.getOutputStream().close();
                    java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
                    String line = in.readLine();
                    int code = p.waitFor();
                    if (code == 0 && line != null && !line.trim().isEmpty()) {
                        return line.trim();
                    }
                    return "";
                } catch (java.io.IOException notInstalled) {
                    // try the next one
                } catch (Throwable e) {
                    return "";
                }
            }
            return null;
        }

        /** Runs on the game thread: takes the folder the chooser returned. */
        private void afterPick() {
            if (picking) {
                return;
            }
            String p = picked;
            if (p == null) {
                if (videosButton != null && videosButton.displayString.startsWith("Choosing")) {
                    labels();
                }
                return;
            }
            picked = null;
            if (p.isEmpty()) {
                status = "The folder chooser could not open; see the game log.";
                statusColor = 0xFF7777;
            } else {
                SubFrameMod.videoDir = p;
                SubFrameMod.saveConfig();
                status = "Videos go to " + p;
                statusColor = 0x77DD77;
            }
            labels();
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            afterPick();
            afterCheck();
            if (mc.currentScreen != this) {
                return;
            }
            drawDefaultBackground();
            drawCenteredString(fontRendererObj, "Replay settings", width / 2, top - 20, 0xFFFFFF);
            drawString(fontRendererObj, "ffmpeg (needed to render videos):", fieldX, top + 132, 0xA0A0A0);
            if (LUKA_CARD) {
                drawCenteredString(fontRendererObj, "Desktop sound and mic: Instant Replay card", width / 2, top + 102, 0xA0A0A0);
            }
            pathField.drawTextBox();
            if (!status.isEmpty()) {
                drawCenteredString(fontRendererObj, trimTo(status, width - 20), width / 2, top + 170, statusColor);
            }
            super.drawScreen(mouseX, mouseY, partialTicks);
            String hint = null;
            int x = width / 2 - 100;
            if (over(x, top, 200, mouseX, mouseY)) {
                hint = "Start recording as soon as you join a world, no key needed";
            } else if (over(x, top + 24, 200, mouseX, mouseY)) {
                hint = "The red REC in the top left corner while recording";
            } else if (over(x, top + 48, 200, mouseX, mouseY)) {
                hint = "Draw the crosshair on rendered videos";
            } else if (over(x, top + 72, 200, mouseX, mouseY)) {
                hint = "Where rendered videos are saved. Reset: next to the replays";
            } else if (!LUKA_CARD && over(x, top + 96, 98, mouseX, mouseY)) {
                hint = AudioTracks.WINDOWS ? "Record the sound of other programs (Discord, music) as its own track" : "Desktop audio is recorded on Windows only for now";
            } else if (!LUKA_CARD && over(x + 102, top + 96, 98, mouseX, mouseY)) {
                hint = AudioTracks.WINDOWS ? "Record a microphone as its own track; click to pick: " + AudioTracks.micName(SubFrameMod.micDevice) : "The microphone is recorded on Windows only for now";
            } else if (over(x, top + 144, 200, mouseX, mouseY)) {
                hint = "Path to ffmpeg, or just ffmpeg if it is on PATH. Find checks it (and can download it)";
            }
            if (hint != null) {
                drawCenteredString(fontRendererObj, hint, width / 2, Math.min(height - 12, top + 224), 0xA0A0A0);
            }
        }

        private String trimTo(String s, int px) {
            return fontRendererObj.getStringWidth(s) <= px ? s : fontRendererObj.trimStringToWidth(s, px - 8) + "...";
        }

        private static boolean over(int bx, int by, int bw, int x, int y) {
            return x >= bx && y >= by && x < bx + bw && y < by + 20;
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    /** Asks for a new name; renames the recording and the files that belong to it. */
    static final class RenameScreen extends GuiScreen {
        private final ReplayManagerScreen back;
        private final File file;
        private GuiTextField field;
        private String error = "";
        private int typedLogs;

        /** Some clients deliver key presses without the typed character; work it out from the key (plain US layout). */
        private static char charFor(int key) {
            boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
            String n = Keyboard.getKeyName(key);
            if (n != null && n.length() == 1) {
                char ch = n.charAt(0);
                return Character.isLetter(ch) ? (shift ? Character.toUpperCase(ch) : Character.toLowerCase(ch)) : ch;
            }
            switch (key) {
                case Keyboard.KEY_SPACE:
                    return ' ';
                case Keyboard.KEY_MINUS:
                    return shift ? '_' : '-';
                case Keyboard.KEY_PERIOD:
                    return '.';
                default:
                    return 0;
            }
        }

        RenameScreen(ReplayManagerScreen back, File file) {
            this.back = back;
            this.file = file;
        }

        @Override
        public void initGui() {
            Keyboard.enableRepeatEvents(true);
            buttonList.clear();
            buttonList.add(new GuiButton(0, width / 2 - 102, height / 2 + 14, 100, 20, "Rename"));
            buttonList.add(new GuiButton(1, width / 2 + 2, height / 2 + 14, 100, 20, "Cancel"));
            field = new GuiTextField(2, fontRendererObj, width / 2 - 100, height / 2 - 12, 200, 20);
            field.setMaxStringLength(80);
            field.setText(baseName(file));
            field.setFocused(true);
            field.setCursorPositionEnd();
        }

        @Override
        public void onGuiClosed() {
            Keyboard.enableRepeatEvents(false);
        }

        @Override
        public void updateScreen() {
            field.updateCursorCounter();
        }

        @Override
        protected void keyTyped(char c, int key) {
            if (key == Keyboard.KEY_ESCAPE) {
                mc.displayGuiScreen(back);
                return;
            }
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                doRename();
                return;
            }
            if (typedLogs++ < 6) {
                SubFrameMod.LOG.info("[manager] rename key: char=" + (int) c + " key=" + key + " (" + Keyboard.getKeyName(key) + ")");
            }
            field.textboxKeyTyped(c == 0 ? charFor(key) : c, key);
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            super.mouseClicked(x, y, button);
            field.mouseClicked(x, y, button);
        }

        @Override
        protected void actionPerformed(GuiButton b) {
            if (b.id == 0) {
                doRename();
            } else {
                mc.displayGuiScreen(back);
            }
        }

        private void doRename() {
            String name = field.getText().trim();
            if (name.endsWith(".sfr")) {
                name = name.substring(0, name.length() - 4);
            }
            if (name.isEmpty() || !name.matches("[^\\\\/:*?\"<>|]+") || name.startsWith(".") || name.endsWith(" ")) {
                error = "That name has characters a file name cannot have.";
                return;
            }
            String old = baseName(file);
            if (name.equals(old)) {
                mc.displayGuiScreen(back);
                return;
            }
            File dir = file.getParentFile();
            if (new File(dir, name + ".sfr").exists()) {
                error = "A recording with that name already exists.";
                return;
            }
            // the recording first (it is what matters), then everything that carries its name
            File target = new File(dir, name + ".sfr");
            if (!file.renameTo(target)) {
                error = "Could not rename the file (is it open somewhere?).";
                return;
            }
            File live = LiveCapture.liveFile(file);
            if (live.exists()) {
                live.renameTo(LiveCapture.liveFile(target));
            }
            File rangeFile = RenderRange.file(file);
            if (rangeFile.exists()) {
                rangeFile.renameTo(RenderRange.file(target));
            }
            File pathFile = CameraPath.file(file);
            if (pathFile.exists()) {
                pathFile.renameTo(CameraPath.file(target));
            }
            AudioTracks.rename(file, target);
            java.util.LinkedHashSet<File> folders = new java.util.LinkedHashSet<File>();
            folders.add(dir);
            folders.add(SubFrameMod.videoDirFor(target));
            for (File folder : folders) {
                File[] all = folder.listFiles();
                if (all == null) {
                    continue;
                }
                for (File v : all) {
                    String n = v.getName();
                    if (n.equals(old + ".mp4") || n.matches(java.util.regex.Pattern.quote(old) + "-\\d+\\.mp4")
                            || n.matches(java.util.regex.Pattern.quote(old) + "(-\\d+)?-frames")) {
                        File to = new File(folder, name + n.substring(old.length()));
                        if (!to.exists()) {
                            v.renameTo(to);
                        }
                    }
                }
            }
            File logs = new File(dir, "logs");
            for (String kind : new String[]{"record-", "render-"}) {
                File l = new File(logs, kind + old + ".log");
                if (l.exists()) {
                    l.renameTo(new File(logs, kind + name + ".log"));
                }
            }
            back.changed(name + ".sfr");
            mc.displayGuiScreen(back);
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            drawCenteredString(fontRendererObj, "Rename recording", width / 2, height / 2 - 40, 0xFFFFFF);
            field.drawTextBox();
            if (!error.isEmpty()) {
                drawCenteredString(fontRendererObj, error, width / 2, height / 2 + 42, 0xFF7777);
            }
            super.drawScreen(mouseX, mouseY, partialTicks);
        }
    }

    // ---------------------------------------------------------------------------------------------------------

    /** Delete confirmation: the recording alone, or together with the videos rendered from it. */
    static final class DeleteScreen extends GuiScreen {
        private final ReplayManagerScreen back;
        private final File file;
        private final List<File> videos;

        DeleteScreen(ReplayManagerScreen back, File file) {
            this.back = back;
            this.file = file;
            this.videos = videosOf(file);
        }

        @Override
        public void initGui() {
            buttonList.clear();
            int y = height / 2 + 10;
            buttonList.add(new GuiButton(0, width / 2 - 100, y, 200, 20, "Delete the recording"));
            GuiButton both = new GuiButton(1, width / 2 - 100, y + 24, 200, 20, "Delete the recording and its videos");
            both.enabled = !videos.isEmpty();
            buttonList.add(both);
            buttonList.add(new GuiButton(2, width / 2 - 100, y + 52, 200, 20, "Cancel"));
        }

        @Override
        protected void keyTyped(char c, int key) {
            if (key == Keyboard.KEY_ESCAPE) {
                mc.displayGuiScreen(back);
            }
        }

        @Override
        protected void actionPerformed(GuiButton b) {
            if (b.id == 2) {
                mc.displayGuiScreen(back);
                return;
            }
            file.delete();
            LiveCapture.liveFile(file).delete();
            RenderRange.file(file).delete();
            CameraPath.file(file).delete();
            AudioTracks.deleteAll(file);
            new File(new File(file.getParentFile(), "logs"), "record-" + baseName(file) + ".log").delete();
            new File(new File(file.getParentFile(), "logs"), "render-" + baseName(file) + ".log").delete();
            if (b.id == 1) {
                for (File v : videos) {
                    deleteTree(v);
                }
            }
            back.changed(null);
            mc.displayGuiScreen(back);
        }

        private static void deleteTree(File f) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    deleteTree(k);
                }
            }
            f.delete();
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            drawCenteredString(fontRendererObj, "Delete " + baseName(file) + "?", width / 2, height / 2 - 40, 0xFFFFFF);
            long vs = 0;
            for (File v : videos) {
                vs += sizeOf(v);
            }
            drawCenteredString(fontRendererObj, "Recording " + bytes(file.length())
                    + (videos.isEmpty() ? ", no rendered videos" : ", " + videos.size() + " rendered video(s) " + bytes(vs)), width / 2, height / 2 - 24, 0xA0A0A0);
            drawCenteredString(fontRendererObj, "This cannot be undone.", width / 2, height / 2 - 10, 0xFF7777);
            super.drawScreen(mouseX, mouseY, partialTicks);
        }
    }
}
