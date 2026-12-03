package dev.cbui.mixin;

import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The damage of the last hit taken (EntityPlayerSP.setPlayerSPHealth sets it): Old Animations' 1.7 heart flash. */
@Mixin(EntityLivingBase.class)
public interface LivingLastDamageAccessor {
  @Accessor("lastDamage")
  float cbui$lastDamage();
}
