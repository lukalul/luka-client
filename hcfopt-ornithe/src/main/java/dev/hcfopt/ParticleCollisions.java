package dev.hcfopt;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.border.WorldBorder;

import java.util.ArrayList;
import java.util.List;

/**
 * Particle block-collision cache (luka's own code, written from the behaviour notes only).
 *
 * <p>Every tick a particle asks the world for the collision boxes of the blocks its moving box sweeps, and whether fire or
 * lava is inside its box. Both answers depend only on which blocks the box covers and on those blocks. A particle keeps
 * the boxes of every block in its last block range (collected once with a mask a block wider than the range) and its fire
 * answer; while the next box covers the same block range and no block changed nearby (the per-section change counters
 * of {@link BlockCheckCache}), the stored boxes are filtered against the new box in the same order vanilla adds them,
 * so the list is the one vanilla would build. Entity boxes (boats) are always looked up live, as vanilla does.
 *
 * <p>Only for particles in a client world, inside the world border, with small block ranges.
 */
public final class ParticleCollisions {
    /**
     * Live switch: config particleCollisionCache (default off: rig 2026-12-03, the particle update was 15 % slower with it;
     * the block scan it saves is cheap next to the entity lookup it cannot skip) plus -Dluka.particlecache.
     */
    public static boolean on = false;
    /** Rig check: the vanilla list is built too, compared with the cached one and returned. */
    public static boolean rigVerify;
    public static long hits, misses, rigChecked, rigMismatches;

    private static final AxisAlignedBB[] NONE = new AxisAlignedBB[0];
    private static final ArrayList<AxisAlignedBB> SCRATCH = new ArrayList<AxisAlignedBB>();

    private ParticleCollisions() { }

    public interface Holder {
        State hcfopt$collisionState();
    }

    public static final class State {
        int x0 = Integer.MIN_VALUE, x1, y0, y1, z0, z1, seen;
        long stamp = BlockCheckCache.NO_CACHE;
        AxisAlignedBB[] boxes = NONE;
        int fx0 = Integer.MIN_VALUE, fx1, fy0, fy1, fz0, fz1, fseen;
        long fstamp = BlockCheckCache.NO_CACHE;
        boolean fire;
    }

    public static String stats() {
        return "collisionHits=" + hits + " collisionMisses=" + misses + " collisionCache=" + on + " verified=" + rigChecked
                + " mismatches=" + rigMismatches;
    }

    public static String rigReset() {
        hits = misses = rigChecked = rigMismatches = 0;
        ParticleBench.reset();
        return "reset";
    }

    /** Usable for this particle and block range: client world, entirely inside the world border, not outside it. */
    private static boolean usable(Entity particle, World world, int x0, int x1, int z0, int z1) {
        if (!on || world == null || !world.isRemote || particle.isOutsideBorder()) return false;
        WorldBorder border = world.getWorldBorder();
        // vanilla reads stone for blocks outside the border; inside it, every block is read from the world
        if (!(x0 + 1 > border.minX() && x1 - 1 < border.maxX() && z0 + 1 > border.minZ() && z1 - 1 < border.maxZ())) return false;
        return world.isInsideBorder(border, particle);
    }

    /**
     * World.getCollidingBoundingBoxes(particle, box), or null when the cache cannot answer (the caller then asks the world).
     */
    public static List<AxisAlignedBB> collidingBoxes(Entity particle, State st, World world, AxisAlignedBB bb) {
        int x0 = MathHelper.floor_double(bb.minX), x1 = MathHelper.floor_double(bb.maxX + 1.0);
        int y0 = MathHelper.floor_double(bb.minY), y1 = MathHelper.floor_double(bb.maxY + 1.0);
        int z0 = MathHelper.floor_double(bb.minZ), z1 = MathHelper.floor_double(bb.maxZ + 1.0);
        if ((long) (x1 - x0) * (y1 - y0 + 1) * (z1 - z0) > 64) return null;
        if (!usable(particle, world, x0, x1, z0, z1)) return null;
        boolean same = x0 == st.x0 && x1 == st.x1 && y0 == st.y0 && y1 == st.y1 && z0 == st.z0 && z1 == st.z1
                && st.stamp != BlockCheckCache.NO_CACHE;
        if (same) {
            int changes = BlockCheckCache.changes();
            if (changes != st.seen) {
                st.seen = changes;
                long stamp = BlockCheckCache.stamp(x0, y0 - 1, z0, x1, y1, z1);
                if (stamp != st.stamp) same = false;
            }
        }
        if (same) {
            hits++;
        } else {
            misses++;
            long stamp = BlockCheckCache.stamp(x0, y0 - 1, z0, x1, y1, z1);
            if (stamp == BlockCheckCache.NO_CACHE) return null;
            st.boxes = collect(world, particle, x0, x1, y0, y1, z0, z1);
            st.x0 = x0;
            st.x1 = x1;
            st.y0 = y0;
            st.y1 = y1;
            st.z0 = z0;
            st.z1 = z1;
            st.stamp = stamp;
            st.seen = BlockCheckCache.changes();
        }
        AxisAlignedBB[] boxes = st.boxes;
        List<AxisAlignedBB> list = new ArrayList<AxisAlignedBB>(boxes.length + 2);
        for (AxisAlignedBB box : boxes) if (box.intersectsWith(bb)) list.add(box);
        addEntityBoxes(particle, world, bb, list);
        return list;
    }

    /** The boxes vanilla's block loop would add for every block of the range, with a mask one block wider than it. */
    private static AxisAlignedBB[] collect(World world, Entity particle, int x0, int x1, int y0, int y1, int z0, int z1) {
        AxisAlignedBB mask = new AxisAlignedBB(x0 - 1, y0 - 2, z0 - 1, x1 + 1, y1 + 1, z1 + 1);
        ArrayList<AxisAlignedBB> list = SCRATCH;
        list.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x < x1; x++) {
            for (int z = z0; z < z1; z++) {
                if (!world.isBlockLoaded(pos.set(x, 64, z))) continue;
                for (int y = y0 - 1; y < y1; y++) {
                    pos.set(x, y, z);
                    IBlockState state = world.getBlockState(pos);
                    state.getBlock().addCollisionBoxesToList(world, pos, state, mask, list, particle);
                }
            }
        }
        AxisAlignedBB[] out = list.isEmpty() ? NONE : list.toArray(new AxisAlignedBB[list.size()]);
        list.clear();
        return out;
    }

    /** Vanilla's entity part of getCollidingBoundingBoxes, unchanged (boats and other entities with a collision box). */
    private static void addEntityBoxes(Entity particle, World world, AxisAlignedBB bb, List<AxisAlignedBB> list) {
        List<Entity> near = world.getEntitiesWithinAABBExcludingEntity(particle, bb.expand(0.25, 0.25, 0.25));
        for (int i = 0; i < near.size(); i++) {
            Entity other = near.get(i);
            if (particle.riddenByEntity != other && particle.ridingEntity != other) {
                AxisAlignedBB box = other.getCollisionBoundingBox();
                if (box != null && box.intersectsWith(bb)) list.add(box);
                box = particle.getCollisionBox(other);
                if (box != null && box.intersectsWith(bb)) list.add(box);
            }
        }
    }

    /** Rig: whether the cached list equals the vanilla one (same boxes, same order). */
    public static List<AxisAlignedBB> verify(List<AxisAlignedBB> cached, List<AxisAlignedBB> real) {
        if (cached == null) return real;
        rigChecked++;
        boolean equal = cached.size() == real.size();
        for (int i = 0; equal && i < real.size(); i++) {
            AxisAlignedBB a = cached.get(i), b = real.get(i);
            equal = a.minX == b.minX && a.minY == b.minY && a.minZ == b.minZ && a.maxX == b.maxX && a.maxY == b.maxY && a.maxZ == b.maxZ;
        }
        if (!equal) rigMismatches++;
        return real;
    }

    /** World.isFlammableWithin(box) for a particle: -1 when the cache cannot answer, else 0 or 1. */
    public static int fire(Entity particle, State st, World world, AxisAlignedBB bb) {
        int x0 = MathHelper.floor_double(bb.minX), x1 = MathHelper.floor_double(bb.maxX + 1.0);
        int y0 = MathHelper.floor_double(bb.minY), y1 = MathHelper.floor_double(bb.maxY + 1.0);
        int z0 = MathHelper.floor_double(bb.minZ), z1 = MathHelper.floor_double(bb.maxZ + 1.0);
        if (!on || world == null || !world.isRemote) return -1;
        boolean same = x0 == st.fx0 && x1 == st.fx1 && y0 == st.fy0 && y1 == st.fy1 && z0 == st.fz0 && z1 == st.fz1
                && st.fstamp != BlockCheckCache.NO_CACHE;
        if (same) {
            int changes = BlockCheckCache.changes();
            if (changes != st.fseen) {
                st.fseen = changes;
                if (BlockCheckCache.stamp(x0, y0, z0, x1, y1, z1) != st.fstamp) same = false;
            }
        }
        if (same) {
            hits++;
            return st.fire ? 1 : 0;
        }
        return -1;
    }

    public static boolean storeFire(State st, AxisAlignedBB bb, boolean answer) {
        int x0 = MathHelper.floor_double(bb.minX), x1 = MathHelper.floor_double(bb.maxX + 1.0);
        int y0 = MathHelper.floor_double(bb.minY), y1 = MathHelper.floor_double(bb.maxY + 1.0);
        int z0 = MathHelper.floor_double(bb.minZ), z1 = MathHelper.floor_double(bb.maxZ + 1.0);
        misses++;
        st.fstamp = BlockCheckCache.stamp(x0, y0, z0, x1, y1, z1);
        st.fseen = BlockCheckCache.changes();
        st.fx0 = x0;
        st.fx1 = x1;
        st.fy0 = y0;
        st.fy1 = y1;
        st.fz0 = z0;
        st.fz1 = z1;
        st.fire = answer;
        return answer;
    }
}
