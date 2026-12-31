package dev.live;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;

/** Puts new builds of luka's mods into the running game. */
public final class Live implements PreLaunchEntrypoint {
    /** File name of a mod to the file it was started from, or to the one put in since. */
    static final Map<String, Path> RUNNING = new LinkedHashMap<>();
    /** What a mod's jar holds besides classes, as it is now. */
    static final Map<String, byte[]> FILES = new java.util.concurrent.ConcurrentHashMap<>();
    static Engine engine;
    /** Every mod's jar, by file name. */
    static final Map<String, Path> LOADED = new HashMap<>();
    /** How the files looked when the game started from them: a launcher may put others in their place meanwhile. */
    private static final Map<Path, String> STAMPS = new HashMap<>();
    static volatile boolean on;
    /** Whether this is a good moment, also for the work beside the game. */
    private static volatile boolean calm;
    static volatile Next next;
    private static boolean asking;
    private static int count;
    static final String SELF = "live-ornithe-0.1.0.jar";

    private static String version;

    /** The version that runs, also after an update. */
    static String version() {
        if (version == null) try {
            version = (String) Class.forName("dev.cbui.Cbui").getField("VERSION").get(null);
        } catch (ReflectiveOperationException | LinkageError without) {
            version = "0";
        }
        return version;
    }

    private static String stamp(Path p) throws IOException {
        return Files.size(p) + " " + Files.getLastModifiedTime(p).toMillis();
    }

    static void say(String text) {
        System.out.println("[live] " + text);
    }

    @Override public void onPreLaunch() {
        if (Boolean.getBoolean("dev.live.off")) return;
        long from = System.nanoTime();
        try {
            for (ModContainer m : FabricLoader.getInstance().getAllMods()) {
                if (m.getOrigin().getKind() != ModOrigin.Kind.PATH) continue;
                for (Path p : m.getOrigin().getPaths()) {
                    String name = p.getFileName().toString();
                    LOADED.put(name, p);
                    if (name.endsWith("-ornithe-0.1.0.jar")) RUNNING.put(name, p);
                }
            }
            Map<String, byte[]> classes = new LinkedHashMap<>();
            List<String> packages = new ArrayList<>();
            for (Map.Entry<String, Path> e : RUNNING.entrySet()) if (!e.getKey().equals(SELF)) {
                STAMPS.put(e.getValue(), stamp(e.getValue()));
                Map<String, byte[]> all = read(Files.readAllBytes(e.getValue()));
                classes.putAll(classes(all));
                packages.addAll(packages(all));
            }
            ClassLoader loader = FabricLauncherBase.getLauncher().getTargetClassLoader();
            Host host = new Host() {
                @Override public ClassLoader loader() { return loader; }

                @Override public byte[] bytes(String name) {
                    try (InputStream in = loader.getResourceAsStream(name + ".class")) {
                        return in == null ? null : in.readAllBytes();
                    } catch (IOException error) {
                        return null;
                    }
                }

                @Override public void add(Path jar) { FabricLauncherBase.getLauncher().addToClassPath(jar); }
            };
            Path folder = Paths.get(System.getProperty("java.io.tmpdir"), "luka-live");
            Grip.take(folder);
            Gate.warm();
            Thread t = new Thread(() -> tidy(folder), "luka live tidy");
            t.setDaemon(true);
            t.start();
            engine = new Engine(host, folder, classes, packages, new Mix(host));
            Grip.java.addTransformer(new Load(host, engine::ours), false);
            say("ready in " + (System.nanoTime() - from) / 1000000 + " ms, " + classes.size() + " classes");
        } catch (Throwable error) {
            engine = null;
            say("not available: " + error);
        }
    }

    /** Windows keeps the jars of a running game, so the next one takes away what games that have ended left here. */
    private static void tidy(Path folder) {
        java.util.regex.Pattern ours = java.util.regex.Pattern.compile("(?:(?:hand|live)-(\\d+)(?:-\\d+)?\\.jar|(\\d+)-\\d+)");
        try (java.util.stream.Stream<Path> all = Files.list(folder)) {
            for (Path p : (Iterable<Path>) all::iterator) {
                java.util.regex.Matcher m = ours.matcher(p.getFileName().toString());
                if (!m.matches() || ProcessHandle.of(Long.parseLong(m.group(1) == null ? m.group(2) : m.group(1))).isPresent()) continue;
                if (Files.isDirectory(p)) try (java.util.stream.Stream<Path> in = Files.list(p)) {
                    for (Path f : (Iterable<Path>) in::iterator) if (f.toString().endsWith("-ornithe-0.1.0.jar")) Files.deleteIfExists(f);
                }
                Files.deleteIfExists(p);
            }
        } catch (IOException | RuntimeException later) {
            say("old files stay: " + later);
        }
    }

    static Map<String, byte[]> read(byte[] jar) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) if (!e.isDirectory()) out.put(e.getName(), z.readAllBytes());
        }
        return out;
    }

    private static Map<String, byte[]> classes(Map<String, byte[]> jar) {
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : jar.entrySet()) if (e.getKey().endsWith(".class") && !e.getKey().startsWith("META-INF/"))
            out.put(e.getKey().substring(0, e.getKey().length() - 6), e.getValue());
        return out;
    }

    private static List<String> packages(Map<String, byte[]> jar) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, byte[]> e : jar.entrySet()) if (e.getKey().endsWith(".mixins.json")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(new String(e.getValue(), java.nio.charset.StandardCharsets.UTF_8));
            if (m.find()) out.add(m.group(1).replace('.', '/') + "/");
        }
        return out;
    }

    /** A build that is checked and waits for a quiet moment. */
    static final class Next {
        String version;
        Engine.Plan plan;
        final Map<String, Path> jars = new HashMap<>();
        final Map<String, byte[]> files = new HashMap<>();
        /** Whether a part of it has to wait for the next start. */
        boolean rest;
        /** Whether anything of it goes in now. */
        boolean any;

        void drop() { if (plan != null && plan.gate != null) plan.gate.drop(); }
    }

    /**
     * Not on the game's thread.
     *
     * @param jars by file name; the others stay
     * @param waiting packages of jars that are only read at the start and changed as well
     */
    static Next prepare(String version, Map<String, byte[]> jars, java.util.Set<String> waiting) throws Exception {
        Next next = new Next();
        next.version = version;
        Map<String, byte[]> classes = new LinkedHashMap<>(), files = new HashMap<>();
        for (Map.Entry<String, Path> e : RUNNING.entrySet()) if (!e.getKey().equals(SELF)) {
            byte[] jar = jars.get(e.getKey());
            String stamp = STAMPS.get(e.getValue());
            if (stamp != null && !stamp.equals(stamp(e.getValue()))) throw new Remake.Cannot(e.getKey() + " is another file now");
            Map<String, byte[]> was = read(Files.readAllBytes(e.getValue())), all = jar == null ? was : read(jar);
            if (jar != null) next.rest |= Starts.differ(e.getKey(), was, all);
            classes.putAll(classes(all));
            files.putAll(all);
            for (Map.Entry<String, byte[]> f : all.entrySet())
                if (!f.getKey().endsWith(".class") && !f.getKey().startsWith("META-INF/") && !java.util.Arrays.equals(f.getValue(), was.get(f.getKey()))) next.files.put(f.getKey(), f.getValue());
        }
        Path folder = Paths.get(System.getProperty("java.io.tmpdir"), "luka-live").resolve(ProcessHandle.current().pid() + "-" + ++count);
        for (Map.Entry<String, byte[]> e : jars.entrySet()) {
            Path p = Files.createDirectories(folder).resolve(e.getKey());
            Files.write(p, e.getValue());
            p.toFile().deleteOnExit();
            next.jars.put(e.getKey(), p);
        }
        next.plan = engine.prepare(classes, files, waiting);
        next.any = !next.plan.changed.isEmpty() || !next.files.isEmpty();
        return next;
    }

    /** From the watcher: gets a new build ready. */
    static void arrived(String version, Map<String, byte[]> jars, java.util.Set<String> waiting, boolean rest) {
        try {
            while (!calm) Thread.sleep(250); // making it ready takes a few seconds of one processor core
            long from = System.nanoTime();
            Next n = prepare(version, jars, waiting);
            n.rest |= rest;
            say(version + " is ready after " + (System.nanoTime() - from) / 1000000 + " ms: " + n.plan.changed.size() + " classes" + (n.rest ? ", the rest with the next start" : ""));
            next = n;
        } catch (Throwable error) {
            if (!(error instanceof Remake.Cannot)) say(trace(error));
            later(version, String.valueOf(error.getMessage() == null ? error : error.getMessage()));
        }
    }

    /** This one has to wait for the next start. */
    static void later(String version, String why) {
        say(version + " needs a restart: " + why);
        if (once(version)) notice("Version " + version + " is out. This one needs a restart.");
    }

    private static String told;

    /** Whether it has not been said for this version that a restart is needed. */
    private static synchronized boolean once(String version) {
        if (version.equals(told)) return false;
        told = version;
        return true;
    }

    private static void notice(String text) {
        cbui("notice", new Class<?>[] {String.class}, text);
    }

    /**
     * On the game's thread, every tick.
     *
     * @param wanted whether the player wants this
     * @param quiet whether this is a good moment
     */
    public static void tick(boolean wanted, boolean quiet) {
        if (engine == null) return;
        on = wanted;
        calm = quiet;
        if (!asking) {
            asking = true;
            Poll.start();
        }
        Next n = next;
        if (n == null) return;
        if (!wanted) { // asked for again when it is switched on
            next = null;
            n.drop();
            Poll.again();
            return;
        }
        if (!quiet) return;
        try {
            put(n);
            if (n.any) notice("Updated to " + n.version + " while you play." + (n.rest && once(n.version) ? " The rest comes with the next start." : ""));
        } catch (Throwable error) {
            say(trace(error));
            later(n.version, error.toString());
        } finally {
            next = null;
        }
    }

    static void put(Next n) throws Throwable {
        long from = System.nanoTime();
        engine.commit(n.plan);
        long then = System.nanoTime();
        RUNNING.putAll(n.jars);
        version = n.version;
        FILES.putAll(n.files);
        cbui("swapped", new Class<?>[] {java.util.Set.class, java.util.Set.class, Map.class}, n.plan.result.remade, n.plan.changed, n.files);
        say(n.version + " is in: " + n.plan.classes.size() + " classes in " + (then - from) / 1000 + " us, the menu in " + (System.nanoTime() - then) / 1000 + " us");
    }

    private static void cbui(String name, Class<?>[] types, Object... values) {
        try {
            Class.forName("dev.cbui.feature.teambase.LiveUpdates").getMethod(name, types).invoke(null, values);
        } catch (Throwable without) {
            say(name + ": " + (without.getCause() == null ? without : without.getCause()));
        }
    }

    /** A file of a jar, for code that asks a class for it: the newest one. */
    public static InputStream open(Class<?> from, String name) {
        String path = name.startsWith("/") ? name.substring(1) : from.getPackageName().replace('.', '/') + "/" + name;
        byte[] data = FILES.get(path);
        return data == null ? from.getResourceAsStream(name) : new java.io.ByteArrayInputStream(data);
    }

    /** For tests: gets the jars of a folder ready. */
    public static String put(String folder) {
        try {
            Map<String, byte[]> jars = new HashMap<>();
            for (String n : RUNNING.keySet()) if (Files.exists(Paths.get(folder, n))) jars.put(n, Files.readAllBytes(Paths.get(folder, n)));
            Next n = prepare(Paths.get(folder).getFileName().toString(), jars, new java.util.HashSet<>());
            next = n;
            return "ready: " + n.plan.changed.size() + " classes, remade " + next.plan.result.remade.size() + ", game " + next.plan.game + ", files " + next.files.keySet();
        } catch (Throwable error) {
            say(trace(error));
            return "failed: " + error;
        }
    }

    private static String trace(Throwable error) {
        java.io.StringWriter s = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(s));
        return s.toString();
    }
}
