package dev.hcfopt;

import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.ItemMeshDefinition;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.Item;

/**
 * Item model lookup cache (luka's own code).
 *
 * <p>Every item drawn (inventory and hotbar icons, the held item, dropped items, armour stands) asks the item model
 * table for its model. Vanilla looks the item's id up in one hash map, boxes {@code id << 16 | damage} into a new
 * Integer for a second one, and for an item with a model rule (potions, spawn eggs, banners, enchanted books, maps)
 * runs the rule, which builds a new model name from text, and hashes that name in a third map. With a full inventory
 * open that is a large share of the frame.
 *
 * <p>The answer only depends on the item and its damage value until models are reloaded: vanilla's own model rules
 * (the ones {@link RenderItem} registers) read nothing else. So the answer is kept on the item, for up to 8 damage
 * values, found by a short scan. Items whose model rule comes from another mod are left to vanilla every time. Any
 * change to the table (rebuild after a resource reload, a new registration) starts a new generation, which drops all
 * kept answers. Stands aside when Argentum or Cera is loaded: they change item models themselves.
 */
public final class ItemModelCache {
    /** Live switch: config plus -Dluka.itemmodelcache; the rig flips it with setfield. */
    public static boolean on;
    /** Answers served from the cache and answers computed (rig counters). */
    public static long hits, misses;
    /** Rig check: with rigVerify on, a kept answer is also computed the vanilla way (and that one is used). */
    public static boolean rigVerify;
    public static long rigChecked, rigMismatches;

    private static final int SIZE = 8;
    private static int generation = 1;

    /** Kept answers of one item. */
    public static final class Entry {
        int gen;
        /** 0 not checked yet, 1 vanilla rules only (kept), 2 a rule from another mod (never kept). */
        byte rule;
        int count, next;
        final int[] metas = new int[SIZE];
        final IBakedModel[] models = new IBakedModel[SIZE];
    }

    /** Added to {@link Item} by the item mixin. */
    public interface Holder {
        Entry hcfopt$modelEntry();

        void hcfopt$setModelEntry(Entry entry);
    }

    private ItemModelCache() {
    }

    /** The model table changed: every kept answer is dropped. */
    public static void invalidate() {
        generation++;
    }

    static boolean othersLoaded() {
        FabricLoader loader = FabricLoader.getInstance();
        return loader.isModLoaded("argentum") || loader.isModLoaded("cera");
    }

    /** The kept model for this item and damage value, or null. */
    public static IBakedModel find(Item item, int meta) {
        Entry e = ((Holder) item).hcfopt$modelEntry();
        if (e == null || e.gen != generation) return null;
        int[] metas = e.metas;
        for (int i = 0, n = e.count; i < n; i++) {
            if (metas[i] == meta) {
                hits++;
                return e.models[i];
            }
        }
        return null;
    }

    /** Keeps vanilla's answer for this item and damage value, if the item's model rule is vanilla's. */
    public static void store(Item item, int meta, IBakedModel model, Map<Item, ItemMeshDefinition> rules) {
        misses++;
        if (model == null) return;
        Holder holder = (Holder) item;
        Entry e = holder.hcfopt$modelEntry();
        if (e == null) {
            e = new Entry();
            holder.hcfopt$setModelEntry(e);
        }
        if (e.gen != generation) {
            e.gen = generation;
            e.count = 0;
            e.next = 0;
            e.rule = 0;
        }
        if (e.rule == 0) {
            ItemMeshDefinition rule = rules.get(item);
            e.rule = (byte) (rule == null || rule.getClass().getEnclosingClass() == RenderItem.class ? 1 : 2);
        }
        if (e.rule != 1) return;
        int slot = e.count < SIZE ? e.count++ : e.next++ & (SIZE - 1);
        e.metas[slot] = meta;
        e.models[slot] = model;
    }

    /** Rig only: the vanilla answer is returned; a kept one that differs from it is counted. */
    public static IBakedModel verify(IBakedModel kept, IBakedModel real) {
        rigChecked++;
        if (kept != real) rigMismatches++;
        return real;
    }
}
