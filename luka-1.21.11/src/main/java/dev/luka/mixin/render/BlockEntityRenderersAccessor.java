package dev.luka.mixin.render;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** The block entity renderers by type (SignBake reads the sign renderer). */
@Mixin(BlockEntityRenderDispatcher.class)
public interface BlockEntityRenderersAccessor {
    @Accessor("renderers") Map<BlockEntityType<?>, BlockEntityRenderer<?, ?>> luka$renderers();
}
