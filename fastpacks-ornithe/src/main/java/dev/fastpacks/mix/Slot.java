package dev.fastpacks.mix;

/**
 * One file, or a set of rectangles inside one shared sheet, that belongs to exactly one part. Paths are relative to
 * {@code assets/minecraft/}. Rectangles are x, y, w, h in the 256x256 coordinates the game draws with, whatever the real
 * size of the picture.
 */
final class Slot {
    /** Several files can supply the same thing (an HD font beside the plain one); the first one present is what is seen. */
    final String[] paths;
    final Part part;
    /** Rectangles that decide what the slot looks like, or null for the whole picture. */
    final int[][] view;
    /** Rectangles copied when a shared sheet is put together; null when the slot owns its whole file. */
    final int[][] copy;
    /** Dense number inside the catalogue; dynamic slots (sounds, languages) get theirs when first seen. */
    final int id;

    Slot(int id, String[] paths, Part part, int[][] view, int[][] copy) {
        this.id = id;
        this.paths = paths;
        this.part = part;
        this.view = view;
        this.copy = copy;
    }

    boolean shared() {
        return copy != null;
    }

    /** Drawn by inverting what is behind it, so black shows as nothing and half opacity as full. */
    boolean inverts() {
        return part.id.equals("crosshair");
    }

    boolean picture() {
        return paths[0].endsWith(".png");
    }

    /** File name without folders and ending: "diamond_sword". */
    String name() {
        String p = paths[paths.length - 1];
        int dot = p.lastIndexOf('.');
        return p.substring(p.lastIndexOf('/') + 1, dot < 0 ? p.length() : dot);
    }

    /** Width of the plain game's picture, to tell a pack's resolution; 0 when it means nothing. */
    int nominalWidth() {
        String p = paths[paths.length - 1];
        if (p.startsWith("textures/items/") || p.startsWith("textures/blocks/")) return 16;
        if (p.startsWith("textures/gui/title/background/")) return 0;
        if (p.startsWith("textures/gui/")) return 256;
        if (p.startsWith("textures/particle/")) return 128;
        if (p.startsWith("textures/font/")) return 128;
        if (p.startsWith("textures/models/armor/")) return 64;
        return 0;
    }

    @Override
    public String toString() {
        return paths[paths.length - 1] + (view == null ? "" : "[" + part.id + "]");
    }
}
