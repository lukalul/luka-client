package dev.live;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Fits new code into loaded classes. Java lets a running class get new method bodies and nothing else, so what is added goes
 * elsewhere: new methods into a class beside it (as static methods), new fields into {@link Store}, new constructors into the
 * spare one, and calls are changed to match. A method that now overrides another one is reached through a check in the other.
 */
final class Remake implements Opcodes {
    /** The update needs a restart. */
    static final class Cannot extends Exception {
        Cannot(String why) { super(why); }
    }

    /** This class cannot stay what it is and has to come in again under another name. */
    static final class Again extends Exception {
        final String name;

        Again(String name, String why) { super(why); this.name = name; }
    }

    static final class Result {
        final Map<String, byte[]> replaced = new LinkedHashMap<>(), added = new LinkedHashMap<>();
        /** Static parts to run: class with them, and the classes they belong to. */
        final List<Start> starts = new ArrayList<>();
        /** Classes whose objects are made differently now. */
        final Set<String> remade = new HashSet<>();
        final List<Field> fields = new ArrayList<>();
        /** Fixed values that are written into the code: only who looks for the field by name sees it. */
        final List<Field> values = new ArrayList<>();
    }

    static final class Start {
        String of, in, whole, some;
        /** Whether the class has a static part of its own, and whether it is a fixed list that changes. */
        boolean own, list;
        Set<String> uses;
    }

    static final class Field {
        int id;
        /** Static: the class that holds it, and its name. Of an object: what gives it its first value. */
        String in, method, key;
        Object zero;
        boolean still;
    }

    private static final String OBJ = "java/lang/Object", ARR = "[Ljava/lang/Object;", STORE = "dev/live/Store";
    private static final String AT = "dev/live/g";

    private final Host host;
    private final int gen;
    private final Map<String, byte[]> base, was, now;
    /** Classes of the game with the mixins of the new build, and how they are loaded now. */
    private final Map<String, byte[]> game;
    private final Function<String, byte[]> loaded;
    private final Set<String> touched, mixinFaces;
    /** Numbers of the fields kept in {@link Store}, and those that already have a value. */
    private final Map<String, Integer> ids;
    final Map<String, String> homes;
    /** Lambda bodies the last update added, by class: a fixed one takes the place of the old one. */
    private final Map<String, List<MethodNode>> lambdas;
    final Map<String, List<MethodNode>> newLambdas = new HashMap<>();
    private final Set<String> made;
    /** Fixed lists with other constants than before, and the classes that keep something made from them. */
    private final Set<String> lists, holders;

    private final Set<String> splits = new HashSet<>(), extra = new LinkedHashSet<>(), gained = new LinkedHashSet<>();
    private final Map<String, byte[]> held = new HashMap<>();
    private World world;
    private Map<String, Part> parts;
    private Map<String, List<String>> declaring;
    private Set<String> sends;
    private Result result;

    Remake(Host host, int gen, Map<String, byte[]> base, Map<String, byte[]> was, Map<String, byte[]> now, Map<String, byte[]> game,
            Function<String, byte[]> loaded, Set<String> touched, Set<String> mixinFaces, Map<String, Integer> ids, Map<String, String> homes, Map<String, List<MethodNode>> lambdas, Set<String> made,
            Set<String> lists, Set<String> holders) {
        this.lists = lists;
        this.holders = holders;
        this.homes = new HashMap<>(homes);
        this.lambdas = lambdas;
        this.host = host;
        this.gen = gen;
        this.base = base;
        this.was = was;
        this.now = now;
        this.game = game;
        this.loaded = loaded;
        this.touched = touched;
        this.mixinFaces = mixinFaces;
        this.ids = ids;
        this.made = made;
    }

    private final class Part {
        final String name;
        final ClassNode old, now;
        final boolean game, face;
        final Set<String> fields = new HashSet<>(), methods = new HashSet<>();
        final List<MethodNode> ctors = new ArrayList<>(), kept = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        ClassNode side, init;

        Part(String name, byte[] old, byte[] now, boolean game) {
            this.name = name;
            this.old = old == null ? null : Text.node(old);
            this.now = Text.node(now);
            this.game = game;
            face = (this.now.access & ACC_INTERFACE) != 0;
            if (this.old != null) {
                for (FieldNode f : this.old.fields) fields.add(f.name + ":" + f.desc + still(f.access));
                for (MethodNode m : this.old.methods) methods.add(m.name + m.desc + still(m.access));
            }
        }

        ClassNode side() {
            if (side == null) side = beside(name, "");
            return side;
        }

        ClassNode init() {
            if (init == null) init = beside(name, "$start");
            return init;
        }

        void add(ClassNode to, MethodNode m) {
            if (names.add(m.name + m.desc + to.name)) to.methods.add(m);
        }
    }

    private static String still(int access) {
        return (access & ACC_STATIC) != 0 ? " s" : "";
    }

    private String at(String name) {
        return AT + gen + "/" + name;
    }

    private ClassNode beside(String name, String end) {
        ClassNode n = new ClassNode();
        n.version = V1_8;
        n.access = ACC_PUBLIC | ACC_FINAL | ACC_SUPER | ACC_SYNTHETIC;
        n.name = at(name) + end;
        n.superName = OBJ;
        return n;
    }

    Result run() throws Exception {
        for (String n : now.keySet()) if (base.containsKey(n) && (touched.contains(n) || holders.contains(n) || !same(n))) extra.add(n);
        for (int round = 0; round < 40; round++) {
            int size = splits.size() + extra.size() + gained.size();
            pass();
            if (splits.size() + extra.size() + gained.size() == size) return result;
        }
        throw new Cannot("the changes depend on each other too much");
    }

    private final Map<String, Boolean> equal = new HashMap<>();

    private boolean same(String n) {
        return equal.computeIfAbsent(n, x -> java.util.Arrays.equals(base.get(n), now.get(n)) || java.util.Arrays.equals(Text.plain(base.get(n)), Text.plain(now.get(n))));
    }

    private boolean ours(String name) {
        return now.containsKey(name);
    }

    private void pass() throws Exception {
        result = new Result();
        parts = new LinkedHashMap<>();
        world = new World(host, now);
        for (String n : now.keySet()) if (!base.containsKey(n)) parts.put(n, new Part(n, null, now.get(n), false));
        for (String n : extra) {
            if (parts.containsKey(n)) continue;
            if (ours(n)) parts.put(n, new Part(n, base.get(n), now.get(n), false));
            else {
                byte[] held = this.held.computeIfAbsent(n, loaded);
                if (held == null) throw new Cannot(n + " is not loaded");
                parts.put(n, new Part(n, held, game.getOrDefault(n, held), true));
            }
        }
        for (String n : game.keySet()) if (!parts.containsKey(n)) {
            byte[] held = this.held.computeIfAbsent(n, loaded);
            if (held == null) throw new Cannot(n + " is not loaded");
            parts.put(n, new Part(n, held, game.get(n), true));
        }
        for (Part p : parts.values()) {
            if (p.old != null) alias(p);
            world.put(p.now);
        }
        declaring = new HashMap<>();
        Set<String> all = new LinkedHashSet<>(now.keySet());
        all.addAll(parts.keySet());
        for (String n : all) {
            World.Info i = world.info(n);
            if (i != null) for (Map.Entry<String, Integer> m : i.methods.entrySet())
                if ((m.getValue() & (ACC_STATIC | ACC_PRIVATE)) == 0 && m.getKey().charAt(0) != '<') declaring.computeIfAbsent(m.getKey(), x -> new ArrayList<>()).add(n);
        }
        List<Part> list = new ArrayList<>(parts.values());
        for (Part p : list) shape(p);
        sends = new HashSet<>();
        for (Part p : list) if (p.old != null) for (MethodNode m : p.now.methods) if (virtual(m) && moved(p.name, m.name + m.desc, false)) over(p, m);
        for (String s : sends) splits.add(s);
        for (String s : new ArrayList<>(splits)) extra.add(s.substring(0, s.indexOf(' ')));
        for (String n : extra) if (!parts.containsKey(n)) return; // once more, with them
        for (Part p : list) methods(p);
        for (Part p : list) starts(p);
        for (String i : gained) face(i);
        for (Part p : list) finish(p);
        Map<String, ClassNode> holders = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : homes.entrySet()) if (e.getValue().startsWith("dev/live/f" + gen + "/")) {
            ClassNode n = holders.computeIfAbsent(e.getValue(), name -> {
                ClassNode c = beside("", "");
                c.name = name;
                return c;
            });
            String key = e.getKey().substring(e.getKey().lastIndexOf('.', e.getKey().indexOf(':')) + 1);
            n.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC, key.substring(0, key.indexOf(':')), key.substring(key.indexOf(':') + 1), null, null));
        }
        for (ClassNode n : holders.values()) result.added.put(n.name, write(n, new ClassWriter(0)));
    }

    /** What a loaded class cannot take. */
    private void shape(Part p) throws Exception {
        if (p.old == null) return;
        if (!p.old.superName.equals(p.now.superName)) again(p, "extends something else");
        if (((p.old.access ^ p.now.access) & (ACC_INTERFACE | ACC_ENUM)) != 0) again(p, "is another kind of class");
        for (String f : p.now.interfaces) {
            if (world.is(p.old.name, f) && holds(p.old, f)) continue;
            gain(p, f);
        }
        for (MethodNode m : p.now.methods) if ((m.access & ACC_ABSTRACT) == 0) for (MethodNode o : p.old.methods)
            if (o.name.equals(m.name) && o.desc.equals(m.desc) && (o.access & ACC_ABSTRACT) != 0) again(p, m.name + " got a body");
    }

    private boolean holds(ClassNode old, String face) {
        for (String f : old.interfaces) if (f.equals(face) || world.is(f, face)) return true;
        for (String s = old.superName; s != null; ) {
            if (world.is(s, face)) return true;
            break;
        }
        return false;
    }

    private void gain(Part p, String f) throws Exception {
        if (!ours(f)) again(p, "implements " + f);
        gained.add(f);
        for (String s : world.above(f)) if (ours(s)) gained.add(s); else if (!s.equals(OBJ)) again(p, "implements " + s);
        for (String s : gained) {
            for (Map.Entry<String, Integer> m : world.info(s).methods.entrySet())
                if ((m.getValue() & (ACC_ABSTRACT | ACC_STATIC | ACC_PRIVATE)) == 0 && m.getKey().charAt(0) != '<') splits.add(s + " " + m.getKey());
            if (base.containsKey(s)) extra.add(s);
            // whoever asks for the interface has to ask for the class as well
            for (Map.Entry<String, byte[]> e : now.entrySet()) if (base.containsKey(e.getKey()) && Load.mentions(e.getValue(), s)) extra.add(e.getKey());
        }
    }

    private void again(Part p, String why) throws Exception {
        if (p.game) throw new Cannot(p.name + " " + why);
        if ((p.now.access & ACC_ENUM) != 0 || (p.old.access & ACC_ENUM) != 0) throw new Cannot(p.name + " " + why);
        throw new Again(p.name, why);
    }

    // ---- which method is which

    private static final java.util.regex.Pattern MERGED = java.util.regex.Pattern.compile("\\$[a-z]{3}\\d{3,}\\$|^md[0-9a-z]+\\$");

    private static String mergedKind(MethodNode m) {
        return MERGED.matcher(m.name).replaceAll("\\$#\\$") + m.desc + still(m.access);
    }

    /** Lambda bodies are numbered, too, and so are the methods mixins add. */
    private void alias(Part p) {
        Map<String, String> to = new HashMap<>();
        pair(p, to, m -> m.name.startsWith("lambda$"), m -> Text.masked(m.name) + m.desc + still(m.access));
        List<MethodNode> last = lambdas.getOrDefault(p.name, Collections.emptyList()), fresh = new ArrayList<>();
        for (MethodNode m : p.now.methods) if (to.getOrDefault(m.name + m.desc, "").endsWith("$n" + gen)) fresh.add(m);
        if (!fresh.isEmpty() && !last.isEmpty()) {
            List<String> ta = new ArrayList<>(), tb = new ArrayList<>(), ka = new ArrayList<>(), kb = new ArrayList<>();
            for (MethodNode m : fresh) { ta.add(Text.of(m)); ka.add(Text.masked(m.name) + m.desc + still(m.access)); }
            for (MethodNode m : last) { tb.add(Text.of(m)); kb.add(Text.masked(m.name.replaceAll("\\$n\\d+$", "")) + m.desc + still(m.access)); }
            int[] pair = Text.align(ta, tb, ka, kb);
            for (int i = 0; i < pair.length; i++) if (pair[i] >= 0) to.put(fresh.get(i).name + fresh.get(i).desc, last.get(pair[i]).name);
        }
        List<MethodNode> copies = new ArrayList<>();
        for (MethodNode m : fresh) {
            MethodNode c = new MethodNode(ASM9, m.access, to.get(m.name + m.desc), m.desc, null, null);
            m.accept(c);
            copies.add(c);
        }
        newLambdas.put(p.name, copies);
        if (p.game) pair(p, to, m -> MERGED.matcher(m.name).find(), Remake::mergedKind);
        if (to.isEmpty()) return;
        for (MethodNode m : p.now.methods) {
            m.name = to.getOrDefault(m.name + m.desc, m.name);
            for (AbstractInsnNode i : m.instructions) {
                if (i instanceof MethodInsnNode && ((MethodInsnNode) i).owner.equals(p.name)) {
                    MethodInsnNode c = (MethodInsnNode) i;
                    c.name = to.getOrDefault(c.name + c.desc, c.name);
                } else if (i instanceof InvokeDynamicInsnNode) {
                    Object[] a = ((InvokeDynamicInsnNode) i).bsmArgs;
                    for (int k = 0; k < a.length; k++) if (a[k] instanceof Handle && ((Handle) a[k]).getOwner().equals(p.name)) {
                        Handle h = (Handle) a[k];
                        a[k] = new Handle(h.getTag(), h.getOwner(), to.getOrDefault(h.getName() + h.getDesc(), h.getName()), h.getDesc(), h.isInterface());
                    }
                }
            }
        }
    }

    private void pair(Part p, Map<String, String> to, java.util.function.Predicate<MethodNode> which, Function<MethodNode, String> kind) {
        List<MethodNode> a = new ArrayList<>(), b = new ArrayList<>();
        for (MethodNode m : p.now.methods) if (which.test(m)) a.add(m);
        for (MethodNode m : p.old.methods) if (which.test(m)) b.add(m);
        if (a.isEmpty()) return;
        List<String> ta = new ArrayList<>(), tb = new ArrayList<>(), ka = new ArrayList<>(), kb = new ArrayList<>();
        for (MethodNode m : a) { ta.add(p.game ? kind.apply(m) : Text.of(m)); ka.add(kind.apply(m)); }
        for (MethodNode m : b) { tb.add(p.game ? kind.apply(m) : Text.of(m)); kb.add(kind.apply(m)); }
        int[] pair = Text.align(ta, tb, ka, kb);
        for (int i = 0; i < pair.length; i++) {
            MethodNode m = a.get(i);
            to.put(m.name + m.desc, pair[i] >= 0 ? b.get(pair[i]).name : m.name + "$n" + gen);
        }
    }

    private static boolean virtual(MethodNode m) {
        return (m.access & (ACC_STATIC | ACC_PRIVATE)) == 0 && m.name.charAt(0) != '<' && !m.name.startsWith("lambda$");
    }

    private boolean moved(String owner, String key, boolean still) {
        Part p = parts.get(owner);
        return p != null && p.old != null && !p.methods.contains(key + (still ? " s" : ""));
    }

    private boolean isStill(String owner, String key) {
        Integer a = world.info(owner).methods.get(key);
        return a != null && (a & ACC_STATIC) != 0;
    }

    private boolean isVirtual(String owner, String key) {
        List<String> d = declaring.get(key);
        return d != null && d.contains(owner);
    }

    /** A new method may override one above: calls that arrive there have to find it. */
    private void over(Part p, MethodNode m) throws Exception {
        String key = m.name + m.desc;
        for (World.Info i = world.info(world.info(p.name).parent); i != null; i = world.info(i.parent)) {
            Integer a = i.methods.get(key);
            if (a == null || (a & (ACC_PRIVATE | ACC_STATIC)) != 0) continue;
            if (moved(i.name, key, false)) continue;
            if (!ours(i.name) && !Load.game(i.name)) again(p, "overrides " + i.name + "." + m.name);
            if ((a & ACC_ABSTRACT) != 0) again(p, "now has " + m.name);
            sends.add(i.name + " " + key);
            return;
        }
        for (String s : world.above(p.name)) {
            World.Info i = world.info(s);
            Integer a = i == null || !i.face() ? null : i.methods.get(key);
            if (a == null || gained.contains(s) || moved(s, key, false)) continue;
            if (!ours(s)) again(p, "implements " + s + "." + m.name);
            if ((a & ACC_ABSTRACT) != 0) again(p, "now has " + m.name);
            sends.add(s + " " + key);
        }
    }

    // ---- bodies

    private static String self(String name, String desc) {
        return "(L" + name + ";" + desc.substring(1);
    }

    private static MethodNode method(int access, String name, String desc) {
        return new MethodNode(ASM9, access, name, desc, null, null);
    }

    private void methods(Part p) throws Exception {
        for (MethodNode m : p.now.methods) {
            String key = m.name + m.desc;
            boolean still = (m.access & ACC_STATIC) != 0;
            boolean stays = p.old == null || p.methods.contains(key + still(m.access));
            if (m.name.equals("<clinit>")) {
                if (stays) { code(p, m, false); p.kept.add(m); }
                continue;
            }
            if (m.name.equals("<init>")) {
                code(p, m, false);
                if (stays) p.kept.add(m); else p.ctors.add(m);
                continue;
            }
            if ((m.access & ACC_ABSTRACT) != 0) {
                if (stays) p.kept.add(m); else entry(p, m);
                continue;
            }
            if (stays && !splits.contains(p.name + " " + key)) {
                code(p, m, false);
                p.kept.add(m);
                continue;
            }
            code(p, m, true);
            String desc = still ? m.desc : self(p.name, m.desc), name = m.name + (still ? "$s" : "$body");
            MethodNode b = method(ACC_PUBLIC | ACC_STATIC, (m.access & ACC_SYNCHRONIZED) != 0 ? name + "$in" : name, desc);
            b.instructions = m.instructions;
            b.tryCatchBlocks = m.tryCatchBlocks;
            p.add(p.side(), b);
            if ((m.access & ACC_SYNCHRONIZED) != 0) p.add(p.side(), locked(p, name, desc, still));
            if (stays) {
                MethodNode s = method(m.access, m.name, m.desc);
                send(p, s, key, still, true);
                p.kept.add(s);
            } else if (virtual(m)) entry(p, m);
        }
    }

    /** Where calls of a method that is new here arrive: goes on to the class of the object. */
    private void entry(Part p, MethodNode m) throws Exception {
        MethodNode e = method(ACC_PUBLIC | ACC_STATIC, m.name, self(p.name, m.desc));
        send(p, e, m.name + m.desc, true, (m.access & ACC_ABSTRACT) == 0);
        p.add(p.side(), e);
    }

    /** @param at a static method with the object as its first value, or the method itself */
    private void send(Part p, MethodNode at, String key, boolean all, boolean body) throws Exception {
        boolean inside = (at.access & ACC_STATIC) == 0;
        String name = key.substring(0, key.indexOf('(')), desc = key.substring(name.length());
        InsnList c = at.instructions;
        List<String> d = new ArrayList<>();
        boolean isStill = !inside && at.name.equals(name) && at.desc.equals(desc);
        if (!isStill) for (String n : declaring.getOrDefault(key, Collections.emptyList())) {
            if (n.equals(p.name) || !world.is(n, p.name)) continue;
            // inside the method itself, Java already went to the nearest class that has one
            if (inside && !moved(n, key, false)) continue;
            if (inside && !p.name.equals(nearest(n, key)) && !p.face) continue;
            d.add(n);
        }
        List<Object> frame = new ArrayList<>();
        if (!isStill) frame.add(p.name);
        for (Type t : Type.getArgumentTypes(desc)) frame.add(frame(t));
        for (String n : world.deepest(d)) {
            LabelNode next = new LabelNode();
            c.add(new VarInsnNode(ALOAD, 0));
            c.add(new TypeInsnNode(INSTANCEOF, n));
            c.add(new JumpInsnNode(IFEQ, next));
            c.add(new VarInsnNode(ALOAD, 0));
            c.add(new TypeInsnNode(CHECKCAST, n));
            load(c, desc, 1);
            if (moved(n, key, false)) c.add(new MethodInsnNode(INVOKESTATIC, at(n), name + "$body", self(n, desc), false));
            else c.add(new MethodInsnNode(world.info(n).face() ? INVOKEINTERFACE : INVOKEVIRTUAL, n, name, desc, world.info(n).face()));
            c.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
            c.add(next);
            c.add(new FrameNode(F_NEW, frame.size(), frame.toArray(), 0, new Object[0]));
        }
        if (body) {
            if (!isStill) c.add(new VarInsnNode(ALOAD, 0));
            load(c, desc, isStill ? 0 : 1);
            c.add(new MethodInsnNode(INVOKESTATIC, at(p.name), name + (isStill ? "$s" : "$body"), isStill ? desc : self(p.name, desc), false));
            c.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
        } else if (p.face && gained.contains(p.name) && !moved(p.name, key, false)) {
            c.add(new VarInsnNode(ALOAD, 0));
            load(c, desc, 1);
            c.add(new MethodInsnNode(INVOKEINTERFACE, p.name, name, desc, true));
            c.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
        } else {
            c.add(new TypeInsnNode(NEW, "java/lang/AbstractMethodError"));
            c.add(new InsnNode(DUP));
            c.add(new LdcInsnNode(p.name + "." + key));
            c.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/AbstractMethodError", "<init>", "(Ljava/lang/String;)V", false));
            c.add(new InsnNode(ATHROW));
        }
    }

    /** The class above that really has the method. */
    private String nearest(String n, String key) {
        for (World.Info i = world.info(world.info(n).parent); i != null; i = world.info(i.parent)) {
            Integer a = i.methods.get(key);
            if (a != null && (a & (ACC_PRIVATE | ACC_STATIC)) == 0 && !moved(i.name, key, false)) return i.name;
        }
        return null;
    }

    private MethodNode locked(Part p, String name, String desc, boolean still) {
        MethodNode m = method(ACC_PUBLIC | ACC_STATIC, name, desc);
        InsnList c = m.instructions;
        int lock = 0;
        for (Type t : Type.getArgumentTypes(desc)) lock += t.getSize();
        LabelNode from = new LabelNode(), to = new LabelNode(), bad = new LabelNode();
        c.add(still ? new LdcInsnNode(Type.getObjectType(p.name)) : new VarInsnNode(ALOAD, 0));
        c.add(new InsnNode(DUP));
        c.add(new VarInsnNode(ASTORE, lock));
        c.add(new InsnNode(MONITORENTER));
        c.add(from);
        load(c, desc, 0);
        c.add(new MethodInsnNode(INVOKESTATIC, at(p.name), name + "$in", desc, false));
        c.add(new VarInsnNode(ALOAD, lock));
        c.add(new InsnNode(MONITOREXIT));
        c.add(to);
        c.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
        c.add(bad);
        List<Object> frame = new ArrayList<>();
        for (Type t : Type.getArgumentTypes(desc)) frame.add(frame(t));
        frame.add(OBJ);
        c.add(new FrameNode(F_NEW, frame.size(), frame.toArray(), 1, new Object[] {"java/lang/Throwable"}));
        c.add(new VarInsnNode(ALOAD, lock));
        c.add(new InsnNode(MONITOREXIT));
        c.add(new InsnNode(ATHROW));
        m.tryCatchBlocks.add(new TryCatchBlockNode(from, to, bad, null));
        return m;
    }

    private static Object frame(Type t) {
        switch (t.getSort()) {
            case Type.LONG: return LONG;
            case Type.DOUBLE: return DOUBLE;
            case Type.FLOAT: return FLOAT;
            case Type.OBJECT: case Type.ARRAY: return t.getInternalName();
            default: return INTEGER;
        }
    }

    static void load(InsnList c, String desc, int from) {
        for (Type t : Type.getArgumentTypes(desc)) {
            c.add(new VarInsnNode(t.getOpcode(ILOAD), from));
            from += t.getSize();
        }
    }

    private static final String[] BOX = {null, "Boolean", "Character", "Byte", "Short", "Integer", "Float", "Long", "Double"};

    private static AbstractInsnNode[] box(Type t) {
        if (t.getSort() >= Type.ARRAY) return new AbstractInsnNode[0];
        String b = "java/lang/" + BOX[t.getSort()];
        return new AbstractInsnNode[] {new MethodInsnNode(INVOKESTATIC, b, "valueOf", "(" + t.getDescriptor() + ")L" + b + ";", false)};
    }

    private static AbstractInsnNode[] unbox(Type t) {
        if (t.getSort() >= Type.ARRAY) return t.getInternalName().equals(OBJ) ? new AbstractInsnNode[0] : new AbstractInsnNode[] {new TypeInsnNode(CHECKCAST, t.getInternalName())};
        String b = "java/lang/" + BOX[t.getSort()];
        return new AbstractInsnNode[] {new TypeInsnNode(CHECKCAST, b), new MethodInsnNode(INVOKEVIRTUAL, b, t.getClassName() + "Value", "()" + t.getDescriptor(), false)};
    }

    private static Object zero(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return Boolean.FALSE;
            case Type.CHAR: return (char) 0;
            case Type.BYTE: return (byte) 0;
            case Type.SHORT: return (short) 0;
            case Type.INT: return 0;
            case Type.FLOAT: return 0f;
            case Type.LONG: return 0L;
            case Type.DOUBLE: return 0d;
            default: return null;
        }
    }

    private int id(String owner, String key) {
        Integer id = ids.get(owner + "." + key);
        if (id == null) {
            id = ids.size();
            if (id >= Store.MAX) throw new IllegalStateException("too many new fields");
            ids.put(owner + "." + key, id);
        }
        return id;
    }

    /** New static fields stay where they are first put, whatever comes later. */
    private String home(String owner, String key) {
        return homes.computeIfAbsent(owner + "." + key, k -> "dev/live/f" + gen + "/" + owner);
    }

    private static void swap(InsnList list, AbstractInsnNode old, Object... with) {
        for (Object o : with) {
            if (o instanceof AbstractInsnNode[]) for (AbstractInsnNode i : (AbstractInsnNode[]) o) list.insertBefore(old, i);
            else list.insertBefore(old, (AbstractInsnNode) o);
        }
        list.remove(old);
    }

    /** @param side whether the code runs outside of its class */
    private void code(Part p, MethodNode m, boolean side) throws Exception {
        m.localVariables = null;
        m.visibleLocalVariableAnnotations = m.invisibleLocalVariableAnnotations = null;
        int spare = m.maxLocals;
        for (AbstractInsnNode i : m.instructions.toArray()) {
            if (i instanceof FieldInsnNode) field(p, m.instructions, (FieldInsnNode) i, side);
            else if (i instanceof MethodInsnNode) call(p, m, (MethodInsnNode) i, side, spare);
            else if (i instanceof InvokeDynamicInsnNode) {
                InvokeDynamicInsnNode d = (InvokeDynamicInsnNode) i;
                for (int k = 0; k < d.bsmArgs.length; k++) if (d.bsmArgs[k] instanceof Handle) d.bsmArgs[k] = handle(p, d, (Handle) d.bsmArgs[k], side);
            } else if (i instanceof TypeInsnNode && gained.contains(((TypeInsnNode) i).desc)) {
                String f = ((TypeInsnNode) i).desc;
                if (i.getOpcode() == CHECKCAST) swap(m.instructions, i, new MethodInsnNode(INVOKESTATIC, at(f), "live$cast", "(Ljava/lang/Object;)Ljava/lang/Object;", false));
                if (i.getOpcode() == INSTANCEOF) swap(m.instructions, i, new MethodInsnNode(INVOKESTATIC, at(f), "live$is", "(Ljava/lang/Object;)Z", false));
            }
        }
    }

    private void field(Part p, InsnList list, FieldInsnNode f, boolean side) throws Exception {
        boolean still = f.getOpcode() == GETSTATIC || f.getOpcode() == PUTSTATIC;
        String key = f.name + ":" + f.desc, in = world.field(f.owner, key);
        Part d = in == null ? null : parts.get(in);
        if (d == null || d.old == null || d.fields.contains(key + (still ? " s" : ""))) {
            if (side && hidden(p, in, key, true)) {
                String of = "L" + p.name + ";";
                switch (f.getOpcode()) {
                    case GETSTATIC: swap(list, f, reach("getstatic", in, f.name, "()" + f.desc)); break;
                    case PUTSTATIC: swap(list, f, reach("putstatic", in, f.name, "(" + f.desc + ")V")); break;
                    case GETFIELD: swap(list, f, reach("get", in, f.name, "(" + of + ")" + f.desc)); break;
                    default: swap(list, f, reach("put", in, f.name, "(" + of + f.desc + ")V"));
                }
            }
            return;
        }
        if (still) { f.owner = home(in, key); return; }
        Type t = Type.getType(f.desc);
        LdcInsnNode id = new LdcInsnNode(id(in, key + (still ? " s" : "")));
        switch (f.getOpcode()) {
            case GETFIELD: swap(list, f, id, new MethodInsnNode(INVOKESTATIC, STORE, "get", "(Ljava/lang/Object;I)Ljava/lang/Object;", false), unbox(t)); break;
            default: swap(list, f, box(t), id, new MethodInsnNode(INVOKESTATIC, STORE, "put", "(Ljava/lang/Object;Ljava/lang/Object;I)V", false));
        }
    }

    /** Protected members of classes that are not prepared can only be used from inside. */
    private boolean hidden(Part p, String in, String key, boolean field) {
        if (in == null || ours(in) || Load.game(in) || !world.is(p.name, in)) return false;
        World.Info i = world.info(in);
        Integer a = i == null ? null : (field ? i.fields : i.methods).get(key);
        return a != null && (a & ACC_PUBLIC) == 0;
    }

    /** The same from outside, see {@link Reach}. */
    private static InvokeDynamicInsnNode reach(String kind, String in, String name, String desc) {
        return new InvokeDynamicInsnNode(name, desc, new Handle(H_INVOKESTATIC, "dev/live/Reach", "site",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/invoke/CallSite;", false), kind, Type.getObjectType(in));
    }

    private void call(Part p, MethodNode m, MethodInsnNode c, boolean side, int spare) throws Exception {
        InsnList list = m.instructions;
        if (c.owner.startsWith("[")) return;
        MethodInsnNode mirror = Mirror.instead(c.owner, c.name, c.desc);
        if (mirror != null) { swap(list, c, mirror); return; }
        String key = c.name + c.desc;
        if (c.name.equals("<init>")) {
            if ((side || p.old == null) && Load.lists(c.owner, c.name, c.desc) && !c.owner.equals(p.now.superName)) {
                list.insert(c, new MethodInsnNode(INVOKESTATIC, "dev/live/Enums", "keep", "(Ljava/lang/Object;)V", false));
                list.insert(c, new InsnNode(DUP));
            }
            if (!moved(c.owner, key, false)) return;
            int number = number(parts.get(c.owner), c.desc);
            Type[] args = Type.getArgumentTypes(c.desc);
            int[] at = new int[args.length];
            for (int i = 0; i < args.length; i++) { at[i] = spare; spare += args[i].getSize(); }
            for (int i = args.length - 1; i >= 0; i--) list.insertBefore(c, new VarInsnNode(args[i].getOpcode(ISTORE), at[i]));
            list.insertBefore(c, new LdcInsnNode(number));
            list.insertBefore(c, new LdcInsnNode(args.length));
            list.insertBefore(c, new TypeInsnNode(ANEWARRAY, OBJ));
            for (int i = 0; i < args.length; i++) {
                list.insertBefore(c, new InsnNode(DUP));
                list.insertBefore(c, new LdcInsnNode(i));
                list.insertBefore(c, new VarInsnNode(args[i].getOpcode(ILOAD), at[i]));
                for (AbstractInsnNode b : box(args[i])) list.insertBefore(c, b);
                list.insertBefore(c, new InsnNode(AASTORE));
            }
            for (int i = 0; i < 3; i++) list.insertBefore(c, new InsnNode(ICONST_0));
            c.desc = Load.SPARE;
            return;
        }
        if ((side || p.old == null) && Load.lists(c.owner, c.name, c.desc)) {
            list.insert(c, new MethodInsnNode(INVOKESTATIC, "dev/live/Enums", "keep", "(Ljava/lang/Object;)V", false));
            list.insert(c, new InsnNode(DUP));
        }
        String in = world.method(c.owner, key);
        if (in == null) return;
        if (c.getOpcode() == INVOKESTATIC) {
            if (moved(in, key, true)) swap(list, c, new MethodInsnNode(INVOKESTATIC, at(in), c.name + "$s", c.desc, false));
            else if (side && hidden(p, in, key, false)) swap(list, c, reach("static", in, c.name, c.desc));
            return;
        }
        boolean moved = moved(in, key, false);
        if (c.getOpcode() == INVOKESPECIAL) {
            if (moved) { swap(list, c, new MethodInsnNode(INVOKESTATIC, at(in), c.name + "$body", self(in, c.desc), false)); return; }
            boolean own = in.equals(p.name) && !isVirtual(in, key);
            if (!side && (own || !sends.contains(in + " " + key))) return;
            if (!ours(in) && !Load.game(in)) { swap(list, c, reach("special", in, c.name, self(p.name, c.desc))); return; }
            exact(p, in, key);
            swap(list, c, new MethodInsnNode(INVOKESTATIC, at(in), c.name + "$body", self(in, c.desc), false));
            return;
        }
        if (moved || gained.contains(in)) {
            boolean virtual = isVirtual(in, key);
            swap(list, c, new MethodInsnNode(INVOKESTATIC, at(in), c.name + (virtual ? "" : "$body"), self(in, c.desc), false));
        } else if (side && hidden(p, in, key, false)) swap(list, c, reach("virtual", in, c.name, self(p.name, c.desc)));
    }

    /** Calls exactly this method, whatever overrides it: its body has to stand outside. */
    private void exact(Part p, String in, String key) throws Exception {
        if (!ours(in) && !Load.game(in)) again(p, "calls its parent's " + key);
        splits.add(in + " " + key);
    }

    private int number(Part p, String desc) {
        int k = 0;
        for (MethodNode m : p.now.methods) if (m.name.equals("<init>") && !p.methods.contains(m.name + m.desc)) {
            if (m.desc.equals(desc)) return k;
            k++;
        }
        throw new IllegalStateException(p.name + " has no " + desc);
    }

    private Handle handle(Part p, InvokeDynamicInsnNode at, Handle h, boolean side) throws Exception {
        String key = h.getName() + h.getDesc();
        if (h.getTag() == H_NEWINVOKESPECIAL) {
            if (!moved(h.getOwner(), key, false)) return h;
            Part of = parts.get(h.getOwner());
            String name = "make$" + number(of, h.getDesc()), desc = h.getDesc().substring(0, h.getDesc().length() - 1) + "L" + of.name + ";";
            MethodNode m = method(ACC_PUBLIC | ACC_STATIC, name, desc);
            m.instructions.add(new TypeInsnNode(NEW, of.name));
            m.instructions.add(new InsnNode(DUP));
            load(m.instructions, desc, 0);
            m.instructions.add(new MethodInsnNode(INVOKESPECIAL, of.name, "<init>", h.getDesc(), false));
            m.instructions.add(new InsnNode(ARETURN));
            for (Type t : Type.getArgumentTypes(desc)) m.maxLocals += t.getSize();
            code(of, m, true);
            of.add(of.side(), m);
            return new Handle(H_INVOKESTATIC, at(of.name), name, desc, false);
        }
        if (h.getTag() < H_INVOKEVIRTUAL) return h;
        String in = world.method(h.getOwner(), key);
        if (in == null) return h;
        if (h.getTag() == H_INVOKESTATIC) return moved(in, key, true) ? new Handle(H_INVOKESTATIC, at(in), h.getName() + "$s", h.getDesc(), false) : h;
        boolean moved = moved(in, key, false), virtual = isVirtual(in, key), exact = h.getTag() == H_INVOKESPECIAL || !virtual;
        if (!moved && !gained.contains(in)) {
            if (!side) return h;
            if (!ours(in) && !Load.game(in)) {
                boolean parent = h.getTag() == H_INVOKESPECIAL;
                return parent || hidden(p, in, key, false) ? outside(p, in, h, parent ? "special" : "virtual") : h;
            }
            if (!exact) return h;
            exact(p, in, key);
        }
        // a static method takes its values as they are, so the object is passed on as what the method expects
        Type[] a = Type.getArgumentTypes(at.desc);
        if (a.length > 0 && a[0].getSort() == Type.OBJECT && world.is(a[0].getInternalName(), in)) {
            a[0] = Type.getObjectType(in);
            at.desc = Type.getMethodDescriptor(Type.getReturnType(at.desc), a);
        }
        return new Handle(H_INVOKESTATIC, at(in), h.getName() + (exact ? "$body" : ""), self(in, h.getDesc()), false);
    }

    /** A method that does the same as this handle, which only works from inside, see {@link Reach}. */
    private Handle outside(Part p, String in, Handle h, String kind) {
        String desc = self(p.name, h.getDesc());
        MethodNode m = method(ACC_PUBLIC | ACC_STATIC, "reach$" + reached++, desc);
        load(m.instructions, desc, 0);
        m.instructions.add(reach(kind, in, h.getName(), desc));
        m.instructions.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
        for (Type t : Type.getArgumentTypes(desc)) m.maxLocals += t.getSize();
        p.add(p.side(), m);
        return new Handle(H_INVOKESTATIC, at(p.name), m.name, desc, false);
    }

    private int reached;

    /** An interface some loaded class has now: Java does not know, so everybody asks here. */
    private void face(String f) throws Exception {
        Part p = parts.get(f);
        if (p == null) return;
        for (MethodNode m : p.now.methods) if (virtual(m)) entry(p, m);
        List<String> by = new ArrayList<>();
        for (Part g : parts.values()) if (g.old != null && !g.face && world.is(g.name, f) && !holds(g.old, f)) by.add(g.name);
        for (String name : new String[] {"live$is", "live$cast"}) {
            boolean cast = name.equals("live$cast");
            MethodNode m = method(ACC_PUBLIC | ACC_STATIC, name, cast ? "(Ljava/lang/Object;)Ljava/lang/Object;" : "(Ljava/lang/Object;)Z");
            InsnList c = m.instructions;
            for (String n : by) {
                LabelNode next = new LabelNode();
                c.add(new VarInsnNode(ALOAD, 0));
                c.add(new TypeInsnNode(INSTANCEOF, n));
                c.add(new JumpInsnNode(IFEQ, next));
                c.add(cast ? new VarInsnNode(ALOAD, 0) : new InsnNode(ICONST_1));
                c.add(new InsnNode(cast ? ARETURN : IRETURN));
                c.add(next);
                c.add(new FrameNode(F_NEW, 1, new Object[] {OBJ}, 0, new Object[0]));
            }
            c.add(new VarInsnNode(ALOAD, 0));
            c.add(new TypeInsnNode(cast ? CHECKCAST : INSTANCEOF, f));
            c.add(new InsnNode(cast ? ARETURN : IRETURN));
            p.add(p.side(), m);
        }
    }

    // ---- first values

    private void starts(Part p) throws Exception {
        if (p.old == null) { result.remade.add(p.name); return; }
        // objects
        Map<String, FieldNode> fresh = new LinkedHashMap<>();
        for (FieldNode f : p.now.fields) if (!p.fields.contains(f.name + ":" + f.desc + still(f.access))) fresh.put(f.name + ":" + f.desc, f);
        ClassNode plain = Text.node(p.game ? game.getOrDefault(p.name, held.get(p.name)) : now.get(p.name));
        Map<String, String> how = new HashMap<>();
        if (fresh.values().stream().anyMatch(f -> (f.access & ACC_STATIC) == 0)) {
            int k = 0;
            for (MethodNode m : aliased(p, plain)) if (m.name.equals("<init>")) for (Blocks.Block b : Blocks.of(p.name, m)) {
                if (!b.alone || b.writes.isEmpty() || b.writes.stream().anyMatch(w -> !fresh.containsKey(w) || how.containsKey(w))) continue;
                String name = "of$" + k++;
                for (String w : b.writes) how.put(w, name);
                p.add(p.init(), start(p, m, name, "(L" + p.name + ";)V", Collections.singletonList(b)));
            }
        }
        for (Map.Entry<String, FieldNode> e : fresh.entrySet()) {
            FieldNode n = e.getValue();
            Field f = new Field();
            f.still = (n.access & ACC_STATIC) != 0;
            f.key = p.name + "." + e.getKey() + (f.still ? " s" : "");
            if (f.still) {
                f.in = home(p.name, e.getKey());
                f.method = n.name;
                f.zero = n.value == null ? null : constant(n);
            } else {
                f.id = id(p.name, e.getKey());
                f.zero = zero(Type.getType(n.desc));
                f.in = how.containsKey(e.getKey()) ? at(p.name) + "$start" : null;
                f.method = how.get(e.getKey());
            }
            result.fields.add(f);
        }
        // the class
        byte[] before = p.game ? null : was.get(p.name);
        ClassNode last = before == null ? null : Text.node(before);
        if (last != null) for (FieldNode f : p.now.fields) if (f.value != null && (f.access & ACC_STATIC) != 0 && !fresh.containsKey(f.name + ":" + f.desc))
            for (FieldNode o : last.fields) if (o.name.equals(f.name) && o.desc.equals(f.desc) && !f.value.equals(o.value)) {
                Field v = new Field();
                v.in = p.name;
                v.method = f.name;
                v.zero = constant(f);
                result.values.add(v);
            }
        String ctors = text(plain, "<init>");
        if (last != null && !ctors.equals(text(last, "<init>"))) result.remade.add(p.name);
        if (holders.contains(p.name)) for (MethodNode m : plain.methods) if (m.name.equals("<init>") && Lists.uses(m.instructions, lists)) result.remade.add(p.name);
        boolean list = lists.contains(p.name);
        MethodNode start = null;
        for (MethodNode m : aliased(p, plain)) if (m.name.equals("<clinit>")) start = m;
        if (start == null) return;
        Set<String> old = new HashSet<>();
        if (last != null) for (MethodNode m : last.methods) if (m.name.equals("<clinit>")) for (Blocks.Block b : Blocks.of(p.name, m)) old.add(b.text);
        Map<String, FieldNode> fields = new HashMap<>();
        for (FieldNode f : p.now.fields) fields.put(f.name + ":" + f.desc, f);
        List<Blocks.Block> all = Blocks.of(p.name, start);
        Set<Blocks.Block> run = new LinkedHashSet<>(), changed = new LinkedHashSet<>();
        for (Blocks.Block b : all) {
            boolean news = false, fixed = true;
            for (String w : b.writes) {
                if (fresh.containsKey(w) && !made.contains(p.name + "." + w + " s")) news = true;
                FieldNode f = fields.get(w);
                if (f != null && (f.access & ACC_FINAL) == 0) fixed = false;
            }
            boolean other = !p.game && !old.contains(b.text) || Lists.uses(b.code, lists) || list && Lists.mentions(b.code, p.name);
            if (other) changed.add(b);
            if (news || other && fixed) run.add(b);
        }
        // what fills a list is run again together with what makes it
        for (int size = -1; size != run.size(); ) {
            size = run.size();
            for (Blocks.Block b : new ArrayList<>(run)) for (Blocks.Block o : all) {
                if (run.contains(o)) continue;
                boolean fills = changed.contains(b) && b.writes.isEmpty() && o.writes.stream().anyMatch(b.reads::contains);
                boolean filled = o.writes.isEmpty() && b.writes.stream().anyMatch(o.reads::contains) && !b.writes.isEmpty() && finals(b, fields);
                if (fills || filled) run.add(o);
            }
        }
        List<Blocks.Block> order = new ArrayList<>();
        for (Blocks.Block b : all) if (run.contains(b)) order.add(b);
        if (order.isEmpty()) return;
        for (Blocks.Block b : order) if (!b.alone) throw new Cannot("the start of " + p.name + " changed");
        Start s = new Start();
        s.of = p.name;
        s.in = at(p.name) + "$start";
        s.some = "some";
        s.own = p.methods.contains("<clinit>()V s");
        s.list = list;
        s.uses = new HashSet<>();
        for (Blocks.Block b : order) for (AbstractInsnNode i : b.code) {
            if (i instanceof FieldInsnNode) s.uses.add(((FieldInsnNode) i).owner);
            if (i instanceof MethodInsnNode) s.uses.add(((MethodInsnNode) i).owner);
        }
        p.add(p.init(), start(p, start, "some", "()V", order));
        if (!s.own) {
            MethodNode m = method(ACC_PUBLIC | ACC_STATIC, "whole", "()V");
            for (MethodNode o : p.now.methods) if (o.name.equals("<clinit>")) {
                m.maxLocals = o.maxLocals;
                m.instructions = o.instructions;
                m.tryCatchBlocks = o.tryCatchBlocks;
            }
            code(p, m, true);
            p.add(p.init(), m);
            s.whole = "whole";
        }
        result.starts.add(s);
    }

    private static boolean finals(Blocks.Block b, Map<String, FieldNode> fields) {
        for (String w : b.writes) if (fields.get(w) == null || (fields.get(w).access & ACC_FINAL) == 0) return false;
        return true;
    }

    private static Object constant(FieldNode f) {
        if (!(f.value instanceof Integer)) return f.value;
        int v = (Integer) f.value;
        switch (f.desc) {
            case "Z": return v != 0;
            case "C": return (char) v;
            case "B": return (byte) v;
            case "S": return (short) v;
            default: return v;
        }
    }

    private static String text(ClassNode n, String name) {
        StringBuilder s = new StringBuilder();
        for (MethodNode m : n.methods) if (m.name.equals(name)) s.append(m.desc).append('\n').append(Text.of(m));
        return s.toString();
    }

    /** The methods of a second copy, with the names the first one got. */
    private List<MethodNode> aliased(Part p, ClassNode copy) {
        Map<String, String> to = new HashMap<>();
        for (int i = 0; i < copy.methods.size(); i++) {
            MethodNode m = copy.methods.get(i);
            to.put(m.name + m.desc, p.now.methods.get(i).name);
        }
        for (MethodNode m : copy.methods) {
            m.name = to.get(m.name + m.desc);
            for (AbstractInsnNode i : m.instructions) {
                if (i instanceof MethodInsnNode && ((MethodInsnNode) i).owner.equals(p.name)) {
                    MethodInsnNode c = (MethodInsnNode) i;
                    c.name = to.getOrDefault(c.name + c.desc, c.name);
                } else if (i instanceof InvokeDynamicInsnNode) {
                    Object[] a = ((InvokeDynamicInsnNode) i).bsmArgs;
                    for (int k = 0; k < a.length; k++) if (a[k] instanceof Handle && ((Handle) a[k]).getOwner().equals(p.name)) {
                        Handle h = (Handle) a[k];
                        a[k] = new Handle(h.getTag(), h.getOwner(), to.getOrDefault(h.getName() + h.getDesc(), h.getName()), h.getDesc(), h.isInterface());
                    }
                }
            }
        }
        return copy.methods;
    }

    /** A method out of some statements; its frames are worked out again. */
    private MethodNode start(Part p, MethodNode from, String name, String desc, Collection<Blocks.Block> blocks) throws Exception {
        MethodNode m = method(ACC_PUBLIC | ACC_STATIC, name, desc);
        m.maxLocals = from.maxLocals;
        Map<LabelNode, LabelNode> labels = new IdentityHashMap<>() {
            @Override public LabelNode get(Object l) {
                LabelNode n = super.get(l);
                if (n == null) put((LabelNode) l, n = new LabelNode());
                return n;
            }
        };
        Set<AbstractInsnNode> in = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Blocks.Block b : blocks) {
            int end = b.code.size();
            while (end > 0 && b.code.get(end - 1).getOpcode() < 0) end--;
            for (int i = 0; i < b.code.size(); i++) {
                AbstractInsnNode c = b.code.get(i);
                if (c instanceof FrameNode || c instanceof LineNumberNode || c.getOpcode() == RETURN) continue;
                if (c instanceof LabelNode && !in.add(c)) continue;
                AbstractInsnNode n = c.clone(labels);
                if (name.equals("some") && lists.contains(p.name) && Lists.constant(n, p.name, Lists.names(p.now))) {
                    // a constant that is there stays the object it is
                    FieldInsnNode f = (FieldInsnNode) n;
                    m.instructions.add(new FieldInsnNode(GETSTATIC, f.owner, f.name, f.desc));
                    m.instructions.add(new MethodInsnNode(INVOKESTATIC, "dev/live/Enums", "same", "(Ljava/lang/Enum;Ljava/lang/Enum;)Ljava/lang/Enum;", false));
                    m.instructions.add(new TypeInsnNode(CHECKCAST, p.name));
                }
                m.instructions.add(n);
            }
            for (LabelNode l : b.after) if (in.add(l)) m.instructions.add(labels.get(l));
        }
        for (TryCatchBlockNode t : from.tryCatchBlocks) if (in.contains(t.start) && in.contains(t.end) && in.contains(t.handler))
            m.tryCatchBlocks.add(new TryCatchBlockNode(labels.get(t.start), labels.get(t.end), labels.get(t.handler), t.type));
        m.instructions.add(new InsnNode(RETURN));
        code(p, m, true);
        return m;
    }

    // ---- class files

    private void finish(Part p) throws Exception {
        if (p.old == null) {
            p.now.access = p.now.access & ~(ACC_PRIVATE | ACC_PROTECTED) | ACC_PUBLIC;
            result.added.put(p.name, write(p.now, new ClassWriter(ClassWriter.COMPUTE_MAXS)));
        } else if (!mixinFaces.contains(p.name)) {
            Map<String, MethodNode> kept = new HashMap<>();
            for (MethodNode m : p.kept) kept.put(m.name + m.desc, m);
            List<MethodNode> out = new ArrayList<>();
            for (MethodNode o : p.old.methods) {
                MethodNode m = kept.get(o.name + o.desc);
                if (m == null) m = gone(p, o);
                else {
                    m.access = o.access;
                    m.signature = o.signature;
                }
                out.add(m);
            }
            if (!p.ctors.isEmpty()) out.add(ctor(p));
            ClassNode n = p.old;
            n.methods = out;
            n.innerClasses = p.now.innerClasses;
            n.sourceDebug = null;
            n.sourceFile = p.now.sourceFile;
            byte[] code = write(n, new ClassWriter(ClassWriter.COMPUTE_MAXS));
            result.replaced.put(p.name, p.game ? code : Load.shape(code, true));
        }
        if (p.side != null) result.added.put(p.side.name, write(p.side, new ClassWriter(ClassWriter.COMPUTE_MAXS)));
        if (p.init != null) result.added.put(p.init.name, write(p.init, world.framed()));
    }

    private static byte[] write(ClassNode n, ClassWriter w) {
        n.accept(w);
        return w.toByteArray();
    }

    /** A method the new build does not have any more: what it overrode comes back, otherwise it stays for those still in it. */
    private MethodNode gone(Part p, MethodNode o) throws Exception {
        if (p.game || !virtual(o) || (o.access & (ACC_ABSTRACT | ACC_NATIVE)) != 0 || p.face) return o;
        String key = o.name + o.desc, in = world.method(p.now.superName, key);
        if (in == null) return o;
        Integer a = world.info(in).methods.get(key);
        if ((a & (ACC_ABSTRACT | ACC_PRIVATE | ACC_STATIC)) != 0) return o;
        MethodNode m = method(o.access, o.name, o.desc);
        m.exceptions = o.exceptions;
        m.maxLocals = o.maxLocals;
        m.instructions.add(new VarInsnNode(ALOAD, 0));
        load(m.instructions, o.desc, 1);
        m.instructions.add(new MethodInsnNode(INVOKESPECIAL, p.now.superName, o.name, o.desc, false));
        m.instructions.add(new InsnNode(Type.getReturnType(o.desc).getOpcode(IRETURN)));
        code(p, m, false);
        return m;
    }

    private MethodNode ctor(Part p) {
        MethodNode m = method(ACC_PUBLIC | ACC_SYNTHETIC, "<init>", Load.SPARE);
        InsnList c = m.instructions;
        int n = p.ctors.size();
        LabelNode[] at = new LabelNode[n];
        for (int i = 0; i < n; i++) at[i] = new LabelNode();
        if (n > 1) {
            c.add(new VarInsnNode(ILOAD, 1));
            c.add(new TableSwitchInsnNode(0, n - 1, at[0], at));
        }
        for (int i = 0; i < n; i++) {
            MethodNode b = p.ctors.get(i);
            if (n > 1) {
                c.add(at[i]);
                c.add(new FrameNode(F_NEW, 6, new Object[] {UNINITIALIZED_THIS, INTEGER, ARR, INTEGER, INTEGER, INTEGER}, 0, new Object[0]));
            }
            int kept = Math.max(6, b.maxLocals) + 64, slot = 1, k = 0;
            c.add(new VarInsnNode(ALOAD, 2));
            c.add(new VarInsnNode(ASTORE, kept));
            for (Type t : Type.getArgumentTypes(b.desc)) {
                c.add(new VarInsnNode(ALOAD, kept));
                c.add(new LdcInsnNode(k++));
                c.add(new InsnNode(AALOAD));
                for (AbstractInsnNode u : unbox(t)) c.add(u);
                c.add(new VarInsnNode(t.getOpcode(ISTORE), slot));
                slot += t.getSize();
            }
            c.add(b.instructions);
            m.tryCatchBlocks.addAll(b.tryCatchBlocks);
        }
        return m;
    }
}
