package dev.hcfopt.mixin;

import dev.hcfopt.HcfOptHooks;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.world.World;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Thins remote movement while consuming interpolation steps exactly once per client tick. */
@Mixin(EntityLivingBase.class)
abstract class EntityLivingBaseMixin {
    @Shadow protected int newPosRotationIncrements;
    @Shadow protected double newPosX;
    @Shadow protected double newPosY;
    @Shadow protected double newPosZ;
    @Shadow protected double newRotationYaw;
    @Shadow protected double newRotationPitch;

    @Inject(method = "onLivingUpdate", at = @At("HEAD"), cancellable = true, require = 0)
    private void hcfopt$thinFarMovement(CallbackInfo ci) {
        EntityLivingBase self = (EntityLivingBase)(Object)this;
        if (!HcfOptHooks.skipMobMovement(self)) return;
        try {
            if (newPosRotationIncrements > 0) {
                double x = self.posX + (newPosX - self.posX) / newPosRotationIncrements;
                double y = self.posY + (newPosY - self.posY) / newPosRotationIncrements;
                double z = self.posZ + (newPosZ - self.posZ) / newPosRotationIncrements;
                double yaw = MathHelper.wrapAngleTo180_double(newRotationYaw - self.rotationYaw);
                self.rotationYaw = (float)(self.rotationYaw + yaw / newPosRotationIncrements);
                self.rotationPitch = (float)(self.rotationPitch + (newRotationPitch - self.rotationPitch) / newPosRotationIncrements);
                newPosRotationIncrements--;
                self.setPosition(x, y, z);
                ((EntityAccessor)(Object)self).hcfopt$setRotation(self.rotationYaw, self.rotationPitch);
            } else {
                self.motionX *= 0.98;
                self.motionY *= 0.98;
                self.motionZ *= 0.98;
            }
            ci.cancel();
        } catch (Throwable ignored) {
            // Fail open: do not cancel if a transformed entity class made the interpolation fields unsafe.
        }
    }

    /**
     * Your own potion swirls in first person (seen 2026-12-02 on the 1.7.10 rig as big light-blue blocks floating in
     * front of the camera with Speed on): 1.7.10 spawns them all over the player, eye height included, so one right at
     * the camera fills half the screen. 1.8.9 never shows them in first person; now 1.7.10 does the same. Other players'
     * swirls and your own in third person stay. -Dluka.ownPotionParticles=true keeps vanilla 1.7.10.
     */
    @Redirect(method = "updatePotionEffects",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;spawnParticle(Ljava/lang/String;DDDDDD)V"),
        require = 0)
    private void hcfopt$ownPotionSwirls(World world, String name, double x, double y, double z, double dx, double dy, double dz) {
        try {
            if (world.isRemote && !Boolean.getBoolean("luka.ownPotionParticles")) {
                Minecraft mc = Minecraft.getMinecraft();
                if ((Object) this == mc.thePlayer && mc.gameSettings.thirdPersonView == 0) return;
            }
        } catch (Throwable ignored) {
            // spawn as vanilla does
        }
        world.spawnParticle(name, x, y, z, dx, dy, dz);
    }
}
