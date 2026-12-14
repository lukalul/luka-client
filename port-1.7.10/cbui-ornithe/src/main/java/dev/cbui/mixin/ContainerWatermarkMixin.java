package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every container (the player's inventory too) shows the client, its version and the game version in the bottom right. Always on. */
@Mixin(GuiContainer.class)
public abstract class ContainerWatermarkMixin {
  private static String cbui$watermark;

  @Inject(method = "drawScreen", at = @At("RETURN"), require = 0)
  private void cbui$watermark(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    try {
      if (cbui$watermark == null) {
        String v = dev.cbui.report.LogSender.lukaVersion();
        cbui$watermark = "luka client " + (v.isEmpty() ? dev.cbui.Cbui.VERSION : v) + " | 1.7.10";
      }
      GuiScreen screen = (GuiScreen) (Object) this;
      FontRenderer font = Minecraft.getMinecraft().fontRendererObj;
      dev.luka.compat.GlStateManager.disableLighting();
      dev.luka.compat.GlStateManager.disableDepth();
      dev.luka.compat.GlStateManager.enableBlend();
      font.drawStringWithShadow(cbui$watermark, screen.width - font.getStringWidth(cbui$watermark) - 4, screen.height - font.FONT_HEIGHT - 3, 0xB0FFFFFF);
      dev.luka.compat.GlStateManager.enableDepth();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("container watermark", error);
    }
  }
}
