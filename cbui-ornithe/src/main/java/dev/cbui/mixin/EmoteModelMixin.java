package dev.cbui.mixin;

import dev.cbui.feature.emotes.Emotes;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Emotes: the pose goes over the angles the game sets (the skin's outer layer and the armour follow by themselves). */
@Mixin(ModelBiped.class)
public abstract class EmoteModelMixin {
  @Unique private float[] cbui$rest;

  @Inject(method = "setRotationAngles", at = @At("HEAD"), require = 0)
  private void cbui$unpose(float swing, float amount, float age, float yaw, float pitch, float scale, Entity entity, CallbackInfo ci) {
    if (cbui$rest == null) return;
    Emotes.restore((ModelBiped) (Object) this, cbui$rest);
    cbui$rest = null;
  }

  @Inject(method = "setRotationAngles", at = @At("RETURN"), require = 0)
  private void cbui$pose(float swing, float amount, float age, float yaw, float pitch, float scale, Entity entity, CallbackInfo ci) {
    if (!Emotes.active(entity)) return;
    if (cbui$rest == null) cbui$rest = Emotes.rest((ModelBiped) (Object) this);
    Emotes.pose((ModelBiped) (Object) this, entity, amount);
  }
}
