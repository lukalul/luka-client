package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hcfopt.BlockCheckCache;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps an entity's block-check answers until its box moves or a block near it changes (see {@link BlockCheckCache}).
 * Every answer is the one vanilla would give: a cached answer is only used while everything it was computed from is
 * unchanged. Water pushing is only cached when there is none (then vanilla leaves the motion alone too).
 */
@Mixin(Entity.class)
abstract class EntityBlockCheckMixin {
    @Shadow public World worldObj;
    @Shadow public double posX;
    @Shadow public double posY;
    @Shadow public double posZ;
    @Shadow public boolean noClip;

    @Shadow @Final public AxisAlignedBB boundingBox;

    @Shadow public abstract float getEyeHeight();

    @Unique private static final int OPAQUE = 1, LAVA = 2, EYES_WATER = 4, EYES_LAVA = 8, NO_WATER = 16, BURNING = 32;

    @Unique private double hcfopt$minX, hcfopt$minY, hcfopt$minZ, hcfopt$maxX, hcfopt$maxY, hcfopt$maxZ;
    @Unique private double hcfopt$x, hcfopt$y, hcfopt$z;
    @Unique private float hcfopt$eye;
    @Unique private boolean hcfopt$noClip;
    @Unique private long hcfopt$stamp = BlockCheckCache.NO_CACHE;
    @Unique private int hcfopt$seen;
    /** Which answers are stored, and the answers. */
    @Unique private int hcfopt$known, hcfopt$answers;

    /** True when answers may be read and stored; forgets the stored ones when the entity or a block near it changed. */
    @Unique
    private boolean hcfopt$ready() {
        if (!BlockCheckCache.usable((Entity) (Object) this)) return false;
        AxisAlignedBB box = boundingBox; // 1.7.10 moves this box in place
        if (box == null) return false;
        float eye = getEyeHeight();
        if (box.minX != hcfopt$minX || box.minY != hcfopt$minY || box.minZ != hcfopt$minZ || box.maxX != hcfopt$maxX
                || box.maxY != hcfopt$maxY || box.maxZ != hcfopt$maxZ || posX != hcfopt$x || posY != hcfopt$y || posZ != hcfopt$z
                || eye != hcfopt$eye || noClip != hcfopt$noClip || hcfopt$stamp == BlockCheckCache.NO_CACHE) {
            hcfopt$minX = box.minX;
            hcfopt$minY = box.minY;
            hcfopt$minZ = box.minZ;
            hcfopt$maxX = box.maxX;
            hcfopt$maxY = box.maxY;
            hcfopt$maxZ = box.maxZ;
            hcfopt$x = posX;
            hcfopt$y = posY;
            hcfopt$z = posZ;
            hcfopt$eye = eye;
            hcfopt$noClip = noClip;
            hcfopt$known = 0;
            hcfopt$seen = BlockCheckCache.changes();
            hcfopt$stamp = BlockCheckCache.stamp(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            return hcfopt$stamp != BlockCheckCache.NO_CACHE;
        }
        int changes = BlockCheckCache.changes();
        if (changes != hcfopt$seen) {
            hcfopt$seen = changes;
            long stamp = BlockCheckCache.stamp(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            if (stamp != hcfopt$stamp) {
                hcfopt$stamp = stamp;
                hcfopt$known = 0;
            }
        }
        return true;
    }

    /** -1 when not stored, else 0 or 1. */
    @Unique
    private int hcfopt$get(int bit) {
        if ((hcfopt$known & bit) == 0) {
            BlockCheckCache.misses++;
            return -1;
        }
        BlockCheckCache.hits++;
        return (hcfopt$answers & bit) != 0 ? 1 : 0;
    }

    @Unique
    private boolean hcfopt$put(int bit, boolean answer) {
        hcfopt$known |= bit;
        if (answer) hcfopt$answers |= bit;
        else hcfopt$answers &= ~bit;
        return answer;
    }

    @WrapMethod(method = "isEntityInsideOpaqueBlock")
    private boolean hcfopt$cachedInsideOpaque(Operation<Boolean> original) {
        if (!hcfopt$ready()) return original.call();
        int known = hcfopt$get(OPAQUE);
        if (BlockCheckCache.rigVerify) return hcfopt$put(OPAQUE, BlockCheckCache.verify(known, original.call()));
        return known >= 0 ? known == 1 : hcfopt$put(OPAQUE, original.call());
    }

    @WrapMethod(method = "handleLavaMovement")
    private boolean hcfopt$cachedInLava(Operation<Boolean> original) {
        if (!hcfopt$ready()) return original.call();
        int known = hcfopt$get(LAVA);
        if (BlockCheckCache.rigVerify) return hcfopt$put(LAVA, BlockCheckCache.verify(known, original.call()));
        return known >= 0 ? known == 1 : hcfopt$put(LAVA, original.call());
    }

    @WrapMethod(method = "isInsideOfMaterial")
    private boolean hcfopt$cachedEyes(Material material, Operation<Boolean> original) {
        int bit = material == Material.water ? EYES_WATER : material == Material.lava ? EYES_LAVA : 0;
        if (bit == 0 || !hcfopt$ready()) return original.call(material);
        int known = hcfopt$get(bit);
        if (BlockCheckCache.rigVerify) return hcfopt$put(bit, BlockCheckCache.verify(known, original.call(material)));
        return known >= 0 ? known == 1 : hcfopt$put(bit, original.call(material));
    }

    @WrapOperation(method = "handleWaterMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;handleMaterialAcceleration(Lnet/minecraft/util/AxisAlignedBB;Lnet/minecraft/block/material/Material;Lnet/minecraft/entity/Entity;)Z"))
    private boolean hcfopt$cachedWater(World world, AxisAlignedBB box, Material material, Entity entity, Operation<Boolean> original) {
        if (!hcfopt$ready()) return original.call(world, box, material, entity);
        int known = hcfopt$get(NO_WATER);
        if (BlockCheckCache.rigVerify) {
            boolean real = original.call(world, box, material, entity);
            BlockCheckCache.verify(known, !real);
            hcfopt$put(NO_WATER, !real);
            return real;
        }
        if (known == 1) return false;
        boolean inWater = original.call(world, box, material, entity);
        hcfopt$put(NO_WATER, !inWater);
        return inWater;
    }

    @WrapOperation(method = "moveEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;m_17671767(Lnet/minecraft/util/AxisAlignedBB;)Z"))
    private boolean hcfopt$cachedBurning(World world, AxisAlignedBB box, Operation<Boolean> original) {
        if (!hcfopt$ready()) return original.call(world, box);
        int known = hcfopt$get(BURNING);
        if (BlockCheckCache.rigVerify) return hcfopt$put(BURNING, BlockCheckCache.verify(known, original.call(world, box)));
        return known >= 0 ? known == 1 : hcfopt$put(BURNING, original.call(world, box));
    }
}
