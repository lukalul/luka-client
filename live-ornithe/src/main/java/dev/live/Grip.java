package dev.live;

import java.io.OutputStream;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Java's own way to replace the code of loaded classes, taken without a start option. */
final class Grip implements Opcodes {
    static Instrumentation java;
    private static MethodHandles.Lookup root;

    private Grip() { }

    @SuppressWarnings("removal")
    static void take(Path folder) throws Throwable {
        Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        u.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) u.get(null);
        Field f = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
        root = (MethodHandles.Lookup) unsafe.getObject(unsafe.staticFieldBase(f), unsafe.staticFieldOffset(f));
        Path jar = agent(folder);
        ClassLoader app = ClassLoader.getSystemClassLoader();
        root.findVirtual(app.getClass(), "appendToClassPathForInstrumentation", MethodType.methodType(void.class, String.class)).invoke(app, jar.toString());
        root.findStatic(Class.forName("sun.instrument.InstrumentationImpl"), "loadAgent", MethodType.methodType(void.class, String.class))
                .invoke(jar.toString());
        java = (Instrumentation) System.getProperties().remove("dev.live.java");
        if (java == null || !java.isRedefineClassesSupported() || !java.isRetransformClassesSupported()) throw new IllegalStateException("not given");
    }

    static MethodHandles.Lookup root() { return root; }

    private static Object inner;
    private static Class<?> innerType;
    private static final java.util.Map<String, MethodHandle> CALLS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Object[]> PLACES = new java.util.concurrent.ConcurrentHashMap<>();

    private static MethodHandle inner(String name, Class<?> result, Class<?>... types) throws Throwable {
        MethodHandle m = CALLS.get(name + result);
        if (m != null) return m;
        if (inner == null) {
            innerType = Class.forName("jdk.internal.misc.Unsafe");
            inner = root.findStatic(innerType, "getUnsafe", MethodType.methodType(innerType)).invoke();
        }
        m = root.findVirtual(innerType, name, MethodType.methodType(result, types)).bindTo(inner);
        CALLS.put(name + result, m);
        return m;
    }

    /** Whether the static part of a class has run. */
    static boolean started(Class<?> type) throws Throwable {
        return !(boolean) inner("shouldBeInitialized", boolean.class, Class.class).invoke(type);
    }

    /** Where a field of an object is: its offset and type. */
    private static Object[] place(Class<?> in, String field) throws Throwable {
        String key = in.getName() + "." + field;
        Object[] p = PLACES.get(key);
        if (p != null) return p;
        // Java hides fields of its own classes from reflection, so the type is given by what is known about them
        long at = (long) inner("objectFieldOffset", long.class, Class.class, String.class).invoke(in, field);
        Class<?> type = Object.class;
        if (in == Enum.class || in.getName().startsWith("java.util.") && field.equals("size")) type = int.class;
        else if (in.getName().equals("java.util.RegularEnumSet")) type = long.class;
        else if (!in.getName().startsWith("java.")) type = in.getDeclaredField(field).getType();
        PLACES.put(key, p = new Object[] {at, type});
        return p;
    }

    private static String word(Class<?> type) {
        if (!type.isPrimitive()) return "Reference";
        String n = type.getName();
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** Reads a field of an object, whatever Java thinks of it. */
    static Object get(Class<?> in, String field, Object of) throws Throwable {
        Object[] p = place(in, field);
        Class<?> t = (Class<?>) p[1], u = t.isPrimitive() ? t : Object.class;
        return inner("get" + word(t), u, Object.class, long.class).invoke(of, (long) p[0]);
    }

    /** Writes it, also a final one. */
    static void set(Class<?> in, String field, Object of, Object to) throws Throwable {
        Object[] p = place(in, field);
        Class<?> t = (Class<?>) p[1], u = t.isPrimitive() ? t : Object.class;
        inner("put" + word(t) + "Volatile", void.class, Object.class, long.class, u).invoke(of, (long) p[0], to);
    }

    /** Writes a static field, also a final one. */
    static void still(java.lang.reflect.Field f, Object to) throws Throwable {
        Object base = inner("staticFieldBase", Object.class, java.lang.reflect.Field.class).invoke(f);
        long at = (long) inner("staticFieldOffset", long.class, java.lang.reflect.Field.class).invoke(f);
        inner("putReferenceVolatile", void.class, Object.class, long.class, Object.class).invoke(base, at, to);
    }

    /** A jar with one class, which hands over what Java gives it. */
    private static Path agent(Path folder) throws Exception {
        ClassWriter w = new ClassWriter(0);
        w.visit(V1_8, ACC_PUBLIC | ACC_SUPER, "dev/live/agent/Hand", null, "java/lang/Object", null);
        MethodVisitor m = w.visitMethod(ACC_PUBLIC | ACC_STATIC, "agentmain", "(Ljava/lang/String;Ljava/lang/instrument/Instrumentation;)V", null, null);
        m.visitCode();
        m.visitMethodInsn(INVOKESTATIC, "java/lang/System", "getProperties", "()Ljava/util/Properties;", false);
        m.visitLdcInsn("dev.live.java");
        m.visitVarInsn(ALOAD, 1);
        m.visitMethodInsn(INVOKEVIRTUAL, "java/util/Properties", "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false);
        m.visitInsn(POP);
        m.visitInsn(RETURN);
        m.visitMaxs(3, 2);
        m.visitEnd();
        w.visitEnd();
        Manifest manifest = new Manifest();
        Attributes a = manifest.getMainAttributes();
        a.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        a.putValue("Launcher-Agent-Class", "dev.live.agent.Hand");
        a.putValue("Agent-Class", "dev.live.agent.Hand");
        a.putValue("Can-Redefine-Classes", "true");
        a.putValue("Can-Retransform-Classes", "true");
        Files.createDirectories(folder);
        Path jar = folder.resolve("hand-" + ProcessHandle.current().pid() + ".jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream z = new JarOutputStream(out, manifest)) {
            z.putNextEntry(new JarEntry("dev/live/agent/Hand.class"));
            z.write(w.toByteArray());
            z.closeEntry();
        }
        jar.toFile().deleteOnExit();
        return jar;
    }
}
