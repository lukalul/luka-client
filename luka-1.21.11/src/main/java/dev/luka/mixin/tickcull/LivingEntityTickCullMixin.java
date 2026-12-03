package dev.luka.mixin.tickcull;

import dev.luka.perf.TickCull;
import java.util.List;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * The cheap client tick of a hidden far mob (see TickCull): what LivingEntity.tick does on the client for a mob that is
 * only moved by the server, minus the block and fluid lookups, effects, equipment and push checks. The world already set
 * the old position/rotation and counted tickCount.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityTickCullMixin extends Entity implements TickCull.Living {
    @Shadow @Final private static EntityDataAccessor<List<ParticleOptions>> DATA_EFFECT_PARTICLES;
    @Shadow protected InterpolationHandler interpolation;
    @Shadow protected double lerpYHeadRot;
    @Shadow protected int lerpHeadSteps;
    @Shadow private float swimAmount;
    @Shadow private float swimAmountO;

    @Unique private int luka$drawnPass;
    @Unique private boolean luka$wasCulled;

    protected LivingEntityTickCullMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Shadow protected abstract void lerpHeadRotationStep(int steps, double target);

    @Shadow protected abstract void tickHeadTurn(float bodyTarget);

    @Override
    public int luka$drawnPass() {
        return luka$drawnPass;
    }

    @Override
    public void luka$setDrawnPass(int pass) {
        luka$drawnPass = pass;
    }

    @Override
    public boolean luka$wasCulled() {
        return luka$wasCulled;
    }

    @Override
    public void luka$setWasCulled(boolean culled) {
        luka$wasCulled = culled;
    }

    @Override
    public boolean luka$effectParticles() {
        return !this.entityData.get(DATA_EFFECT_PARTICLES).isEmpty();
    }

    @Override
    public boolean luka$firstTick() {
        return this.firstTick;
    }

    @Override
    public void luka$cheapTick() {
        LivingEntity self = (LivingEntity) (Object) this;
        // LivingEntity.baseTick / Entity.baseTick on the client
        self.oAttackAnim = self.attackAnim;
        this.computeSpeed();
        this.clearFire();
        if (this.invulnerableTime > 0) this.invulnerableTime--;
        self.yHeadRotO = self.yHeadRot;
        self.yBodyRotO = self.yBodyRot;

        // LivingEntity.tick: swim amount
        swimAmountO = swimAmount;
        swimAmount = this.isVisuallySwimming() ? Math.min(1.0F, swimAmount + 0.09F) : Math.max(0.0F, swimAmount - 0.09F);

        // LivingEntity.aiStep: one step towards what the server sent, as the full tick takes it
        if (this.isInterpolating()) interpolation.interpolate();
        else if (!this.canSimulateMovement()) this.setDeltaMovement(this.getDeltaMovement().scale(0.98));
        if (lerpHeadSteps > 0) {
            lerpHeadRotationStep(lerpHeadSteps, lerpYHeadRot);
            lerpHeadSteps--;
        }
        self.calculateEntityAnimation(self instanceof FlyingAnimal);

        // LivingEntity.tick: body turn towards where it walks, then the head/body control (Mob: BodyRotationControl)
        double dx = this.getX() - this.xo;
        double dz = this.getZ() - this.zo;
        float moved = (float) (dx * dx + dz * dz);
        float body = self.yBodyRot;
        if (moved > 0.0025000002F) {
            float travel = (float) Mth.atan2(dz, dx) * (180.0F / (float) Math.PI) - 90.0F;
            float off = Mth.abs(Mth.wrapDegrees(this.getYRot()) - travel);
            body = 95.0F < off && off < 265.0F ? travel - 180.0F : travel;
        }
        if (self.attackAnim > 0.0F) body = this.getYRot();
        tickHeadTurn(body);
        while (this.getYRot() - this.yRotO < -180.0F) this.yRotO -= 360.0F;
        while (this.getYRot() - this.yRotO >= 180.0F) this.yRotO += 360.0F;
        while (self.yBodyRot - self.yBodyRotO < -180.0F) self.yBodyRotO -= 360.0F;
        while (self.yBodyRot - self.yBodyRotO >= 180.0F) self.yBodyRotO += 360.0F;
        while (this.getXRot() - this.xRotO < -180.0F) this.xRotO -= 360.0F;
        while (this.getXRot() - this.xRotO >= 180.0F) this.xRotO += 360.0F;
        while (self.yHeadRot - self.yHeadRotO < -180.0F) self.yHeadRotO -= 360.0F;
        while (self.yHeadRot - self.yHeadRotO >= 180.0F) self.yHeadRotO += 360.0F;
        this.firstTick = false;
    }
}
