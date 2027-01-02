package dev.fastpacks.scene;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Every picture the scene beside the pack list needs from a pile of packs, on one sheet, so that it is one upload and the
 * whole scene is one drawing. Never changes once made; safe to hand from thread to thread. No game types.
 */
public final class SceneArt {
    /**
     * The pictures by their {@link #area} name: "name | file inside assets/minecraft/textures/ without .png | longest side".
     * Larger pictures are averaged down to that side. A strip of frames gives its first one.
     */
    public static final String[] FILES = {
        "stone | blocks/stone | 64", "cobblestone | blocks/cobblestone | 64", "dirt | blocks/dirt | 64", "planks | blocks/planks_oak | 64",
        "grass_top | blocks/grass_top | 64", "grass_side | blocks/grass_side | 64", "grass_overlay | blocks/grass_side_overlay | 64",
        "wool_white | blocks/wool_colored_white | 64", "wool_red | blocks/wool_colored_red | 64", "wool_blue | blocks/wool_colored_blue | 64",
        "wool_yellow | blocks/wool_colored_yellow | 64", "wool_lime | blocks/wool_colored_lime | 64", "wool_orange | blocks/wool_colored_orange | 64",
        "wool_light_blue | blocks/wool_colored_light_blue | 64", "wool_purple | blocks/wool_colored_purple | 64", "wool_black | blocks/wool_colored_black | 64",
        "sword | items/diamond_sword | 128", "pearl | items/ender_pearl | 64", "potion | items/potion_bottle_splash | 64",
        "potion_liquid | items/potion_overlay | 64", "gapple | items/apple_golden | 64", "rod | items/fishing_rod_uncast | 64",
        "pickaxe | items/diamond_pickaxe | 64", "bow | items/bow_standby | 64",
        "skin | entity/steve | 128", "armor_1 | models/armor/diamond_layer_1 | 512", "armor_2 | models/armor/diamond_layer_2 | 512",
        "icons | gui/icons | 512", "widgets | gui/widgets | 512", "particles | particle/particles | 256",
        "font | font/ascii | 512",
    };

    /** Where a picture lies on the sheet, in its pixels. */
    public static final class Area {
        public final int x, y, w, h;

        public Area(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /** The sheet: 0xAARRGGBB, not premultiplied, top row first. */
    public final int width, height;
    public final int[] argb;
    /** What the grey grass is coloured with in a plain field, 0xFFRRGGBB (from the pack's own colour map). */
    public final int grass;
    private final Map<String, Area> areas;

    public SceneArt(int width, int height, int[] argb, int grass, Map<String, Area> areas) {
        if (argb.length != width * height) throw new IllegalArgumentException("wrong size");
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.grass = grass;
        this.areas = Collections.unmodifiableMap(new HashMap<String, Area>(areas));
    }

    /** Null only when neither a pack nor the game has the picture. */
    public Area area(String name) {
        return areas.get(name);
    }
}
