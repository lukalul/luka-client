package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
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
    private static final Map<String, Long> INFO_STAMP = new java.util.concurrent.ConcurrentHashMap<String, Long>();
    /** One recording at a time: each is read whole (Watch then opens it at once), several at once filled the memory. */
    private static final java.util.concurrent.ExecutorService INFO_WORKER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SubFrame replay info");
        t.setDaemon(true);
        return t;
    });
    private static volatile String infoWanted;

    private final GuiScreen parent;
    private final List<File> files = new ArrayList<File>();
    private final ReplayGrid grid = new ReplayGrid();
    private long clickedAt;
    private int selected = -1;
    /** Where the list was and which recording was picked, kept across the viewer, the delete question and reopening. */
    private static String lastName;
    private static int lastScroll;
    private GuiButton watchButton, renderButton, renameButton, deleteButton;
    private String status = "";
    /** Something the player should know when the list opens again (a render that failed); shown once. */
    static String notice;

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
        if (selected < 0 && keepName == null && !files.isEmpty()) {
            selected = 0; // the newest
        }
        if (selected >= 0) {
            loadInfo(files.get(selected));
        }
    }

    /** The picked recording's line under the grid, made when it is picked (it reads the folder and the range file). */
    private String detailFor, detail;

    private void rowInfo() {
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
        java.util.HashSet<String> videosOf = new java.util.HashSet<String>();
        for (File f : files) {
            if (rendered.contains(baseName(f))) {
                videosOf.add(f.getName());
            }
        }
        grid.files(files, videosOf);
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
        RenderRange rr = RenderRange.load(f);
        detail = (vids.isEmpty() ? "" : ", " + vids.size() + " video" + (vids.size() == 1 ? "" : "s") + " (" + bytes(vs) + ")")
                + (rr.isSet() ? ", renders " + RenderRange.format(rr.start) + " to " + RenderRange.format(rr.end) : "");
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(false);
        String keep = selected >= 0 && selected < files.size() ? files.get(selected).getName() : lastName;
        reload(keep);
        if (notice != null) {
            status = notice;
            notice = null;
        }
        buttonList.clear();
        int bw = Math.min(100, (width - 32) / 4), x = width / 2 - bw * 2 - 6, y = height - 50;
        watchButton = new GuiButton(WATCH, x, y, bw, 20, "Watch");
        renderButton = new GuiButton(RENDER, x + (bw + 4), y, bw, 20, "Render");
        renameButton = new GuiButton(RENAME, x + 2 * (bw + 4), y, bw, 20, "Rename");
        deleteButton = new GuiButton(DELETE, x + 3 * (bw + 4), y, bw, 20, "Delete");
        buttonList.add(watchButton);
        buttonList.add(renderButton);
        buttonList.add(renameButton);
        buttonList.add(deleteButton);
        buttonList.add(new GuiButton(FOLDER, x, height - 26, bw, 20, "Open folder"));
        buttonList.add(new GuiButton(STUDIO, x + (bw + 4), height - 26, bw, 20, "Studio"));
        buttonList.add(new GuiButton(SETTINGS, x + 2 * (bw + 4), height - 26, bw, 20, "Settings"));
        buttonList.add(new GuiButton(DONE, x + 3 * (bw + 4), height - 26, bw, 20, "Done"));
        grid.layout(width, 32, height - 68);
        grid.scrollTo(lastScroll);
        grid.show(selected);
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
            INFO.put(key, "");
        }
        final long modified = f.lastModified();
        infoWanted = key;
        INFO_WORKER.execute(new Runnable() {
            @Override
            public void run() {
                if (!key.equals(infoWanted)) {
                    synchronized (INFO) {
                        INFO_STAMP.remove(key); // another row is picked by now: read when this one is picked again
                    }
                    return;
                }
                String text;
                try {
                    Recording r = Recording.loadShared(f);
                    double secs = (r.endTime() - r.startTime()) / 1e9;
                    text = String.format(Locale.ROOT, "%s, %.0f FPS", r.playerName == null ? "?" : r.playerName, r.liveFrameCount() / Math.max(0.001, secs));
                } catch (Throwable e) {
                    text = "could not read: " + e.getMessage();
                }
                synchronized (INFO) {
                    if (INFO_STAMP.get(key) != null && INFO_STAMP.get(key) == modified) {
                        INFO.put(key, text);
                    }
                }
            }
        });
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
        int by = key == Keyboard.KEY_LEFT ? -1 : key == Keyboard.KEY_RIGHT ? 1 : key == Keyboard.KEY_UP ? -grid.columns() : key == Keyboard.KEY_DOWN ? grid.columns() : 0;
        if (by != 0) {
            if (selected + by >= 0 && selected + by < files.size()) {
                select(selected + by);
                grid.show(selected);
            }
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
        int wheel = org.lwjgl.input.Mouse.getEventDWheel();
        if (wheel != 0) {
            grid.scrollBy(wheel > 0 ? -40 : 40);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        super.mouseClicked(mouseX, mouseY, button);
        if (button != 0 || grid.press(mouseX, mouseY)) {
            return;
        }
        int i = grid.at(mouseX, mouseY);
        if (i < 0) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean again = i == selected && now - clickedAt < 350;
        clickedAt = now;
        select(i);
        if (again && watchButton.enabled) {
            actionPerformed(watchButton);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        updateButtons();
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "Replays", width / 2, 12, 0xFFFFFF);
        grid.draw(fontRendererObj, mouseX, mouseY, selected);
        if (files.isEmpty()) {
            String key = SubFrameMod.keyName(SubFrameMod.startKey);
            drawCenteredString(fontRendererObj, "No replays yet.", width / 2, height / 2 - 30, 0xFFFFFF);
            drawCenteredString(fontRendererObj, key == null ? "Set a key for \"Start recording\" in Controls, then press it in a world."
                    : "Press " + key + " in a world to start recording.", width / 2, height / 2 - 16, 0xA0A0A0);
        }
        File f = current();
        int y = height - 62;
        if (mc.theWorld != null) {
            drawCenteredString(fontRendererObj, "Leave the world to watch or render a replay.", width / 2, y, 0xFFAA55);
        } else if (!status.isEmpty()) {
            drawCenteredString(fontRendererObj, status, width / 2, y, 0xFF7777);
        } else if (f != null) {
            String info;
            synchronized (INFO) {
                info = INFO.get(f.getName());
            }
            detailLines(f);
            drawCenteredString(fontRendererObj, trim(ReplayGrid.title(f) + (info == null || info.isEmpty() ? "" : ", " + info) + detail, width - 20), width / 2, y, 0xB8BCC6);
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
        return "scroll " + grid.scrolled() + " selected " + selected + " " + (current() == null ? "-" : current().getName()) + " of " + files.size();
    }

    void rigScrollPick(int px, int row) {
        grid.scrollBy(px);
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
        lastScroll = grid.scrolled();
        lastName = selected >= 0 && selected < files.size() ? files.get(selected).getName() : null;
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
        private static final String NO_CHOOSER = "\0", CANCELLED = "";
        private volatile String picked;
        private volatile boolean picking;
        private final GuiScreen back;
        private GuiButton autoButton, indicatorButton, crosshairButton, findButton;
        private GuiTextField pathField;
        /** In the videos button's place when there is no folder window (some Linux desktops): the folder is typed or pasted. */
        private GuiTextField folderField;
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
            desktopButton.enabled = micButton.enabled = AudioTracks.SUPPORTED;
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
            if (folderField != null) {
                typeFolder(folderField.getText());
            }
            labels();
        }

        private void labels() {
            videosButton.visible = folderField == null;
            autoButton.displayString = "Record automatically: " + (SubFrameMod.autoRecord ? "ON" : "OFF");
            indicatorButton.displayString = "Recording indicator: " + (SubFrameMod.showIndicator ? "ON" : "OFF");
            crosshairButton.displayString = "Crosshair in videos: " + (SubFrameMod.crosshairOverlay ? "ON" : "OFF");
            desktopButton.displayString = "Desktop: " + (SubFrameMod.recordDesktop ? "ON" : "OFF");
            micButton.displayString = trimTo("Mic: " + AudioTracks.micName(SubFrameMod.micDevice), 92);
            String d = SubFrameMod.videoDir == null ? "" : SubFrameMod.videoDir.trim();
            videosButton.displayString = picking ? "Choosing..." : trimTo("Videos: " + (d.isEmpty() ? "replay folder" : new File(d).getName()), 142);
        }

        private void typeFolder(String text) {
            folderField = new GuiTextField(6, fontRendererObj, width / 2 - 100, top + 72, 150, 20);
            folderField.setMaxStringLength(400);
            folderField.setText(text);
            for (int i = 0; i < 6; i++) {
                folderField.setCursorPositionEnd(); // the game scrolls a long text in steps; until its end shows
            }
            folderField.setFocused(true);
        }

        /** Takes the typed folder; false when it cannot be used (the field stays open and the reason is shown). */
        private boolean commitFolder() {
            if (folderField == null) {
                return true;
            }
            String path = folderField.getText().trim();
            if (path.length() > 1 && (path.startsWith("\"") && path.endsWith("\"") || path.startsWith("'") && path.endsWith("'"))) {
                path = path.substring(1, path.length() - 1).trim();
            }
            String problem = null;
            if (path.startsWith("file:")) { // copied in a file manager
                try {
                    path = new File(new java.net.URI(path)).getPath();
                } catch (Exception e) {
                    problem = "That is not a folder.";
                }
            }
            if (path.equals("~") || path.startsWith("~/")) {
                path = System.getProperty("user.home", "") + path.substring(1);
            }
            File f = new File(path);
            if (problem == null && !path.isEmpty()) {
                if (!f.isAbsolute()) {
                    problem = "Type the whole path, like " + System.getProperty("user.home", "/home/you") + File.separator + "Videos";
                } else if (!f.isDirectory() && !f.mkdir()) {
                    problem = f.exists() ? "That is a file, not a folder." : "That folder does not exist and could not be made.";
                } else if (!java.nio.file.Files.isWritable(f.toPath())) {
                    problem = "The game may not write to that folder.";
                }
            }
            if (problem != null) {
                status = problem;
                statusColor = 0xFF7777;
                return false;
            }
            folderField = null;
            useFolder(path);
            return true;
        }

        private void useFolder(String path) {
            SubFrameMod.videoDir = path;
            SubFrameMod.saveConfig();
            status = path.isEmpty() ? "Videos go next to the replays" : "Videos go to " + path;
            statusColor = 0x77DD77;
            labels();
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
                    folderField = null;
                    status = "";
                    SubFrameMod.videoDir = "";
                    break;
                case BACK:
                    if (!commitFolder()) {
                        return;
                    }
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
            if (folderField != null && key == Keyboard.KEY_ESCAPE) {
                folderField = null;
                status = "";
                labels();
                return;
            }
            if (folderField != null && folderField.isFocused()) {
                if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
                    commitFolder();
                    return;
                }
                folderField.textboxKeyTyped(c == 0 ? RenameScreen.charFor(key) : c, key);
                return;
            }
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
                if (folderField != null) {
                    folderField.mouseClicked(x, y, button);
                }
            }
        }

        @Override
        public void updateScreen() {
            pathField.updateCursorCounter();
            if (folderField != null) {
                folderField.updateCursorCounter();
            }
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
                        if (Boolean.getBoolean("subframe.noChooser")) { // test helper
                            out = NO_CHOOSER;
                            return;
                        }
                        String desktop = desktopPick(start);
                        if (desktop != null) {
                            out = desktop.equals(CANCELLED) ? null : desktop;
                            return;
                        }
                        if (java.awt.GraphicsEnvironment.isHeadless()) {
                            out = NO_CHOOSER;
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
         * Linux: the desktop's own folder dialog (zenity, else kdialog). The chosen folder, CANCELLED, or null when
         * neither works here (then the Swing chooser is used).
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
                    if (code == 0 || code == 1) {
                        return CANCELLED;
                    }
                    // it is installed but could not open its window: the next one
                } catch (java.io.IOException notInstalled) {
                    // try the next one
                } catch (Throwable e) {
                    return CANCELLED;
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
            if (NO_CHOOSER.equals(p) || p.isEmpty()) {
                // no folder window on this desktop, or it failed: type it instead
                typeFolder(SubFrameMod.videoDirFor(new File(dir(), "x.sfr")).getAbsolutePath());
                status = "Type or paste the folder, then press Enter";
                statusColor = 0xA0A0A0;
            } else {
                useFolder(p);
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
            if (folderField != null) {
                folderField.drawTextBox();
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
            } else if (folderField == null && status.isEmpty() && over(x, top + 72, 200, mouseX, mouseY)) {
                hint = "Where rendered videos are saved. Reset: next to the replays";
            } else if (!LUKA_CARD && over(x, top + 96, 98, mouseX, mouseY)) {
                hint = AudioTracks.SUPPORTED ? "Record the sound of other programs (Discord, music) as its own track" : "Desktop audio is recorded on Windows and Linux only";
            } else if (!LUKA_CARD && over(x + 102, top + 96, 98, mouseX, mouseY)) {
                hint = AudioTracks.SUPPORTED ? "Record a microphone as its own track; click to pick: " + AudioTracks.micName(SubFrameMod.micDevice) : "The microphone is recorded on Windows and Linux only";
            } else if (over(x, top + 144, 200, mouseX, mouseY)) {
                hint = "Path to ffmpeg, or just ffmpeg if it is on PATH. Find checks it (and can download it)";
            }
            if (hint != null) {
                // in the status line's place: under the Done button there is no room on a small window
                drawCenteredString(fontRendererObj, trimTo(hint, width - 20), width / 2, top + 170, 0xA0A0A0);
            } else if (!status.isEmpty()) {
                drawCenteredString(fontRendererObj, trimTo(status, width - 20), width / 2, top + 170, statusColor);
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
            Studio.moved(file, target);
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
            ReplayCovers.renamed(file, target);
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
            if (file.delete()) {
                Studio.deleted(file);
            }
            LiveCapture.liveFile(file).delete();
            RenderRange.file(file).delete();
            CameraPath.file(file).delete();
            AudioTracks.deleteAll(file);
            ReplayCovers.deleted(file);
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
            drawCenteredString(fontRendererObj, "Delete " + ReplayGrid.title(file) + "?", width / 2, height / 2 - 40, 0xFFFFFF);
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
