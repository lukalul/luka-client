package dev.luka.mixin.render;

import dev.luka.module.render.BlockEntityBake;
import dev.luka.module.render.SignBake;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Map;

/** Block models after each resource reload: sign blocks get their baked board model while "Baked sign boards" is on, beds and
 *  chests theirs while "Baked beds" / "Baked chests" are on (BlockEntityBake; both keep the game's map to switch back). */
@Mixin(BlockModelShaper.class)
public abstract class BlockModelShaperMixin {
    @ModifyVariable(method = "replaceCache", at = @At("HEAD"), argsOnly = true, require = 0)
    private Map<BlockState, BlockStateModel> luka$bakeSigns(Map<BlockState, BlockStateModel> models) {
        BlockModelShaper self = (BlockModelShaper) (Object) this;
        return BlockEntityBake.wrap(self, models, SignBake.wrap(self, models));
    }
}
