package dev.cbui.mixin;

import dev.cbui.feature.oldanimations.OldAnimationsHooks;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.objectweb.asm.Opcodes;

/** Old Animations: the 1.7 health flash (hearts blink while the player is invulnerable after a hit). */
@Mixin(GuiIngame.class)
public abstract class OldAnimationsGuiIngameMixin {
  @ModifyVariable(method = "renderPlayerStats", at = @At(value = "STORE", ordinal = 0), index = 4, require = 0)
  private boolean cbui$oldHealthFlash(boolean flash) {
    try { return OldAnimationsHooks.healthFlash(flash); } catch (Throwable ignored) { return flash; }
  }

  /** Which hearts flash white: 1.7 shows only the last hit's loss, 1.8 everything lost since the fight started. */
  @Redirect(method = "renderPlayerStats", require = 0,
      at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/GuiIngame;lastPlayerHealth:I", opcode = Opcodes.GETFIELD))
  private int cbui$oldFlashHearts(GuiIngame self) {
    int original = ((GuiIngameHealthAccessor) self).cbui$lastPlayerHealth();
    try { return OldAnimationsHooks.flashedHealth(original); } catch (Throwable ignored) { return original; }
  }
}
