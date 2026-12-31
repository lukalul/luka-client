package dev.live;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Who extends what and declares what, as it is after the update. */
final class World implements Opcodes {
    static final class Info {
        final String name, parent;
        final int access;
        final List<String> faces;
        final Map<String, Integer> methods = new HashMap<>(), fields = new HashMap<>();

        Info(ClassNode n) {
            name = n.name;
            parent = n.superName;
            access = n.access;
            faces = n.interfaces;
            for (MethodNode m : n.methods) methods.put(m.name + m.desc, m.access);
            for (FieldNode f : n.fields) fields.put(f.name + ":" + f.desc, f.access);
        }

        boolean face() { return (access & ACC_INTERFACE) != 0; }
    }

    private final Host host;
    private final Map<String, byte[]> ours;
    private final Map<String, Info> known = new HashMap<>();
    private final Map<String, Set<String>> supers = new HashMap<>();

    World(Host host, Map<String, byte[]> ours) {
        this.host = host;
        this.ours = ours;
    }

    void put(ClassNode n) {
        known.put(n.name, new Info(n));
        supers.clear();
    }

    Info info(String name) {
        if (name == null || name.startsWith("[")) return null;
        Info i = known.get(name);
        if (i != null || known.containsKey(name)) return i;
        byte[] code = ours.get(name);
        if (code == null) code = host.bytes(name);
        if (code != null) {
            ClassNode n = new ClassNode();
            new ClassReader(code).accept(n, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            i = new Info(n);
        }
        known.put(name, i);
        return i;
    }

    /** All classes and interfaces above this one, nearest class first, then the interfaces. */
    Set<String> above(String name) {
        Set<String> s = supers.get(name);
        if (s != null) return s;
        s = new LinkedHashSet<>();
        List<String> faces = new ArrayList<>();
        for (Info i = info(name); i != null; i = info(i.parent)) {
            if (!i.name.equals(name)) s.add(i.name);
            faces.addAll(i.faces);
        }
        for (int k = 0; k < faces.size(); k++) {
            if (!s.add(faces.get(k))) continue;
            Info i = info(faces.get(k));
            if (i != null) faces.addAll(i.faces);
        }
        s.remove(name);
        supers.put(name, s);
        return s;
    }

    boolean is(String name, String above) {
        return name.equals(above) || above.equals("java/lang/Object") || above(name).contains(above);
    }

    /** The class that declares what is called here, or null. */
    String method(String owner, String key) {
        Info i = info(owner);
        if (i == null) return null;
        if (i.methods.containsKey(key)) return owner;
        for (String s : above(owner)) if ((i = info(s)) != null && i.methods.containsKey(key)) return s;
        return null;
    }

    String field(String owner, String key) {
        Info i = info(owner);
        if (i == null) return null;
        if (i.fields.containsKey(key)) return owner;
        for (String s : above(owner)) if ((i = info(s)) != null && i.fields.containsKey(key)) return s;
        return null;
    }

    private int depth(String name) {
        Info i = info(name);
        return i == null ? 0 : (i.face() ? 0 : 10000) + above(name).size();
    }

    /** The given classes, those further down first. */
    List<String> deepest(List<String> names) {
        List<String> out = new ArrayList<>(names);
        Collections.sort(out);
        out.sort((a, b) -> depth(b) - depth(a));
        return out;
    }

    /** A writer that works out the frames without loading classes. */
    ClassWriter framed() {
        return new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override protected String getCommonSuperClass(String a, String b) {
                if (is(a, b)) return b;
                if (is(b, a)) return a;
                Info i = info(a), k = info(b);
                if (i == null || k == null || i.face() || k.face()) return "java/lang/Object";
                for (i = info(i.parent); i != null; i = info(i.parent)) if (is(b, i.name)) return i.name;
                return "java/lang/Object";
            }
        };
    }

}
