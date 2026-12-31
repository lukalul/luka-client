package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.config.GlobalOptions;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Block entity distance" setting: block entities (chests, portals, spawners...) stop being drawn beyond this many blocks. */
@Mixin(TileEntity.class)
public abstract class TileEntityDistanceMixin {
  /** Asked for every block entity in every frame: the plain value, without a callback object each time. */
  @ModifyReturnValue(method = "getMaxRenderDistanceSquared()D", at = @At("RETURN"), require = 0)
  private double cbui$limit(double squared) {
    int blocks = GlobalOptions.tileDistance;
    return blocks > 0 && blocks < 64 ? Math.min(squared, (double) blocks * blocks) : squared;
  }
}
