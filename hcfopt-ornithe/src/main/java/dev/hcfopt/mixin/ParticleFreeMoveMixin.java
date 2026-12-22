package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.hcfopt.ParticleFreeMove;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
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

    @Shadow public abstract AxisAlignedBB getEntityBoundingBox();

    @Shadow public abstract void setEntityBoundingBox(AxisAlignedBB box);

    @WrapMethod(method = "moveEntity")
    private void hcfopt$freeMove(double x, double y, double z, Operation<Void> original) {
        if (!((Object) this instanceof EntityFX) || !ParticleFreeMove.on || noClip || isInWeb || fire > 0) {
            original.call(x, y, z);
            return;
        }
        AxisAlignedBB box = getEntityBoundingBox();
        int meets = ParticleFreeMove.look((EntityFX) (Object) this, box, x, y, z);
        if (meets == ParticleFreeMove.BLOCKED) {
            ParticleFreeMove.full++;
            original.call(x, y, z);
            return;
        }
        ParticleFreeMove.free++;
        boolean rests = meets == ParticleFreeMove.RESTING;
        AxisAlignedBB moved = box.offset(x, rests ? 0.0D : y, z);
        float fall = y < 0.0D && !rests ? (float) ((double) fallDistance - y) : fallDistance;
        if (ParticleFreeMove.rigVerify) {
            double mx = motionX, my = motionY, mz = motionZ;
            original.call(x, y, z);
            ParticleFreeMove.compare((EntityFX) (Object) this, rests, moved, mx, rests ? 0.0D : my, mz, fall);
            return;
        }
        setEntityBoundingBox(moved);
        posX = (moved.minX + moved.maxX) / 2.0D;
        posY = moved.minY;
        posZ = (moved.minZ + moved.maxZ) / 2.0D;
        onGround = isCollided = isCollidedVertically = rests;
        isCollidedHorizontally = false;
        if (rests) motionY = 0.0D;
        fallDistance = fall;
        fire = -fireResistance;
    }
}
