package dev.luka.mixin.render;

import net.minecraft.client.renderer.item.CompositeModel;
import net.minecraft.client.renderer.item.ItemModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** GuiItemCache: a composite item model's parts. */
@Mixin(CompositeModel.class)
public interface CompositeModelAccessor {
    @Accessor("models") List<ItemModel> luka$models();
}
