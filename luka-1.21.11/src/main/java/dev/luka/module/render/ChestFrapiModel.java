package dev.luka.module.render;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBlockModelPart;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

/**
 * "Baked chests": the chest model as Fabric's renderer API sees it (Sodium and VulkanMod mesh blocks through emitQuads,
 * which gets the block position). Only this class touches the API, and it is only loaded when the API is there
 * (BlockEntityBake.frapi), so luka still loads without it.
 */
final class ChestFrapiModel extends BlockEntityBake.ChestBaked implements FabricBlockStateModel {
    private ChestFrapiModel(BlockState state, BlockStateModel vanilla) { super(state, vanilla); }

    static BlockEntityBake.Baked create(BlockState state, BlockStateModel vanilla) { return new ChestFrapiModel(state, vanilla); }

    @Override
    public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
        BlockModelPart part = BlockEntityBake.chestPart(this, pos);
        if (part != null) ((FabricBlockModelPart) part).emitQuads(emitter, cullTest);
    }
}
