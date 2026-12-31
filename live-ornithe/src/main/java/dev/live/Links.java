package dev.live;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Whether everything new code asks for is there. A part that is read only at the start (a renderer, a library) stays the old one. */
final class Links {
    private Links() { }

    /** @param waiting the first parts of the names of packages in jars that change with the next start only */
    static void check(Host host, Map<String, byte[]> was, Map<String, byte[]> now, Map<String, byte[]> mixed, Set<String> changed, Set<String> waiting) throws Remake.Cannot {
        World world = new World(host, now);
        for (Map.Entry<String, byte[]> e : mixed.entrySet()) world.put(Text.node(e.getValue()));
        for (String n : changed) {
            byte[] code = now.get(n);
            if (code == null) continue;
            Set<String> before = was.containsKey(n) ? asks(was.get(n)) : new HashSet<>();
            for (String a : asks(code)) {
                if (before.contains(a)) continue;
                int space = a.indexOf(' ');
                String owner = a.substring(0, space), key = a.substring(space + 1);
                if (owner.startsWith("java/") || owner.startsWith("dev/live/")) continue;
                if (world.info(owner) == null) {
                    for (String w : waiting) if (owner.startsWith(w)) throw new Remake.Cannot(n + " needs " + owner + " of a part that is only read at the start");
                    continue; // of a mod that is not there
                }
                if (key.isEmpty() || whole(world, owner)) continue;
                if (!there(world, owner, key) && (now.containsKey(owner) || !has(host.loader(), owner, key)))
                    throw new Remake.Cannot(n + " needs " + owner + "." + key);
            }
        }
    }

    private static boolean there(World world, String owner, String key) {
        if (key.startsWith("<init>")) return world.info(owner).methods.containsKey(key);
        return (key.indexOf('(') < 0 ? world.field(owner, key) : world.method(owner, key)) != null;
    }

    /** Asks the class itself: other mods add members that its file does not have. */
    private static boolean has(ClassLoader loader, String owner, String key) {
        try {
            java.util.ArrayDeque<Class<?>> todo = new java.util.ArrayDeque<>();
            todo.add(Class.forName(owner.replace('/', '.'), false, loader));
            if (key.startsWith("<init>")) {
                for (java.lang.reflect.Constructor<?> m : todo.peek().getDeclaredConstructors()) if (key.equals("<init>" + Type.getConstructorDescriptor(m))) return true;
                return false;
            }
            for (Class<?> c; (c = todo.poll()) != null; ) {
                if (key.indexOf('(') < 0) {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) if (key.equals(f.getName() + ":" + Type.getDescriptor(f.getType()))) return true;
                } else for (java.lang.reflect.Method m : c.getDeclaredMethods()) if (key.equals(m.getName() + Type.getMethodDescriptor(m))) return true;
                if (c.getSuperclass() != null) todo.add(c.getSuperclass());
                todo.addAll(java.util.Arrays.asList(c.getInterfaces()));
            }
            return false;
        } catch (ClassNotFoundException | LinkageError unknown) {
            return true; // nothing can be said about it
        }
    }

    /** Whether something above this class is out of reach, so nothing can be said about it. */
    private static boolean whole(World world, String owner) {
        World.Info i = world.info(owner);
        if (i.parent != null && world.info(i.parent) == null) return true;
        for (String s : world.above(owner)) {
            World.Info a = world.info(s);
            if (a == null || s.startsWith("java/") && !s.equals("java/lang/Object") || a.parent != null && world.info(a.parent) == null) return true;
        }
        return false;
    }

    /** What a class asks of others: "owner name(types)result", "owner name:type" or "owner ". */
    private static Set<String> asks(byte[] code) {
        Set<String> out = new HashSet<>();
        for (MethodNode m : Text.node(code).methods) for (AbstractInsnNode i : m.instructions) {
            if (i instanceof MethodInsnNode) {
                MethodInsnNode c = (MethodInsnNode) i;
                if (!c.owner.startsWith("[")) out.add(c.owner + " " + c.name + c.desc);
            } else if (i instanceof FieldInsnNode) {
                FieldInsnNode f = (FieldInsnNode) i;
                out.add(f.owner + " " + f.name + ":" + f.desc);
            } else if (i instanceof TypeInsnNode) {
                Type t = Type.getObjectType(((TypeInsnNode) i).desc);
                if (t.getSort() == Type.ARRAY) t = t.getElementType();
                if (t.getSort() == Type.OBJECT) out.add(t.getInternalName() + " ");
            } else if (i instanceof InvokeDynamicInsnNode) {
                for (Object a : ((InvokeDynamicInsnNode) i).bsmArgs) if (a instanceof Handle && ((Handle) a).getDesc().startsWith("(")) out.add(((Handle) a).getOwner() + " " + ((Handle) a).getName() + ((Handle) a).getDesc());
            }
        }
        return out;
    }
}
