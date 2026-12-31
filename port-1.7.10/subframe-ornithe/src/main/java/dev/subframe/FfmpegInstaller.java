package dev.subframe;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

/**
 * ffmpeg for rendering, fetched for the player when it is missing (without it a render used to
 * fail). Rendering needs ffmpeg; players used to have to put it on PATH or into subframe.properties.
 * Now Render first checks the configured ffmpeg, then the copy in game/subframe/ffmpeg; when neither runs, a screen
 * offers to download the pinned Windows build (GyanD codexffmpeg 9.1 essentials, the build gyan.dev publishes, from
 * GitHub), checks its SHA-256, keeps only ffmpeg.exe and then starts the render. Linux (x86-64) gets Jellyfin's portable
 * build the same way, unpacked with the system's tar. Other systems are told how to install it (package manager).
 */
final class FfmpegInstaller {
    private static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("linux");
    static final String VERSION = LINUX ? "8.1.3" : "9.1";
    /** Linux: ffmpeg and ffprobe for glibc 2.28 and newer, with x264, Opus, NVENC and VAAPI. The checksum is GitHub's own. */
    static final String URL_ZIP = LINUX
            ? "https://github.com/jellyfin/jellyfin-ffmpeg/releases/download/v8.1.3-2/jellyfin-ffmpeg_8.1.3-2_portable_linux64-gpl.tar.xz"
            : "https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip";
    static final String SHA256 = LINUX ? "1df84d04c4322902dba81c290508cdf3d89524d210b9fe03154bea6c4e3bfbb6"
            : "b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd";
    static final long SIZE = LINUX ? 60657368L : 119467219L;

    private static volatile Boolean ready;

    private FfmpegInstaller() {
    }

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** There is a build to download for this system. */
    static boolean canDownload() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return windows() || LINUX && (arch.equals("amd64") || arch.equals("x86_64"));
    }

    /** The last search found an ffmpeg that cannot write H.264 (some Linux systems leave x264 out of theirs). */
    private static volatile boolean poor;

    /** The copy this class installs. */
    static File installed() {
        return new File(Minecraft.getMinecraft().mcDataDir, "subframe" + File.separator + "ffmpeg" + File.separator
                + (windows() ? "ffmpeg.exe" : "ffmpeg"));
    }

    /** True when an ffmpeg that runs is known; switches to the installed copy when the configured one does not run. */
    static boolean ready() {
        Boolean r = ready;
        if (r != null && r) return true;
        poor = false;
        boolean ok = runs(SubFrameMod.ffmpegPath);
        if (!ok) {
            File mine = installed();
            if (mine.isFile() && runs(mine.getAbsolutePath())) {
                SubFrameMod.ffmpegPath = mine.getAbsolutePath();
                SubFrameMod.LOG.info("[ffmpeg] using the downloaded copy: " + mine);
                SubFrameMod.saveConfig();
                ok = true;
            }
        }
        ready = ok;
        return ok;
    }

    /** Forgets the last check, so the next {@link #ready()} looks again (after the player changed ffmpegPath). */
    static void forget() {
        ready = null;
    }

    private static boolean runs(String exe) {
        if (exe == null || exe.isEmpty()) return false;
        try {
            Process p = new ProcessBuilder(exe, "-hide_banner", LINUX ? "-encoders" : "-version").redirectErrorStream(true).start();
            p.getOutputStream().close();
            InputStream in = p.getInputStream();
            byte[] b = new byte[4096];
            java.io.ByteArrayOutputStream said = new java.io.ByteArrayOutputStream();
            for (int n; (n = in.read(b)) > 0; ) {
                said.write(b, 0, n);
            }
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroy();
                return false;
            }
            if (p.exitValue() == 0 && LINUX && !said.toString("UTF-8").contains(" libx264 ")) {
                poor = true;
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception notThere) {
            return false;
        }
    }

    /** Linux: the program out of the .tar.xz (it lies at the top), ready to run. */
    private static boolean untar(File archive, File dir, File to) throws Exception {
        Process p;
        try {
            ProcessBuilder b = new ProcessBuilder("tar", "-xJf", archive.getAbsolutePath(), "-C", dir.getAbsolutePath(), "ffmpeg");
            b.environment().put("LC_ALL", "C");
            p = b.redirectErrorStream(true).start();
        } catch (IOException noTar) {
            throw new IOException("the program tar is needed to unpack it");
        }
        p.getOutputStream().close();
        java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
        StringBuilder said = new StringBuilder();
        for (String line; (line = in.readLine()) != null; ) {
            said.append(line).append(' ');
        }
        File out = new File(dir, "ffmpeg");
        if (p.waitFor() != 0) {
            throw new IOException(said.indexOf("xz: Cannot exec") >= 0 ? "install xz (package xz-utils or xz) to unpack it" : "tar: " + said);
        }
        return out.isFile() && out.setExecutable(true, false) && out.renameTo(to);
    }

    /** Download progress, read by the screen. */
    static final class Job implements Runnable {
        volatile long done;
        volatile String status = "Connecting...";
        volatile String error;
        volatile boolean finished, cancelled;

        @Override
        public void run() {
            File dir = installed().getParentFile();
            File zip = new File(dir, "ffmpeg-" + VERSION + (LINUX ? ".tar.xz" : ".zip") + ".part");
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                HttpURLConnection c = (HttpURLConnection) new URL(URL_ZIP).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "SubFrame");
                if (c.getResponseCode() != 200) throw new IOException("the download answered " + c.getResponseCode());
                status = "Downloading ffmpeg " + VERSION + "...";
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(zip)) {
                    byte[] b = new byte[1 << 16];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        if (cancelled) throw new IOException("cancelled");
                        out.write(b, 0, n);
                        sha.update(b, 0, n);
                        done += n;
                    }
                }
                StringBuilder hex = new StringBuilder();
                for (byte x : sha.digest()) hex.append(String.format("%02x", x & 255));
                if (!hex.toString().equals(SHA256)) throw new IOException("the download did not match its checksum");
                status = "Unpacking...";
                File exe = installed();
                File tmp = new File(dir, exe.getName() + ".part");
                boolean found = LINUX && untar(zip, dir, tmp);
                if (!LINUX) try (ZipInputStream z = new ZipInputStream(new java.io.FileInputStream(zip))) {
                    ZipEntry e;
                    while ((e = z.getNextEntry()) != null) {
                        if (!e.getName().endsWith("/bin/ffmpeg.exe")) continue;
                        try (OutputStream out = new FileOutputStream(tmp)) {
                            byte[] b = new byte[1 << 16];
                            int n;
                            while ((n = z.read(b)) > 0) out.write(b, 0, n);
                        }
                        found = true;
                        break;
                    }
                }
                if (!found) throw new IOException("ffmpeg was not in the download");
                if (exe.exists() && !exe.delete()) throw new IOException("cannot replace " + exe);
                if (!tmp.renameTo(exe)) throw new IOException("cannot write " + exe);
                if (!runs(exe.getAbsolutePath())) throw new IOException("the downloaded ffmpeg does not start");
                SubFrameMod.ffmpegPath = exe.getAbsolutePath();
                ready = true;
                SubFrameMod.saveConfig();
                SubFrameMod.LOG.info("[ffmpeg] downloaded and checked: " + exe);
                status = "Done.";
            } catch (Throwable t) {
                error = t.getMessage() == null ? t.toString() : t.getMessage();
                SubFrameMod.LOG.error("[ffmpeg] download failed: " + error);
            } finally {
                zip.delete();
                finished = true;
            }
        }
    }

    /** Asks, downloads, then runs {@code then}; Back returns to {@code parent}. */
    static final class Screen extends UiScreen {
        private final GuiScreen parent;
        private final Runnable then;
        private Job job;

        Screen(GuiScreen parent, Runnable then) {
            this.parent = parent;
            this.then = then;
        }

        /** Checked every frame: a replay stops the game's ticks, so updateScreen does not run there. */
        @Override
        boolean ready() {
            if (job != null && job.finished && job.error == null) {
                then.run();
                return false;
            }
            return super.ready();
        }

        @Override
        void back() {
            if (job != null && !job.finished) {
                job.cancelled = true;
            } else {
                mc.displayGuiScreen(parent);
            }
        }

        private void download() {
            job = new Job();
            Thread t = new Thread(job, "SubFrame ffmpeg download");
            t.setDaemon(true);
            t.start();
        }

        @Override
        void paint() {
            float w = Math.min(440, ui.sw - 32), h = 178, x = (ui.sw - w) / 2, y = (ui.sh - h) / 2, lx = x + 16, by = y + h - 16 - Ui.H, end = x + w - 16;
            ui.panel(x, y, w, h);
            ui.topBar(x, y, w, "film", "Videos need ffmpeg", null, null, this::back);
            boolean running = job != null && !job.finished;
            if (!canDownload()) {
                line("Install it with your package manager, for example:", lx, y + 66, w - 32, Ui.text);
                line("sudo apt install ffmpeg   (or dnf, pacman, brew)", lx, y + 90, w - 32, Ui.muted);
            } else if (job == null) {
                line(poor ? "This PC's ffmpeg cannot write H.264 video." : "It is not on this PC yet.", lx, y + 66, w - 32, Ui.text);
                line(String.format(Locale.ROOT, "Download ffmpeg %s from GitHub once, %.0f MB, checked before use.", VERSION, SIZE / 1048576.0), lx, y + 90, w - 32, Ui.muted);
            } else if (job.error != null) {
                line("The download failed: " + job.error, lx, y + 66, w - 32, Ui.RED);
                line("Check your connection and try again.", lx, y + 90, w - 32, Ui.muted);
            } else {
                float part = Math.min(1, job.done / (float) SIZE);
                line(job.status, lx, y + 66, w - 32, Ui.text);
                line(String.format(Locale.ROOT, "%.0f of %.0f MB", job.done / 1048576.0, SIZE / 1048576.0), lx, y + 86, w - 32, Ui.muted);
                ui.round(lx, y + 102, w - 32, 6, 3, Ui.off);
                if (part > 0) {
                    ui.round(lx, y + 102, (w - 32) * part, 6, 3, Ui.accent);
                }
            }
            if (canDownload() && !running) {
                String s = job == null ? "Download" : "Try again";
                float bw = ui.buttonWidth(null, s) + 8;
                ui.button(end - bw, by, bw, Ui.H, null, s, Ui.MAIN, this::download);
                end -= bw + 8;
            }
            ui.button(end - 84, by, 84, Ui.H, null, running ? "Cancel" : "Back", Ui.QUIET, this::back);
        }

        private void line(String s, float x, float cy, float w, int colour) {
            ui.mid(ui.fit(s, 13.5f, false, w), x, cy, 13.5f, false, colour);
        }
    }
}
