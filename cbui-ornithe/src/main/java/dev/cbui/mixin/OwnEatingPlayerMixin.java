package dev.cbui.mixin;

import dev.cbui.feature.soundmixer.OwnEating;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps a meal going when the server sends the same food again (OwnEating). */
@Mixin(EntityPlayer.class)
public abstract class OwnEatingPlayerMixin {
  @Shadow private ItemStack itemInUse;
  @Shadow private int itemInUseCount;

  @Inject(method = "onUpdate", at = @At("HEAD"), require = 0)
  private void cbui$sameMeal(CallbackInfo ci) {
    Object self = this;
    if (!(self instanceof EntityPlayerSP)) return;
    EntityPlayer player = (EntityPlayer) self;
    OwnEating.tick(player);
    ItemStack now = this.itemInUse == null ? null : player.inventory.getCurrentItem();
    if (OwnEating.sameMeal(this.itemInUse, now, this.itemInUseCount)) this.itemInUse = now;
  }
}
