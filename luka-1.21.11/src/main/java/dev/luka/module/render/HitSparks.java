package dev.luka.module.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.NoRenderParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;

/**
 * A crit or sharpness burst on an entity with a chosen size: for three ticks it throws stars out of the entity's middle, like
 * vanilla's TrackingEmitter, but with {@code perTick} tries a tick instead of 16. It draws nothing itself; the stars are
 * ordinary particles.
 */
final class HitSparks extends NoRenderParticle {
    private static final int LIFE = 3;

    private final Entity target;
    private final ParticleOptions type;
    private final int perTick;
    private int ticks;

    HitSparks(ClientLevel level, Entity target, ParticleOptions type, int perTick) {
        super(level, target.getX(), target.getY(0.5), target.getZ(), target.getDeltaMovement().x, target.getDeltaMovement().y,
                target.getDeltaMovement().z);
        this.target = target;
        this.type = type;
        this.perTick = perTick;
        throwStars(); // the first tick's stars come right away, as with vanilla's burst
    }

    private void throwStars() {
        for (int i = 0; i < perTick; i++) {
            double dx = random.nextFloat() * 2f - 1f;
            double dy = random.nextFloat() * 2f - 1f;
            double dz = random.nextFloat() * 2f - 1f;
            if (dx * dx + dy * dy + dz * dz > 1.0) continue; // keep the directions inside a ball
            double x = target.getX(dx / 4.0);
            double y = target.getY(0.5 + dy / 4.0);
            double z = target.getZ(dz / 4.0);
            level.addParticle(type, x, y, z, dx, dy + 0.2, dz);
        }
        ticks++;
        if (ticks >= LIFE) remove();
    }

    @Override
    public void tick() {
        throwStars();
    }
}
