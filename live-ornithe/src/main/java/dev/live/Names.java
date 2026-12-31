package dev.live;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Finds the running class for every class of a new build. The compiler numbers unnamed classes, so one more of them renames the
 * rest; and some changes no loaded class can take, then the class comes in again under another name.
 */
final class Names implements Opcodes {
    /** Name in the build to name in the game, where they differ. */
    final Map<String, String> to = new HashMap<>();
    /** The unnamed classes of a class in order, by names in the game. */
    final Map<String, List<String>> inside = new LinkedHashMap<>();

    static String outer(String name) {
        int d = name.lastIndexOf('$');
        if (d <= 0 || d == name.length() - 1) return null;
        for (int i = d + 1; i < name.length(); i++) if (!Character.isDigit(name.charAt(i))) return null;
        return name.substring(0, d);
    }

    static Map<String, List<String>> inside(Set<String> names) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String n : names) if (outer(n) != null) out.computeIfAbsent(outer(n), x -> new ArrayList<>()).add(n);
        for (List<String> l : out.values()) l.sort((a, b) -> Integer.parseInt(a.substring(a.lastIndexOf('$') + 1)) - Integer.parseInt(b.substring(b.lastIndexOf('$') + 1)));
        return out;
    }

    /**
     * @param build the new classes by their own names
     * @param was the classes as they run, before any rewriting
     * @param base the shapes the running classes were loaded with
     * @param before what the last update found
     * @param given other names that are fixed
     * @param again named classes that have to come in under another name
     */
    Names(int gen, Map<String, byte[]> build, Map<String, byte[]> was, Map<String, byte[]> base, Names before, Set<String> again, Map<String, String> given) {
        if (before != null) for (Map.Entry<String, String> e : before.to.entrySet()) if (outer(e.getKey()) == null) to.put(e.getKey(), e.getValue());
        to.putAll(given);
        for (String n : again) if (outer(n) == null) to.put(n, n + "$live" + gen);
        Map<String, List<String>> mine = inside(build.keySet());
        Map<String, List<String>> old = before == null ? inside(was.keySet()) : before.inside;
        List<String> todo = new ArrayList<>(mine.keySet());
        todo.sort((a, b) -> a.length() - b.length());
        for (String o : todo) {
            String now = to.getOrDefault(o, o);
            List<String> a = mine.get(o), b = old.getOrDefault(now, java.util.Collections.emptyList());
            List<String> ta = new ArrayList<>(), tb = new ArrayList<>(), ka = new ArrayList<>(), kb = new ArrayList<>();
            for (String n : a) add(build.get(n), n, o, ta, ka);
            for (String n : b) add(was.get(n), n, now, tb, kb);
            int[] pair = Text.align(ta, tb, ka, kb);
            if (build.containsKey(o) && was.containsKey(now)) constants(a, b, Lists.bodies(Text.node(build.get(o))), Lists.bodies(Text.node(was.get(now))), pair);
            List<String> list = new ArrayList<>();
            for (int i = 0; i < a.size(); i++) {
                String n = pair[i] >= 0 ? b.get(pair[i]) : null;
                // tables for a switch over an enum hold nothing else: a changed one is a new one
                if (n != null && ta.get(i).contains("$SwitchMap$") && !ta.get(i).equals(tb.get(pair[i]))) n = null;
                if (again.contains(a.get(i))) n = null;
                if (n == null) n = now + "$live" + gen + "x$" + (i + 1);
                list.add(n);
                if (!n.equals(a.get(i))) to.put(a.get(i), n);
            }
            inside.put(now, list);
        }
        to.entrySet().removeIf(e -> e.getKey().equals(e.getValue()));
    }

    /** Constants with a body of their own belong together by their names, wherever they stand. */
    private static void constants(List<String> a, List<String> b, Map<String, String> now, Map<String, String> before, int[] pair) {
        if (now.isEmpty() || before.isEmpty()) return;
        for (int i = 0; i < pair.length; i++) {
            String constant = now.get(a.get(i));
            if (constant == null) continue;
            pair[i] = -1;
            for (int k = 0; k < b.size(); k++) if (constant.equals(before.get(b.get(k)))) pair[i] = k;
        }
        for (int i = 0; i < pair.length; i++) if (now.get(a.get(i)) == null && pair[i] >= 0 && before.containsKey(b.get(pair[i]))) pair[i] = -1;
    }

    /** What the class does, and what it is (two of the same kind can take each other's place). */
    private static void add(byte[] code, String name, String outer, List<String> text, List<String> kind) {
        ClassNode n = Text.node(code);
        StringBuilder t = new StringBuilder(), k = new StringBuilder();
        k.append(n.superName).append(n.interfaces).append(n.outerMethod == null ? "" : Text.masked(n.outerMethod));
        for (FieldNode f : n.fields) k.append(f.name).append(f.desc).append(f.access & ACC_STATIC).append(' ');
        for (MethodNode m : n.methods) {
            if (m.name.equals("<init>")) k.append(m.desc);
            t.append(Text.masked(m.name)).append(m.desc).append('\n').append(Text.of(m));
        }
        text.add(plain(k + "\n" + t));
        kind.add(plain(k.toString()));
    }

    /** Names of unnamed classes say nothing, their numbers differ from build to build. */
    private static String plain(String text) {
        return text.replaceAll("\\$live\\d+x\\$\\d+", "\\$#").replaceAll("\\$live\\d+", "").replaceAll("\\$\\d+(?=[;.\\s)\\]]|$)", "\\$#");
    }

    /** The build's classes by the names they have in the game. */
    Map<String, byte[]> apply(Map<String, byte[]> build) {
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : build.entrySet()) out.put(to.getOrDefault(e.getKey(), e.getKey()), one(e.getValue()));
        return out;
    }

    byte[] one(byte[] code) {
        if (to.isEmpty()) return code;
        boolean any = false;
        Set<String> tried = new HashSet<>();
        for (String n : to.keySet()) {
            String stem = outer(n) == null ? n : outer(n);
            if (tried.add(stem) && (Load.mentions(code, stem) || Load.mentions(code, stem.replace('/', '.')))) { any = true; break; }
        }
        if (!any) return code;
        ClassWriter w = new ClassWriter(0);
        ClassNode n = new ClassNode();
        new ClassReader(code).accept(new ClassRemapper(n, new SimpleRemapper(to)), 0);
        // names as text, for Class.forName
        for (MethodNode m : n.methods) for (org.objectweb.asm.tree.AbstractInsnNode i : m.instructions) if (i instanceof org.objectweb.asm.tree.LdcInsnNode) {
            org.objectweb.asm.tree.LdcInsnNode c = (org.objectweb.asm.tree.LdcInsnNode) i;
            String now = c.cst instanceof String ? to.get(((String) c.cst).replace('.', '/')) : null;
            if (now != null) c.cst = now.replace('/', '.');
        }
        n.innerClasses.removeIf((InnerClassNode i) -> i.name.contains("$live"));
        n.accept(w);
        return w.toByteArray();
    }
}
