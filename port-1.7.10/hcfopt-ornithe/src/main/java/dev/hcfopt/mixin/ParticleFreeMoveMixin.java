package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.hcfopt.ParticleFreeMove;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Particles that meet nothing move in one step (see {@link ParticleFreeMove}). */
@Mixin(Entity.class)
abstract class ParticleFreeMoveMixin {
    @Shadow private int fire;
    @Shadow public int fireResistance;
    @Shadow protected boolean isInWeb;
    @Shadow public boolean noClip, onGround, isCollided, isCollidedHorizontally, isCollidedVertically;
    @Shadow public double posX, posY, posZ, motionX, motionY, motionZ;
    @Shadow public float fallDistance;

    @Shadow @Final public AxisAlignedBB boundingBox;
    @Shadow public float yOffset, yOffset2;

    @WrapMethod(method = "moveEntity")
    private void hcfopt$freeMove(double x, double y, double z, Operation<Void> original) {
        if (!((Object) this instanceof EntityFX) || !ParticleFreeMove.on || noClip || isInWeb || fire > 0) {
            original.call(x, y, z);
            return;
        }
        AxisAlignedBB box = boundingBox;
        int meets = ParticleFreeMove.look((EntityFX) (Object) this, box, x, y, z);
        if (meets == ParticleFreeMove.BLOCKED) {
            ParticleFreeMove.full++;
            original.call(x, y, z);
            return;
        }
        ParticleFreeMove.free++;
        boolean rests = meets == ParticleFreeMove.RESTING;
        float fall = y < 0.0D && !rests ? (float) ((double) fallDistance - y) : fallDistance;
        if (ParticleFreeMove.rigVerify) {
            AxisAlignedBB moved = box.getOffsetBoundingBox(x, rests ? 0.0D : y, z);
            double height = moved.minY + (double) yOffset - (double) (yOffset2 * 0.4F);
            double mx = motionX, my = motionY, mz = motionZ;
            original.call(x, y, z);
            ParticleFreeMove.compare((EntityFX) (Object) this, rests, moved, mx, rests ? 0.0D : my, mz, fall, height);
            return;
        }
        yOffset2 *= 0.4F;
        box.offset(x, rests ? 0.0D : y, z);
        posX = (box.minX + box.maxX) / 2.0D;
        posY = box.minY + (double) yOffset - (double) yOffset2;
        posZ = (box.minZ + box.maxZ) / 2.0D;
        onGround = isCollided = isCollidedVertically = rests;
        isCollidedHorizontally = false;
        if (rests) motionY = 0.0D;
        fallDistance = fall;
        fire = -fireResistance;
    }
}
