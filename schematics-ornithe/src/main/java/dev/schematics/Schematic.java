package dev.schematics;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import net.minecraft.block.Block;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;

/**
 * A building: its blocks in cubes of 16, those without any left out. Reads and writes the .schematic files of MCEdit,
 * WorldEdit and Schematica. Never changed after it was made, so any thread may read it.
 */
public final class Schematic {
    /** Larger files are refused: their blocks alone would fill the game's memory. */
    private static final long MOST = 200_000_000L;

    public final String name;
    public final int width, height, length;
    /** Blocks that are not air, and those the game does not know. */
    public final int blocks, unknown;
    final int cubesX, cubesY, cubesZ;
    final char[][] cubes;

    private Schematic(String name, int width, int height, int length, char[][] cubes, int unknown) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.length = length;
        cubesX = cubes(width);
        cubesY = cubes(height);
        cubesZ = cubes(length);
        this.cubes = cubes;
        this.unknown = unknown;
        int n = 0;
        for (char[] cube : cubes) if (cube != null) for (char c : cube) if (c != 0) n++;
        blocks = n;
    }

    private static int cubes(int size) {
        return size + 15 >> 4;
    }

    private static int cube(int x, int y, int z, int cubesX, int cubesZ) {
        return ((y >> 4) * cubesZ + (z >> 4)) * cubesX + (x >> 4);
    }

    /** The state at a place in the building; 0 (air) outside it. */
    int get(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= length) return 0;
        char[] cube = cubes[cube(x, y, z, cubesX, cubesZ)];
        return cube == null ? 0 : cube[(y & 15) << 8 | (z & 15) << 4 | x & 15];
    }

    private static void put(char[][] cubes, int cubesX, int cubesZ, int x, int y, int z, int id) {
        int at = cube(x, y, z, cubesX, cubesZ);
        char[] cube = cubes[at];
        if (cube == null) cube = cubes[at] = new char[4096];
        cube[(y & 15) << 8 | (z & 15) << 4 | x & 15] = (char) id;
    }

    // ---- files

    /** @throws IOException with a sentence for the player */
    static Schematic read(File file) throws IOException {
        NBTTagCompound tag;
        if (!file.isFile()) throw new IOException("This file is not there any more.");
        InputStream in = new BufferedInputStream(new FileInputStream(file));
        try {
            tag = CompressedStreamTools.readCompressed(in);
        } catch (IOException | RuntimeException broken) {
            throw new IOException("This file is damaged or is not a schematic.");
        } finally {
            in.close();
        }
        if (tag.hasKey("Palette") || tag.hasKey("Schematic") || tag.hasKey("palette")) throw new IOException("This file is from a newer Minecraft. Save it as an old .schematic first.");
        byte[] blocks = tag.getByteArray("Blocks"), data = tag.getByteArray("Data"), more = tag.getByteArray("AddBlocks");
        int w = tag.getShort("Width") & 0xFFFF, h = tag.getShort("Height") & 0xFFFF, l = tag.getShort("Length") & 0xFFFF;
        long all = (long) w * h * l;
        if (all == 0 || blocks.length < all || data.length < all) throw new IOException("This file is damaged or is not a schematic.");
        if (all > MOST) throw new IOException("This building is too large.");
        if (tag.getString("Materials").equals("Pocket")) throw new IOException("This file is from Minecraft on a phone.");
        int[] ids = ids(tag);
        int cx = cubes(w), cz = cubes(l), unknown = 0;
        char[][] cubes = new char[cx * cubes(h) * cz][];
        int i = 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++, i++) {
            int id = blocks[i] & 255;
            if (i >> 1 < more.length) id |= ((i & 1) == 0 ? more[i >> 1] & 15 : more[i >> 1] >> 4 & 15) << 8;
            id = ids[id];
            if (id < 0) unknown++;
            else if (id > 0) put(cubes, cx, cz, x, y, z, id | (data[i] & 15) << 12);
        }
        String name = file.getName();
        return new Schematic(name.substring(0, Math.max(0, name.lastIndexOf('.'))), w, h, l, cubes, unknown);
    }

    /** The game's number for each of the file's: files name their blocks when their numbers may differ; -1 for unknown ones. */
    private static int[] ids(NBTTagCompound tag) {
        int[] ids = new int[4096];
        for (int i = 1; i < ids.length; i++) ids[i] = Block.blockRegistry.getObjectById(i) == null ? -1 : i;
        NBTTagCompound names = tag.getCompoundTag("SchematicaMapping");
        for (Object key : names.getKeySet()) name(ids, names.getShort((String) key), (String) key);
        names = tag.getCompoundTag("BlockIDs");
        for (Object key : names.getKeySet()) try {
            name(ids, Integer.parseInt((String) key), names.getString((String) key));
        } catch (NumberFormatException other) {
            // not a number: not a block
        }
        return ids;
    }

    private static void name(int[] ids, int id, String name) {
        if (id <= 0 || id >= ids.length) return;
        Block block = Block.getBlockFromName(name);
        ids[id] = block == null ? -1 : Block.getIdFromBlock(block);
    }

    /** What a part of the world becomes as a file; made on the client thread, written on any. */
    static NBTTagCompound copy(World world, BlockPos a, BlockPos b) throws IOException {
        int x0 = Math.min(a.getX(), b.getX()), y0 = Math.min(a.getY(), b.getY()), z0 = Math.min(a.getZ(), b.getZ());
        int w = Math.abs(a.getX() - b.getX()) + 1, h = Math.abs(a.getY() - b.getY()) + 1, l = Math.abs(a.getZ() - b.getZ()) + 1;
        if ((long) w * h * l > 8_000_000L) throw new IOException("That is too much at once. Save a smaller part.");
        byte[] blocks = new byte[w * h * l], data = new byte[w * h * l], more = null;
        NBTTagCompound names = new NBTTagCompound();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int i = 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++, i++) {
            int state = States.id(world.getBlockState(p.set(x0 + x, y0 + y, z0 + z))), id = state & 4095;
            blocks[i] = (byte) id;
            data[i] = (byte) (state >> 12);
            if (id > 255) {
                if (more == null) more = new byte[(blocks.length >> 1) + 1];
                more[i >> 1] |= (id >> 8) << ((i & 1) == 0 ? 0 : 4);
            }
            String name = String.valueOf(Block.blockRegistry.getNameForObject(Block.getBlockById(id)));
            if (!names.hasKey(name)) names.setShort(name, (short) id);
        }
        NBTTagList tiles = new NBTTagList();
        for (Object o : world.loadedTileEntityList) {
            TileEntity tile = (TileEntity) o;
            BlockPos at = tile.getPos();
            int x = at.getX() - x0, y = at.getY() - y0, z = at.getZ() - z0;
            if (x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= l) continue;
            NBTTagCompound one = new NBTTagCompound();
            try {
                tile.writeToNBT(one);
            } catch (RuntimeException odd) {
                continue;
            }
            one.setInteger("x", x);
            one.setInteger("y", y);
            one.setInteger("z", z);
            tiles.appendTag(one);
        }
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Materials", "Alpha");
        tag.setShort("Width", (short) w);
        tag.setShort("Height", (short) h);
        tag.setShort("Length", (short) l);
        tag.setByteArray("Blocks", blocks);
        tag.setByteArray("Data", data);
        if (more != null) tag.setByteArray("AddBlocks", more);
        tag.setTag("SchematicaMapping", names);
        tag.setTag("TileEntities", tiles);
        tag.setTag("Entities", new NBTTagList());
        return tag;
    }

    static void write(NBTTagCompound tag, File file) throws IOException {
        File half = new File(file.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(half);
        try {
            CompressedStreamTools.writeCompressed(tag, out);
        } finally {
            out.close();
        }
        Files.move(half.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    // ---- turning

    /** A quarter turn to the right, or mirrored (see {@link States}). */
    Schematic changed(int how) {
        boolean turn = how == States.TURN;
        int w = turn ? length : width, l = turn ? width : length, cx = cubes(w), cz = cubes(l);
        char[][] out = new char[cx * cubesY * cz][];
        for (int at = 0; at < cubes.length; at++) {
            char[] cube = cubes[at];
            if (cube == null) continue;
            int x0 = at % cubesX << 4, z0 = at / cubesX % cubesZ << 4, y0 = at / cubesX / cubesZ << 4;
            for (int i = 0; i < 4096; i++) if (cube[i] != 0) {
                int x = x0 + (i & 15), z = z0 + (i >> 4 & 15), id = States.changed(how, cube[i]);
                put(out, cx, cz, turn ? length - 1 - z : how == States.FLIP_X ? width - 1 - x : x, y0 + (i >> 8), turn ? x : how == States.FLIP_Z ? length - 1 - z : z, id);
            }
        }
        return new Schematic(name, w, height, l, out, unknown);
    }
}
