package dev.luka.mixin.render;

import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.renderer.item.BlockModelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** GuiItemCache: a plain item model's tint sources. */
@Mixin(BlockModelWrapper.class)
public interface BlockModelWrapperAccessor {
    @Accessor("tints") List<ItemTintSource> luka$tints();
}
