package dev.hcfopt.mixin;

import dev.hcfopt.TickCull;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The cheap client tick of a hidden far mob (see {@link TickCull}). */
@Mixin(EntityLivingBase.class)
abstract class EntityLivingTickCullMixin implements TickCull.Living {
    @Shadow protected int newPosRotationIncrements;
    @Shadow protected double newPosX;
    @Shadow protected double newPosY;
    @Shadow protected double newPosZ;
    @Shadow protected double newRotationYaw;
    @Shadow protected double newRotationPitch;

    @Unique private int hcfopt$drawnPass;
    @Unique private boolean hcfopt$wasCulled;

    @Override
    public boolean hcfopt$wasCulled() {
        return hcfopt$wasCulled;
    }

    @Override
    public void hcfopt$setWasCulled(boolean culled) {
        hcfopt$wasCulled = culled;
    }

    @Override
    public int hcfopt$drawnPass() {
        return hcfopt$drawnPass;
    }

    @Override
    public void hcfopt$setDrawnPass(int pass) {
        hcfopt$drawnPass = pass;
    }

    @Override
    public void hcfopt$cheapTick() {
        EntityLivingBase self = (EntityLivingBase) (Object) this;
        // The world already moved lastTickPos and the previous rotation on and counted ticksExisted.
        self.prevDistanceWalkedModified = self.distanceWalkedModified;
        self.prevPosX = self.posX;
        self.prevPosY = self.posY;
        self.prevPosZ = self.posZ;
        self.prevSwingProgress = self.swingProgress;
        self.prevRenderYawOffset = self.renderYawOffset;
        self.prevRotationYawHead = self.rotationYawHead;
        self.prevCameraPitch = self.cameraPitch;
        self.prevLimbSwingAmount = self.limbSwingAmount;
        if (self.hurtResistantTime > 0) self.hurtResistantTime--;
        ((EntityAccessor) self).hcfopt$setFire(0); // the client clears it every tick

        // One step towards the position and rotation the server sent, as the full tick takes it.
        if (newPosRotationIncrements > 0) {
            double x = self.posX + (newPosX - self.posX) / newPosRotationIncrements;
            double y = self.posY + (newPosY - self.posY) / newPosRotationIncrements;
            double z = self.posZ + (newPosZ - self.posZ) / newPosRotationIncrements;
            double yaw = MathHelper.wrapAngleTo180_double(newRotationYaw - self.rotationYaw);
            self.rotationYaw = (float) (self.rotationYaw + yaw / newPosRotationIncrements);
            self.rotationPitch = (float) (self.rotationPitch + (newRotationPitch - self.rotationPitch) / newPosRotationIncrements);
            newPosRotationIncrements--;
            self.setPosition(x, y, z);
            ((EntityAccessor) self).hcfopt$setRotation(self.rotationYaw, self.rotationPitch);
        } else {
            self.motionX *= 0.98;
            self.motionY *= 0.98;
            self.motionZ *= 0.98;
        }

        // Walking animation from this tick's movement.
        double dx = self.posX - self.prevPosX;
        double dz = self.posZ - self.prevPosZ;
        double moved = dx * dx + dz * dz;
        float speed = MathHelper.sqrt_double(moved) * 4.0F;
        if (speed > 1.0F) speed = 1.0F;
        self.limbSwingAmount += (speed - self.limbSwingAmount) * 0.4F;
        self.limbSwing += self.limbSwingAmount;

        // Body turns towards where it walks and stays within 75 degrees of the head.
        if (moved > 0.0025) {
            float travel = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
            self.renderYawOffset += MathHelper.wrapAngleTo180_float(travel - self.renderYawOffset) * 0.3F;
        }
        float twist = MathHelper.wrapAngleTo180_float(self.renderYawOffset - self.rotationYawHead);
        if (twist < -75.0F) self.renderYawOffset = self.rotationYawHead - 75.0F;
        else if (twist > 75.0F) self.renderYawOffset = self.rotationYawHead + 75.0F;
    }
}
