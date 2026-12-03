package dev.luka.module.info;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import java.io.File;
import java.io.PrintWriter;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/**
 * 1.8.9's FPS profiler for 26.3: while it runs, a background thread samples the game thread's stack every 4 ms and every
 * frame's time is kept; stopping writes config/luka-profile-DATE.txt (frame times, garbage collection, where the game thread
 * spends its time, which mod is on the stack, a 10-second timeline, what is around you). 1.8.9's OpenGL GPU timers and its
 * nvidia-smi readout are left out (26.x renders through Vulkan or OpenGL behind its own layer; no outside programs are run).
 */
public final class FpsProfiler {
    private static final int INTERVAL_MS = 4;
    private static final int STACK_DEPTH = 96;
    private static final String[] PLAIN = {"java.", "javax.", "sun.", "jdk.", "net.minecraft.", "com.mojang.", "org.lwjgl.",
        "org.spongepowered.", "net.fabricmc.", "com.google.", "io.netty.", "org.apache.", "org.objectweb.", "it.unimi.", "org.joml.",
        "com.sun.", "org.slf4j.", "com.ibm.icu."};

    private static volatile boolean running;
    private static Thread sampler, target;
    private static long startNanos, lastFrame;
    private static long gcCountStart, gcMsStart;
    private static final List<Long> frames = new ArrayList<>(), frameStamps = new ArrayList<>(), sampleStamps = new ArrayList<>();
    private static final List<StackTraceElement[]> samples = new ArrayList<>();

    private FpsProfiler() { }

    public static boolean running() { return running; }

    public static void toggle() {
        if (running) stop();
        else start();
    }

    /** Every frame (MinecraftMixin, start of runTick): one comparison while the profiler is off. */
    public static void frame() {
        if (!running) return;
        long now = System.nanoTime();
        if (lastFrame != 0) synchronized (samples) {
            frames.add(now - lastFrame);
            frameStamps.add(now);
        }
        lastFrame = now;
    }

    /** A small red line at the top while a profile is being recorded. */
    public static void indicator(GuiGraphics g, Minecraft mc, boolean show) {
        if (!running || !show) return;
        String text = "PROFILING " + (System.nanoTime() - startNanos) / 1_000_000_000L + "s - press the key again to save";
        int w = mc.getWindow().getGuiScaledWidth();
        g.drawString(mc.font, dev.luka.gui.Txt.seq(text), (w - mc.font.width(dev.luka.gui.Txt.seq(text))) / 2, 4, 0xFFFF4D6D, true);
    }

    private static void start() {
        synchronized (samples) {
            samples.clear();
            sampleStamps.clear();
            frames.clear();
            frameStamps.clear();
        }
        target = Thread.currentThread();
        startNanos = System.nanoTime();
        lastFrame = 0;
        long[] gc = gc();
        gcCountStart = gc[0];
        gcMsStart = gc[1];
        running = true;
        sampler = new Thread(() -> {
            while (running) {
                try {
                    StackTraceElement[] stack = target.getStackTrace();
                    if (stack.length > 0) {
                        if (stack.length > STACK_DEPTH) stack = Arrays.copyOf(stack, STACK_DEPTH);
                        synchronized (samples) {
                            samples.add(stack);
                            sampleStamps.add(System.nanoTime());
                        }
                    }
                    Thread.sleep(INTERVAL_MS);
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable ignored) {
                    // keep sampling
                }
            }
        }, "luka-profiler");
        sampler.setDaemon(true);
        sampler.start();
        say("Profiler ON - play normally, press the key again to stop and save the report.");
    }

    private static void stop() {
        running = false;
        if (sampler != null) sampler.interrupt();
        long seconds = Math.max(1, (System.nanoTime() - startNanos) / 1_000_000_000L);
        List<StackTraceElement[]> taken;
        List<Long> times, frameAt, sampleAt;
        synchronized (samples) {
            taken = new ArrayList<>(samples);
            times = new ArrayList<>(frames);
            frameAt = new ArrayList<>(frameStamps);
            sampleAt = new ArrayList<>(sampleStamps);
        }
        long[] gc = gc();
        try {
            Minecraft mc = Minecraft.getInstance();
            File out = new File(mc.gameDirectory, "config/luka-profile-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".txt");
            out.getParentFile().mkdirs();
            try (PrintWriter w = new PrintWriter(out, "UTF-8")) {
                header(w, mc);
                write(w, taken, times, seconds, gc[0] - gcCountStart, gc[1] - gcMsStart);
                timeline(w, taken, sampleAt, times, frameAt);
                around(w, mc);
            }
            say("Profiler saved: config/" + out.getName());
        } catch (Throwable error) {
            Luka.report("profiler report", error);
            say("Profiler could not write the report: " + error);
        }
    }

    private static void say(String text) {
        try {
            Minecraft.getInstance().gui.getChat().addMessage(Component.literal("[luka] " + text));
        } catch (Throwable ignored) {
            // no chat yet
        }
    }

    private static long[] gc() {
        long count = 0, ms = 0;
        for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (b.getCollectionCount() > 0) count += b.getCollectionCount();
            if (b.getCollectionTime() > 0) ms += b.getCollectionTime();
        }
        return new long[]{count, ms};
    }

    private static void header(PrintWriter w, Minecraft mc) {
        w.println("== SETTINGS ==");
        try {
            w.println("luka " + Luka.VERSION + " for Minecraft 1.21.11, java " + System.getProperty("java.version") + ", "
                    + Runtime.getRuntime().availableProcessors() + " CPU threads, heap " + Runtime.getRuntime().maxMemory() / 1048576 + " MB");
            boolean sodium = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
            w.println("window " + mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight() + ", GUI " + mc.getWindow().getGuiScaledWidth() + "x"
                    + mc.getWindow().getGuiScaledHeight() + ", render distance " + mc.options.renderDistance().get() + ", max fps "
                    + mc.options.framerateLimit().get() + ", Sodium " + (sodium ? "yes" : "no"));
            StringBuilder on = new StringBuilder();
            int n = 0;
            for (Module m : Modules.all()) if (m.switchedOn()) { on.append(n++ == 0 ? "" : ", ").append(m.name()); }
            w.println("luka modules on (" + n + "): " + on);
            StringBuilder mods = new StringBuilder();
            for (net.fabricmc.loader.api.ModContainer c : net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods()) {
                String id = c.getMetadata().getId();
                if (id.equals("java") || id.equals("minecraft") || id.startsWith("fabric") || id.equals("mixinextras")) continue;
                mods.append(mods.length() == 0 ? "" : ", ").append(id).append(' ').append(c.getMetadata().getVersion().getFriendlyString());
            }
            w.println("mods: " + mods);
        } catch (Throwable t) {
            w.println("(could not read the settings: " + t + ")");
        }
        w.println();
    }

    private static void write(PrintWriter w, List<StackTraceElement[]> taken, List<Long> times, long seconds, long gcCount, long gcMs) {
        int n = taken.size();
        w.println("luka FPS profile - " + seconds + " s, " + n + " stack samples every " + INTERVAL_MS + " ms, " + times.size() + " frames");
        w.println("garbage collection during the run: " + gcCount + " runs, " + gcMs + " ms total (" + (gcMs * 100 / (seconds * 1000)) + "% of the time)");
        w.println();
        if (!times.isEmpty()) {
            long[] sorted = new long[times.size()];
            long total = 0;
            for (int i = 0; i < sorted.length; i++) {
                sorted[i] = times.get(i);
                total += sorted[i];
            }
            Arrays.sort(sorted);
            double avg = total / (double) sorted.length / 1e6;
            w.printf(Locale.ROOT, "frame time: avg %.2f ms (%.0f fps), median %.2f ms, 1%% low %.0f fps, worst %.1f ms%n", avg, 1000 / avg,
                    sorted[sorted.length / 2] / 1e6, 1e9 / sorted[(int) Math.min(sorted.length - 1, sorted.length * 0.99)], sorted[sorted.length - 1] / 1e6);
            int over25 = 0, over50 = 0;
            for (long t : sorted) {
                if (t > 25_000_000L) over25++;
                if (t > 50_000_000L) over50++;
            }
            w.println("frames over 25 ms: " + over25 + ", over 50 ms: " + over50);
            w.println();
        }
        if (n == 0) {
            w.println("no samples were taken");
            return;
        }
        Map<String, Integer> leaf = new HashMap<>(), owner = new HashMap<>(), inclusive = new HashMap<>();
        for (StackTraceElement[] stack : taken) {
            leaf.merge(describe(stack[0]), 1, Integer::sum);
            owner.merge(owner(stack, "vanilla / JDK / libraries"), 1, Integer::sum);
            Set<String> seen = new HashSet<>();
            for (StackTraceElement e : stack) {
                String key = describe(e);
                if (seen.add(key)) inclusive.merge(key, 1, Integer::sum);
            }
        }
        section(w, "WHERE THE GAME THREAD IS RIGHT NOW (self time, top of the stack)", leaf, n, 25);
        section(w, "WHICH MOD IS ON THE STACK (the first non-vanilla code from the top; luka's hooks in game classes count as luka)", owner, n, 20);
        section(w, "WHAT IS RUNNING (inclusive: the method is anywhere on the stack, so parents add up past 100%)", inclusive, n, 45);
        w.println("Reading it: a big share waiting in org.lwjgl / com.mojang.blaze3d / Window.updateDisplay means the GPU or vsync is the limit;");
        w.println("a mod with a large share is that mod costing frame time. The thread is sampled at JVM safepoints, so treat small differences as noise.");
        w.println();
    }

    /** The first mod code from the top of the stack: a non-vanilla package, or a luka mixin handler inside a game class. */
    private static String owner(StackTraceElement[] stack, String none) {
        for (StackTraceElement e : stack) {
            if (e.getMethodName().contains("$luka$")) return "dev.luka (hooks in game classes)";
            String pkg = modPackage(e.getClassName());
            if (pkg != null) return pkg;
        }
        return none;
    }

    /** First three package segments for a class that is not vanilla, the JDK or a core library; null otherwise. */
    private static String modPackage(String className) {
        for (String p : PLAIN) if (className.startsWith(p)) return null;
        String[] parts = className.split("\\.");
        if (parts.length < 2) return null;
        return String.join(".", Arrays.copyOf(parts, Math.min(3, parts.length - 1)));
    }

    private static String describe(StackTraceElement e) {
        String c = e.getClassName();
        return c.substring(c.lastIndexOf('.') + 1) + "." + e.getMethodName() + "  (" + c.substring(0, Math.max(0, c.lastIndexOf('.'))) + ")";
    }

    private static void section(PrintWriter w, String title, Map<String, Integer> counts, int total, int limit) {
        w.println("== " + title + " ==");
        List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        for (int i = 0; i < Math.min(limit, list.size()); i++)
            w.printf(Locale.ROOT, "%6.1f%%  %s%n", 100.0 * list.get(i).getValue() / total, list.get(i).getKey());
        w.println();
    }

    private static String top(Map<String, Integer> counts, int total, int limit) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(limit, list.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i).getKey()).append(' ').append(Math.round(100.0 * list.get(i).getValue() / total)).append('%');
        }
        return sb.toString();
    }

    /** Frame rate and the busiest methods and mods for every 10 seconds, to see when and why it dropped. */
    private static void timeline(PrintWriter w, List<StackTraceElement[]> taken, List<Long> sampleAt, List<Long> frames, List<Long> frameAt) {
        long length = 10_000_000_000L;
        int segments = (int) Math.max(1, ((System.nanoTime() - startNanos) + length - 1) / length);
        w.println("== TIMELINE (10 second slices) ==");
        for (int seg = 0; seg < segments; seg++) {
            long from = startNanos + seg * length, to = from + length;
            long total = 0, worst = 0;
            int count = 0;
            for (int i = 0; i < frameAt.size(); i++) {
                long at = frameAt.get(i);
                if (at < from || at >= to) continue;
                long d = frames.get(i);
                total += d;
                worst = Math.max(worst, d);
                count++;
            }
            Map<String, Integer> leaf = new HashMap<>(), owner = new HashMap<>();
            int n = 0;
            for (int i = 0; i < taken.size(); i++) {
                long at = sampleAt.get(i);
                if (at < from || at >= to) continue;
                n++;
                leaf.merge(describe(taken.get(i)[0]), 1, Integer::sum);
                owner.merge(owner(taken.get(i), "vanilla"), 1, Integer::sum);
            }
            w.printf(Locale.ROOT, "%3d-%3d s: %5.0f fps avg, worst frame %5.1f ms | busiest: %s | mods: %s%n", seg * 10, seg * 10 + 10,
                    count == 0 ? 0 : count * 1e9 / Math.max(1, total), worst / 1e6, n == 0 ? "-" : top(leaf, n, 3), n == 0 ? "-" : top(owner, n, 3));
        }
        w.println();
    }

    /** What is around the player when the profile stops: entities by type, so a lag spot can be read off. */
    private static void around(PrintWriter w, Minecraft mc) {
        try {
            if (mc.level == null || mc.player == null) return;
            w.println("== WHAT IS AROUND YOU (when you stopped) ==");
            Map<String, Integer> entities = new HashMap<>();
            int total = 0;
            for (Entity e : mc.level.entitiesForRendering()) {
                entities.merge(e.getType().toShortString(), 1, Integer::sum);
                total++;
            }
            w.println("entities (" + total + "): " + top(entities, Math.max(1, total), 10));
            w.println("position: " + mc.player.blockPosition().toShortString() + " in " + mc.level.dimension().identifier());
            w.println();
        } catch (Throwable error) {
            w.println("(could not read the surroundings: " + error + ")");
        }
    }
}
