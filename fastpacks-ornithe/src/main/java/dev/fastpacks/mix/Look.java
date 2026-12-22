package dev.fastpacks.mix;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One way a part can look, and the packs that have it. */
public final class Look {
    public final Part part;
    /** Stable across restarts: the same pictures give the same id. */
    public final String id;
    /** The plain game's own look. */
    public final boolean isDefault;
    /** The pack with the highest-resolution copy; null for the default look. */
    public final PackSource pack;
    /** Names of the other packs with the same look. */
    public final List<String> alsoIn;
    /** 16, 32, 64...; 0 when it means nothing for this part. */
    public final int resolution;
    /** How many files or areas of a sheet the look changes. */
    public final int files;
    /** Plain sentences about what comes along or had to be left out. */
    public final List<String> notes;

    final List<Previews.Shot> shots;
    private final Set<String> ids, paths;

    Look(Part part, String id, boolean isDefault, PackSource pack, List<String> alsoIn, int resolution, int files, List<String> notes,
         List<Previews.Shot> shots, Set<String> ids, Set<String> paths) {
        this.part = part;
        this.id = id;
        this.isDefault = isDefault;
        this.pack = pack;
        this.alsoIn = Collections.unmodifiableList(alsoIn);
        this.resolution = resolution;
        this.files = files;
        this.notes = Collections.unmodifiableList(notes);
        this.shots = shots;
        this.ids = new HashSet<String>(ids);
        this.paths = new HashSet<String>(paths);
    }

    /** Whether a saved choice means this look, also when it was made from another pack that shares it. */
    public boolean matches(Recipe.Choice choice) {
        if (choice == null || choice.isDefault != isDefault) return false;
        return isDefault || ids.contains(choice.look) || paths.contains(choice.packPath);
    }

    @Override
    public String toString() {
        return part.id + ":" + (isDefault ? "default" : pack.name);
    }
}
