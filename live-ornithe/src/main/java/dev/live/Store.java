package dev.live;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

/** The fields that came with an update. Updated code reads and writes them here, by number. */
public final class Store {
    static final int MAX = 8192;
    private static final Object NULL = new Object();
    static final Object[] ZERO = new Object[MAX];
    static final Method[] INIT = new Method[MAX];

    private Store() { }

    public static Object get(Object of, int id) {
        Object[] a = room(of, id);
        Object v = a[id];
        if (v == null) v = first(of, a, id);
        return v == NULL ? null : v;
    }

    public static void put(Object of, Object value, int id) {
        room(of, id)[id] = value == null ? NULL : value;
    }

    /** An object from before the update: the field gets the value its class starts it with. */
    private static Object first(Object of, Object[] a, int id) {
        a[id] = ZERO[id] == null ? NULL : ZERO[id];
        Method init = INIT[id];
        if (init != null) {
            try {
                init.invoke(null, of);
            } catch (Throwable error) {
                Live.say("a new field starts empty: " + init + ": " + (error.getCause() == null ? error : error.getCause()));
            }
        }
        return room(of, id)[id];
    }

    private static Object[] room(Object of, int id) {
        if (of instanceof Room) {
            Room r = (Room) of;
            Object[] a = r.live$f();
            if (a == null || a.length <= id) r.live$f(a = grown(a, id));
            return a;
        }
        if (of == null) throw new NullPointerException();
        Key gone;
        while ((gone = (Key) GONE.poll()) != null) OTHERS.remove(gone);
        Object[] a = OTHERS.get(new Key(of, null));
        if (a == null || a.length <= id) OTHERS.put(new Key(of, GONE), a = grown(a, id));
        return a;
    }

    private static Object[] grown(Object[] a, int id) {
        Object[] b = new Object[id + 8];
        if (a != null) System.arraycopy(a, 0, b, 0, a.length);
        return b;
    }

    private static final ReferenceQueue<Object> GONE = new ReferenceQueue<>();
    private static final ConcurrentHashMap<Key, Object[]> OTHERS = new ConcurrentHashMap<>();

    private static final class Key extends WeakReference<Object> {
        private final int hash;

        Key(Object of, ReferenceQueue<Object> queue) {
            super(of, queue);
            hash = System.identityHashCode(of);
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object o) {
            if (o == this) return true;
            Object a = get();
            return a != null && o instanceof Key && ((Key) o).get() == a;
        }
    }
}
