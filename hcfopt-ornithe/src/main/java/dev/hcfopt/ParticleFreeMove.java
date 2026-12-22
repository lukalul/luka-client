package dev.hcfopt;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockLilyPad;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * Most particles fly through nothing but air, water or plants. The game still collects collision boxes, looks for boats, moves
 * the box in three steps and checks for fire, for every particle and tick. When every block the moving box can touch is
 * one of those, no boat is in the way and the particle does not burn, all of that comes down to
 * shifting the box once; the result is the same number for number. The same goes for a particle that lies on whole
 * blocks: it slides along x and z and stays on the ground. Everything else takes the game's own way.
 */
public final class ParticleFreeMove {
    /** Live switch: -Dluka.particlefree=false turns it off. */
    public static boolean on = !"false".equalsIgnoreCase(System.getProperty("luka.particlefree"));
    /** Rig check: the game moves the particle too, and both results are compared. */
    public static boolean rigVerify;
    public static long free, full, rigChecked, rigMismatches;
    public static String rigFirst = "";

    /** The boxes of entities that particles bump into (boats), read once for each particle update pass. */
    private static final AxisAlignedBB[] SOLID = new AxisAlignedBB[16];
    private static int solids;
    /** The world of the running update pass, else null. */
    private static World clearWorld;
    private static Chunk chunk;

    public static final int BLOCKED = 0, FREE = 1, RESTING = 2;
    /** Per block id: 0 not looked at yet, 1 collides as one whole cube, 2 does not. */
    private static final byte[] WHOLE = new byte[4096];
    private static final List<AxisAlignedBB> PROBE = new ArrayList<AxisAlignedBB>();

    private ParticleFreeMove() { }

    /** Collides as exactly one block-sized cube (soul sand, for one, is lower than it looks). */
    private static boolean whole(World world, IBlockState state, Block block) {
        int id = Block.getIdFromBlock(block);
        if (id < 0 || id >= WHOLE.length) return false;
        byte known = WHOLE[id];
        if (known == 0) {
            boolean cube = block.isFullCube() && block.isOpaqueCube();
            if (cube) {
                PROBE.clear();
                block.addCollisionBoxesToList(world, new BlockPos(0, 64, 0), state, new AxisAlignedBB(-2, 60, -2, 3, 70, 3), PROBE, null);
                AxisAlignedBB b = PROBE.size() == 1 ? PROBE.get(0) : null;
                cube = b != null && b.minX == 0 && b.minY == 64 && b.minZ == 0 && b.maxX == 1 && b.maxY == 65 && b.maxZ == 1;
                PROBE.clear();
            }
            WHOLE[id] = known = (byte) (cube ? 1 : 2);
        }
        return known == 1;
    }

    public static String stats() {
        return "free=" + free + " full=" + full + " verified=" + rigChecked + " mismatches=" + rigMismatches + " " + rigFirst;
    }

    public static String rigReset() {
        free = full = rigChecked = rigMismatches = 0;
        rigFirst = "";
        return "reset";
    }

    public static void begin(World world) {
        chunk = null;
        clearWorld = null;
        solids = 0;
        if (!on || world == null) return;
        List<Entity> all = world.loadedEntityList;
        for (int i = 0, n = all.size(); i < n; i++) {
            AxisAlignedBB solid = all.get(i).getCollisionBoundingBox();
            if (solid == null) continue;
            if (solids == SOLID.length) return; // a boat park: the game's own lookup is made for that
            SOLID[solids++] = solid;
        }
        clearWorld = world;
    }

    public static void end() {
        clearWorld = null;
        chunk = null;
    }

    /** What the move x, y, z of this particle meets: nothing, only the whole blocks it lies on, or more. Only during the update pass. */
    public static int look(EntityFX particle, AxisAlignedBB box, double x, double y, double z) {
        World world = clearWorld;
        if (world == null || particle.worldObj != world || particle.isOutsideBorder()) return BLOCKED;
        int x0 = MathHelper.floor_double(x < 0 ? box.minX + x : box.minX), x1 = MathHelper.floor_double(x > 0 ? box.maxX + x : box.maxX);
        int y0 = MathHelper.floor_double(y < 0 ? box.minY + y : box.minY), y1 = MathHelper.floor_double(y > 0 ? box.maxY + y : box.maxY);
        int z0 = MathHelper.floor_double(z < 0 ? box.minZ + z : box.minZ), z1 = MathHelper.floor_double(z > 0 ? box.maxZ + z : box.maxZ);
        if (y0 < 1 || y1 > 255 || (x1 - x0) + (y1 - y0) + (z1 - z0) > 6) return BLOCKED;
        WorldBorder border = world.getWorldBorder();
        if (!(x0 > border.minX() && x1 + 1 < border.maxX() && z0 > border.minZ() && z1 + 1 < border.maxZ())) return BLOCKED;
        for (int i = 0; i < solids; i++) {
            AxisAlignedBB s = SOLID[i];
            if (s.maxX > (x < 0 ? box.minX + x : box.minX) && s.minX < (x > 0 ? box.maxX + x : box.maxX)
                    && s.maxY > (y < 0 ? box.minY + y : box.minY) && s.minY < (y > 0 ? box.maxY + y : box.maxY)
                    && s.maxZ > (z < 0 ? box.minZ + z : box.minZ) && s.minZ < (z > 0 ? box.maxZ + z : box.maxZ)) return BLOCKED;
        }
        boolean lies = y < 0 && y > -0.4 && box.minY == (double) (y0 + 1), held = false;
        if (lies && particle.fallDistance > 0) return BLOCKED; // the landing itself
        int from = lies ? y0 : y0 - 1;
        for (int bx = x0; bx <= x1; bx++) {
            for (int bz = z0; bz <= z1; bz++) {
                Chunk at = chunk;
                if (at == null || at.xPosition != bx >> 4 || at.zPosition != bz >> 4) {
                    at = world.getChunkFromChunkCoords(bx >> 4, bz >> 4);
                    if (at == null || at.isEmpty()) return BLOCKED;
                    chunk = at;
                }
                ExtendedBlockStorage[] sections = at.getBlockStorageArray();
                // the row below counts too: fences and walls are taller than their block
                for (int by = from; by <= y1; by++) {
                    ExtendedBlockStorage section = sections[by >> 4];
                    if (section == null) continue;
                    IBlockState state = section.get(bx & 15, by & 15, bz & 15);
                    Block block = state.getBlock();
                    if (block.getMaterial() == Material.air || block instanceof BlockLiquid && block.getMaterial() == Material.water
                            || block instanceof BlockBush && !(block instanceof BlockLilyPad)) continue;
                    if (lies && by == y0) {
                        if (!whole(world, state, block)) return BLOCKED;
                        if (box.maxX > bx && box.minX < bx + 1 && box.maxZ > bz && box.minZ < bz + 1) held = true;
                    } else if (by >= y0 || !block.isFullCube()) return BLOCKED;
                }
            }
        }
        return !lies ? FREE : held ? RESTING : BLOCKED;
    }

    public static void compare(EntityFX p, boolean rests, AxisAlignedBB box, double x, double y, double z, float fall) {
        rigChecked++;
        AxisAlignedBB b = p.getEntityBoundingBox();
        boolean same = b.minX == box.minX && b.minY == box.minY && b.minZ == box.minZ && b.maxX == box.maxX && b.maxY == box.maxY && b.maxZ == box.maxZ
                && p.posX == (box.minX + box.maxX) / 2.0D && p.posY == box.minY && p.posZ == (box.minZ + box.maxZ) / 2.0D
                && p.motionX == x && p.motionY == y && p.motionZ == z && p.fallDistance == fall
                && p.onGround == rests && p.isCollided == rests && !p.isCollidedHorizontally && p.isCollidedVertically == rests && !p.isOutsideBorder();
        if (!same && rigMismatches++ == 0) rigFirst = p.getClass().getName() + (rests ? " resting " : " free ") + b + " instead of " + box + " fall " + p.fallDistance + "/" + fall;
    }
}
