package dev.schematics;

import net.minecraft.block.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;

/** What {@link Order} has to know about each block state: whether it carries others, what it needs beside it, when it is best placed. */
final class Kinds {
    private static final short[] KNOWN = new short[65536];

    private Kinds() { }

    /** The kind (see Order) in the low bits, the side it hangs on above them. */
    private static int all(int id) {
        int k = KNOWN[id];
        if (k == 0) KNOWN[id] = (short) (k = find(id) | 1 << 14);
        return k;
    }

    static int kind(int id) {
        return all(id) & 255;
    }

    static int side(int id) {
        return all(id) >> 8 & 7;
    }

    private static final byte[] LOOKS = new byte[65536];

    /** Which way (2 to 5: north, south, west, east) the player has to look for the block to stand as it should, or -1 when that does not matter. */
    static int look(int id) {
        int k = LOOKS[id];
        if (k == 0) {
            EnumFacing f = null;
            try {
                IBlockState s = States.state(id);
                f = looks(s.getBlock(), s);
            } catch (RuntimeException odd) {
                Schematics.once("the direction of block state " + id, odd);
            }
            LOOKS[id] = (byte) (k = f == null || f.getAxis() == EnumFacing.Axis.Y ? 1 : f.getIndex());
        }
        return k == 1 ? -1 : k;
    }

    private static EnumFacing looks(Block b, IBlockState s) {
        if (b instanceof BlockStairs) return s.getValue(BlockStairs.FACING);
        if (b instanceof BlockDoor) return s.getValue(BlockDoor.HALF) == BlockDoor.EnumDoorHalf.LOWER ? s.getValue(BlockDoor.FACING) : null;
        if (b instanceof BlockBed) return s.getValue(BlockBed.FACING);
        if (b instanceof BlockFenceGate) return s.getValue(BlockFenceGate.FACING);
        if (b instanceof BlockFurnace) return s.getValue(BlockFurnace.FACING).getOpposite();
        if (b instanceof BlockChest) return s.getValue(BlockChest.FACING).getOpposite();
        if (b instanceof BlockEnderChest) return s.getValue(BlockEnderChest.FACING).getOpposite();
        if (b instanceof BlockPumpkin) return s.getValue(BlockPumpkin.FACING).getOpposite();
        if (b instanceof BlockRedstoneDiode) return s.getValue(BlockRedstoneDiode.FACING).getOpposite();
        if (b instanceof BlockEndPortalFrame) return s.getValue(BlockEndPortalFrame.FACING).getOpposite();
        if (b instanceof BlockAnvil) return s.getValue(BlockAnvil.FACING).rotateYCCW();
        return null;
    }

    private static final byte[] SIDES = new byte[65536];

    /**
     * Which of the blocks around it may be clicked for the block to come out as it should: a bit for each direction
     * (1 below, 2 above, 4 north, 8 south, 16 west, 32 east). A slab in the upper half cannot come from the block below, a
     * lying log only from the blocks at its ends.
     */
    static int on(int id) {
        int k = SIDES[id];
        if (k == 0) {
            k = Order.ANY;
            try {
                IBlockState s = States.state(id);
                k = sides(s.getBlock(), s);
            } catch (RuntimeException odd) {
                Schematics.once("the sides of block state " + id, odd);
            }
            SIDES[id] = (byte) k;
        }
        return k;
    }

    private static int sides(Block b, IBlockState s) {
        if (b instanceof BlockSlab && !((BlockSlab) b).isDouble()) return s.getValue(BlockSlab.HALF) == BlockSlab.EnumBlockHalf.TOP ? Order.UPPER : Order.LOWER;
        if (b instanceof BlockStairs) return s.getValue(BlockStairs.HALF) == BlockStairs.EnumHalf.TOP ? Order.UPPER : Order.LOWER;
        if (b instanceof BlockLog) return along(s.getValue(BlockLog.LOG_AXIS).getName());
        if (b instanceof BlockRotatedPillar) return along(s.getValue(BlockRotatedPillar.AXIS).getName());
        if (b instanceof BlockQuartz) {
            BlockQuartz.EnumType t = s.getValue(BlockQuartz.VARIANT);
            return along(t == BlockQuartz.EnumType.LINES_X ? "x" : t == BlockQuartz.EnumType.LINES_Y ? "y" : t == BlockQuartz.EnumType.LINES_Z ? "z" : "");
        }
        return Order.ANY;
    }

    private static int along(String axis) {
        return "x".equals(axis) ? 48 : "y".equals(axis) ? 3 : "z".equals(axis) ? 12 : Order.ANY;
    }

    private static int find(int id) {
        try {
            IBlockState s = States.state(id);
            Block b = s.getBlock();
            if (Needs.key(id) == 0) return Order.WITH_OTHER;
            if (b instanceof BlockLiquid) return Order.LATE | Order.FLOWS | (b.getMaterial() == net.minecraft.block.material.Material.water ? Order.FILLS : 0);
            EnumFacing on = hangs(b, s);
            if (on == EnumFacing.DOWN) return Order.BELOW;
            if (on != null) return Order.SIDE | on.getIndex() << 8;
            if (b instanceof BlockFalling) return Order.SOLID | Order.FALLS;
            if (b instanceof BlockDoor || b instanceof BlockBed || b instanceof BlockCake) return Order.BELOW;
            if (carries(b)) return Order.SOLID;
            return Order.BELOW;
        } catch (RuntimeException odd) {
            Schematics.once("the kind of block state " + id, odd);
            return Order.SOLID;
        }
    }

    /** Whether others can be placed against it, and a player can stand on it. */
    static boolean carries(Block b) {
        return b.getMaterial().isSolid() && !(b instanceof BlockSign) && !(b instanceof BlockBasePressurePlate) && !(b instanceof BlockBanner) && !(b instanceof BlockTrapDoor)
            && !(b instanceof BlockDoor) && !(b instanceof BlockCake) && !(b instanceof BlockBed) && !(b instanceof BlockSnow);
    }

    /** The direction of the block it hangs on, or null when it hangs on none. */
    private static EnumFacing hangs(Block b, IBlockState s) {
        if (b instanceof BlockTorch) return s.getValue(BlockTorch.FACING).getOpposite();
        if (b instanceof BlockLadder) return s.getValue(BlockLadder.FACING).getOpposite();
        if (b instanceof BlockWallSign) return s.getValue(BlockWallSign.FACING).getOpposite();
        if (b instanceof BlockButton) return s.getValue(BlockButton.FACING).getOpposite();
        if (b instanceof BlockLever) return s.getValue(BlockLever.FACING).getFacing().getOpposite();
        if (b instanceof BlockTrapDoor) return s.getValue(BlockTrapDoor.FACING).getOpposite();
        if (b instanceof BlockTripWireHook) return s.getValue(BlockTripWireHook.FACING).getOpposite();
        if (b instanceof BlockBanner.BlockBannerHanging) return s.getValue(BlockBanner.FACING).getOpposite();
        if (b instanceof BlockCocoa) return s.getValue(BlockCocoa.FACING);
        return null;
    }
}
