package dev.subframe.mixin;

import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The HUD's tick counter: chat lines take their age from it (Replay.fastForward). */
@Mixin(GuiIngame.class)
public interface GuiIngameCounterAccessor {
    @Accessor("updateCounter")
    int subframe$getUpdateCounter();

    @Accessor("updateCounter")
    void subframe$setUpdateCounter(int ticks);
}
