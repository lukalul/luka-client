package dev.live;

import java.io.InputStream;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Hands new code to Java. Java first reads and checks all of it, which takes long, and then stops the game for a moment to put it
 * in. The first part runs in the background: this class is the last one on the list, and Java asks before it reads it, so the
 * answer waits here until the game is at a good place.
 */
final class Gate extends Thread {
    private final ClassDefinition[] all;
    private final CountDownLatch ready = new CountDownLatch(1), go = new CountDownLatch(1), done = new CountDownLatch(1);
    private volatile boolean dropped;
    private volatile Throwable error;

    private static byte[] own;

    private static ClassDefinition last() throws Exception {
        if (own == null) try (InputStream in = Gate.class.getResourceAsStream("Gate.class")) { own = in.readAllBytes(); }
        return new ClassDefinition(Gate.class, own);
    }

    /** The first replacement of a game makes Java throw away everything it has compiled so far, so it is done at the start, for nothing. */
    static void warm() throws Exception {
        Grip.java.redefineClasses(last());
    }

    /** Checks the new code and comes back when it could go in. */
    Gate(List<ClassDefinition> classes) throws Exception {
        super("luka live swap");
        all = classes.toArray(new ClassDefinition[classes.size() + 1]);
        all[classes.size()] = last();
        setDaemon(true);
        setPriority(MIN_PRIORITY);
        start();
        ready.await();
        if (error != null) throw new IllegalStateException("Java does not take it: " + error, error);
    }

    @Override public void run() {
        ClassFileTransformer wait = new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader from, String name, Class<?> loaded, ProtectionDomain domain, byte[] code) {
                if (loaded != Gate.class) return null;
                setPriority(MAX_PRIORITY);
                ready.countDown();
                try {
                    go.await();
                } catch (InterruptedException end) {
                    dropped = true;
                }
                return dropped ? new byte[] {0} : null;
            }
        };
        Grip.java.addTransformer(wait, false);
        try {
            Grip.java.redefineClasses(all);
        } catch (Throwable wrong) {
            error = wrong;
        } finally {
            Grip.java.removeTransformer(wait);
            done.countDown();
            ready.countDown();
        }
    }

    /** Puts it in: all classes at once, or none. */
    void open() throws Throwable {
        go.countDown();
        done.await();
        if (error != null) throw error;
    }

    /** It is not wanted any more. */
    void drop() {
        dropped = true;
        go.countDown();
    }
}
