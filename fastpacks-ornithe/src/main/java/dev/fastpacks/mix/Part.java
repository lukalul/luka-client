package dev.fastpacks.mix;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One thing a pack can change and the player can pick: a group ("Swords") or one of its smaller parts ("Diamond sword").
 * A choice for a smaller part beats the choice for its group. Parts are fixed for a game version; compare them by {@link #id}.
 */
public final class Part {
    /** Stable name used in saved recipes, e.g. {@code "swords"} or {@code "swords.diamond"}. */
    public final String id;
    /** English label. */
    public final String label;
    /** The group this part belongs to, or null for a group. */
    public final Part parent;

    final List<Part> children = new ArrayList<Part>();
    /** Slots this part owns itself (a group's own slots are its "everything else"). */
    final List<Slot> own = new ArrayList<Slot>();
    /** Position in the catalogue, used by the disk cache. */
    final int index;

    Part(String id, String label, Part parent, int index) {
        this.id = id;
        this.label = label;
        this.parent = parent;
        this.index = index;
    }

    /** The smaller parts of a group, in display order; empty for a smaller part or a group that is not split. */
    public List<Part> children() {
        return Collections.unmodifiableList(children);
    }

    public boolean isGroup() {
        return parent == null;
    }

    /** False for parts without pictures (sounds, texts): their variants have a name but nothing to draw. */
    public boolean hasPictures() {
        String g = parent == null ? id : parent.id;
        return !g.equals("sounds") && !g.equals("texts");
    }

    /** True when {@code other} is this part or one of its smaller parts. */
    boolean covers(Part other) {
        return other == this || other != null && other.parent == this;
    }

    @Override
    public String toString() {
        return id;
    }
}
