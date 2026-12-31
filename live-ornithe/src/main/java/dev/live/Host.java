package dev.live;

import java.nio.file.Path;

/** Where the classes live: the game's class loader, or a small one in the tests. */
interface Host {
    ClassLoader loader();

    /** The class file as shipped, before mixins, or null. */
    byte[] bytes(String name);

    /** Makes the classes of a jar known to the loader. */
    void add(Path jar) throws Exception;
}
