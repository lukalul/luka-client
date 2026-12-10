package dev.hcfopt.mixin;

import dev.hcfopt.ItemModelCache;
import net.minecraft.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Holds the item's kept model answers (see {@link ItemModelCache}). */
@Mixin(Item.class)
abstract class ItemModelEntryMixin implements ItemModelCache.Holder {
    @Unique private ItemModelCache.Entry hcfopt$modelEntry;

    @Override
    public ItemModelCache.Entry hcfopt$modelEntry() {
        return hcfopt$modelEntry;
    }

    @Override
    public void hcfopt$setModelEntry(ItemModelCache.Entry entry) {
        hcfopt$modelEntry = entry;
    }
}
