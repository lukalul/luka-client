package dev.fastpacks.mix;

import java.io.IOException;
import java.io.InputStream;

/** Reads the plain game's own files. Called on worker threads. */
public interface VanillaFiles {
    /** The file at a full path such as {@code assets/minecraft/textures/items/apple.png}, or null when there is none. */
    InputStream open(String path) throws IOException;

    /** The files packed beside a class of the game (any class of the game jar). */
    static VanillaFiles of(final Class<?> gameClass) {
        return new VanillaFiles() {
            @Override
            public InputStream open(String path) {
                return gameClass.getResourceAsStream("/" + path);
            }
        };
    }
}
