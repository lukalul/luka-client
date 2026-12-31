package dev.live;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.*;

/** Finds what a fixed list (enum) with other constants means for the rest of the code. */
final class Lists implements Opcodes {
    /** Fixed lists that have other constants now, or the same ones made differently. */
    final Set<String> changed = new LinkedHashSet<>();
    /** Classes that make something out of such a list when they or their objects start. */
    final Set<String> holders = new LinkedHashSet<>();
    /** Fields that get a new name, since what they hold has the old length: "class.name:type" to the name. */
    final Map<String, String> renamed;

    /**
     * @param was the classes as they run
     * @param now the new ones, by the same names
     * @param renamed fields the last updates gave new names
     */
    Lists(int gen, Map<String, byte[]> was, Map<String, byte[]> now, Map<String, String> renamed) throws Exception {
        this.renamed = new HashMap<>(renamed);
        for (Map.Entry<String, byte[]> e : now.entrySet()) {
            byte[] o = was.get(e.getKey());
            if (o == null || java.util.Arrays.equals(o, e.getValue()) || !list(o) || !list(e.getValue())) continue;
            ClassNode a = Text.node(o), b = Text.node(e.getValue());
            List<String> names = names(a), next = names(b);
            if (names.equals(next) && values(a).equals(values(b))) continue;
            // constants that stay must stay what they are
            Map<String, String> bodies = made(a), others = made(b);
            for (String n : names) if (next.contains(n) && !String.valueOf(bodies.get(n)).equals(String.valueOf(others.get(n)))) throw new Remake.Cannot("the constant " + n + " of " + a.name + " is another kind of object");
            if (names.size() <= 64 && next.size() > 64) throw new Remake.Cannot("the fixed list " + a.name + " is too long now");
            changed.add(e.getKey());
        }
        if (!changed.isEmpty()) scan(gen, now, was.keySet());
    }

    /** Looks for what is made out of these lists. */
    void scan(int gen, Map<String, byte[]> code, Set<String> known) throws Exception {
        for (Map.Entry<String, byte[]> e : code.entrySet()) {
            if (!known.contains(e.getKey()) || changed.contains(e.getKey()) || !mentioned(e.getValue())) continue;
            ClassNode n = Text.node(e.getValue());
            Set<String> starts = new HashSet<>(), later = new HashSet<>();
            for (MethodNode m : n.methods) {
                if (!uses(m.instructions, changed)) continue;
                boolean start = m.name.equals("<init>") || m.name.equals("<clinit>");
                if (start) holders.add(n.name);
                for (Blocks.Block b : Blocks.of(n.name, m)) if (uses(b.code, changed)) for (String w : b.writes) {
                    if (!w.substring(w.indexOf(':') + 1).startsWith("[")) continue;
                    if (start && !b.alone) throw new Remake.Cannot(n.name + "." + w + " depends on a fixed list");
                    (start ? starts : later).add(w);
                }
            }
            later.removeAll(starts);
            if (!later.isEmpty()) throw new Remake.Cannot(n.name + "." + later + " depends on a fixed list");
            for (FieldNode f : n.fields) if (starts.contains(f.name + ":" + f.desc)) {
                if ((f.access & (ACC_STATIC | ACC_FINAL)) == (ACC_STATIC | ACC_FINAL)) continue; // made again where it is
                renamed.put(n.name + "." + f.name + ":" + f.desc, f.name.replaceAll("\\$live\\d+$", "") + "$live" + gen);
            }
        }
        // the build names them as ever: what was found in renamed code goes back to the name in the build
        for (String k : new ArrayList<>(renamed.keySet())) {
            int colon = k.indexOf(':');
            String plain = k.substring(0, colon).replaceAll("\\$live\\d+$", "") + k.substring(colon);
            if (!plain.equals(k)) renamed.put(plain, renamed.remove(k));
        }
    }

    boolean mentioned(byte[] code) {
        for (String c : changed) if (Load.mentions(code, c)) return true;
        return false;
    }

    /** Gives the fields their names. Also for what the last updates renamed, so it is done with every build. */
    static Map<String, byte[]> apply(Map<String, String> renamed, Map<String, byte[]> code, World world) {
        if (renamed.isEmpty()) return code;
        Set<String> names = new HashSet<>();
        for (String k : renamed.keySet()) names.add(k.substring(k.lastIndexOf('.', k.indexOf(':')) + 1, k.indexOf(':')));
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : code.entrySet()) {
            boolean any = false;
            for (String k : renamed.keySet()) {
                String owner = k.substring(0, k.lastIndexOf('.', k.indexOf(':')));
                any |= Load.mentions(e.getValue(), owner) || world.info(e.getKey()) != null && world.is(e.getKey(), owner);
            }
            if (!any) { out.put(e.getKey(), e.getValue()); continue; }
            ClassWriter w = new ClassWriter(0);
            new ClassReader(e.getValue()).accept(new ClassRemapper(w, new Remapper(ASM9) {
                @Override public String mapFieldName(String owner, String name, String desc) {
                    if (!names.contains(name)) return name;
                    String in = world.field(owner, name + ":" + desc);
                    return renamed.getOrDefault((in == null ? owner : in) + "." + name + ":" + desc, name);
                }
            }), 0);
            out.put(e.getKey(), w.toByteArray());
        }
        return out;
    }

    private static boolean list(byte[] code) {
        ClassReader r = new ClassReader(code);
        return (r.getAccess() & ACC_ENUM) != 0 && "java/lang/Enum".equals(r.getSuperName());
    }

    static List<String> names(ClassNode n) {
        List<String> out = new ArrayList<>();
        for (FieldNode f : n.fields) if ((f.access & ACC_ENUM) != 0) out.add(f.name);
        return out;
    }

    /** How the constants are made, as text. */
    private static String values(ClassNode n) throws Exception {
        StringBuilder s = new StringBuilder();
        List<String> names = names(n);
        for (MethodNode m : n.methods) if (m.name.equals("<clinit>")) for (Blocks.Block b : Blocks.of(n.name, m)) for (AbstractInsnNode i : b.code) if (constant(i, n.name, names)) { s.append(b.text); break; }
        return s.toString();
    }

    /** Whether this gives a constant its field. */
    static boolean constant(AbstractInsnNode i, String list, List<String> names) {
        return i.getOpcode() == PUTSTATIC && ((FieldInsnNode) i).owner.equals(list) && ((FieldInsnNode) i).desc.equals("L" + list + ";") && names.contains(((FieldInsnNode) i).name);
    }

    /** Constant to the class of its object. */
    private static Map<String, String> made(ClassNode n) {
        Map<String, String> out = new HashMap<>();
        List<String> names = names(n);
        for (MethodNode m : n.methods) if (m.name.equals("<clinit>")) {
            String first = null;
            for (AbstractInsnNode i : m.instructions) {
                if (i.getOpcode() == NEW && first == null) first = ((TypeInsnNode) i).desc;
                if (i.getOpcode() == PUTSTATIC) { if (constant(i, n.name, names)) out.put(((FieldInsnNode) i).name, first); first = null; }
            }
        }
        return out;
    }

    /** Classes of constants with a body of their own to the constant. */
    static Map<String, String> bodies(ClassNode n) {
        Map<String, String> out = new HashMap<>();
        if ((n.access & ACC_ENUM) == 0) return out;
        for (Map.Entry<String, String> e : made(n).entrySet()) if (e.getValue() != null && !e.getValue().equals(n.name)) out.put(e.getValue(), e.getKey());
        return out;
    }

    /** Whether code asks for all constants of one of these lists. */
    static boolean uses(Iterable<AbstractInsnNode> code, Set<String> lists) {
        if (lists.isEmpty()) return false;
        boolean all = false, type = false;
        for (AbstractInsnNode i : code) {
            if (i instanceof MethodInsnNode) {
                MethodInsnNode m = (MethodInsnNode) i;
                if (lists.contains(m.owner) && (m.name.equals("values") || m.name.equals("valueOf"))) return true;
                all |= m.owner.equals("java/util/EnumSet") && (m.name.equals("allOf") || m.name.equals("complementOf") || m.name.equals("range")) || m.owner.equals("java/lang/Class") && m.name.equals("getEnumConstants");
            }
            if (i instanceof LdcInsnNode && ((LdcInsnNode) i).cst instanceof Type) type |= lists.contains(((Type) ((LdcInsnNode) i).cst).getInternalName());
        }
        return all && type;
    }

    /** Whether code of the list itself has to do with its constants. */
    static boolean mentions(Iterable<AbstractInsnNode> code, String list) {
        for (AbstractInsnNode i : code) {
            if (i instanceof FieldInsnNode && ((FieldInsnNode) i).owner.equals(list) && ((FieldInsnNode) i).desc.endsWith("L" + list + ";")) return true;
            if (i instanceof MethodInsnNode && ((MethodInsnNode) i).owner.equals(list) && ((MethodInsnNode) i).desc.endsWith("L" + list + ";")) return true;
        }
        return false;
    }
}
