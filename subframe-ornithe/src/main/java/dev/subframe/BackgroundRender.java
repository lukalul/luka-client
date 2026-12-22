package dev.subframe;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.client.Minecraft;

/**
 * The studio's background renderer: a second copy of the game, started from this one and kept out of sight, that takes
 * render jobs from a folder ({@link RenderServer}). The player keeps playing or editing while it renders.
 *
 * <p>The copy is this game's own command line again (same Java, JVM options, class path and game arguments) plus
 * {@code -Dsubframe.renderserver=<folder>}. On Windows it runs on a desktop of its own that is never shown
 * ({@code luka-hidden.exe}, shipped in this jar; the program ends with the helper). Elsewhere the Vulkan renderer runs it
 * with no window ({@code -Dluka.headless=true}). Its log goes to the folder, never over this game's latest.log, and it
 * never shows on Discord. A heartbeat file is touched every 2 s while it runs; when this game is gone it quits by itself.
 */
final class BackgroundRender {
    private static final long BEAT_MS = 2000;
    private static Process process;
    private static Thread beat;
    private static String failure;

    private BackgroundRender() {
    }

    static File dir() {
        return new File(ReplayManagerScreen.dir(), ".studio-render");
    }

    static boolean running() {
        Process p = process;
        return p != null && isAlive(p);
    }

    /** Why the last start failed, or null. */
    static String failure() {
        return failure;
    }

    /** "starting", "idle", "busy", "stopped", or "" when the render game has not written its state yet. */
    static String state() {
        Properties p = read(new File(dir(), "server.properties"));
        return p.getProperty("state", "");
    }

    /** Starts the render game unless it runs already; false when it could not be started. */
    static synchronized boolean ensure() {
        if (running()) {
            return true;
        }
        failure = null;
        File d = dir();
        try {
            d.mkdirs();
            new File(d, "quit").delete();
            new File(d, "server.properties").delete();
            // a job a crashed render game left half done goes back in the queue
            File[] old = d.listFiles();
            if (old != null) {
                for (File f : old) {
                    if (f.getName().endsWith(".running")) {
                        f.renameTo(new File(d, f.getName().replaceAll("\\.running$", ".job")));
                    }
                }
            }
            touch(new File(d, "alive"));
            List<String> cmd = command(d);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(Minecraft.getMinecraft().mcDataDir);
            pb.redirectErrorStream(true);
            pb.redirectOutput(new File(d, "game-output.txt"));
            process = pb.start();
            SubFrameMod.LOG.info("[studio] render game started (" + (windows() ? "hidden desktop" : "no window") + ", "
                    + (cmd.size() - 1) + " arguments, jobs from " + d + ")");
            startBeat();
            return true;
        } catch (Throwable t) {
            failure = "Could not start the render game: " + t.getMessage();
            SubFrameMod.LOG.error("[studio] could not start the render game", t);
            process = null;
            return false;
        }
    }

    /** Puts a job in the queue (starting the render game when needed); returns the job file, or null. */
    static File submit(Properties job) {
        return submit(job, "");
    }

    /** As {@link #submit(Properties)}; jobs run in name order, so a prefix after the digits ("t") waits behind renders. */
    static File submit(Properties job, String prefix) {
        if (!ensure()) {
            return null;
        }
        File d = dir();
        File out = new File(d, String.format(Locale.ROOT, "%s%013d.job", prefix, System.currentTimeMillis()));
        File tmp = new File(d, out.getName() + ".tmp");
        // the HUD's share of the picture comes from this game's window, not the render game's hidden one
        Minecraft mc = Minecraft.getMinecraft();
        if (job.getProperty("gui.factor") == null && mc.displayHeight > 0) {
            job.setProperty("gui.factor", String.valueOf(new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor()));
            job.setProperty("gui.height", String.valueOf(mc.displayHeight));
        }
        try (OutputStream o = new FileOutputStream(tmp)) {
            job.store(o, "luka studio render");
        } catch (Throwable t) {
            failure = "Could not write the render job: " + t.getMessage();
            return null;
        }
        if (!tmp.renameTo(out)) {
            tmp.delete();
            failure = "Could not queue the render job";
            return null;
        }
        return out;
    }

    /** Asks the render game to stop (it also stops by itself once this game stops touching the heartbeat). */
    static void stop() {
        if (process != null) {
            touch(new File(dir(), "quit"));
        }
    }

    // ---- the command line ----

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static List<String> command(File d) throws Exception {
        List<String> cmd = new ArrayList<>();
        if (windows()) {
            cmd.add(helper(d).getAbsolutePath());
        }
        File bin = new File(System.getProperty("java.home"), "bin");
        File java = new File(bin, windows() ? "javaw.exe" : "java");
        if (!java.isFile()) {
            java = new File(bin, windows() ? "java.exe" : "java");
        }
        cmd.add(java.getAbsolutePath());
        boolean classPath = false;
        List<String> in = ManagementFactory.getRuntimeMXBean().getInputArguments();
        for (int i = 0; i < in.size(); i++) {
            String a = in.get(i);
            if (a.equals("-cp") || a.equals("-classpath") || a.equals("--class-path")) {
                classPath = true;
            }
            if (dropped(a)) {
                continue;
            }
            cmd.add(a);
        }
        cmd.add("-D" + RenderServer.PROPERTY + "=" + d.getAbsolutePath());
        cmd.add("-Dsubframe.renderGame=true");
        // never on the player's Discord (luka 1.8.9 / 1.7.10 read the first, 26.x the second)
        cmd.add("-Dluka.discordAppId=");
        cmd.add("-Dluka.noDiscord=true");
        cmd.add("-Dlog4j.configurationFile=" + logConfig(d).toURI());
        if (!windows()) {
            cmd.add("-Dluka.headless=true");
        }
        if (!classPath) {
            cmd.add("-cp");
            cmd.add(System.getProperty("java.class.path"));
        }
        cmd.addAll(mainAndArgs());
        return cmd;
    }

    /** JVM options of this game that a second copy must not have (debuggers, agents of tools, render switches). */
    private static boolean dropped(String a) {
        String l = a.toLowerCase(Locale.ROOT);
        return l.startsWith("-agentlib:") || l.startsWith("-xrunjdwp") || l.startsWith("-xdebug")
                || l.startsWith("-xx:startflightrecording") || l.startsWith("-xx:flightrecorderoptions")
                || l.startsWith("-javaagent:") && l.contains("rigagent")
                || l.startsWith("-dsubframe.") || l.startsWith("-dlog4j.configurationfile")
                || l.startsWith("-dlukatestbot") || l.startsWith("-dluka.discordappid") || l.startsWith("-dluka.nodiscord") || l.startsWith("-dluka.headless");
    }

    /**
     * The main class (or jar) and the game arguments, from {@code sun.java.command}. That property joins everything with
     * spaces, so a value with spaces in it (a folder) is put back together: the game's arguments are {@code --key value}
     * pairs and a value never starts with "--".
     */
    static List<String> mainAndArgs() {
        String line = System.getProperty("sun.java.command", "").trim();
        List<String> out = new ArrayList<>();
        String[] parts = line.split(" ");
        StringBuilder head = new StringBuilder();
        int i = 0;
        while (i < parts.length && !parts[i].startsWith("--")) {
            if (head.length() > 0) {
                head.append(' ');
            }
            head.append(parts[i++]);
        }
        String main = head.toString();
        if (main.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            out.add("-jar");
        }
        out.add(main);
        StringBuilder value = null;
        for (; i < parts.length; i++) {
            String p = parts[i];
            if (p.startsWith("--")) {
                if (value != null) {
                    out.add(value.toString());
                    value = null;
                }
                out.add(p);
            } else if (value == null) {
                value = new StringBuilder(p);
            } else {
                value.append(' ').append(p);
            }
        }
        if (value != null) {
            out.add(value.toString());
        }
        return out;
    }

    /** luka-hidden.exe from this jar, put in the render folder when missing or different. */
    private static File helper(File d) throws Exception {
        File target = new File(d, "luka-hidden.exe");
        byte[] bytes;
        try (InputStream in = BackgroundRender.class.getResourceAsStream("/subframe/luka-hidden.exe")) {
            if (in == null) {
                throw new IllegalStateException("luka-hidden.exe is missing from the jar");
            }
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) {
                buf.write(b, 0, n);
            }
            bytes = buf.toByteArray();
        }
        if (!target.isFile() || target.length() != bytes.length || !java.util.Arrays.equals(Files.readAllBytes(target.toPath()), bytes)) {
            File tmp = new File(d, "luka-hidden.exe.tmp");
            Files.write(tmp.toPath(), bytes);
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    /** Its own log file in the render folder, so the render game never writes over this game's logs/latest.log. */
    private static File logConfig(File d) throws Exception {
        File xml = new File(d, "log4j2.xml");
        String log = new File(d, "render-game.log").getAbsolutePath().replace("&", "&amp;").replace("\"", "&quot;");
        String text = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<Configuration status=\"WARN\">\n  <Appenders>\n"
                + "    <File name=\"F\" fileName=\"" + log + "\" append=\"false\">\n"
                + "      <PatternLayout pattern=\"[%d{HH:mm:ss}] [%t/%level]: %msg%n\"/>\n    </File>\n  </Appenders>\n"
                + "  <Loggers>\n    <Root level=\"info\"><AppenderRef ref=\"F\"/></Root>\n  </Loggers>\n</Configuration>\n";
        Files.write(xml.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return xml;
    }

    // ---- heartbeat ----

    private static boolean hooked;

    private static synchronized void startBeat() {
        if (!hooked) {
            hooked = true;
            // this game is closing: the render game stops after the job it is on (else it would wait for the heartbeat to age)
            Runtime.getRuntime().addShutdownHook(new Thread(BackgroundRender::stop, "luka-studio-stop"));
        }
        if (beat != null && beat.isAlive()) {
            return;
        }
        beat = new Thread(() -> {
            File alive = new File(dir(), "alive");
            while (true) {
                Process p = process;
                if (p == null || !isAlive(p)) {
                    break;
                }
                touch(alive);
                try {
                    Thread.sleep(BEAT_MS);
                } catch (InterruptedException e) {
                    break;
                }
            }
            Process p = process;
            if (p != null && !isAlive(p)) {
                SubFrameMod.LOG.info("[studio] the render game ended (code " + p.exitValue() + ")");
                process = null;
            }
        }, "luka-studio-heartbeat");
        beat.setDaemon(true);
        beat.start();
    }

    private static boolean isAlive(Process p) {
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    // ---- files ----

    static Properties read(File f) {
        Properties p = new Properties();
        if (f.isFile()) {
            try (InputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (Throwable ignored) {
                // being replaced right now: the next read gets it
            }
        }
        return p;
    }

    static void touch(File f) {
        try {
            if (!f.exists()) {
                f.getParentFile().mkdirs();
                f.createNewFile();
            }
            f.setLastModified(System.currentTimeMillis());
        } catch (Throwable ignored) {
            // the next beat tries again
        }
    }

    private static boolean hidden;

    /**
     * In the render game, on its first frame: takes its window off the screen where nothing else does (Windows gives it a
     * desktop of its own, the Vulkan renderer runs without a window). GLFW (1.8.9 Normal) hides it; LWJGL 2 (1.7.10
     * Normal) can only move it out of view.
     */
    static void hideOwnWindow() {
        if (hidden || windows()) {
            return;
        }
        hidden = true;
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("astatine")) {
            return;
        }
        try {
            Class<?> display = Class.forName("org.lwjgl.opengl.Display");
            try {
                long window = (Long) display.getMethod("getHandle").invoke(null);
                Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
                // a window nobody sees may never get its turn to be shown: do not wait for the screen
                glfw.getMethod("glfwSwapInterval", int.class).invoke(null, 0);
                glfw.getMethod("glfwHideWindow", long.class).invoke(null, window);
            } catch (ReflectiveOperationException oldLibrary) {
                display.getMethod("setVSyncEnabled", boolean.class).invoke(null, false);
                display.getMethod("setLocation", int.class, int.class).invoke(null, -20000, -20000);
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[server] could not hide the render game's window: " + t);
        }
    }

    /** In the render game: below normal priority, so the player's own game keeps the CPU first. */
    static void lowerOwnPriority() {
        try {
            String name = ManagementFactory.getRuntimeMXBean().getName();
            String pid = name.substring(0, name.indexOf('@'));
            if (!windows()) {
                new ProcessBuilder("renice", "-n", "10", "-p", String.valueOf(Integer.parseInt(pid)))
                        .redirectOutput(AudioTracks.NULL_FILE).redirectError(AudioTracks.NULL_FILE).start();
                return;
            }
            new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "(Get-Process -Id " + Integer.parseInt(pid) + ").PriorityClass='BelowNormal'").start();
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[server] could not lower the render game's priority: " + t);
        }
    }
}
