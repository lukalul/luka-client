package dev.cbui.mixin;

import net.minecraft.client.multiplayer.PlayerControllerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block the player is breaking and how far along it is (Block Break Progress, InputTrack). 1.7.10: no BlockPos. */
@Mixin(PlayerControllerMP.class)
public interface BreakProgressControllerAccessor {
  @Accessor("currentBlockX")
  int cbui$breakX();

  @Accessor("currentBlockY")
  int cbui$breakY();

  @Accessor("currentblockZ")
  int cbui$breakZ();

  @Accessor("curBlockDamageMP")
  float cbui$breakProgress();

  @Accessor("isHittingBlock")
  boolean cbui$breaking();
}
