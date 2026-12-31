package dev.live;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Other mods decide with a plugin which of their mixins are used. The second Mixin gets stand-ins that ask the ones that are
 * already there: they have made up their minds, and starting them again could change that.
 */
public final class Plugins implements Opcodes {
    private static final String FACE = "org/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin";
    /** By the package of their mixins. */
    private static final Map<String, Object> THERE = new HashMap<>();

    private Plugins() { }

    static void find() throws ReflectiveOperationException {
        if (!THERE.isEmpty()) return;
        Method get = Class.forName("net.fabricmc.loader.impl.launch.knot.MixinServiceKnot").getDeclaredMethod("getTransformer");
        get.setAccessible(true);
        Object processor = value(get.invoke(null), "processor");
        for (String list : new String[] {"configs", "pendingConfigs"}) for (Object c : (List<?>) value(processor, list)) {
            Method plugin = c.getClass().getMethod("getPlugin");
            plugin.setAccessible(true);
            Object p = plugin.invoke(c);
            if (p != null) THERE.put(name(((IMixinConfig) c).getMixinPackage()), p);
        }
    }

    private static Set<String> helpers;

    /** Everything in the jars whose code hangs in the running Mixin, like parts of mixins that depend on the game's version. */
    static Set<String> helpers() throws ReflectiveOperationException {
        if (helpers != null) return helpers;
        Set<String> out = new HashSet<>();
        Method get = Class.forName("net.fabricmc.loader.impl.launch.knot.MixinServiceKnot").getDeclaredMethod("getTransformer");
        get.setAccessible(true);
        for (Object e : (List<?>) value(value(get.invoke(null), "extensions"), "extensions")) {
            String name = e.getClass().getName();
            if (name.startsWith("org.spongepowered.") || name.startsWith("com.llamalad7.mixinextras.")) continue;
            try (ZipFile jar = new ZipFile(new File(e.getClass().getProtectionDomain().getCodeSource().getLocation().toURI()))) {
                jar.stream().map(ZipEntry::getName).filter(n -> n.endsWith(".class")).forEach(n -> out.add(n.substring(0, n.length() - 6)));
                Live.say("mixing with " + name);
            } catch (Exception unknown) {
                Live.say("mixing without " + name + ": " + unknown);
            }
        }
        return helpers = out;
    }

    private static Object value(Object of, String name) throws ReflectiveOperationException {
        Field f = of.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(of);
    }

    private static String name(String place) {
        return place == null ? "" : place.replaceAll("\\.+$", "");
    }

    /** Called by the stand-ins. */
    public static Object ask(String place, String method, Object[] args) throws Throwable {
        Object plugin = THERE.get(name(place));
        if (plugin == null) return method.equals("shouldApplyMixin") ? Boolean.TRUE : null;
        for (Method m : Class.forName(FACE.replace('/', '.')).getMethods()) if (m.getName().equals(method)) {
            if (args.length == 4) args[3] = info(args[3]);
            try {
                return m.invoke(plugin, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
        throw new NoSuchMethodException(method);
    }

    private static Object info(Object other) {
        return Proxy.newProxyInstance(IMixinInfo.class.getClassLoader(), new Class<?>[] {IMixinInfo.class}, (proxy, m, args) -> {
            if (m.getName().equals("getConfig") || m.getName().equals("getPhase")) return null;
            Method of = other.getClass().getMethod(m.getName(), m.getParameterTypes());
            of.setAccessible(true);
            return of.invoke(other, args);
        });
    }

    static byte[] stand(String name) {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        w.visit(V1_8, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", new String[] {FACE});
        w.visitField(ACC_PRIVATE, "place", "Ljava/lang/String;", null, null).visitEnd();
        MethodVisitor m = w.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        m = w.visitMethod(ACC_PUBLIC, "onLoad", "(Ljava/lang/String;)V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitVarInsn(ALOAD, 1);
        m.visitFieldInsn(PUTFIELD, name, "place", "Ljava/lang/String;");
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        m = w.visitMethod(ACC_PUBLIC, "acceptTargets", "(Ljava/util/Set;Ljava/util/Set;)V", null, null);
        m.visitCode();
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        String apply = "(Ljava/lang/String;Lorg/objectweb/asm/tree/ClassNode;Ljava/lang/String;Lorg/spongepowered/asm/mixin/extensibility/IMixinInfo;)V";
        for (String[] e : new String[][] {{"getRefMapperConfig", "()Ljava/lang/String;"}, {"shouldApplyMixin", "(Ljava/lang/String;Ljava/lang/String;)Z"},
                {"getMixins", "()Ljava/util/List;"}, {"preApply", apply}, {"postApply", apply}}) {
            m = w.visitMethod(ACC_PUBLIC, e[0], e[1], null, new String[] {"java/lang/Throwable"});
            m.visitCode();
            m.visitVarInsn(ALOAD, 0);
            m.visitFieldInsn(GETFIELD, name, "place", "Ljava/lang/String;");
            m.visitLdcInsn(e[0]);
            int n = Type.getArgumentTypes(e[1]).length;
            m.visitLdcInsn(n);
            m.visitTypeInsn(ANEWARRAY, "java/lang/Object");
            for (int i = 0; i < n; i++) {
                m.visitInsn(DUP);
                m.visitLdcInsn(i);
                m.visitVarInsn(ALOAD, i + 1);
                m.visitInsn(AASTORE);
            }
            m.visitMethodInsn(INVOKESTATIC, "dev/live/Plugins", "ask", "(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;", false);
            Type r = Type.getReturnType(e[1]);
            if (r == Type.VOID_TYPE) {
                m.visitInsn(POP);
                m.visitInsn(RETURN);
            } else if (r == Type.BOOLEAN_TYPE) {
                m.visitTypeInsn(CHECKCAST, "java/lang/Boolean");
                m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false);
                m.visitInsn(IRETURN);
            } else {
                m.visitTypeInsn(CHECKCAST, r.getInternalName());
                m.visitInsn(ARETURN);
            }
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        w.visitEnd();
        return w.toByteArray();
    }
}
