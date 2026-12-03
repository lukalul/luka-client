package dev.cbui.mixin;

import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** GuiIngame's remembered health (the 1.8 white "lost" hearts reach back to it). */
@Mixin(GuiIngame.class)
public interface GuiIngameHealthAccessor {
  @Accessor("lastPlayerHealth")
  int cbui$lastPlayerHealth();
}
