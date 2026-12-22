package dev.fastpacks.mix;

/** One picture the player can draw: a file of its own, or the areas of a shared sheet that belong to one part. */
public final class Texture {
    /** Stable name, e.g. {@code "textures/items/diamond_sword"} or {@code "textures/gui/icons@crosshair"}. */
    public final String id;
    /** "Diamond sword". */
    public final String label;
    public final Part part;
    final Slot slot;
    /** The areas of a sheet as x, y, w, h from {@link #left}, {@link #top} on, in 256ths of the sheet; null for a whole file. */
    final int[][] areas;
    final int left, top, unitsWide, unitsHigh;

    Texture(Slot slot) {
        this.slot = slot;
        this.part = slot.part;
        String path = slot.paths[slot.paths.length - 1], plain = path.substring(0, path.length() - 4);
        id = slot.shared() ? plain + "@" + part.id : plain;
        label = slot.shared() ? part.label : words(slot.name());
        if (!slot.shared()) {
            areas = null;
            left = top = unitsWide = unitsHigh = 0;
            return;
        }
        int x0 = 256, y0 = 256, x1 = 0, y1 = 0;
        for (int[] r : slot.view) {
            x0 = Math.min(x0, r[0]);
            y0 = Math.min(y0, r[1]);
            x1 = Math.max(x1, r[0] + r[2]);
            y1 = Math.max(y1, r[1] + r[3]);
        }
        left = x0;
        top = y0;
        unitsWide = x1 - x0;
        unitsHigh = y1 - y0;
        areas = new int[slot.view.length][];
        for (int i = 0; i < areas.length; i++) areas[i] = new int[] {slot.view[i][0] - x0, slot.view[i][1] - y0, slot.view[i][2], slot.view[i][3]};
    }

    /** Null when nothing can be drawn there: sounds, texts, and pictures only known by what packs have. */
    static Texture of(Slot slot, Catalogue catalogue) {
        return slot.picture() && slot.id < catalogue.slots.size() ? new Texture(slot) : null;
    }

    private static String words(String name) {
        StringBuilder b = new StringBuilder(name.replace('_', ' '));
        if (b.length() > 0) b.setCharAt(0, Character.toUpperCase(b.charAt(0)));
        return b.toString();
    }

    private String path() {
        return slot.paths[slot.paths.length - 1];
    }

    public boolean item() {
        return path().startsWith("textures/items/");
    }

    public boolean block() {
        return path().startsWith("textures/blocks/");
    }

    public boolean crosshair() {
        return slot.inverts();
    }

    /** Whether blocks of it stand side by side although one can see through it. */
    public boolean fullBlock() {
        String n = slot.name();
        return block() && (n.startsWith("leaves_") || n.startsWith("glass") && !n.startsWith("glass_pane") || n.equals("ice") || n.equals("slime") || n.startsWith("water_") || n.startsWith("lava_") || n.equals("mob_spawner"));
    }

    /** Whether it is only a part of a larger picture. */
    public boolean sheet() {
        return areas != null;
    }

    /** Whether the game reads a tall picture of this kind as frames under each other. */
    boolean strips() {
        return item() || block();
    }

    /** The colour the game lays over the picture (grass and leaves are grey in the file), else white. */
    public int tint() {
        if (!block()) return 0xFFFFFFFF;
        String n = slot.name();
        if (n.equals("grass_top") || n.equals("grass_side_overlay") || n.equals("tallgrass") || n.equals("fern") || n.startsWith("double_plant_grass") || n.startsWith("double_plant_fern")) return 0xFF91BD59;
        if (n.startsWith("leaves_spruce")) return 0xFF619961;
        if (n.startsWith("leaves_birch")) return 0xFF80A755;
        if (n.startsWith("leaves_") || n.equals("vine")) return 0xFF77AB2F;
        if (n.equals("waterlily")) return 0xFF208030;
        return 0xFFFFFFFF;
    }

    @Override
    public String toString() {
        return id;
    }
}
