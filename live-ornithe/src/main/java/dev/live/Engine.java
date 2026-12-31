package dev.live;

import java.io.OutputStream;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Knows what runs, and puts a new build in its place. */
final class Engine {
    /** The game's classes with the mixins of a build. */
    interface Mixer {
        /** What a class of a mixin package changes, by names with slashes; empty when it is no mixin. */
        Set<String> targets(byte[] mixin);

        Map<String, byte[]> mix(Set<String> targets, Map<String, byte[]> files) throws Exception;
    }

    static final class Plan {
        Remake.Result result;
        Names names;
        Map<String, byte[]> now, mixins;
        Set<String> game;
        Map<String, String> homes, renamed;
        Map<String, List<org.objectweb.asm.tree.MethodNode>> lambdas;
        final Map<String, Class<?>> classes = new LinkedHashMap<>();
        Gate gate;
        Map<String, java.lang.reflect.Method> methods;
        Map<String, java.lang.reflect.Field> statics;
        final Map<String, java.lang.reflect.Method> calls = new HashMap<>();
        final Map<String, java.lang.invoke.MethodHandle> runs = new HashMap<>();
        /** What the last swap took, in microseconds. */
        long took;
        /** Classes that run other code after this. */
        final Set<String> changed = new HashSet<>();
    }

    private final Host host;
    private final Path folder;
    private final Mixer mixer;
    private final List<String> mixinPackages;
    private final Map<String, byte[]> base = new java.util.concurrent.ConcurrentHashMap<>(), firstMixins = new HashMap<>();
    private Map<String, byte[]> was;
    private Names names;
    private final Set<String> touched = new HashSet<>(), touchedGame = new HashSet<>(), made = new HashSet<>();
    private final Map<String, Integer> ids = new HashMap<>();
    private Map<String, String> homes = new HashMap<>();
    private Map<String, List<org.objectweb.asm.tree.MethodNode>> lambdas = new HashMap<>();
    /** The newest class with added code, by the class it belongs to. */
    private final Map<String, String> beside = new HashMap<>();
    private final Map<String, byte[]> added = new HashMap<>();
    /** Fields that got another name since what they held did not fit any more. */
    private Map<String, String> renamed = new HashMap<>();
    private int gen;

    /** @param classes luka's classes as they are when the game starts */
    Engine(Host host, Path folder, Map<String, byte[]> classes, List<String> mixinPackages, Mixer mixer) {
        this.host = host;
        this.folder = folder;
        this.mixer = mixer;
        this.mixinPackages = mixinPackages;
        for (Map.Entry<String, byte[]> e : classes.entrySet()) (mixin(e.getKey(), e.getValue()) ? firstMixins : base).put(e.getKey(), e.getValue());
        was = new LinkedHashMap<>(base);
        if (mixer != null) for (byte[] m : classes.values()) for (String t : mixer.targets(m)) if (!classes.containsKey(t)) Load.MORE.add(t);
    }

    boolean ours(String name) {
        return base.containsKey(name) || firstMixins.containsKey(name);
    }

    /** Interfaces in mixin packages are ordinary classes for everybody who uses them. */
    private boolean mixin(String name, byte[] code) {
        if (!inPackage(name)) return false;
        return (new org.objectweb.asm.ClassReader(code).getAccess() & org.objectweb.asm.Opcodes.ACC_INTERFACE) == 0;
    }

    private boolean inPackage(String name) {
        for (String p : mixinPackages) if (name.startsWith(p)) return true;
        return false;
    }

    /** Works everything out and checks it; nothing running changes yet. */
    Plan prepare(Map<String, byte[]> build, Map<String, byte[]> files, Set<String> waiting) throws Exception {
        gen++;
        Map<String, byte[]> code = new LinkedHashMap<>(), mixins = new HashMap<>();
        for (Map.Entry<String, byte[]> e : build.entrySet()) (mixin(e.getKey(), e.getValue()) ? mixins : code).put(e.getKey(), e.getValue());
        Map<String, String> given = new HashMap<>();
        Set<String> faces = new HashSet<>();
        for (String n : code.keySet()) if (inPackage(n)) {
            if (base.containsKey(n)) faces.add(n);
            else if (names == null || !names.to.containsKey(n)) given.put(n, "dev/live/g" + gen + "/face/" + n.substring(n.lastIndexOf('/') + 1));
        }
        Set<String> again = new LinkedHashSet<>();
        for (int round = 0; round < 40; round++) {
            Names names = new Names(gen, code, was, base, this.names, again, given);
            Map<String, byte[]> own = names.apply(code), now = Lists.apply(renamed, own, new World(host, own));
            Lists lists = new Lists(gen, was, now, renamed);
            if (!lists.changed.isEmpty()) now = Lists.apply(lists.renamed, own, new World(host, own));
            Set<String> game = new HashSet<>(touchedGame);
            Set<String> all = new HashSet<>(mixins.keySet());
            all.addAll(firstMixins.keySet());
            for (String n : code.keySet()) if (inPackage(n)) all.add(n);
            for (String n : base.keySet()) if (inPackage(n)) all.add(n);
            for (String n : all) {
                byte[] a = firstMixins.getOrDefault(n, base.get(n)), b = mixins.getOrDefault(n, code.get(n));
                if (a != null && b != null && java.util.Arrays.equals(Text.plain(a), Text.plain(names.one(b))) && !lists.mentioned(b)) continue;
                if (a != null) game.addAll(mixer.targets(a));
                if (b != null) game.addAll(mixer.targets(b));
            }
            Map<String, byte[]> mixed = new LinkedHashMap<>();
            if (!game.isEmpty()) for (Map.Entry<String, byte[]> e : mixer.mix(game, files).entrySet()) mixed.put(e.getKey(), names.one(e.getValue()));
            // the unnamed classes of mixins come out of the mixing
            for (String n : new ArrayList<>(mixed.keySet())) if (!game.contains(n)) now.put(n, mixed.remove(n));
            if (!lists.changed.isEmpty()) lists.scan(gen, mixed, mixed.keySet());
            if (!lists.renamed.isEmpty() && !mixed.isEmpty()) {
                Map<String, byte[]> all2 = new HashMap<>(now);
                all2.putAll(mixed);
                mixed = Lists.apply(lists.renamed, mixed, new World(host, all2));
            }
            Plan p = new Plan();
            p.renamed = lists.renamed;
            try {
                Remake r = new Remake(host, gen, base, was, now, mixed, this::loaded, touched, faces, ids, homes, lambdas, made, lists.changed, lists.holders);
                p.result = r.run();
                p.homes = r.homes;
                p.lambdas = r.newLambdas;
            } catch (Remake.Again e) {
                Live.say(e.name + " " + e.getMessage() + ": comes in as a new class");
                String self = e.name;
                for (Map.Entry<String, String> t : names.to.entrySet()) if (t.getValue().equals(e.name)) self = t.getKey();
                if (!again.add(self)) throw new Remake.Cannot(e.name + " " + e.getMessage());
                continue;
            }
            p.names = names;
            p.now = now;
            p.game = game;
            for (Map.Entry<String, byte[]> e : now.entrySet()) {
                byte[] o = was.get(e.getKey());
                if (o == null || !java.util.Arrays.equals(o, e.getValue()) && !java.util.Arrays.equals(Text.plain(o), Text.plain(e.getValue()))) p.changed.add(e.getKey());
            }
            Links.check(host, was, now, mixed, p.changed, waiting);
            forward(p);
            check(p);
            return p;
        }
        throw new Remake.Cannot("too many classes change their kind");
    }

    /** Whoever still has something of the last update (a listener, a method found by name) gets to the new code from there. */
    private void forward(Plan p) {
        for (Map.Entry<String, String> e : beside.entrySet()) {
            String to = "dev/live/g" + gen + "/" + e.getKey();
            byte[] next = p.result.added.get(to);
            if (next == null) continue;
            Set<String> has = new HashSet<>();
            for (org.objectweb.asm.tree.MethodNode m : Text.node(next).methods) has.add(m.name + m.desc);
            org.objectweb.asm.tree.ClassNode old = Text.node(added.get(e.getValue()));
            for (org.objectweb.asm.tree.MethodNode m : old.methods) if (has.contains(m.name + m.desc)) {
                m.tryCatchBlocks.clear();
                m.localVariables = null;
                m.visibleLocalVariableAnnotations = m.invisibleLocalVariableAnnotations = null;
                m.instructions.clear();
                Remake.load(m.instructions, m.desc, 0);
                m.instructions.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC, to, m.name, m.desc, false));
                m.instructions.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Type.getReturnType(m.desc).getOpcode(org.objectweb.asm.Opcodes.IRETURN)));
            }
            org.objectweb.asm.ClassWriter w = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
            old.accept(w);
            p.result.replaced.put(e.getValue(), w.toByteArray());
        }
    }

    /** What can be found by name now. */
    private void mirror(Plan p) throws Exception {
        Map<String, java.lang.reflect.Method> methods = new HashMap<>();
        String prefix = "dev/live/g" + gen + "/";
        for (String side : p.result.added.keySet()) if (side.startsWith(prefix) && !side.endsWith("$start"))
            for (java.lang.reflect.Method m : declared(side)) {
                String of = side.substring(prefix.length()), name = m.getName(), desc = org.objectweb.asm.Type.getMethodDescriptor(m), self = "(L" + of + ";";
                boolean still = name.endsWith("$s"), body = name.endsWith("$body");
                if (!still && !desc.startsWith(self)) continue;
                String key = of + "." + (still ? name.substring(0, name.length() - 2) : body ? name.substring(0, name.length() - 5) : name)
                        + "(" + desc.substring(still ? 1 : self.length(), desc.indexOf(')'));
                if (body) methods.putIfAbsent(key, m); else methods.put(key, m);
            }
        Map<String, java.lang.reflect.Field> statics = new HashMap<>();
        for (Map.Entry<String, String> e : p.homes.entrySet()) {
            String key = e.getKey().substring(0, e.getKey().indexOf(':'));
            statics.put(key, Class.forName(e.getValue().replace('/', '.'), false, host.loader()).getField(key.substring(key.lastIndexOf('.') + 1)));
        }
        p.methods = methods;
        p.statics = statics;
    }

    /** The methods of an added class; none when it is made for a mod that is not there. */
    private java.lang.reflect.Method[] declared(String name) throws ClassNotFoundException {
        try {
            return Class.forName(name.replace('/', '.'), false, host.loader()).getDeclaredMethods();
        } catch (NoClassDefFoundError absent) {
            String what = String.valueOf(absent.getMessage()).replace('.', '/');
            if (what.startsWith("dev/live/") || base.containsKey(what) || host.bytes(what) != null) throw absent;
            return new java.lang.reflect.Method[0];
        }
    }

    /** Loads everything new, which makes Java check it. */
    private void check(Plan p) throws Exception {
        Path jar = folder.resolve("live-" + ProcessHandle.current().pid() + "-" + gen + ".jar");
        Files.createDirectories(folder);
        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : p.result.added.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey() + ".class"));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        jar.toFile().deleteOnExit();
        for (String n : p.now.keySet()) if (!base.containsKey(n)) base.put(n, p.now.get(n));
        host.add(jar);
        for (String n : p.result.added.keySet()) declared(n);
        for (String n : p.result.replaced.keySet()) {
            try {
                Class<?> c = Class.forName(n.replace('/', '.'), false, host.loader());
                c.getDeclaredMethods();
                p.classes.put(n, c);
            } catch (LinkageError | ClassNotFoundException absent) {
                // made for a mod that is not there
            }
        }
        p.changed.addAll(p.game);
        java.lang.invoke.MethodHandle none = Grip.root().findStatic(Engine.class, "nothing", java.lang.invoke.MethodType.methodType(void.class));
        try { none.invokeExact(); } catch (Throwable never) { throw new AssertionError(never); } // the first call of its kind takes long
        for (Remake.Start s : p.result.starts) for (String m : new String[] {s.whole, s.some}) if (m != null) p.runs.put(s.in + "." + m, Grip.root().unreflect(method(s.in, m, false)));
        String side = "dev/live/g" + gen + "/";
        for (Map.Entry<String, byte[]> e : p.result.added.entrySet()) if (e.getKey().startsWith(side) && Text.node(e.getValue()).methods.stream().noneMatch(m -> m.name.equals("<clinit>"))) {
            try {
                Class.forName(e.getKey().replace('/', '.'), true, host.loader());
            } catch (LinkageError absent) {
                // as above
            }
        }
        for (Remake.Field f : p.result.fields) if (!f.still && f.method != null) p.calls.put(f.in + "." + f.method, method(f.in, f.method, false));
        mirror(p);
        List<ClassDefinition> all = new ArrayList<>();
        for (Map.Entry<String, Class<?>> e : p.classes.entrySet()) all.add(new ClassDefinition(e.getValue(), p.result.replaced.get(e.getKey())));
        p.gate = new Gate(all);
    }

    /** Puts it in. On the game's thread, between two frames. */
    void commit(Plan p) throws Throwable {
        long from = System.nanoTime();
        for (Remake.Field f : p.result.fields) {
            if (f.still) {
                if (f.zero != null) Class.forName(f.in.replace('/', '.'), true, host.loader()).getField(f.method).set(null, f.zero);
            } else {
                Store.ZERO[f.id] = f.zero;
                Store.INIT[f.id] = f.method == null ? null : p.calls.get(f.in + "." + f.method);
            }
        }
        p.gate.open();
        long swapped = System.nanoTime(), then;
        for (Map.Entry<String, byte[]> e : p.result.replaced.entrySet()) if (!p.classes.containsKey(e.getKey())) Load.NEXT.put(e.getKey(), e.getValue());
        for (Remake.Field f : p.result.fields) if (f.still) made.add(f.key);
        names = p.names;
        was = p.now;
        homes = p.homes;
        renamed = p.renamed;
        lambdas = p.lambdas;
        String prefix = "dev/live/g" + gen + "/";
        for (Map.Entry<String, byte[]> e : p.result.added.entrySet()) if (e.getKey().startsWith(prefix) && !e.getKey().endsWith("$start")) {
            beside.put(e.getKey().substring(prefix.length()), e.getKey());
            added.put(e.getKey(), e.getValue());
        }
        Mirror.set(p.methods, p.statics);
        for (String n : p.result.replaced.keySet()) (Load.game(n) && !base.containsKey(n) ? touchedGame : touched).add(n);
        touchedGame.addAll(p.game);
        for (Remake.Field f : p.result.values) {
            Class<?> in = Class.forName(f.in.replace('/', '.'), false, host.loader());
            if (!Grip.started(in)) continue;
            java.lang.reflect.Field to = in.getDeclaredField(f.method);
            to.setAccessible(true);
            if (!to.getType().isPrimitive()) Grip.still(to, f.zero);
            else if (!java.lang.reflect.Modifier.isFinal(to.getModifiers())) to.set(null, f.zero);
        }
        then = System.nanoTime();
        Map<String, Remake.Start> starts = new LinkedHashMap<>();
        for (Remake.Start s : p.result.starts) starts.put(s.of, s);
        Set<String> done = new HashSet<>();
        for (Remake.Start s : p.result.starts) start(p, s, starts, done);
        p.took = (System.nanoTime() - from) / 1000;
        Live.say("swap " + (swapped - from) / 1000 + " us, first values " + (then - swapped) / 1000 + " + " + (System.nanoTime() - then) / 1000 + " us");
    }

    private void start(Plan p, Remake.Start s, Map<String, Remake.Start> all, Set<String> done) throws Throwable {
        if (!done.add(s.of)) return;
        for (String u : s.uses) if (all.containsKey(u)) start(p, all.get(u), all, done);
        Class<?> of = Class.forName(s.of.replace('/', '.'), false, host.loader());
        boolean ran = Grip.started(of);
        if (!ran && s.own) return;
        try {
            Enums.Change list = ran && s.list ? new Enums.Change(of) : null;
            long from = System.nanoTime();
            p.runs.get(s.in + "." + (ran ? s.some : s.whole)).invokeExact();
            long took = (System.nanoTime() - from) / 1000;
            if (took > 3000) Live.say(s.of + " started in " + took + " us");
            if (list != null) list.finish(host.loader());
        } catch (Throwable error) {
            Live.say("the start of " + s.of + ": " + error);
        }
    }

    static void nothing() { }

    private java.lang.reflect.Method method(String in, String name, boolean init) throws Exception {
        for (java.lang.reflect.Method m : Class.forName(in.replace('/', '.'), init, host.loader()).getDeclaredMethods()) if (m.getName().equals(name)) return m;
        throw new NoSuchMethodException(in + "." + name);
    }

    /** A class of the game as it is loaded now. Java shows it only when it is about to be replaced; the answer is no code at all, so it stays as it is, without a pause. */
    private byte[] loaded(String name) {
        try {
            Class<?> c = Class.forName(name.replace('/', '.'), false, host.loader());
            byte[][] got = new byte[1][];
            ClassFileTransformer look = new ClassFileTransformer() {
                @Override public byte[] transform(ClassLoader from, String n, Class<?> of, ProtectionDomain domain, byte[] code) {
                    if (of != c) return null;
                    got[0] = code;
                    return new byte[] {0};
                }
            };
            Grip.java.addTransformer(look, true);
            try {
                Grip.java.retransformClasses(c);
            } catch (LinkageError | InternalError expected) {
                // the code above is refused
            } finally {
                Grip.java.removeTransformer(look);
            }
            return got[0];
        } catch (Exception | LinkageError error) {
            Live.say("cannot read " + name + ": " + error);
            return null;
        }
    }
}
