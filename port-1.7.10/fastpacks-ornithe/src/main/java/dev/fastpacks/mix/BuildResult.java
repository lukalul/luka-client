package dev.fastpacks.mix;

import java.io.File;
import java.util.Collections;
import java.util.List;

/** A finished mix. */
public final class BuildResult {
    public final File file;
    /** Files inside the zip. */
    public final int entries;
    /** What could not be carried over, as plain sentences. */
    public final List<String> notes;

    BuildResult(File file, int entries, List<String> notes) {
        this.file = file;
        this.entries = entries;
        this.notes = Collections.unmodifiableList(notes);
    }
}
