package dev.cbui.mixin;

import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block the player is breaking and how far along it is (Block Break Progress, InputTrack). */
@Mixin(PlayerControllerMP.class)
public interface BreakProgressControllerAccessor {
  @Accessor("currentBlock")
  BlockPos cbui$breakPos();

  @Accessor("curBlockDamageMP")
  float cbui$breakProgress();

  @Accessor("isHittingBlock")
  boolean cbui$breaking();
}
