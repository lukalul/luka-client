package dev.live;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Applies the mixins of a new build to classes of the game. Mixin does that once, while a class is loaded, so a second copy of it
 * starts from the shipped classes with every mixin of every mod; the running one is left alone.
 */
final class Mix implements Engine.Mixer {
    private static final String ARGS = "org/spongepowered/asm/synthetic/args/Args$";
    private final Host host;
    private int rounds;

    Mix(Host host) {
        this.host = host;
    }

    @Override public Set<String> targets(byte[] mixin) {
        Set<String> out = new HashSet<>();
        ClassNode n = new ClassNode();
        new ClassReader(mixin).accept(n, ClassReader.SKIP_CODE);
        if (n.invisibleAnnotations != null) for (AnnotationNode a : n.invisibleAnnotations) {
            if (!a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") || a.values == null) continue;
            for (int i = 0; i < a.values.size(); i += 2) {
                if (a.values.get(i).equals("value")) for (Object t : (List<?>) a.values.get(i + 1)) out.add(((Type) t).getInternalName());
                if (a.values.get(i).equals("targets")) for (Object t : (List<?>) a.values.get(i + 1)) out.add(((String) t).replace('.', '/'));
            }
        }
        return out;
    }

    @Override public Map<String, byte[]> mix(Set<String> targets, Map<String, byte[]> files) throws Exception {
        long from = System.nanoTime();
        Copy copy = new Copy(host.loader(), Plugins.helpers());
        Plugins.find();
        Front.reset(copy, files);
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(copy);
        try {
            Method init = copy.loadClass("net.fabricmc.loader.impl.launch.FabricMixinBootstrap").getMethod("init", EnvType.class, FabricLoaderImpl.class);
            init.invoke(null, EnvType.CLIENT, FabricLoaderImpl.INSTANCE);
            Class<?> environment = copy.loadClass("org.spongepowered.asm.mixin.MixinEnvironment"), phase = copy.loadClass("org.spongepowered.asm.mixin.MixinEnvironment$Phase");
            Method go = environment.getDeclaredMethod("gotoPhase", phase);
            go.setAccessible(true);
            go.invoke(null, phase.getField("INIT").get(null));
            go.invoke(null, phase.getField("DEFAULT").get(null));
            Method get = copy.loadClass("net.fabricmc.loader.impl.launch.knot.MixinServiceKnot").getDeclaredMethod("getTransformer");
            get.setAccessible(true);
            Object transformer = get.invoke(null);
            Class<?> type = copy.loadClass("org.spongepowered.asm.mixin.transformer.IMixinTransformer");
            Method apply = type.getMethod("transformClassBytes", String.class, String.class, byte[].class);
            Method make = type.getMethod("generateClass", environment, String.class);
            Object now = environment.getMethod("getCurrentEnvironment").invoke(null);
            Map<String, byte[]> out = new LinkedHashMap<>();
            for (String t : targets) {
                String name = t.replace('/', '.');
                byte[] plain = files.get(t + ".class");
                if (plain == null) plain = FabricLauncherBase.getLauncher().getClassByteArray(name, true);
                if (plain == null) continue; // for a mod that is not there
                out.put(t, (byte[]) apply.invoke(transformer, name, name, plain));
            }
            for (String t : targets) if (out.containsKey(t)) for (String used : used(out.get(t))) {
                if (out.containsKey(used) || copy.made.contains(used)) continue;
                if (used.startsWith("com/llamalad7/mixinextras/")) { reference(used); continue; }
                if (FabricLauncherBase.getLauncher().getResourceAsStream(used + ".class") != null || files.containsKey(used + ".class")) continue;
                byte[] code = (byte[]) make.invoke(transformer, now, used.replace('/', '.'));
                if (code != null) out.put(used, code);
            }
            Live.say("mixed " + out.size() + " classes in " + (System.nanoTime() - from) / 1000000 + " ms");
            return named(out, ++rounds);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            while (c.getCause() != null) c = c.getCause();
            throw new Remake.Cannot("the mixins do not apply: " + c);
        } finally {
            Thread.currentThread().setContextClassLoader(context);
            copy.close();
        }
    }

    /** Mixin numbers the classes it makes for changed arguments (Args$1, Args$2...) as it goes, so the running game may have another one under the same number. */
    static Map<String, byte[]> named(Map<String, byte[]> mixed, int round) {
        org.objectweb.asm.commons.Remapper to = new org.objectweb.asm.commons.Remapper(Opcodes.ASM9) {
            @Override public String map(String name) {
                return name.startsWith(ARGS) ? ARGS + "u" + round + "x" + name.substring(ARGS.length()) : name;
            }
        };
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : mixed.entrySet()) {
            if (!e.getKey().startsWith(ARGS) && !used(e.getValue()).stream().anyMatch(n -> n.startsWith(ARGS))) {
                out.put(e.getKey(), e.getValue());
                continue;
            }
            ClassWriter w = new ClassWriter(0);
            new ClassReader(e.getValue()).accept(new org.objectweb.asm.commons.ClassRemapper(w, to), 0);
            out.put(to.map(e.getKey()), w.toByteArray());
        }
        return out;
    }

    /** MixinExtras makes small classes for changeable values when something first asks for them. */
    private void reference(String name) {
        if (!name.contains("/ref/generated/")) return;
        try {
            Class.forName(name.replace('/', '.'), false, host.loader());
        } catch (ClassNotFoundException missing) {
            Live.say("not made yet: " + name);
        }
    }

    private static Set<String> used(byte[] code) {
        Set<String> out = new HashSet<>();
        new ClassReader(code).accept(new org.objectweb.asm.commons.ClassRemapper(new ClassWriter(0), new org.objectweb.asm.commons.Remapper(Opcodes.ASM9) {
            @Override public String map(String name) {
                out.add(name);
                return name;
            }
        }), 0);
        return out;
    }

    /** Loads Mixin, what connects it to the loader, and classes of mods that take part in it, a second time. */
    private static final class Copy extends ClassLoader {
        private static final String LAUNCH = "net/fabricmc/loader/impl/launch/", BASE = LAUNCH + "FabricLauncherBase";
        private final ClassLoader game;
        /** Classes of libraries that add something to Mixin itself: these come along as they are. */
        private final Set<String> helpers;
        final Set<String> made = new HashSet<>();

        Copy(ClassLoader game, Set<String> helpers) {
            super(game);
            this.game = game;
            this.helpers = helpers;
        }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c != null) return c;
                String n = name.replace('.', '/');
                if (n.startsWith("java/") || n.startsWith("dev/live/")) return super.loadClass(name, resolve);
                byte[] code = null;
                boolean mixin = n.startsWith("org/spongepowered/") || n.startsWith("com/llamalad7/mixinextras/");
                boolean helper = helpers.contains(n);
                boolean link = n.startsWith(LAUNCH + "knot/Mixin") || n.startsWith(LAUNCH + "knot/FabricGlobalProperty") || n.startsWith(LAUNCH + "FabricMixin");
                if (mixin || link || helper || !n.startsWith("net/minecraft/") && !n.startsWith("net/fabricmc/") && !n.startsWith("org/objectweb/") && !n.startsWith("com/google/") && !n.startsWith("jdk/") && !n.startsWith("sun/")) {
                    code = read(n);
                    // a mod's part in the mixing (its plugin)
                    if (code != null && !mixin && !link && !helper && !Load.mentions(code, "org/spongepowered/asm/mixin/extensibility/")) code = null;
                }
                if (code == null) return super.loadClass(name, resolve);
                if (!mixin && !link && !helper && !Front.files.containsKey(n + ".class")) code = Plugins.stand(n);
                if (link) code = turned(code);
                made.add(n);
                return defineClass(name, code, 0, code.length);
            }
        }

        private byte[] read(String n) {
            byte[] own = Front.files.get(n + ".class");
            if (own != null) return own;
            try (InputStream in = game.getResourceAsStream(n + ".class")) {
                return in == null ? null : in.readAllBytes();
            } catch (IOException error) {
                return null;
            }
        }

        /** The loader's side of Mixin, asking {@link Front} instead of the loader. */
        private static byte[] turned(byte[] code) {
            ClassNode n = new ClassNode();
            new ClassReader(code).accept(n, 0);
            for (MethodNode m : n.methods) for (AbstractInsnNode i : m.instructions) {
                if (!(i instanceof MethodInsnNode) || !((MethodInsnNode) i).owner.equals(BASE)) continue;
                MethodInsnNode c = (MethodInsnNode) i;
                if (c.name.equals("getLauncher")) { c.owner = "dev/live/Front"; c.name = "launcher"; }
                if (c.name.equals("getProperties")) { c.owner = "dev/live/Front"; c.name = "properties"; }
            }
            ClassWriter w = new ClassWriter(0);
            n.accept(w);
            return w.toByteArray();
        }

        void close() {
            Front.reset(null, new java.util.HashMap<>());
        }
    }
}
