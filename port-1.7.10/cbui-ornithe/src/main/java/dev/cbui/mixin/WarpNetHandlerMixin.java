package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.network.NetHandlerPlayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Screen Tweaks, keep open when warped: the terrain screen does not take the place of the chat or a menu, and arriving does not close it. */
@Mixin(NetHandlerPlayClient.class)
public abstract class WarpNetHandlerMixin {
  @WrapOperation(method = {"handleJoinGame", "handleRespawn", "handlePlayerPosLook"}, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/Minecraft;displayGuiScreen(Lnet/minecraft/client/gui/GuiScreen;)V"))
  private void cbui$keepOnWarp(Minecraft mc, GuiScreen screen, Operation<Void> show) {
    if (!ScreenTweaksModule.keepScreenOnWarp()) show.call(mc, screen);
  }
}
