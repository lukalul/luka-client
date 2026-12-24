package dev.schematics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;

/** Counts what a building is made of and how much of it stands already, a few milliseconds at a time. */
public final class Needs {
    public static final class Row {
        public final ItemStack item;
        public final String name;
        public int all, placed;

        Row(ItemStack item) {
            this.item = item;
            name = item.getDisplayName();
        }
    }

    /** The item each block state is placed with, as {@link #key(ItemStack)}, 0 for none; and which states were asked for already. */
    private static final int[] KEYS = new int[65536];
    private static final boolean[] KNOWN = new boolean[65536];
    private static final Row NOTHING = new Row(new ItemStack(Items.stick));
    private final Building building;
    private final Map<Integer, Row> byState = new HashMap<Integer, Row>(), byItem = new HashMap<Integer, Row>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int next;
    private List<Row> done;

    public Needs(Building building) {
        this.building = building;
    }

    public boolean of(Building b) {
        return b == building;
    }

    /** The rows, those with the most left first, or null while it is still counting. */
    public List<Row> rows() {
        return done;
    }

    public void step(long nanos) {
        if (done != null) return;
        long end = System.nanoTime() + nanos;
        Schematic s = building.shape;
        for (; next < s.cubes.length; next++) {
            if (System.nanoTime() > end) return;
            char[] cube = s.cubes[next];
            if (cube == null) continue;
            int x = building.x + (next % s.cubesX << 4), z = building.z + (next / s.cubesX % s.cubesZ << 4), y = building.y + (next / s.cubesX / s.cubesZ << 4);
            for (int i = 0; i < 4096; i++) {
                int id = cube[i];
                if (id == 0) continue;
                Row row = row(id);
                if (row == NOTHING) continue;
                int n = many(States.state(id));
                row.all += n;
                if (building.compare(id, pos.set(x + (i & 15), y + (i >> 8), z + (i >> 4 & 15))) == Building.DONE) row.placed += n;
            }
        }
        List<Row> rows = new ArrayList<Row>(byItem.values());
        Collections.sort(rows, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) {
                int left = Integer.compare(b.all - b.placed, a.all - a.placed);
                return left != 0 ? left : a.name.compareTo(b.name);
            }
        });
        done = rows;
    }

    private static int many(IBlockState state) {
        Block b = state.getBlock();
        if (b instanceof BlockSlab && ((BlockSlab) b).isDouble()) return 2;
        return b instanceof BlockSnow ? (Integer) state.getValue(BlockSnow.LAYERS) : 1;
    }

    private Row row(int id) {
        Row row = byState.get(id);
        if (row != null) return row;
        ItemStack item = null;
        try {
            item = item(States.state(id));
            if (item != null) item.getDisplayName();
        } catch (RuntimeException odd) {
            Schematics.once("the item of block state " + id, odd);
        }
        if (item == null || item.getItem() == null) row = NOTHING;
        else {
            int key = Item.getIdFromItem(item.getItem()) << 16 | item.getMetadata() & 0xFFFF;
            row = byItem.get(key);
            if (row == null) byItem.put(key, row = new Row(item));
        }
        byState.put(id, row);
        return row;
    }

    /** One number for an item and its kind; 0 for an empty hand. */
    static int key(ItemStack item) {
        if (item == null || item.getItem() == null) return 0;
        return Item.getIdFromItem(item.getItem()) << 16 | (item.getItem().getHasSubtypes() ? item.getMetadata() & 0xFFFF : 0);
    }

    static int key(int id) {
        if (KNOWN[id]) return KEYS[id];
        int key = 0;
        try {
            key = key(item(States.state(id)));
        } catch (RuntimeException odd) {
            Schematics.once("the item of block state " + id, odd);
        }
        KNOWN[id] = true;
        return KEYS[id] = key;
    }

    /** The item a block state is placed with, or null. */
    static ItemStack stack(int id) {
        try {
            return item(States.state(id));
        } catch (RuntimeException odd) {
            return null;
        }
    }

    /** What the player places to get this block; null for the second half of doors, beds and tall flowers, and for flowing water. */
    private static ItemStack item(IBlockState state) {
        Block block = state.getBlock();
        if (block instanceof BlockDoor && state.getValue(BlockDoor.HALF) == BlockDoor.EnumDoorHalf.UPPER) return null;
        if (block instanceof BlockBed && state.getValue(BlockBed.PART) == BlockBed.EnumPartType.HEAD) return null;
        if (block instanceof BlockDoublePlant && state.getValue(BlockDoublePlant.HALF) == BlockDoublePlant.EnumBlockHalf.UPPER) return null;
        if (block instanceof BlockLiquid) {
            if ((Integer) state.getValue(BlockLiquid.LEVEL) != 0) return null;
            return new ItemStack(block.getMaterial() == Material.lava ? Items.lava_bucket : Items.water_bucket);
        }
        int id = Block.getIdFromBlock(block);
        if (id == 34 || id == 36) return null; // the moving parts of pistons
        // below the world: some blocks ask the world for more than its kind
        Item item = block.getItem(Minecraft.getMinecraft().theWorld, new BlockPos(0, -1, 0));
        return item == null ? null : new ItemStack(item, 1, item.getHasSubtypes() ? block.damageDropped(state) : 0);
    }
}
