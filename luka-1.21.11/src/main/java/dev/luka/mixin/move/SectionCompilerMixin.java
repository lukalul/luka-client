package dev.luka.mixin.move;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.luka.module.move.HideBlocksModule;
import java.util.List;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Hide Blocks: hidden blocks are left out of the chunk meshes (vanilla chunk builder only; Sodium builds its own). On
 * 1.21.11 the section compiler hands each block to BlockRenderDispatcher.renderBatched.
 */
@Mixin(SectionCompiler.class)
public abstract class SectionCompilerMixin {
    @Redirect(method = "compile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLjava/util/List;)V"),
            require = 0)
    private void luka$tesselate(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose,
                                VertexConsumer out, boolean cull, List<?> parts) {
        if (HideBlocksModule.hides(state)) return;
        @SuppressWarnings("unchecked") List<net.minecraft.client.renderer.block.model.BlockModelPart> list =
                (List<net.minecraft.client.renderer.block.model.BlockModelPart>) parts;
        dispatcher.renderBatched(state, pos, level, pose, out, cull, list);
    }
}
