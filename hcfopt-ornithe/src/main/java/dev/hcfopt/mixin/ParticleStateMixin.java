package dev.hcfopt.mixin;

import dev.hcfopt.ParticleCollisions;
import net.minecraft.client.particle.EntityFX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Gives each particle its collision cache state (see {@link ParticleCollisions}). */
@Mixin(EntityFX.class)
abstract class ParticleStateMixin implements ParticleCollisions.Holder {
    @Unique private ParticleCollisions.State hcfopt$state;

    @Override
    public ParticleCollisions.State hcfopt$collisionState() {
        ParticleCollisions.State state = hcfopt$state;
        if (state == null) hcfopt$state = state = new ParticleCollisions.State();
        return state;
    }
}
