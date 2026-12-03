package dev.luka.module.render;

import dev.luka.mixin.render.BlockModelWrapperAccessor;
import dev.luka.mixin.render.CompositeModelAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.item.Constant;
import net.minecraft.client.color.item.CustomModelDataSource;
import net.minecraft.client.color.item.Dye;
import net.minecraft.client.color.item.Firework;
import net.minecraft.client.color.item.GrassColorSource;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.color.item.MapColor;
import net.minecraft.client.color.item.Potion;
import net.minecraft.client.renderer.item.BlockModelWrapper;
import net.minecraft.client.renderer.item.CompositeModel;
import net.minecraft.client.renderer.item.EmptyModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.MissingItemModel;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * "Fast inventory items" (Render Tweaks, 2026-12-03). 1.21.11 already draws each distinct GUI item icon once into an atlas
 * texture (GuiRenderer, keyed by the item's model identity) and blits it from there; but every frame, for every slot,
 * GuiGraphics.renderItem still makes a new item render state and resolves the item's model into it (component lookups,
 * tints, a copy of the model's quad list, the identity list), only to find the icon already in the atlas.
 *
 * Here a slot's ItemStack keeps its resolved render state while the stack is unchanged (same item and components, compared
 * with a copy taken when it was resolved; the count is drawn on top as before) and its model is one whose result depends
 * on nothing but the stack: plain models (BlockModelWrapper) with stack-only tints (dye, potion, firework, map colour,
 * grass, constant, custom model data) and lists of those. Anything that can change with time, the holder, the world or
 * keys (compass, clock, bow pulling, crossbow, bundles, special 3D items such as chests, shields or heads, team colours,
 * models a mod adds) is resolved every frame as before. The atlas and its keys stay the game's, so icons, glint, animated
 * textures, damage bars and counts are drawn exactly as before. A resource reload gives new model objects, which no kept
 * entry matches.
 */
public final class GuiItemCache {
    private GuiItemCache() { }

    private static final class Entry {
        final ItemStack snapshot;
        final ItemModel model;
        final TrackingItemStackRenderState state;
        int frame;

        Entry(ItemStack snapshot, ItemModel model, TrackingItemStackRenderState state) {
            this.snapshot = snapshot; this.model = model; this.state = state;
        }
    }

    /** Render thread only. Keys: the ItemStack objects drawn in slots (dropped after ~10 s unused). */
    private static final IdentityHashMap<ItemStack, Entry> ENTRIES = new IdentityHashMap<>();
    /** Per model object: can its result depend on anything but the stack? */
    private static final IdentityHashMap<ItemModel, Boolean> STATIC = new IdentityHashMap<>();
    private static int frame, sweepAt;
    /** The entry found for the item being drawn (between begin and resolve). */
    private static Entry hit;
    private static ItemStack current;
    public static long hits, misses; // for the bot (guicache)

    private static boolean on() { return RenderTweaks.fastGuiItems(); }

    /** GuiGraphics.renderItem, first thing (the stack's isEmpty check): looks up the stack's kept state. */
    public static void begin(ItemStack stack) {
        hit = null;
        current = null;
        if (!on() || stack.isEmpty()) return;
        current = stack;
        Entry e = ENTRIES.get(stack);
        if (e == null) return;
        Identifier id = stack.get(DataComponents.ITEM_MODEL);
        if (id == null || !ItemStack.isSameItemSameComponents(e.snapshot, stack)
                || Minecraft.getInstance().getModelManager().getItemModel(id) != e.model) {
            ENTRIES.remove(stack);
            return;
        }
        e.frame = frame;
        hit = e;
    }

    /** The render state to fill: the kept one on a hit (already filled), else a new one. */
    public static TrackingItemStackRenderState newState() {
        Entry e = hit;
        return e != null ? e.state : new TrackingItemStackRenderState();
    }

    /** ItemModelResolver.updateForTopItem in GuiGraphics.renderItem: skipped on a hit; otherwise resolved and maybe kept. */
    public static void resolve(ItemModelResolver resolver, TrackingItemStackRenderState state, ItemStack stack, ItemDisplayContext context,
            Level level, ItemOwner owner, int seed) {
        Entry e = hit;
        ItemStack cur = current;
        hit = null;
        current = null;
        if (e != null && e.state == state) { hits++; return; }
        resolver.updateForTopItem(state, stack, context, level, owner, seed);
        if (cur != stack || !on()) return;
        misses++;
        Identifier id = stack.get(DataComponents.ITEM_MODEL);
        if (id == null) return;
        ItemModel model = Minecraft.getInstance().getModelManager().getItemModel(id);
        if (!isStatic(model)) return;
        if (ENTRIES.size() > 2048) ENTRIES.clear();
        ENTRIES.put(stack, new Entry(stack.copy(), model, state));
    }

    private static final IdentityHashMap<Object, String> NAMES = new IdentityHashMap<>();

    /** GuiGraphics.renderItem: the item name's toString (a debug label on the GUI item state), made once per name object. */
    public static String name(Object itemName) {
        if (!on()) return String.valueOf(itemName);
        String s = NAMES.get(itemName);
        if (s == null) {
            if (NAMES.size() > 4096) NAMES.clear();
            s = String.valueOf(itemName);
            NAMES.put(itemName, s);
        }
        return s;
    }

    // ---- animated icons (enchant glint, animated textures) ----
    // GuiRenderer draws an animated icon into its atlas slot again on every frame. The glint's pattern moves ~0.01 of a
    // texel per millisecond and texture animations step once per tick (50 ms), so at thousands of FPS almost every one of
    // those redraws repeats the last one. Animated icons are drawn again at most every ANIMATED_NANOS (about one 240 Hz
    // frame; all of them on the same frame); in between, the slot's last drawing is shown.
    private static final long ANIMATED_NANOS = 4_000_000L;
    private static long animatedAt;
    private static boolean animatedDue = true;

    /** GuiRenderer.prepareItemElements' "animated: draw again this frame?" check. */
    public static boolean redrawAnimated(boolean animated) {
        return animated && (animatedDue || !RenderTweaks.cachedGlint());
    }

    /** Once per frame (GuiRenderer): drops entries of stacks not drawn for ~600 frames. */
    public static void frame() {
        frame++;
        long now = System.nanoTime();
        animatedDue = now - animatedAt >= ANIMATED_NANOS;
        if (animatedDue) animatedAt = now;
        if (frame - sweepAt < 600) return;
        sweepAt = frame;
        for (Iterator<Map.Entry<ItemStack, Entry>> it = ENTRIES.entrySet().iterator(); it.hasNext(); ) {
            if (frame - it.next().getValue().frame > 600) it.remove();
        }
        if (STATIC.size() > 8192) STATIC.clear();
        if (NAMES.size() > 4096) NAMES.clear();
        if (!on()) ENTRIES.clear();
    }

    /** True when the model's result depends only on the stack (and the GUI display context). */
    static boolean isStatic(ItemModel model) {
        Boolean known = STATIC.get(model);
        if (known != null) return known;
        boolean s = check(model, 0);
        STATIC.put(model, s);
        return s;
    }

    private static boolean check(ItemModel model, int depth) {
        if (model == null || depth > 8) return false;
        Class<?> c = model.getClass();
        if (c == EmptyModel.class || c == MissingItemModel.class) return true;
        if (c == BlockModelWrapper.class) {
            for (ItemTintSource t : ((BlockModelWrapperAccessor) model).luka$tints()) {
                Class<?> tc = t.getClass();
                if (tc != Constant.class && tc != Dye.class && tc != Firework.class && tc != GrassColorSource.class && tc != MapColor.class
                        && tc != Potion.class && tc != CustomModelDataSource.class) return false;
            }
            return true;
        }
        if (c == CompositeModel.class) {
            for (ItemModel m : ((CompositeModelAccessor) model).luka$models()) if (!check(m, depth + 1)) return false;
            return true;
        }
        return false;
    }
}
