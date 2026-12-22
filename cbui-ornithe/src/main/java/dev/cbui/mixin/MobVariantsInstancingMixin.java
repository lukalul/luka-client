package dev.cbui.mixin;

import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Runs once per mob (and per texture change of its layers), before mobs are grouped by texture. See {@link dev.cbui.render.MobVariants}. */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.impl.render.entity.instancing.EntityCapture", remap = false)
public abstract class MobVariantsInstancingMixin {
  @ModifyVariable(method = {"beginEntity", "setTexture"}, at = @At("HEAD"), argsOnly = true, require = 0)
  private ResourceLocation cbui$randomMob(ResourceLocation asked) { return dev.cbui.render.MobVariants.resolve(asked); }
}
