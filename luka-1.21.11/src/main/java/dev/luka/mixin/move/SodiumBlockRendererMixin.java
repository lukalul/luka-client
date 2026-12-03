package dev.luka.mixin.move;

import dev.luka.module.move.HideBlocksModule;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hide Blocks with Sodium: Sodium meshes chunks with its own BlockRenderer instead of vanilla's SectionCompiler, so the
 * same blocks are left out here. @Pseudo: without Sodium the target class does not exist and this hook is skipped.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer")
public abstract class SodiumBlockRendererMixin {
    // by name only: Sodium's descriptor uses Minecraft classes, which are intermediary-named in a real game (remap = false
    // leaves a Mojang-named descriptor unmatched; the 26.3 one named a 26.x package). 0.8.14+mc1.21.11 has one renderModel.
    @Inject(method = "renderModel", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void luka$hide(BlockStateModel model, BlockState state, BlockPos pos, BlockPos origin, CallbackInfo ci) {
        if (HideBlocksModule.hides(state)) ci.cancel();
    }
}
