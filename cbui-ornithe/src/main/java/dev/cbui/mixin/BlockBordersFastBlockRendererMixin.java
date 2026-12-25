package dev.cbui.mixin;

import dev.cbui.feature.borders.BlockBorders;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Borders in the Normal renderer: a bordered face is drawn as its pieces. Every chunk thread has its own renderer. */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.impl.render.terrain.compile.pipeline.FastBlockRenderer", remap = false)
public abstract class BlockBordersFastBlockRendererMixin {
  @Unique private IBlockState cbui$state;
  @Unique private BlockPos cbui$pos;
  @Unique private IBlockAccess cbui$world;

  @Inject(method = "render", at = @At("HEAD"), require = 0)
  private void cbui$block(IBlockState state, BlockPos pos, @Coerce Object world, @Coerce Object model, @Coerce Object buffers, @Coerce Object data, CallbackInfo ci) {
    cbui$state = state;
    cbui$pos = pos;
    cbui$world = world instanceof IBlockAccess ? (IBlockAccess) world : null;
  }

  @ModifyVariable(method = "renderQuads", at = @At("HEAD"), argsOnly = true, index = 1, require = 0)
  private List<BakedQuad> cbui$pieces(List<BakedQuad> quads) {
    return cbui$world == null ? quads : BlockBorders.pieces(quads, cbui$world, cbui$pos, cbui$state);
  }
}
