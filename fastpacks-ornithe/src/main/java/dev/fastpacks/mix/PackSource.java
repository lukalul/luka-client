package dev.fastpacks.mix;

import java.io.File;

/** One pack to take looks from: a zip or a folder, only ever read. */
public final class PackSource {
    public final File file;
    /** The name shown to the player. */
    public final String name;

    public PackSource(File file, String name) {
        this.file = file.getAbsoluteFile();
        this.name = name == null || name.trim().isEmpty() ? file.getName() : name;
    }

    /** The path a recipe remembers. */
    String path() {
        return file.getPath().replace('\\', '/');
    }

    @Override
    public String toString() {
        return name;
    }
}
