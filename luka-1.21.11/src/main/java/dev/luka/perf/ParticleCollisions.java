package dev.luka.perf;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Particle block-collision cache (luka 1.21.11, 2026-12-03; luka's own code, written from behaviour notes only).
 *
 * <p>A particle with physics asks every tick which block shapes are in the box it sweeps through
 * ({@code Entity.collideBoundingBox(null, ...)}: only block collisions, no entities, no world border for a null entity).
 * Vanilla walks every block of the swept box plus one block around it ({@code BlockCollisions}), looks up each block state
 * and its collision shape and keeps those that overlap the box. The walk only depends on the block range and the blocks in
 * it; only the last overlap test depends on the exact box. So a particle keeps the shapes the walk found (before that
 * test) while its next swept box covers exactly the same block range and no block in the sections around it changed, and
 * only re-runs the overlap test (the same one vanilla uses) on them. Then the same shapes reach the same
 * {@code collideWithShapes} call, so the particle moves exactly as in vanilla. Block changes, chunk loads/drops and level
 * changes are counted per section ({@link BlockChanges}).
 *
 * <p>Client particles only, on the client thread. {@code rigVerify} also runs vanilla's walk every time and counts any
 * difference in the result (the vanilla result is used then).
 */
public final class ParticleCollisions {
    private ParticleCollisions() { }

    /** Live switch (Performance module "Particle collision cache", -Dluka.particleCollisions). */
    public static volatile boolean wanted;
    public static boolean rigVerify;
    public static long hits, misses, rigChecked, rigMismatches;
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    /** What one particle keeps: the block range, the change stamp it was found under and the shapes found. */
    public static final class Kept {
        int x0, y0, z0, x1, y1, z1;
        long stamp = BlockChanges.NO_STAMP;
        int seen;
        /** Shapes moved to their block; at[3i..3i+2] = the block, at[3i] = Integer.MIN_VALUE unless the shape was exactly
         * Shapes.block() (vanilla's plain box overlap test for those). */
        final List<VoxelShape> shapes = new ArrayList<>(4);
        int[] at = new int[12];
        final List<VoxelShape> out = new ArrayList<>(4);
    }

    /**
     * The shapes vanilla's walk would return for this swept box, from the particle's kept walk when it still applies.
     * Null when the box is too big to keep (vanilla then runs as usual).
     */
    public static List<VoxelShape> colliders(Kept kept, ClientLevel level, AABB box) {
        int x0 = Mth.floor(box.minX - 1.0E-7) - 1, x1 = Mth.floor(box.maxX + 1.0E-7) + 1;
        int y0 = Mth.floor(box.minY - 1.0E-7) - 1, y1 = Mth.floor(box.maxY + 1.0E-7) + 1;
        int z0 = Mth.floor(box.minZ - 1.0E-7) - 1, z1 = Mth.floor(box.maxZ + 1.0E-7) + 1;
        if (x1 - x0 > 6 || y1 - y0 > 6 || z1 - z0 > 6) return null;
        boolean same = x0 == kept.x0 && y0 == kept.y0 && z0 == kept.z0 && x1 == kept.x1 && y1 == kept.y1 && z1 == kept.z1
                && kept.stamp != BlockChanges.NO_STAMP;
        if (same) {
            int changes = BlockChanges.changes();
            if (changes != kept.seen) {
                kept.seen = changes;
                if (BlockChanges.stamp(x0, y0, z0, x1, y1, z1) != kept.stamp) same = false;
            }
        }
        if (same) {
            hits++;
        } else {
            misses++;
            kept.x0 = x0; kept.y0 = y0; kept.z0 = z0; kept.x1 = x1; kept.y1 = y1; kept.z1 = z1;
            kept.seen = BlockChanges.changes();
            kept.stamp = BlockChanges.stamp(x0, y0, z0, x1, y1, z1);
            walk(kept, level);
        }
        List<VoxelShape> out = kept.out;
        out.clear();
        VoxelShape boxShape = null;
        List<VoxelShape> shapes = kept.shapes;
        for (int i = 0, n = shapes.size(); i < n; i++) {
            VoxelShape s = shapes.get(i);
            int bx = kept.at[3 * i];
            if (bx != Integer.MIN_VALUE) {
                int by = kept.at[3 * i + 1], bz = kept.at[3 * i + 2];
                if (box.intersects(bx, by, bz, bx + 1.0, by + 1.0, bz + 1.0)) out.add(s);
            } else {
                if (boxShape == null) boxShape = Shapes.create(box);
                if (Shapes.joinIsNotEmpty(s, boxShape, BooleanOp.AND)) out.add(s);
            }
        }
        return out;
    }

    /** Vanilla's walk (BlockCollisions.computeNext with an empty context), without the last overlap test. */
    private static void walk(Kept kept, ClientLevel level) {
        kept.shapes.clear();
        CollisionContext context = CollisionContext.empty();
        BlockGetter chunk = null;
        int chunkX = Integer.MIN_VALUE, chunkZ = Integer.MIN_VALUE;
        BlockPos.MutableBlockPos pos = POS;
        // Cursor3D order: x fastest, then y, then z (the order does not change the result: collideWithShapes takes the
        // nearest stop over all shapes)
        for (int z = kept.z0; z <= kept.z1; z++) {
            for (int y = kept.y0; y <= kept.y1; y++) {
                for (int x = kept.x0; x <= kept.x1; x++) {
                    int type = (x == kept.x0 || x == kept.x1 ? 1 : 0) + (y == kept.y0 || y == kept.y1 ? 1 : 0) + (z == kept.z0 || z == kept.z1 ? 1 : 0);
                    if (type == 3) continue;
                    if ((x >> 4) != chunkX || (z >> 4) != chunkZ) {
                        chunkX = x >> 4;
                        chunkZ = z >> 4;
                        chunk = level.getChunkForCollisions(chunkX, chunkZ);
                    }
                    if (chunk == null) continue;
                    pos.set(x, y, z);
                    BlockState state = chunk.getBlockState(pos);
                    if (type == 1 && !state.hasLargeCollisionShape()) continue;
                    if (type == 2 && !state.is(Blocks.MOVING_PISTON)) continue;
                    VoxelShape shape = context.getCollisionShape(state, level, pos);
                    boolean full = shape == Shapes.block();
                    VoxelShape moved = shape.move(pos);
                    if (!full && moved.isEmpty()) continue;
                    int n = kept.shapes.size();
                    if (3 * n + 3 > kept.at.length) kept.at = java.util.Arrays.copyOf(kept.at, kept.at.length * 2);
                    kept.at[3 * n] = full ? x : Integer.MIN_VALUE;
                    kept.at[3 * n + 1] = y;
                    kept.at[3 * n + 2] = z;
                    kept.shapes.add(moved);
                }
            }
        }
    }

    /** Rig: vanilla's result against ours (same movement after collideWithShapes). */
    public static void verify(double ax, double ay, double az, double bx, double by, double bz) {
        rigChecked++;
        if (ax != bx || ay != by || az != bz) rigMismatches++;
    }

    public static String rigStats() {
        return "hits " + hits + " misses " + misses + " verified " + rigChecked + " mismatches " + rigMismatches + " on " + wanted;
    }

    public static void rigReset() {
        hits = misses = rigChecked = rigMismatches = 0;
    }
}
