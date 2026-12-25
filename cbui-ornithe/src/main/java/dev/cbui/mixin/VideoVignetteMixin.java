package dev.cbui.mixin;

import dev.cbui.config.GlobalOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.world.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiIngame.class)
public abstract class VideoVignetteMixin {
  /** Below this the edges change no pixel: half a step of 255. */
  @Unique private static final float UNSEEN = 0.5F / 255.0F;

  @Shadow public float prevVignetteBrightness;

  /** In full light the edges fade to nothing, yet they would still blend over every pixel of the screen. */
  @Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$vignette(float light, ScaledResolution resolution, CallbackInfo ci) {
    if (!GlobalOptions.vignette) {
      ci.cancel();
      return;
    }
    float dark = Math.max(0.0F, Math.min(1.0F, 1.0F - light));
    float next = (float) (prevVignetteBrightness + (dark - prevVignetteBrightness) * 0.01D);
    if (next >= UNSEEN || cbui$nearBorder()) return;
    prevVignetteBrightness = next;
    GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    ci.cancel();
  }

  /** Near the world border the edges turn red instead, so they are drawn. */
  @Unique
  private static boolean cbui$nearBorder() {
    Minecraft mc = Minecraft.getMinecraft();
    WorldBorder border = mc.theWorld.getWorldBorder();
    double moving = Math.min(border.getResizeSpeed() * border.getWarningTime() * 1000.0D, Math.abs(border.getTargetSize() - border.getDiameter()));
    return border.getClosestDistance(mc.thePlayer) < Math.max(border.getWarningDistance(), moving);
  }
}
