package dev.live;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

/** The statements of a constructor or a static part, grouped so that every group can run without the others. */
final class Blocks implements Opcodes {
    static final class Block {
        final List<AbstractInsnNode> code = new ArrayList<>();
        final Set<String> writes = new HashSet<>(), reads = new HashSet<>();
        boolean alone = true;
        String text;
        /** Labels at the end: jumped to from inside, but they start the next statement. */
        final Set<LabelNode> after = new HashSet<>();
    }

    private Blocks() { }

    static List<Block> of(String owner, MethodNode m) throws Exception {
        AbstractInsnNode[] code = m.instructions.toArray();
        Frame<BasicValue>[] frames = new Analyzer<>(new BasicInterpreter()).analyze(owner, m);
        int params = (m.access & ACC_STATIC) != 0 ? 0 : 1, own = params;
        for (Type t : Type.getArgumentTypes(m.desc)) params += t.getSize();
        int[] part = new int[code.length];
        int count = -1;
        boolean fresh = true;
        for (int i = 0; i < code.length; i++) {
            // a statement starts where nothing is on the stack
            if (code[i].getOpcode() >= 0 && frames[i] != null && frames[i].getStackSize() == 0) fresh = true;
            if (fresh && code[i].getOpcode() >= 0) { count++; fresh = false; }
            part[i] = Math.max(count, 0);
        }
        count = Math.max(count + 1, 1);
        // labels, lines and frames belong to what follows them
        for (int i = code.length - 2; i >= 0; i--) if (code[i].getOpcode() < 0) part[i] = part[i + 1];
        int[] group = new int[count];
        for (int i = 0; i < count; i++) group[i] = i;
        Map<AbstractInsnNode, Integer> at = new IdentityHashMap<>();
        for (int i = 0; i < code.length; i++) at.put(code[i], i);
        int[] first = new int[count + 1];
        java.util.Arrays.fill(first, code.length);
        for (int i = code.length - 1; i >= 0; i--) if (code[i].getOpcode() >= 0) first[part[i]] = i;
        Map<LabelNode, Integer> outside = new IdentityHashMap<>();
        for (int i = 0; i < code.length; i++) {
            AbstractInsnNode c = code[i];
            List<LabelNode> to = new ArrayList<>();
            if (c instanceof JumpInsnNode) to.add(((JumpInsnNode) c).label);
            if (c instanceof TableSwitchInsnNode) { to.addAll(((TableSwitchInsnNode) c).labels); to.add(((TableSwitchInsnNode) c).dflt); }
            if (c instanceof LookupSwitchInsnNode) { to.addAll(((LookupSwitchInsnNode) c).labels); to.add(((LookupSwitchInsnNode) c).dflt); }
            for (LabelNode l : to) reach(group, part, first, at, outside, i, l);
        }
        for (TryCatchBlockNode t : m.tryCatchBlocks) {
            reach(group, part, first, at, outside, at.get(t.start), t.end);
            span(group, part[at.get(t.start)], part[at.get(t.handler)]);
        }
        Map<Integer, Integer> writer = new HashMap<>();
        for (int i = 0; i < code.length; i++) {
            int v = code[i] instanceof VarInsnNode ? ((VarInsnNode) code[i]).var : code[i] instanceof IincInsnNode ? ((IincInsnNode) code[i]).var : -1;
            if (v < params) continue;
            if (code[i].getOpcode() >= ISTORE && code[i].getOpcode() <= ASTORE) writer.put(v, part[i]);
            if (writer.containsKey(v)) join(group, writer.get(v), part[i]);
        }
        Map<Integer, Block> out = new java.util.TreeMap<>();
        BitSet ends = new BitSet();
        for (int i = 0; i < code.length; i++) {
            int g = root(group, part[i]);
            Block b = out.computeIfAbsent(g, x -> new Block());
            AbstractInsnNode c = code[i];
            b.code.add(c);
            if (c.getOpcode() == RETURN) ends.set(g);
            if (c instanceof VarInsnNode && ((VarInsnNode) c).var < params && ((VarInsnNode) c).var >= own) b.alone = false;
            if (c instanceof MethodInsnNode && ((MethodInsnNode) c).name.equals("<init>") && own == 1 && frames[i] != null
                    && superCall(code, i, frames)) b.alone = false;
            if (c instanceof FieldInsnNode) {
                FieldInsnNode f = (FieldInsnNode) c;
                if (f.owner.equals(owner)) (f.getOpcode() == PUTFIELD || f.getOpcode() == PUTSTATIC ? b.writes : b.reads).add(f.name + ":" + f.desc);
            }
        }
        for (Map.Entry<LabelNode, Integer> l : outside.entrySet()) {
            int next = part[at.get(l.getKey())], g = root(group, l.getValue());
            if (root(group, next) == g) continue;
            Block b = out.get(g);
            b.after.add(l.getKey());
            for (int k = g; k < next; k++) if (root(group, k) != g) b.alone = false;
            for (int k = next; k < count; k++) if (root(group, k) == g) b.alone = false;
        }
        List<Block> list = new ArrayList<>();
        for (Map.Entry<Integer, Block> e : out.entrySet()) {
            Block b = e.getValue();
            // the last return stands for itself; one inside a statement leaves the whole method
            int real = 0;
            for (AbstractInsnNode c : b.code) if (c.getOpcode() >= 0) real++;
            if (ends.get(e.getKey())) { if (real == 1) continue; if (b.code.stream().filter(c -> c.getOpcode() == RETURN).count() > 1) b.alone = false; }
            b.text = Text.of(b.code.toArray(new AbstractInsnNode[0]), m.tryCatchBlocks);
            list.add(b);
        }
        return list;
    }

    /** Whether this is the this(...) or super(...) call: made on the object itself, not on a new one. */
    private static boolean superCall(AbstractInsnNode[] code, int i, Frame<BasicValue>[] frames) {
        int made = 0;
        for (int k = i - 1; k >= 0; k--) {
            if (code[k] instanceof MethodInsnNode && ((MethodInsnNode) code[k]).name.equals("<init>")) made++;
            if (code[k].getOpcode() == NEW && --made < 0) return false;
            if (code[k].getOpcode() >= 0 && frames[k] != null && frames[k].getStackSize() == 0) break;
        }
        return true;
    }

    private static void reach(int[] group, int[] part, int[] first, Map<AbstractInsnNode, Integer> at, Map<LabelNode, Integer> outside, int i, LabelNode l) {
        int to = part[at.get(l)];
        if (to > part[i] && at.get(l) <= first[to]) {
            span(group, part[i], to - 1);
            outside.put(l, part[i]);
        } else {
            span(group, part[i], to);
        }
    }

    private static void span(int[] group, int a, int b) {
        for (int i = Math.min(a, b); i < Math.max(a, b); i++) join(group, i, i + 1);
    }

    private static void join(int[] group, int a, int b) {
        a = root(group, a);
        b = root(group, b);
        if (a != b) group[Math.max(a, b)] = Math.min(a, b);
    }

    private static int root(int[] group, int a) {
        while (group[a] != a) a = group[a];
        return a;
    }
}
