package dev.fastpacks;

import dev.fastpacks.mixin.ResourceManagerInvoker;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;

/** Lets the game read from other packs without telling anyone, also when Ornithe's library has its own manager in the game's place. */
final class PackSwitch {
    private static final String LIBRARY = "net.ornithemc.osl.resource.loader.";

    private PackSwitch() { }

    /** Why it cannot be done here, or null. */
    static String problem(IReloadableResourceManager manager) {
        if (manager.getClass() == SimpleReloadableResourceManager.class) return null;
        if (!manager.getClass().getName().equals(LIBRARY + "impl.adapter.ResourceManagerAdapter")) return "an unknown keeper of packs, " + manager.getClass().getName();
        try {
            Object inside = field(manager, "resourceManager");
            field(inside, "resourcePacks");
            field(inside, "resourceManagers");
            field(inside, "legacyResourceManager");
            wrap(manager);
            others(inside);
            return null;
        } catch (Exception changed) {
            return "a library this was not made for, " + changed;
        }
    }

    /** Client thread only; after {@link #problem} found none. */
    static void to(IReloadableResourceManager manager, List<IResourcePack> packs) throws Exception {
        if (manager.getClass() == SimpleReloadableResourceManager.class) {
            ((ResourceManagerInvoker) manager).fastpacks$clear();
            for (IResourcePack p : packs) ((SimpleReloadableResourceManager) manager).reloadResourcePack(p);
            return;
        }
        Object inside = field(manager, "resourceManager"), older = field(inside, "legacyResourceManager");
        Object wrapped = wrap(manager).invoke(manager, packs);
        ((Collection<?>) field(inside, "resourcePacks")).clear();
        ((Map<?, ?>) field(inside, "resourceManagers")).clear();
        Method clear = older.getClass().getDeclaredMethod("clear");
        clear.setAccessible(true);
        clear.invoke(older);
        inside.getClass().getMethod("addAll", Iterable.class).invoke(inside, wrapped);
    }

    /** Tells those who wait for the library's own word that packs are changing or have changed. */
    @SuppressWarnings("unchecked")
    static void say(IReloadableResourceManager manager, boolean before) {
        if (manager.getClass() == SimpleReloadableResourceManager.class) return;
        try {
            Object inside = field(manager, "resourceManager");
            Object event = Class.forName(LIBRARY + "api.client.ClientResourceLoaderEvents").getField(before ? "START_RESOURCE_RELOAD" : "END_RESOURCE_RELOAD").get(null);
            Object context = Class.forName(LIBRARY + "impl.resource.reload.SimpleResourceReloadContext").getConstructor(List.class, List.class)
                    .newInstance(field(inside, "resourcePacks"), field(inside, "registeredReloaders"));
            ((BiConsumer<Object, Object>) event.getClass().getMethod("invoker").invoke(event)).accept(inside, context);
        } catch (Exception error) {
            FastPacks.reportOnce("word of new packs", error);
        }
    }

    /** Those who are told by the library only, not by the game. */
    private static List<Object> others(Object inside) throws Exception {
        List<Object> out = new ArrayList<Object>();
        for (Object one : (Collection<?>) field(inside, "registeredReloaders")) if (Listeners.wrapped(one, 3) == null) out.add(one);
        return out;
    }

    /** Lets everyone load again whom {@link Listeners} does not know. */
    static void tellOthers(IReloadableResourceManager manager) throws Exception {
        if (manager.getClass() == SimpleReloadableResourceManager.class) return;
        Object inside = field(manager, "resourceManager");
        Method tell = inside.getClass().getMethod("singleReload", Class.forName(LIBRARY + "api.resource.reload.ResourceReloader"));
        for (Object one : others(inside)) tell.invoke(inside, one);
    }

    private static Method wrap(Object manager) throws NoSuchMethodException {
        Method wrap = manager.getClass().getDeclaredMethod("wrapResourcePacks", List.class);
        wrap.setAccessible(true);
        return wrap;
    }

    private static Object field(Object of, String name) throws Exception {
        Field f = of.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(of);
    }
}
