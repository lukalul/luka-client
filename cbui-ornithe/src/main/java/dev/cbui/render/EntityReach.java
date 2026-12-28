package dev.cbui.render;

import dev.cbui.config.GlobalOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.boss.EntityDragon;
import net.minecraft.entity.boss.EntityWither;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityFishHook;

/**
 * Video Settings > Performance > "Entity distance": players, mobs, armour stands, item frames and the like are not drawn
 * beyond it. What flies at you (arrows, pearls, fireballs, hooks, lit TNT) and the two bosses are always drawn as the game does.
 */
public final class EntityReach {
  /** The top of the slider: as far as the game draws them. */
  public static final int OFF = 64;

  private EntityReach() {}

  public static boolean tooFar(Entity entity, double x, double y, double z) {
    int blocks = GlobalOptions.entityDistance;
    if (blocks <= 0 || blocks >= OFF) return false;
    double dx = entity.posX - x, dy = entity.posY - y, dz = entity.posZ - z;
    if (dx * dx + dy * dy + dz * dz <= (double) blocks * blocks) return false;
    if (entity instanceof IProjectile || entity instanceof EntityFireball || entity instanceof EntityFishHook
        || entity instanceof EntityTNTPrimed || entity instanceof EntityDragon || entity instanceof EntityWither) return false;
    Entity view = Minecraft.getMinecraft().getRenderViewEntity();
    return entity != view && (view == null || entity != view.ridingEntity);
  }
}
