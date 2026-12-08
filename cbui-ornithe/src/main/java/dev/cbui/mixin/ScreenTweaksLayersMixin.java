package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.gui.GuiEnchantment;
import net.minecraft.client.gui.GuiHopper;
import net.minecraft.client.gui.GuiMerchant;
import net.minecraft.client.gui.GuiRepair;
import net.minecraft.client.gui.inventory.GuiBeacon;
import net.minecraft.client.gui.inventory.GuiBrewingStand;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiCrafting;
import net.minecraft.client.gui.inventory.GuiDispenser;
import net.minecraft.client.gui.inventory.GuiFurnace;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.gui.inventory.GuiScreenHorseInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks inside the layers of every vanilla container screen: the alpha of the colour calls in the background
 * layer (texture opacity; the entity preview stays opaque), and the vanilla-coloured labels of the foreground layer
 * (title and inventory label colours).
 */
@Mixin({GuiChest.class, GuiInventory.class, GuiContainerCreative.class, GuiCrafting.class, GuiFurnace.class, GuiDispenser.class,
    GuiBrewingStand.class, GuiBeacon.class, GuiEnchantment.class, GuiRepair.class, GuiHopper.class, GuiMerchant.class,
    GuiScreenHorseInventory.class})
public abstract class ScreenTweaksLayersMixin {
  @ModifyArg(method = "drawGuiContainerBackgroundLayer", index = 3, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/GlStateManager;color(FFFF)V"))
  private float cbui$textureAlpha(float alpha) {
    return ScreenTweaksModule.textureAlpha(alpha);
  }

  @Inject(method = "drawGuiContainerBackgroundLayer", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/inventory/GuiInventory;drawEntityOnScreen(IIIFFLnet/minecraft/entity/EntityLivingBase;)V"))
  private void cbui$entityStart(float partialTicks, int mouseX, int mouseY, CallbackInfo ci) {
    ScreenTweaksModule.entityStart();
  }

  @Inject(method = "drawGuiContainerBackgroundLayer", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/inventory/GuiInventory;drawEntityOnScreen(IIIFFLnet/minecraft/entity/EntityLivingBase;)V",
      shift = At.Shift.AFTER))
  private void cbui$entityEnd(float partialTicks, int mouseX, int mouseY, CallbackInfo ci) {
    ScreenTweaksModule.entityEnd();
  }

  @ModifyArg(method = "drawGuiContainerForegroundLayer", index = 3, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I"))
  private int cbui$labelColour(String text, int x, int y, int colour) {
    return ScreenTweaksModule.labelColour(text, colour);
  }
}
