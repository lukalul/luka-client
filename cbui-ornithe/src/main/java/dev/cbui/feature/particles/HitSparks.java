package dev.cbui.feature.particles;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.world.World;

/**
 * A crit or sharpness burst on an entity with a chosen size: for three ticks it throws stars out of the entity's middle, like
 * vanilla's burst, but with {@code perTick} tries a tick instead of 16. It draws nothing itself; the stars are ordinary
 * particles, so the particle switches of the Animations page still apply to them.
 */
final class HitSparks extends EntityFX {
  private static final int LIFE = 3;

  private final Entity target;
  private final EnumParticleTypes type;
  private final int perTick;
  private int ticks;

  HitSparks(World world, Entity target, EnumParticleTypes type, int perTick) {
    super(world, target.posX, target.getEntityBoundingBox().minY + target.height / 2f, target.posZ,
        target.motionX, target.motionY, target.motionZ);
    this.target = target;
    this.type = type;
    this.perTick = perTick;
    throwStars(); // the first tick's stars come right away, as with vanilla's burst
  }

  private void throwStars() {
    for (int i = 0; i < perTick; i++) {
      double dx = rand.nextFloat() * 2f - 1f;
      double dy = rand.nextFloat() * 2f - 1f;
      double dz = rand.nextFloat() * 2f - 1f;
      if (dx * dx + dy * dy + dz * dz > 1.0) continue; // keep the directions inside a ball
      double x = target.posX + dx * target.width / 4.0;
      double y = target.getEntityBoundingBox().minY + target.height / 2f + dy * target.height / 4.0;
      double z = target.posZ + dz * target.width / 4.0;
      worldObj.spawnParticle(type, false, x, y, z, dx, dy + 0.2, dz);
    }
    ticks++;
    if (ticks >= LIFE) setDead();
  }

  @Override public void onUpdate() {
    throwStars();
  }

  @Override public void renderParticle(WorldRenderer buffer, Entity viewer, float partialTicks,
      float rotX, float rotZ, float rotYZ, float rotXY, float rotXZ) {
    // nothing to draw: only the stars show
  }

  @Override public int getFXLayer() {
    return 3;
  }
}
