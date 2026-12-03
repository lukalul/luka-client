package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.world.level.border.BorderStatus;

/**
 * Look of three world effects: lightning bolts, a cast fishing rod and the world border. With the defaults every one of them
 * is drawn exactly as vanilla draws it. Also "Fast held items" (on by default): see BufferSortMixin.
 */
public final class RenderTweaks extends Module {
    private static RenderTweaks instance;

    /** Vanilla's bolt tint (0.45, 0.45, 0.5 at 0.3 alpha) as the nearest ARGB value. */
    static final int VANILLA_BOLT = 0x4C72727F;
    static final int VANILLA_LINE = 0xFF000000;
    static final int VANILLA_STILL = 0xFF20A0FF;
    static final int VANILLA_CLOSING = 0xFFFF3030;
    static final int VANILLA_WIDENING = 0xFF40FF80;

    private final Setting.Toggle hideBolts = add(new Setting.Toggle("Hide bolts", false, "Lightning strikes leave no visible bolt."));
    private final Setting.Color boltColour = add(new Setting.Color("Bolt colour", VANILLA_BOLT, ""));
    private final Setting.Toggle hideCast = add(new Setting.Toggle("Hide bobber and line", false, "Nothing of a cast rod is drawn."));
    private final Setting.Slider lineWidth = add(new Setting.Slider("Line thickness", 1, 0.1f, 5, 0.1f, ""));
    private final Setting.Color lineColour = add(new Setting.Color("Line colour", VANILLA_LINE, ""));
    private final Setting.Toggle hideStill = add(new Setting.Toggle("Hide still border", false, "Do not draw the border while it is not moving."));
    private final Setting.Color stillColour = add(new Setting.Color("Still border colour", VANILLA_STILL, ""));
    private final Setting.Toggle hideClosing = add(new Setting.Toggle("Hide closing border", false, "Do not draw the border while it shrinks."));
    private final Setting.Color closingColour = add(new Setting.Color("Closing border colour", VANILLA_CLOSING, ""));
    private final Setting.Toggle hideWidening = add(new Setting.Toggle("Hide widening border", false, "Do not draw the border while it grows."));
    private final Setting.Color wideningColour = add(new Setting.Color("Widening border colour", VANILLA_WIDENING, ""));
    // 1.21.11 sorts every held and dropped item's quads by distance each frame (they use a see-through item type); with many
    // players holding swords that sort was ~16 % of the frame (rig, 48 armoured mobs with swords, VulkanMod: 1.163 -> 0.972 ms)
    private final Setting.Toggle fastItems = add(new Setting.Toggle("Fast held items", true,
            "Held and dropped items are not sorted: more FPS around many players"));
    // sign text (text_polygon_offset) and other world text glyphs were sorted by distance every frame too: in a scene with 625
    // signs that sort was ~20 % of the frame (rig heavy1211.ps1, 2026-12-03). Glyph pixels are solid or clear in the game's
    // fonts, so the order never shows; only soft-edged resource pack fonts could blend an edge pixel differently.
    // a far sign's letters are a few pixels tall but still cost a quad each (625 signs: hundreds of thousands of vertices per
    // frame); like luka's 1.8.9 renderer, text under 2.5 screen pixels per letter is drawn as one faint bar per line
    // like luka 1.8.9's "Entity detail distance": players and mobs farther than this are drawn without their layers (armour,
    // held items, capes, elytra, heads, stuck arrows); bodies stay. 1.8.9 measured +30 % FPS with 40 armoured players at
    // 22-42 blocks with it at 16. 128 (default) = no limit.
    private final Setting.Slider detailDistance = add(new Setting.Slider("Entity detail distance", 128, 16, 128, 8,
            "Beyond this, no armour, held items or capes. 128: no limit"));
    // standing and wall sign boards as part of the terrain mesh instead of an entity model drawn every frame (SignBake)
    private final Setting.Toggle bakeSigns = add(new Setting.Toggle("Baked sign boards", true,
            "Built into the world like blocks: more FPS near many signs"));
    // beds and shut chests as part of the terrain mesh too (BlockEntityBake); an opening chest is drawn as vanilla does
    private final Setting.Toggle bakeBeds = add(new Setting.Toggle("Baked beds", true,
            "Built into the world like blocks: more FPS near many beds"));
    private final Setting.Toggle bakeChests = add(new Setting.Toggle("Baked chests", true,
            "Shut chests are built into the world like blocks instead of drawn again every frame (more FPS near many chests); a chest that opens is drawn as before until it is shut again"));
    private final Setting.Toggle farSigns = add(new Setting.Toggle("Simple far sign text", true,
            "Text too far to read is one faint bar per line: more FPS"));
    private final Setting.Toggle fastText = add(new Setting.Toggle("Fast sign text", true,
            "World text is not sorted: more FPS near many signs"));

    // name tags were built, measured and laid out anew every frame (NameTagCache; crowd of 48 named mobs: ~12 % of the render
    // thread and over half its garbage)
    private final Setting.Toggle fastTags = add(new Setting.Toggle("Fast name tags", true,
            "Laid out once until the name changes: more FPS in crowds"));

    // every slot's item model was resolved into a new render state every frame, although its icon was already in the game's
    // item atlas (GuiItemCache)
    private final Setting.Toggle fastGui = add(new Setting.Toggle("Fast inventory items", true,
            "Unchanged icons keep their prepared data: more FPS in containers"));

    // GuiRenderer draws every enchanted/animated icon into its atlas again on every frame (GuiItemCache.redrawAnimated)
    private final Setting.Toggle cachedGlint = add(new Setting.Toggle("Cached item glint", true,
            "Glinting icons redrawn up to 250 times a second; looks the same"));

    // mobs out of sight skip their client tick (perf/TickCull); block lookups kept per entity (perf/BlockCheckCache)
    private final Setting.Toggle tickCull = add(new Setting.Toggle("Mob tick culling", true,
            "Unseen mobs over 6 blocks away only glide: less CPU, same look"));
    private final Setting.Toggle blockCache = add(new Setting.Toggle("Block check cache", true,
            "Mobs keep water and lava checks until something near them changes"));

    public RenderTweaks() {
        super("Render Tweaks", "VISUALS", "Look of lightning bolts, cast fishing rods and the world border", true);
        instance = this;
    }

    @Override public void tick() { BlockEntityBake.tick(); }

    public static RenderTweaks active() {
        RenderTweaks m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** False when held and dropped items are drawn without per-frame sorting ("Fast held items"). */
    public static boolean sortItems() {
        RenderTweaks m = active();
        return m == null || !m.fastItems.on();
    }

    /** True when unchanged GUI item stacks keep their resolved render state ("Fast inventory items", GuiItemCache). */
    public static boolean fastGuiItems() {
        RenderTweaks m = active();
        return m != null && m.fastGui.on();
    }

    /** True when animated GUI item icons are redrawn at most every ~4 ms ("Cached item glint", GuiItemCache). */
    public static boolean cachedGlint() {
        RenderTweaks m = active();
        return m != null && m.cachedGlint.on();
    }

    /** True when hidden far mobs get the cheap client tick ("Mob tick culling", perf/TickCull). */
    public static boolean mobTickCulling() {
        RenderTweaks m = active();
        return m != null && m.tickCull.on();
    }

    /** True when entities keep their negative fluid checks ("Block check cache", perf/BlockCheckCache). */
    public static boolean blockCheckCache() {
        RenderTweaks m = active();
        return m != null && m.blockCache.on();
    }

    /** True when name tags keep their component, width and layout between frames ("Fast name tags", NameTagCache). */
    public static boolean fastNameTags() {
        RenderTweaks m = active();
        return m != null && m.fastTags.on();
    }

    /** Squared distance beyond which entity layers are skipped ("Entity detail distance"), or -1 for no limit. */
    public static double layerDistanceSq() {
        RenderTweaks m = active();
        if (m == null) return -1;
        float d = m.detailDistance.get();
        return d >= 128f ? -1 : (double) d * d;
    }

    /** True when sign boards are baked into the terrain ("Baked sign boards"). */
    public static boolean bakeSigns() {
        RenderTweaks m = active();
        return m != null && m.bakeSigns.on();
    }

    /** True when beds are baked into the terrain ("Baked beds"). */
    public static boolean bakeBeds() {
        RenderTweaks m = active();
        return m != null && m.bakeBeds.on();
    }

    /** True when shut chests are baked into the terrain ("Baked chests"). */
    public static boolean bakeChests() {
        RenderTweaks m = active();
        return m != null && m.bakeChests.on();
    }

    /** True when far sign text is drawn as bars ("Simple far sign text"). */
    public static boolean simpleFarSigns() {
        RenderTweaks m = active();
        return m != null && m.farSigns.on();
    }

    /** False when world text glyphs are drawn without per-frame sorting ("Fast sign text"). */
    public static boolean sortText() {
        RenderTweaks m = active();
        return m == null || !m.fastText.on();
    }

    private static float channel(int argb, int shift) { return ((argb >>> shift) & 0xFF) / 255f; }

    // ---- lightning ----

    public static boolean skipBolt() {
        RenderTweaks m = active();
        return m != null && (m.hideBolts.on() || (m.boltColour.get() >>> 24) == 0);
    }

    /** One channel of the bolt colour (0 red, 1 green, 2 blue, 3 alpha); vanilla's value while the colour is at its default. */
    public static float boltChannel(int channel, float vanilla) {
        RenderTweaks m = active();
        if (m == null || m.boltColour.get() == VANILLA_BOLT) return vanilla;
        int c = m.boltColour.get();
        return switch (channel) {
            case 0 -> channel(c, 16);
            case 1 -> channel(c, 8);
            case 2 -> channel(c, 0);
            default -> channel(c, 24);
        };
    }

    // ---- fishing rod ----

    public static boolean skipCast() {
        RenderTweaks m = active();
        return m != null && m.hideCast.on();
    }

    public static int lineColor(int vanilla) {
        RenderTweaks m = active();
        return m == null || m.lineColour.get() == VANILLA_LINE ? vanilla : m.lineColour.get();
    }

    public static float lineWidth(float vanilla) {
        RenderTweaks m = active();
        if (m == null) return vanilla;
        float w = m.lineWidth.get();
        return Math.abs(w - 1f) < 1e-3f ? vanilla : vanilla * Math.max(0.1f, w);
    }

    // ---- world border ----

    private int colourFor(BorderStatus status) {
        if (status == BorderStatus.SHRINKING) return closingColour.get();
        if (status == BorderStatus.GROWING) return wideningColour.get();
        return stillColour.get();
    }

    private boolean hiddenFor(BorderStatus status) {
        if (status == BorderStatus.SHRINKING) return hideClosing.on();
        if (status == BorderStatus.GROWING) return hideWidening.on();
        return hideStill.on();
    }

    private static int vanillaFor(BorderStatus status) {
        if (status == BorderStatus.SHRINKING) return VANILLA_CLOSING;
        if (status == BorderStatus.GROWING) return VANILLA_WIDENING;
        return VANILLA_STILL;
    }

    /** Border tint for this state: RGB in the low bits; null result means vanilla. */
    public static Integer borderTint(BorderStatus status) {
        RenderTweaks m = active();
        if (m == null || status == null) return null;
        int c = m.colourFor(status);
        return c == vanillaFor(status) ? null : c & 0xFFFFFF;
    }

    /** Multiplier for vanilla's distance fade: 0 hides the border. */
    public static double borderAlpha(BorderStatus status) {
        RenderTweaks m = active();
        if (m == null || status == null) return 1;
        if (m.hiddenFor(status)) return 0;
        return (m.colourFor(status) >>> 24) / 255.0;
    }
}
