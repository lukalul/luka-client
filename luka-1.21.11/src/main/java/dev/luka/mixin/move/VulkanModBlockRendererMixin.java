package dev.luka.mixin.move;

import dev.luka.module.move.HideBlocksModule;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hide Blocks with VulkanMod (1.21.11's Vulkan choice, 2026-12-02): VulkanMod meshes chunks with its own BlockRenderer
 * (renderBlock(BlockState, BlockPos, Vector3f) in 0.6.8), so the same blocks are left out here. Applied only when
 * VulkanMod is installed (MovePlugin).
 */
@Pseudo
@Mixin(targets = "net.vulkanmod.render.chunk.build.renderer.BlockRenderer")
public abstract class VulkanModBlockRendererMixin {
    @Inject(method = "renderBlock", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void luka$hide(BlockState state, BlockPos pos, Vector3f offset, CallbackInfo ci) {
        if (HideBlocksModule.hides(state)) ci.cancel();
    }
}
