package dev.live;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.*;

/** Code as text without what the compiler numbers through, to tell what changed. */
final class Text {
    private Text() { }

    static ClassNode node(byte[] code) {
        ClassNode n = new ClassNode();
        new ClassReader(code).accept(n, ClassReader.EXPAND_FRAMES);
        return n;
    }

    /** The class file without line numbers, written the same way for equal code. */
    static byte[] plain(byte[] code) {
        ClassNode n = new ClassNode();
        new ClassReader(code).accept(n, ClassReader.SKIP_DEBUG);
        n.innerClasses.clear();
        ClassWriter w = new ClassWriter(0);
        n.accept(w);
        return w.toByteArray();
    }

    static String masked(String name) {
        return name.startsWith("lambda$") ? name.replaceAll("\\$\\d+$", "") : name;
    }

    static String of(MethodNode m) {
        return of(m.instructions.toArray(), m.tryCatchBlocks);
    }

    static String of(AbstractInsnNode[] code, List<TryCatchBlockNode> tries) {
        Map<LabelNode, Integer> labels = new IdentityHashMap<>();
        StringBuilder s = new StringBuilder();
        for (AbstractInsnNode i : code) one(s, i, labels);
        if (tries != null) for (TryCatchBlockNode t : tries) if (labels.containsKey(t.start))
            s.append("try ").append(at(t.start, labels)).append(at(t.end, labels)).append(at(t.handler, labels)).append(t.type).append('\n');
        return s.toString();
    }

    private static int at(LabelNode l, Map<LabelNode, Integer> labels) {
        return labels.computeIfAbsent(l, x -> labels.size());
    }

    private static void one(StringBuilder s, AbstractInsnNode i, Map<LabelNode, Integer> labels) {
        if (i instanceof FrameNode || i instanceof LineNumberNode) return;
        if (i instanceof LabelNode) {
            // only labels that are jumped to say something; they are named by the jump
            if (labels.containsKey(i)) s.append(':').append(labels.get(i)).append('\n');
            return;
        }
        s.append(i.getOpcode()).append(' ');
        if (i instanceof VarInsnNode) s.append(((VarInsnNode) i).var);
        else if (i instanceof IntInsnNode) s.append(((IntInsnNode) i).operand);
        else if (i instanceof TypeInsnNode) s.append(((TypeInsnNode) i).desc);
        else if (i instanceof FieldInsnNode) { FieldInsnNode f = (FieldInsnNode) i; s.append(f.owner).append('.').append(f.name).append(f.desc); }
        else if (i instanceof MethodInsnNode) { MethodInsnNode m = (MethodInsnNode) i; s.append(m.owner).append('.').append(masked(m.name)).append(m.desc); }
        else if (i instanceof LdcInsnNode) { Object c = ((LdcInsnNode) i).cst; s.append(c.getClass().getSimpleName()).append(c); }
        else if (i instanceof IincInsnNode) s.append(((IincInsnNode) i).var).append('+').append(((IincInsnNode) i).incr);
        else if (i instanceof JumpInsnNode) s.append(at(((JumpInsnNode) i).label, labels));
        else if (i instanceof MultiANewArrayInsnNode) s.append(((MultiANewArrayInsnNode) i).desc).append(((MultiANewArrayInsnNode) i).dims);
        else if (i instanceof TableSwitchInsnNode) {
            TableSwitchInsnNode t = (TableSwitchInsnNode) i;
            s.append(t.min).append(at(t.dflt, labels));
            for (LabelNode l : t.labels) s.append(',').append(at(l, labels));
        } else if (i instanceof LookupSwitchInsnNode) {
            LookupSwitchInsnNode t = (LookupSwitchInsnNode) i;
            s.append(t.keys).append(at(t.dflt, labels));
            for (LabelNode l : t.labels) s.append(',').append(at(l, labels));
        } else if (i instanceof InvokeDynamicInsnNode) {
            InvokeDynamicInsnNode d = (InvokeDynamicInsnNode) i;
            s.append(d.name).append(d.desc);
            for (Object a : d.bsmArgs) {
                if (a instanceof Handle) s.append(' ').append(((Handle) a).getOwner()).append('.').append(masked(((Handle) a).getName())).append(((Handle) a).getDesc());
                else s.append(' ').append(a);
            }
        }
        s.append('\n');
    }

    /** For every entry of a the matching one of b, or -1: equal ones in order first, then between them those of the same kind in order. */
    static int[] align(List<String> a, List<String> b, List<String> kindA, List<String> kindB) {
        int n = a.size(), m = b.size();
        int[][] len = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) for (int k = m - 1; k >= 0; k--)
            len[i][k] = same(a, b, kindA, kindB, i, k) ? len[i + 1][k + 1] + 1 : Math.max(len[i + 1][k], len[i][k + 1]);
        int[] out = new int[n];
        java.util.Arrays.fill(out, -1);
        boolean[] used = new boolean[m];
        List<int[]> gaps = new ArrayList<>();
        int i = 0, k = 0, i0 = 0, k0 = 0;
        while (i < n && k < m) {
            if (same(a, b, kindA, kindB, i, k)) {
                gaps.add(new int[] {i0, i, k0, k});
                out[i] = k;
                used[k] = true;
                i0 = ++i;
                k0 = ++k;
            } else if (len[i + 1][k] >= len[i][k + 1]) i++;
            else k++;
        }
        gaps.add(new int[] {i0, n, k0, m});
        for (int[] g : gaps) for (int x = g[0]; x < g[1]; x++) {
            for (int y = g[2]; y < g[3]; y++) if (!used[y] && kindA.get(x).equals(kindB.get(y))) {
                out[x] = y;
                used[y] = true;
                break;
            }
        }
        return out;
    }

    private static boolean same(List<String> a, List<String> b, List<String> ka, List<String> kb, int i, int k) {
        return ka.get(i).equals(kb.get(k)) && a.get(i).equals(b.get(k));
    }
}
