package dev.cbui.mixin;

import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the armour layer switch the hurt overlay off and on around the enchantment glint. */
@Mixin(RendererLivingEntity.class)
public interface HurtTintRendererInvoker {
  @Invoker("setBrightness")
  boolean cbui$setBrightness(EntityLivingBase entity, float partialTicks, boolean combineTextures);

  @Invoker("unsetBrightness")
  void cbui$unsetBrightness();
}
