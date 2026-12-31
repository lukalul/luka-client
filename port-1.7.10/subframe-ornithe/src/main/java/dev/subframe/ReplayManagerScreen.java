package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists every recording in the game's subframe folder. Left the pictures with a search and an order; right the one that
 * is picked, with Watch as the main button and Edit, Export, Rename and Delete below it. Opened from a button on the main
 * menu or with the manager key.
 */
final class ReplayManagerScreen extends UiScreen {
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
    private static final String[] ORDERS = {"Newest", "Oldest", "Longest", "Biggest", "Name"};

    private final GuiScreen parent;
    /** Every recording, and those shown (the search, the order). */
    private final List<File> files = new ArrayList<File>(), shown = new ArrayList<File>();
    private final ReplayGrid grid = new ReplayGrid();
    private long clickedAt;
    private File selected;
    /** Where the list was and which recording was picked, kept across the viewer and reopening. */
    private static String lastName;
    private static float lastScroll;
    private static String search = "";
    private static int order;
    private boolean opened;
    private String status = "";
    /** Something to know when the list opens again (a render that failed); shown once. */
    static String notice;
    /** The question over the list: 0 none, 1 a new name, 2 delete. */
    private int question;
    private String error = "";
    private List<File> videos = new ArrayList<File>();
    private long videoBytes;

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
        search = "";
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
        selected = null;
        for (File f : files) {
            if (f.getName().equals(keepName)) {
                selected = f;
            }
        }
        grid.files(files, rendered());
        arrange();
        if (selected == null && keepName == null && !shown.isEmpty()) {
            select(shown.get(0));
        } else if (selected != null) {
            select(selected);
        }
    }

    /** What the search leaves, in the chosen order. */
    private void arrange() {
        shown.clear();
        String want = search.trim().toLowerCase(Locale.ROOT);
        for (File f : files) {
            if (want.isEmpty() || f.getName().toLowerCase(Locale.ROOT).contains(want) || grid.titleOf(f).toLowerCase(Locale.ROOT).contains(want)) {
                shown.add(f);
            }
        }
        final Map<File, Double> key = new HashMap<File, Double>();
        for (File f : shown) {
            Double s = order == 2 ? RecordingLength.of(f) : null;
            key.put(f, order == 0 ? -(double) made(f) : order == 1 ? made(f) : order == 2 ? s == null ? 0 : -s : order == 3 ? -(double) f.length() : 0);
        }
        Collections.sort(shown, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return order == 4 ? a.getName().compareToIgnoreCase(b.getName()) : Double.compare(key.get(a), key.get(b));
            }
        });
        if (selected == null ? !shown.isEmpty() : !shown.contains(selected)) {
            select(shown.isEmpty() ? null : shown.get(0)); // rename and delete never touch one that is not in sight
        }
    }

    private static final java.util.regex.Pattern STAMP = java.util.regex.Pattern.compile("(\\d{8}-\\d{6})");

    /** When it was recorded: the date in its name, or the file's when it was renamed (a copied file has the date of the copy). */
    private static long made(File f) {
        java.util.regex.Matcher m = STAMP.matcher(f.getName());
        if (m.find()) {
            try {
                return new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).parse(m.group(1)).getTime();
            } catch (java.text.ParseException e) {
                return f.lastModified();
            }
        }
        return f.lastModified();
    }

    /** The names of the recordings that have videos. */
    private java.util.Set<String> rendered() {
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
        return videosOf;
    }

    /** The picked recording's part and videos, read when it is picked (it reads the folder and the range file). */
    private String detailFor, part, made;

    private void details(File f) {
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
        part = rr.isSet() ? RenderRange.format(rr.start) + " - " + RenderRange.format(rr.end) : null;
        made = vids.isEmpty() ? null : vids.size() + " (" + bytes(vs) + ")";
    }

    @Override
    public void initGui() {
        reload(opened && selected != null ? selected.getName() : lastName);
        if (!opened) {
            opened = true;
            grid.scroll.max = Float.MAX_VALUE;
            grid.scroll.jump(lastScroll);
        }
        if (notice != null) {
            status = notice;
            notice = null;
        }
    }

    /** Replays open from the main menu only. */
    private boolean idle() {
        return mc.theWorld == null && Replay.active == null;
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
                    text = String.format(Locale.ROOT, "%s\n%.0f FPS", r.playerName == null ? "?" : r.playerName, r.liveFrameCount() / Math.max(0.001, secs));
                } catch (Throwable e) {
                    text = "\n" + e.getMessage();
                }
                synchronized (INFO) {
                    if (INFO_STAMP.get(key) != null && INFO_STAMP.get(key) == modified) {
                        INFO.put(key, text);
                    }
                }
            }
        });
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

    // ---- what the buttons do ----

    private void watch() {
        if (selected == null || !idle()) {
            return;
        }
        Replay.returnToManager = true;
        Replay.startPreview(selected);
        if (Replay.active == null) {
            Replay.returnToManager = false;
            status = "Could not open this replay, see the game log.";
        }
    }

    private void ask(int what) {
        if (selected == null) {
            return;
        }
        question = what;
        error = "";
        naming = null;
        if (what == 1) {
            ui.focus("name", baseName(selected), s -> rename(selected, s), null, 80);
        } else {
            videos = videosOf(selected);
            videoBytes = 0;
            for (File v : videos) {
                videoBytes += sizeOf(v);
            }
        }
    }

    private void leaveQuestion() {
        ui.forget();
        question = 0;
    }

    private void select(File f) {
        selected = f;
        if (f != null) {
            loadInfo(f);
        }
    }

    private void pick(File f) {
        long now = System.currentTimeMillis();
        boolean again = f.equals(selected) && now - clickedAt < 350;
        clickedAt = now;
        status = "";
        select(f);
        if (again) {
            watch();
        }
    }

    // ---- keys ----

    @Override
    void back() {
        if (question != 0) {
            leaveQuestion();
        } else {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        boolean naming = question == 1 && ui.typing();
        super.keyTyped(c, key);
        if (naming && key == Keyboard.KEY_ESCAPE) {
            question = 0;
        }
    }

    @Override
    void pressed(char c, int key) {
        if (question != 0) {
            return;
        }
        if (key == Keyboard.KEY_DELETE) {
            ask(2);
        } else if (key == Keyboard.KEY_R) {
            ask(1);
        } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            watch();
        } else {
            int by = key == Keyboard.KEY_LEFT ? -1 : key == Keyboard.KEY_RIGHT ? 1 : key == Keyboard.KEY_UP ? -grid.columns() : key == Keyboard.KEY_DOWN ? grid.columns() : 0;
            int to = shown.indexOf(selected) + by;
            if (by != 0 && to >= 0 && to < shown.size()) {
                select(shown.get(to));
                grid.show(to);
            }
        }
    }

    // ---- drawing ----

    @Override
    void paint() {
        float w = Math.min(1096, ui.sw - 32), h = Math.min(760, ui.sh - 32), x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
        ui.under(question != 0);
        ui.panel(x, y, w, h);
        float end = ui.topBar(x, y, w, "film", "Replays", files.isEmpty() ? null : shown.size() < files.size() ? shown.size() + " of " + files.size() : String.valueOf(files.size()), null, this::back);
        ui.iconButton(end - 30, y + 8, 28, "gear", false, "Recording and video settings", () -> mc.displayGuiScreen(new SettingsScreen(this)));
        ui.iconButton(end - 62, y + 8, 28, "folder", false, "Open the replay folder", this::openFolder);
        float ew = ui.buttonWidth("clip", "Editor");
        ui.button(end - 70 - ew, y + 7, ew, H, "clip", "Editor", Ui.QUIET, () -> Studio.openStudio(null));
        if (ui.hover(end - 70 - ew, y + 7, ew, H)) {
            ui.tip("Cut several replays into one video");
        }
        float top = y + Ui.TOP;
        if (files.isEmpty()) {
            empty(x, top, w, h - Ui.TOP);
        } else {
            float side = Math.max(212, Math.min(290, w * 0.27f));
            list(x + 16, top + 12, w - side - 32, h - Ui.TOP - 24);
            ui.hairDown(x + w - side, top, h - Ui.TOP);
            chosen(x + w - side + 16, top + 16, side - 32, h - Ui.TOP - 32);
        }
        if (question != 0 && selected != null) {
            ui.over(this::leaveQuestion);
            ui.rect(0, 0, ui.sw, ui.sh, 0x70000000);
            if (question == 1) {
                nameQuestion();
            } else {
                deleteQuestion();
            }
        }
    }

    private static final float H = Ui.H;

    private void empty(float x, float y, float w, float h) {
        float cx = x + w / 2, cy = y + h / 2;
        ui.icon("film", cx - 17, cy - 66, 34, Ui.faint);
        ui.centred("No replays yet", cx, cy - 10, 16, true, Ui.text);
        String key = SubFrameMod.keyName(SubFrameMod.startKey);
        ui.centred(ui.fit(key == null ? "Set a key for \"Start recording\" in Controls, then press it in a world"
                : "Press " + key + " in a world to start recording", 13.5f, false, w - 32), cx, cy + 14, 13.5f, false, Ui.muted);
    }

    private void list(float x, float y, float w, float h) {
        float ow = Math.min(120, w * 0.36f);
        ui.field("search", x, y, Math.min(300, w - ow - 10), H, search, "Search", null, s -> {
            search = s;
            arrange();
            grid.scroll.jump(0);
        }, 60);
        ui.drop("order", x + w - ow, y, ow, H, ORDERS[order], ORDERS, order, true, i -> {
            order = i;
            arrange();
            grid.scroll.jump(0);
        });
        float gy = y + H + 12;
        if (shown.isEmpty()) {
            ui.centred("Nothing found", x + w / 2, gy + 60, 14, false, Ui.muted);
            return;
        }
        grid.draw(ui, x, gy, w + 8, h - H - 12, shown, selected, this::pick);
    }

    /** The picked replay: its picture, what is known about it and what to do with it. */
    private void chosen(float x, float y, float w, float h) {
        final File f = selected;
        if (f == null) {
            ui.centred("Pick a replay", x + w / 2, y + 40, 13.5f, false, Ui.muted);
            return;
        }
        details(f);
        String info;
        synchronized (INFO) {
            info = INFO.get(f.getName());
        }
        String[] known = info == null || info.isEmpty() ? new String[] {"...", "..."} : info.split("\n", 2);
        boolean broken = known[0].isEmpty();
        List<String[]> rows = new ArrayList<String[]>();
        String length = grid.length(f);
        rows.add(new String[] {"Length", length == null || length.isEmpty() ? "..." : length});
        if (!broken) {
            rows.add(new String[] {"Player", known[0]});
            rows.add(new String[] {"Recorded at", known[1]});
        }
        rows.add(new String[] {"Size", bytes(f.length())});
        if (part != null) {
            rows.add(new String[] {"Clip part", part});
        }
        if (made != null) {
            rows.add(new String[] {"Videos", made});
        }
        boolean idle = idle();
        String line = !idle ? "Leave the world to watch it" : !status.isEmpty() ? status : broken ? "Could not read this file" : null;
        List<String> lines = line == null ? new ArrayList<String>() : ui.wrap(line, 12.5f, w);
        float buttons = 36 + 8 + H + 8 + H + (lines.isEmpty() ? 0 : lines.size() * 17 + 8);
        float room = h - buttons - 16 - 26, rowH = Math.min(24, Math.max(18, (room - 60) / rows.size()));
        float ph = Math.min(w * 9 / 16, room - rowH * rows.size() - 12);
        float at = y;
        if (ph >= 40) {
            grid.picture(ui, f, x, at, w, ph);
            at += ph + 12;
        }
        ui.mid(ui.fit(ReplayGrid.title(f), 15, true, w), x, at + 9, 15, true, Ui.text);
        if (ui.hover(x, at, w, 20)) {
            ui.tip(baseName(f));
        }
        at += 26;
        for (String[] r : rows) {
            if (at + rowH > y + h - buttons) {
                break;
            }
            ui.mid(r[0], x, at + rowH / 2, 12.5f, false, Ui.faint);
            ui.right(ui.fit(r[1], 12.5f, false, w - 80), x + w, at + rowH / 2, 12.5f, false, Ui.muted);
            at += rowH;
        }
        at = y + h - buttons;
        for (String s : lines) {
            ui.mid(s, x, at + 8, 12.5f, false, idle && !status.isEmpty() || broken ? Ui.RED : Ui.muted);
            at += 17;
        }
        at = y + h - 36 - 8 - H - 8 - H;
        ui.button(x, at, w, 36, "play!", "Watch", Ui.MAIN, idle, this::watch);
        at += 44;
        float half = (w - 8) / 2;
        ui.button(x, at, half, H, "clip", "Edit", Ui.PLAIN, () -> Studio.edit(f));
        ui.button(x + half + 8, at, half, H, "share", "Export", Ui.PLAIN, idle, () -> mc.displayGuiScreen(new ReplayMenuScreen(this, f)));
        if (ui.hover(x, at, half, H)) {
            ui.tip("Put it on the editor's timeline");
        } else if (ui.hover(x + half + 8, at, half, H)) {
            ui.tip("Make a video file of it");
        }
        at += H + 8;
        ui.button(x, at, half, H, "pencil", "Rename", Ui.QUIET, () -> ask(1));
        ui.button(x + half + 8, at, half, H, "trash", "Delete", Ui.QUIET, () -> ask(2));
    }

    private void nameQuestion() {
        float w = Math.min(420, ui.sw - 32), h = error.isEmpty() ? 146 : 168, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "pencil", "Rename", null, null, this::leaveQuestion);
        final File f = selected;
        ui.field("name", x + 16, y + 58, w - 32, 32, naming == null ? baseName(f) : naming, "Name", s -> rename(f, s), s -> naming = s, 80);
        if (!error.isEmpty()) {
            ui.mid(ui.fit(error, 12.5f, false, w - 32), x + 16, y + 103, 12.5f, false, Ui.RED);
        }
        float by = y + h - 16 - H;
        ui.button(x + w - 16 - 100, by, 100, H, null, "Rename", Ui.MAIN, () -> {
            if (ui.typing()) {
                ui.commit();
            } else if (question == 1) {
                rename(f, naming == null ? baseName(f) : naming);
            }
        });
        ui.button(x + w - 16 - 100 - 8 - 84, by, 84, H, null, "Cancel", Ui.QUIET, this::leaveQuestion);
    }

    /** The name as it is being typed. */
    private String naming;

    private void deleteQuestion() {
        float w = Math.min(420, ui.sw - 32), h = videos.isEmpty() ? 150 : 188, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
        ui.hit(x, y, w, h, () -> { });
        ui.panel(x, y, w, h);
        ui.topBar(x, y, w, "trash", "Delete this replay?", null, null, this::leaveQuestion);
        final File f = selected;
        ui.mid(ui.fit(ReplayGrid.title(f) + ", " + bytes(f.length()), 14, false, w - 32), x + 16, y + 64, 14, false, Ui.text);
        ui.mid("It cannot be brought back.", x + 16, y + 84, 12.5f, false, Ui.muted);
        float by = y + 104;
        if (!videos.isEmpty()) {
            ui.button(x + 16, by, w - 32, H, null, "Delete it and its " + (videos.size() == 1 ? "video" : videos.size() + " videos") + " (" + bytes(videoBytes) + ")",
                    Ui.BAD, () -> delete(f, true));
            by += H + 8;
        }
        ui.button(x + w - 16 - 150, by, 150, H, null, videos.isEmpty() ? "Delete" : "Only the replay", Ui.BAD, () -> delete(f, false));
        ui.button(x + w - 16 - 150 - 8 - 84, by, 84, H, null, "Cancel", Ui.QUIET, this::leaveQuestion);
    }

    // ---- changes on disk ----

    /** Renames the recording and the files that belong to it. */
    private void rename(File file, String typed) {
        naming = typed;
        String name = typed.trim();
        if (name.endsWith(".sfr")) {
            name = name.substring(0, name.length() - 4);
        }
        if (name.isEmpty() || !name.matches("[^\\\\/:*?\"<>|]+") || name.startsWith(".") || name.endsWith(" ")) {
            error = "A name cannot have \\ / : * ? \" < > | in it";
            return;
        }
        String old = baseName(file);
        if (name.equals(old)) {
            question = 0;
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
        SideFiles.renamed(file, target);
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
        naming = null;
        question = 0;
        changed(name + ".sfr");
    }

    /** Deletes the recording and what belongs to it, with its videos when asked. */
    private void delete(File file, boolean withVideos) {
        if (file.delete()) {
            Studio.deleted(file);
        }
        LiveCapture.liveFile(file).delete();
        SideFiles.deleted(file);
        ReplayCovers.deleted(file);
        new File(new File(file.getParentFile(), "logs"), "record-" + baseName(file) + ".log").delete();
        new File(new File(file.getParentFile(), "logs"), "render-" + baseName(file) + ".log").delete();
        if (withVideos) {
            for (File v : videos) {
                deleteTree(v);
            }
        }
        question = 0;
        changed(null);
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

    void changed(String selectName) {
        int was = shown.indexOf(selected);
        reload(selectName);
        if (selectName == null && was >= 0 && !shown.isEmpty()) {
            // after a delete: the recording that took its place, so going down the list needs no hunting
            select(shown.get(Math.min(was, shown.size() - 1)));
        }
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        lastScroll = grid.scroll.to;
        lastName = selected == null ? null : selected.getName();
    }

    // ---- checks ----

    String rigState() {
        return "scroll " + Math.round(grid.scroll.to) + " selected " + shown.indexOf(selected) + " " + (selected == null ? "-" : selected.getName()) + " of " + files.size();
    }

    void rigScrollPick(int units, int row) {
        grid.scroll.by(units);
        select(shown.get(row));
    }

    void rigDelete() {
        delete(selected, false);
    }

    // ---------------------------------------------------------------------------------------------------------

    /**
     * Recording and video settings that are not on the export page: record automatically, the REC mark, the sound to
     * record, where videos go and where ffmpeg is ("Find" checks it, falls back to luka's own copy, or offers the
     * download). Each change is written to subframe.properties at once.
     */
    static final class SettingsScreen extends UiScreen {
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

        private static final String NO_CHOOSER = "\0", CANCELLED = "";
        /** Set by the folder picker thread, read on the game thread. */
        private volatile String picked;
        private volatile boolean picking;
        private final GuiScreen parent;
        private final Ui.Scroll scroll = new Ui.Scroll();
        /** In the folder button's place when there is no folder window (some Linux desktops): the folder is typed or pasted. */
        private boolean typeFolder;
        private String status = "";
        private int statusColour = Ui.muted;
        /** Set by the check thread: true = found, false = not found; read on the game thread. */
        private volatile Boolean checked;
        private boolean checking;

        SettingsScreen(GuiScreen parent) {
            this.parent = parent;
            AudioTracks.refreshMics();
        }

        @Override
        void back() {
            mc.displayGuiScreen(parent);
        }

        private void say(String s, int colour) {
            status = s;
            statusColour = colour;
        }

        /** Takes the typed folder; one that cannot be used keeps the box open and the reason is shown. */
        private void takeFolder(String typed) {
            String path = typed.trim();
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
                say(problem, Ui.RED);
                return;
            }
            typeFolder = false;
            useFolder(path);
        }

        private void useFolder(String path) {
            SubFrameMod.videoDir = path;
            SubFrameMod.saveConfig();
            say(path.isEmpty() ? "Videos go next to the replays" : "Videos go to " + path, Ui.GREEN);
        }

        /** Takes the typed ffmpeg path (empty = "ffmpeg" from PATH); a new one is checked again on the next export. */
        private void takePath(String typed) {
            String path = typed.trim();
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
        }

        private void find() {
            say("Looking for ffmpeg...", Ui.muted);
            checked = null;
            checking = true;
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
            checking = false;
            if (ok) {
                say("ffmpeg works: " + SubFrameMod.ffmpegPath, Ui.GREEN);
                SubFrameMod.saveConfig();
            } else {
                say("ffmpeg was not found there.", Ui.RED);
                mc.displayGuiScreen(new FfmpegInstaller.Screen(this, () -> {
                    say("ffmpeg downloaded: " + SubFrameMod.ffmpegPath, Ui.GREEN);
                    mc.displayGuiScreen(this);
                }));
            }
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
            String p = picked;
            if (picking || p == null) {
                return;
            }
            picked = null;
            if (NO_CHOOSER.equals(p) || p.isEmpty()) {
                // no folder window on this desktop, or it failed: type it instead
                typeFolder = true;
                ui.focus("folder", SubFrameMod.videoDirFor(new File(dir(), "x.sfr")).getAbsolutePath(), this::takeFolder, null, 400);
                say("Type or paste the folder, then press Enter", Ui.muted);
            } else {
                useFolder(p);
            }
        }

        @Override
        boolean ready() {
            afterPick();
            afterCheck();
            return super.ready();
        }

        @Override
        void paint() {
            int rows = LUKA_CARD ? 6 : 7;
            float content = rows * 52, w = Math.min(620, ui.sw - 32), h = Math.min(Ui.TOP + 8 + content + 44, ui.sh - 32);
            float x = (ui.sw - w) / 2, y = (ui.sh - h) / 2;
            ui.panel(x, y, w, h);
            ui.topBar(x, y, w, null, "Replay settings", null, this::back, null);
            float lx = x + 20, rx = x + w - 20, top = y + Ui.TOP + 4, view = h - Ui.TOP - 4 - 40;
            ui.scroll(scroll, x, top, w - 4, view, content);
            float ry = top - scroll.at;
            ry = toggle(lx, rx, ry, "Record automatically", "Starts when you join a world", SubFrameMod.autoRecord, () -> SubFrameMod.autoRecord = !SubFrameMod.autoRecord);
            ry = toggle(lx, rx, ry, "REC mark", "A small mark in the corner while recording", SubFrameMod.showIndicator, () -> SubFrameMod.showIndicator = !SubFrameMod.showIndicator);
            ry = toggle(lx, rx, ry, "Crosshair in videos", null, SubFrameMod.crosshairOverlay, () -> SubFrameMod.crosshairOverlay = !SubFrameMod.crosshairOverlay);
            float cy = ry + 26 - H / 2;
            if (LUKA_CARD) {
                ui.label(lx, ry, rx - lx, 52, "Desktop sound and microphone", "Set them in Mods, on Instant Replay");
                ry = line(lx, rx, ry);
            } else {
                ry = toggle(lx, rx, ry, "Record desktop sound", AudioTracks.SUPPORTED ? "Discord, music: as its own track" : "On Windows and Linux only",
                        AudioTracks.SUPPORTED && SubFrameMod.recordDesktop, () -> {
                            if (AudioTracks.SUPPORTED) {
                                SubFrameMod.recordDesktop = !SubFrameMod.recordDesktop;
                                Recorder.audioSettingsChanged();
                            }
                        });
                cy = ry + 26 - H / 2;
                ui.label(lx, ry, rx - lx - 220, 52, "Microphone", AudioTracks.SUPPORTED ? "As its own track, click for the next one" : "On Windows and Linux only");
                ui.button(rx - 210, cy, 210, H, null, AudioTracks.micName(SubFrameMod.micDevice), Ui.PLAIN, AudioTracks.SUPPORTED, () -> {
                    SubFrameMod.micDevice = AudioTracks.nextMic(SubFrameMod.micDevice);
                    SubFrameMod.micName = SubFrameMod.micDevice.isEmpty() || "default".equals(SubFrameMod.micDevice) ? "" : AudioTracks.micName(SubFrameMod.micDevice);
                    Recorder.audioSettingsChanged();
                    SubFrameMod.saveConfig();
                });
                ry = line(lx, rx, ry);
            }
            cy = ry + 26 - H / 2;
            String d = SubFrameMod.videoDir == null ? "" : SubFrameMod.videoDir.trim();
            if (typeFolder) {
                ui.label(lx, ry, 120, 52, "Videos go to", null);
                ui.field("folder", lx + 130, cy, rx - lx - 130, H, d, "Folder", this::takeFolder, null, 400);
            } else {
                float cw = 90;
                ui.label(lx, ry, rx - lx - cw - (d.isEmpty() ? 12 : 100), 52, "Videos go to", d.isEmpty() ? "Next to the replays" : ui.fitEnd(d, 12, false, rx - lx - cw - 100));
                ui.button(rx - cw, cy, cw, H, null, picking ? "Choosing..." : "Change", Ui.PLAIN, !picking, this::pickFolder);
                if (!d.isEmpty()) {
                    ui.button(rx - cw - 8 - 74, cy, 74, H, null, "Reset", Ui.QUIET, () -> useFolder(""));
                }
            }
            ry = line(lx, rx, ry);
            cy = ry + 26 - H / 2;
            ui.label(lx, ry, 190, 52, "ffmpeg", "Makes the video files");
            float fw = Math.min(240, rx - lx - 190 - 78);
            ui.field("ffmpeg", rx - 70 - 8 - fw, cy, fw, H, SubFrameMod.ffmpegPath, "ffmpeg", this::takePath, null, 400);
            ui.button(rx - 70, cy, 70, H, null, "Find", Ui.PLAIN, !checking, this::find);
            ui.scrollEnd(scroll);
            ui.hair(x, y + h - 40, w);
            ui.mid(ui.fit(status.isEmpty() ? "Changes are kept at once" : status, 12.5f, false, w - 40), lx, y + h - 20, 12.5f, false, status.isEmpty() ? Ui.faint : statusColour);
        }

        private float line(float lx, float rx, float ry) {
            ui.hair(lx, ry + 52, rx - lx);
            return ry + 52;
        }

        private float toggle(float lx, float rx, float ry, String name, String small, boolean on, final Ui.Act act) {
            Ui.Act all = () -> {
                act.run();
                SubFrameMod.saveConfig();
            };
            ui.label(lx, ry, rx - lx - 60, 52, name, small);
            ui.hit(lx, ry, rx - lx, 52, all);
            ui.toggle(rx - 38, ry + 15, on, all);
            return line(lx, rx, ry);
        }
    }
}
