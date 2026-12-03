package dev.luka.mixin.tickcull;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.luka.perf.BlockCheckCache;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import java.util.Set;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Keeps an entity's "no water / no lava in my box" and "no fluid at my eyes" answers until its box moves or a block near it
 * changes (see BlockCheckCache). A kept answer is used only while everything it was worked out from is unchanged, and it
 * is applied exactly as vanilla applies that answer (fluid height 0, nothing pushed, eyes in no fluid).
 */
@Mixin(Entity.class)
public abstract class EntityBlockCheckMixin {
    @Shadow public boolean noPhysics;
    @Shadow protected boolean wasEyeInWater;
    @Shadow protected Object2DoubleMap<TagKey<Fluid>> fluidHeight;
    @Shadow @Final private Set<TagKey<Fluid>> fluidOnEyes;

    @Unique private static final int NO_WATER = 1, NO_LAVA = 2, NO_EYE_FLUID = 4;

    @Unique private double luka$minX, luka$minY, luka$minZ, luka$maxX, luka$maxY, luka$maxZ;
    @Unique private double luka$x, luka$y, luka$z;
    @Unique private float luka$eye;
    @Unique private boolean luka$noPhysics;
    @Unique private long luka$stamp = BlockCheckCache.NO_CACHE;
    @Unique private int luka$seen;
    /** Which answers are stored, and the answers (bit set = "none there"). */
    @Unique private int luka$known, luka$answers;

    /** True when answers may be read and stored; forgets the stored ones when the entity or a block near it changed. */
    @Unique
    private boolean luka$ready() {
        Entity self = (Entity) (Object) this;
        if (!BlockCheckCache.usable(self)) return false;
        AABB box = self.getBoundingBox();
        float eye = self.getEyeHeight();
        double x = self.getX(), y = self.getY(), z = self.getZ();
        if (box.minX != luka$minX || box.minY != luka$minY || box.minZ != luka$minZ || box.maxX != luka$maxX
                || box.maxY != luka$maxY || box.maxZ != luka$maxZ || x != luka$x || y != luka$y || z != luka$z
                || eye != luka$eye || noPhysics != luka$noPhysics || luka$stamp == BlockCheckCache.NO_CACHE) {
            luka$minX = box.minX;
            luka$minY = box.minY;
            luka$minZ = box.minZ;
            luka$maxX = box.maxX;
            luka$maxY = box.maxY;
            luka$maxZ = box.maxZ;
            luka$x = x;
            luka$y = y;
            luka$z = z;
            luka$eye = eye;
            luka$noPhysics = noPhysics;
            luka$known = 0;
            luka$seen = BlockCheckCache.changes();
            luka$stamp = luka$stampNow(box, y + eye);
            return luka$stamp != BlockCheckCache.NO_CACHE;
        }
        int changes = BlockCheckCache.changes();
        if (changes != luka$seen) {
            luka$seen = changes;
            long stamp = luka$stampNow(box, y + eye);
            if (stamp != luka$stamp) {
                luka$stamp = stamp;
                luka$known = 0;
            }
        }
        return true;
    }

    @Unique
    private static long luka$stampNow(AABB box, double eyeY) {
        return BlockCheckCache.stamp(box.minX, Math.min(box.minY, eyeY), box.minZ, box.maxX, Math.max(box.maxY, eyeY), box.maxZ);
    }

    /** -1 when not stored, else 1 for "none there" and 0 for "something there". */
    @Unique
    private int luka$get(int bit) {
        return (luka$known & bit) == 0 ? -1 : (luka$answers & bit) != 0 ? 1 : 0;
    }

    @Unique
    private void luka$put(int bit, boolean none) {
        luka$known |= bit;
        if (none) luka$answers |= bit;
        else luka$answers &= ~bit;
    }

    @WrapMethod(method = "updateFluidHeightAndDoFluidPushing")
    private boolean luka$cachedFluid(TagKey<Fluid> tag, double flowScale, Operation<Boolean> original) {
        int bit = tag == FluidTags.WATER ? NO_WATER : tag == FluidTags.LAVA ? NO_LAVA : 0;
        if (bit == 0 || !luka$ready()) return original.call(tag, flowScale);
        int known = luka$get(bit);
        if (BlockCheckCache.rigVerify) {
            boolean real = original.call(tag, flowScale);
            BlockCheckCache.verify(known, !real);
            luka$put(bit, !real);
            return real;
        }
        if (known == 1) {
            BlockCheckCache.hits++;
            fluidHeight.put(tag, 0.0);
            return false;
        }
        BlockCheckCache.misses++;
        boolean real = original.call(tag, flowScale);
        luka$put(bit, !real);
        return real;
    }

    @WrapMethod(method = "updateFluidOnEyes")
    private void luka$cachedEyes(Operation<Void> original) {
        if (!luka$ready()) {
            original.call();
            return;
        }
        int known = luka$get(NO_EYE_FLUID);
        if (BlockCheckCache.rigVerify) {
            original.call();
            BlockCheckCache.verify(known, fluidOnEyes.isEmpty());
            luka$put(NO_EYE_FLUID, fluidOnEyes.isEmpty());
            return;
        }
        if (known == 1) {
            BlockCheckCache.hits++;
            wasEyeInWater = fluidOnEyes.contains(FluidTags.WATER);
            fluidOnEyes.clear();
            return;
        }
        BlockCheckCache.misses++;
        original.call();
        luka$put(NO_EYE_FLUID, fluidOnEyes.isEmpty());
    }
}
