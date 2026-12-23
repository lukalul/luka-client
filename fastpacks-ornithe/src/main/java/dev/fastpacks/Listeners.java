package dev.fastpacks;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.IResourceManagerReloadListener;

/** Finds everyone the game tells about new resource packs, also when another mod has put its own manager in the game's place. */
final class Listeners {
    private Listeners() { }

    /** In the order they are told; empty when they cannot be found. */
    static List<IResourceManagerReloadListener> of(Object manager) {
        List<IResourceManagerReloadListener> out = new ArrayList<IResourceManagerReloadListener>();
        try {
            look(manager, out);
            // a wrapper: the real manager is one of its fields
            if (out.isEmpty()) for (Field f : manager.getClass().getDeclaredFields()) {
                f.setAccessible(true);
                Object inside = f.get(manager);
                if (inside != null && f.getType().getSimpleName().endsWith("ResourceManager")) look(inside, out);
            }
        } catch (Exception error) {
            FastPacks.reportOnce("resource listeners", error);
            out.clear();
        }
        return out;
    }

    private static void look(Object manager, List<IResourceManagerReloadListener> out) throws IllegalAccessException {
        for (Field f : manager.getClass().getDeclaredFields()) {
            if (!Collection.class.isAssignableFrom(f.getType()) && !Map.class.isAssignableFrom(f.getType())) continue;
            f.setAccessible(true);
            Object value = f.get(manager);
            if (value instanceof Map) value = ((Map<?, ?>) value).values();
            if (value != null) for (Object one : new ArrayList<Object>((Collection<?>) value)) {
                IResourceManagerReloadListener l = one instanceof IResourceManagerReloadListener ? (IResourceManagerReloadListener) one : one == null ? null : wrapped(one, 3);
                boolean known = l == null;
                for (IResourceManagerReloadListener o : out) known |= o == l;
                if (!known) out.add(l);
            }
        }
    }

    /** The listener inside a wrapper, or inside the wrapper in that. */
    private static IResourceManagerReloadListener wrapped(Object wrapper, int deep) throws IllegalAccessException {
        for (Class<?> type = wrapper.getClass(); type != null && type != Object.class; type = type.getSuperclass()) for (Field f : type.getDeclaredFields()) {
            if (f.isSynthetic() || f.getType().isPrimitive() || !f.getType().isInterface()) continue;
            f.setAccessible(true);
            Object inside = f.get(wrapper);
            if (inside instanceof IResourceManagerReloadListener) return (IResourceManagerReloadListener) inside;
            if (inside == null || deep == 0 || !f.getType().getSimpleName().contains("Reload")) continue;
            IResourceManagerReloadListener found = wrapped(inside, deep - 1);
            if (found != null) return found;
        }
        return null;
    }
}
