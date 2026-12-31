package dev.live;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed lists (enums) that get other constants while the game runs. The constants that were there stay the same objects, with
 * their new place in the list; what Java keeps by that place (maps, sets, tables of a switch) is sorted again.
 */
public final class Enums {
    private static final ConcurrentLinkedQueue<WeakReference<Object>> KEPT = new ConcurrentLinkedQueue<>();
    /** Classes that hold the tables of "switch" over constants. */
    static final java.util.Set<String> TABLES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final AtomicInteger COUNT = new AtomicInteger();
    private static volatile int tidyAt = 256;

    private Enums() { }

    /** Called where luka's code makes a map or set by constants. */
    public static void keep(Object made) {
        if (made == null) return;
        KEPT.add(new WeakReference<>(made));
        if (COUNT.incrementAndGet() < tidyAt) return;
        int left = 0;
        for (Iterator<WeakReference<Object>> i = KEPT.iterator(); i.hasNext(); ) if (i.next().get() == null) i.remove(); else left++;
        COUNT.set(left);
        tidyAt = Math.max(256, left * 2);
    }

    /** One list while it changes: its constants before, with their places. */
    static final class Change {
        final Class<?> type;
        final Object[] before;
        final int[] at;

        Change(Class<?> type) {
            this.type = type;
            before = type.getEnumConstants();
            at = new int[before.length];
            for (int i = 0; i < at.length; i++) at[i] = ((Enum<?>) before[i]).ordinal();
        }

        /** The list has its new constants. */
        void finish(ClassLoader loader) throws Throwable {
            Grip.set(Class.class, "enumConstants", type, null);
            Grip.set(Class.class, "enumConstantDirectory", type, null);
            Object[] now = type.getEnumConstants();
            Map<Object, Integer> to = new IdentityHashMap<>();
            for (int i = 0; i < now.length; i++) to.put(now[i], i);
            // whoever still has one that is gone must not reach behind the end of a table
            for (Object o : before) if (!to.containsKey(o)) Grip.set(Enum.class, "ordinal", o, 0);
            String table = "$SwitchMap$" + type.getName().replace('.', '$');
            for (String name : TABLES) {
                Field f;
                try {
                    Class<?> in = Class.forName(name, false, loader);
                    if (!Grip.started(in)) continue;
                    f = in.getDeclaredField(table);
                } catch (ReflectiveOperationException | LinkageError other) {
                    continue;
                }
                f.setAccessible(true);
                int[] old = (int[]) f.get(null), fresh = new int[now.length];
                if (old == null || old.length != before.length) continue;
                for (int i = 0; i < before.length; i++) if (to.containsKey(before[i])) fresh[to.get(before[i])] = old[at[i]];
                Grip.still(f, fresh);
            }
            Map<Object, Object> done = new IdentityHashMap<>();
            for (WeakReference<Object> r : KEPT) {
                Object o = r.get();
                if (o == null || done.put(o, o) != null) continue;
                if (o instanceof java.util.EnumMap) map(o, now, to);
                else if (o instanceof java.util.EnumSet) set(o, now, to);
            }
        }

        private void map(Object o, Object[] now, Map<Object, Integer> to) throws Throwable {
            Class<?> in = java.util.EnumMap.class;
            if (Grip.get(in, "keyType", o) != type) return;
            synchronized (o) {
                Object[] old = (Object[]) Grip.get(in, "vals", o), vals = new Object[now.length];
                if (old.length != before.length) return; // made since
                int size = 0;
                for (int i = 0; i < before.length; i++) if (to.containsKey(before[i]) && old[at[i]] != null) { vals[to.get(before[i])] = old[at[i]]; size++; }
                Grip.set(in, "keyUniverse", o, now);
                Grip.set(in, "vals", o, vals);
                Grip.set(in, "size", o, size);
            }
        }

        private void set(Object o, Object[] now, Map<Object, Integer> to) throws Throwable {
            Class<?> in = java.util.EnumSet.class;
            if (Grip.get(in, "elementType", o) != type) return;
            boolean large = o.getClass().getSimpleName().startsWith("Jumbo");
            synchronized (o) {
                if (((Object[]) Grip.get(in, "universe", o)).length != before.length) return;
                Object was = Grip.get(o.getClass(), "elements", o);
                long[] words = large ? (long[]) was : new long[] {(Long) was}, fresh = new long[(now.length + 63) >>> 6];
                int size = 0;
                for (int i = 0; i < before.length; i++) if ((words[at[i] >>> 6] >>> at[i] & 1) != 0 && to.containsKey(before[i])) {
                    int n = to.get(before[i]);
                    fresh[n >>> 6] |= 1L << n;
                    size++;
                }
                Grip.set(in, "universe", o, now);
                Grip.set(o.getClass(), "elements", o, large ? fresh : (Object) (fresh.length == 0 ? 0L : fresh[0]));
                if (large) Grip.set(o.getClass(), "size", o, size);
            }
        }
    }

    /** A constant that was there takes over what the new one of its name holds, and stays. */
    public static Enum<?> same(Enum<?> now, Enum<?> was) throws Throwable {
        if (was == null || was == now || was.getClass() != now.getClass()) return now;
        Collection<Field> all = new ArrayList<>();
        for (Class<?> c = now.getClass(); c != Enum.class; c = c.getSuperclass()) for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) all.add(f);
        for (Field f : all) Grip.set(f.getDeclaringClass(), f.getName(), was, Grip.get(f.getDeclaringClass(), f.getName(), now));
        Grip.set(Enum.class, "ordinal", was, now.ordinal());
        return was;
    }
}
