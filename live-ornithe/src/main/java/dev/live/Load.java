package dev.live;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Prepares classes while they are loaded, since the shape of a loaded class is final: everything becomes reachable from the
 * classes that later hold added code, and luka's own classes get a place for new fields and one spare constructor.
 */
final class Load implements ClassFileTransformer, Opcodes {
    static final String ROOM = "dev/live/Room", SPARE = "(I[Ljava/lang/Object;BBB)V";
    /** Updated code of classes that are not loaded yet. */
    static final Map<String, byte[]> NEXT = new ConcurrentHashMap<>();

    private final Host host;
    private final Predicate<String> ours;

    Load(Host host, Predicate<String> ours) {
        this.host = host;
        this.ours = ours;
    }

    /** Other mods' classes that luka's mixins change. */
    static final java.util.Set<String> MORE = new java.util.HashSet<>();

    static boolean game(String name) {
        return name.startsWith("net/minecraft/") || MORE.contains(name);
    }

    @Override public byte[] transform(ClassLoader from, String name, Class<?> loaded, ProtectionDomain domain, byte[] code) {
        if (loaded != null || name == null || from != host.loader()) return null;
        try {
            byte[] next = NEXT.get(name);
            if (name.indexOf('$') > 0 && (game(name) || ours.test(name)) && mentions(code, "$SwitchMap$")) Enums.TABLES.add(name.replace('/', '.'));
            if (next != null) return next;
            if (ours.test(name)) return shape(code, true);
            return game(name) ? shape(code, false) : null;
        } catch (Throwable error) {
            Live.say("could not prepare " + name + ": " + error);
            return null;
        }
    }

    static byte[] shape(byte[] code, boolean ours) {
        ClassReader in = new ClassReader(code);
        boolean face = (in.getAccess() & ACC_INTERFACE) != 0;
        boolean room = !face && (ours || mentions(code, "MixinMerged;"));
        ClassWriter out = new ClassWriter(in, 0);
        in.accept(new ClassVisitor(ASM9, out) {
            boolean has, spare;

            @Override public void visit(int version, int access, String name, String signature, String parent, String[] faces) {
                for (String f : faces) has |= f.equals(ROOM);
                if (room && !has) {
                    faces = java.util.Arrays.copyOf(faces, faces.length + 1);
                    faces[faces.length - 1] = ROOM;
                }
                super.visit(version, (ours ? access & ~ACC_FINAL : access) | ACC_PUBLIC, name, signature, parent, faces);
            }

            @Override public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                if (!face) access = access & ~(ACC_PRIVATE | ACC_PROTECTED | (ours || name.startsWith("$SwitchMap$") ? ACC_FINAL : 0)) | ACC_PUBLIC;
                return super.visitField(access, name, desc, signature, value);
            }

            @Override public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] thrown) {
                if (name.equals("<init>") && desc.equals(SPARE)) spare = true;
                if (!name.equals("<clinit>")) {
                    if (ours || (access & ACC_PRIVATE) != 0) access &= ~ACC_FINAL;
                    access = access & ~(ACC_PRIVATE | ACC_PROTECTED) | ACC_PUBLIC;
                }
                MethodVisitor m = super.visitMethod(access, name, desc, signature, thrown);
                return !ours ? m : new MethodVisitor(ASM9, m) {
                    private boolean kept;

                    @Override public void visitMethodInsn(int op, String owner, String call, String type, boolean itf) {
                        org.objectweb.asm.tree.MethodInsnNode other = Mirror.instead(owner, call, type);
                        if (other != null) { other.accept(mv); return; }
                        super.visitMethodInsn(op, owner, call, type, itf);
                        if (!lists(owner, call, type) || owner.equals(in.getSuperName())) return;
                        visitInsn(DUP);
                        super.visitMethodInsn(INVOKESTATIC, "dev/live/Enums", "keep", "(Ljava/lang/Object;)V", false);
                        kept = true;
                    }

                    @Override public void visitMaxs(int stack, int locals) { super.visitMaxs(kept ? stack + 1 : stack, locals); }
                };
            }

            @Override public void visitEnd() {
                if (room && !has) room(cv, in.getClassName());
                if (ours && !face && !spare) spare(cv);
                super.visitEnd();
            }
        }, 0);
        return out.toByteArray();
    }

    /** Whether this call makes a map or set by the constants of a fixed list. */
    static boolean lists(String owner, String call, String type) {
        if (owner.equals("java/util/EnumMap")) return call.equals("<init>") || call.equals("clone");
        return owner.equals("java/util/EnumSet") && (type.endsWith(")Ljava/util/EnumSet;") || call.equals("clone"));
    }

    private static void room(ClassVisitor v, String name) {
        String type = "[Ljava/lang/Object;";
        v.visitField(ACC_PUBLIC | ACC_TRANSIENT | ACC_SYNTHETIC, "live$f", type, null, null).visitEnd();
        MethodVisitor m = v.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, "live$f", "()" + type, null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, name, "live$f", type);
        m.visitInsn(ARETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        m = v.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, "live$f", "(" + type + ")V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitVarInsn(ALOAD, 1);
        m.visitFieldInsn(PUTFIELD, name, "live$f", type);
        m.visitInsn(RETURN);
        m.visitMaxs(2, 2);
        m.visitEnd();
    }

    private static void spare(ClassVisitor v) {
        MethodVisitor m = v.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, "<init>", SPARE, null, null);
        m.visitCode();
        m.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        m.visitInsn(DUP);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false);
        m.visitInsn(ATHROW);
        m.visitMaxs(2, 6);
        m.visitEnd();
    }

    static boolean mentions(byte[] code, String text) {
        byte[] t = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        outer:
        for (int i = 0, n = code.length - t.length; i <= n; i++) {
            for (int k = 0; k < t.length; k++) if (code[i + k] != t[k]) continue outer;
            return true;
        }
        return false;
    }
}
