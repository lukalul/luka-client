package dev.live;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.MethodInsnNode;

/** The mods find each other's methods and fields by name. Java does not show it what was added later, so they ask here. */
public final class Mirror {
    /** "class.name(parameters)" of an added method to where it is. */
    private static volatile Map<String, Method> added = new HashMap<>();
    /** "class.name" of an added static field to where it is. */
    private static volatile Map<String, Field> fields = new HashMap<>();

    private Mirror() { }

    static void set(Map<String, Method> methods, Map<String, Field> statics) {
        added = methods;
        fields = statics;
    }

    /** The call that goes here instead, or null. */
    static MethodInsnNode instead(String owner, String name, String desc) {
        String to = null;
        if (owner.equals("java/lang/Class")) {
            if (name.equals("getMethod") || name.equals("getDeclaredMethod")) to = "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;";
            else if (name.equals("getField") || name.equals("getDeclaredField")) to = "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;";
            else if (name.equals("getResourceAsStream")) return new MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC, "dev/live/Live", "open", "(Ljava/lang/Class;Ljava/lang/String;)Ljava/io/InputStream;", false);
        } else if (owner.equals("java/lang/reflect/Method") && name.equals("invoke")) to = "(Ljava/lang/reflect/Method;Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;";
        return to == null ? null : new MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC, "dev/live/Mirror", name, to, false);
    }

    private static Method find(Class<?> in, String name, Class<?>[] types, boolean above) {
        Map<String, Method> all = added;
        if (all.isEmpty()) return null;
        StringBuilder key = new StringBuilder(".").append(name).append('(');
        if (types != null) for (Class<?> t : types) key.append(Type.getDescriptor(t));
        for (Class<?> c = in; c != null; c = above ? c.getSuperclass() : null) {
            Method m = all.get(Type.getInternalName(c) + key);
            if (m != null) return m;
        }
        return null;
    }

    public static Method getMethod(Class<?> in, String name, Class<?>[] types) throws NoSuchMethodException {
        try {
            return in.getMethod(name, types);
        } catch (NoSuchMethodException none) {
            Method m = find(in, name, types, true);
            if (m == null) throw none;
            return m;
        }
    }

    public static Method getDeclaredMethod(Class<?> in, String name, Class<?>[] types) throws NoSuchMethodException {
        try {
            return in.getDeclaredMethod(name, types);
        } catch (NoSuchMethodException none) {
            Method m = find(in, name, types, false);
            if (m == null) throw none;
            return m;
        }
    }

    public static Field getField(Class<?> in, String name) throws NoSuchFieldException {
        try {
            return in.getField(name);
        } catch (NoSuchFieldException none) {
            for (Class<?> c = in; c != null; c = c.getSuperclass()) {
                Field f = fields.get(Type.getInternalName(c) + "." + name);
                if (f != null) return f;
            }
            throw none;
        }
    }

    public static Field getDeclaredField(Class<?> in, String name) throws NoSuchFieldException {
        try {
            return in.getDeclaredField(name);
        } catch (NoSuchFieldException none) {
            Field f = fields.get(Type.getInternalName(in) + "." + name);
            if (f == null) throw none;
            return f;
        }
    }

    /** An added method is static where it is, with the object as its first value. */
    public static Object invoke(Method m, Object of, Object[] args) throws IllegalAccessException, InvocationTargetException {
        if (of != null && m.getDeclaringClass().getName().startsWith("dev.live.g") && !m.getName().endsWith("$s")) {
            int n = args == null ? 0 : args.length;
            Object[] all = new Object[n + 1];
            all[0] = of;
            if (n > 0) System.arraycopy(args, 0, all, 1, n);
            args = all;
        }
        return m.invoke(of, args);
    }

}
