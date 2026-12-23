package dev.schematics;

import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;

/** The building as the game's block drawing sees it: only the building, where it stands, in full light. */
final class View implements IBlockAccess {
    private final Building building;

    View(Building building) {
        this.building = building;
    }

    @Override public IBlockState getBlockState(BlockPos pos) {
        int y = pos.getY() - building.y;
        if (!building.layer(y)) return Blocks.air.getDefaultState();
        return States.state(building.shape.get(pos.getX() - building.x, y, pos.getZ() - building.z));
    }

    @Override public boolean isAirBlock(BlockPos pos) {
        return getBlockState(pos).getBlock() == Blocks.air;
    }

    @Override public TileEntity getTileEntity(BlockPos pos) {
        return null;
    }

    @Override public int getCombinedLight(BlockPos pos, int light) {
        return 15 << 20 | 15 << 4;
    }

    @Override public BiomeGenBase getBiomeGenForCoords(BlockPos pos) {
        return building.world.getBiomeGenForCoords(pos);
    }

    @Override public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override public int getStrongPower(BlockPos pos, EnumFacing direction) {
        return 0;
    }

    @Override public WorldType getWorldType() {
        return building.world.getWorldType();
    }
}
