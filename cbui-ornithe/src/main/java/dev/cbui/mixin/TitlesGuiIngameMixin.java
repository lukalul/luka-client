package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.Cbui;
import dev.cbui.hud.HudManager;
import dev.cbui.hud.module.TitlesModule;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's titles at the place and size of the Titles box. */
@Mixin(GuiIngame.class)
public abstract class TitlesGuiIngameMixin {
  @Shadow protected String displayedTitle;
  @Shadow protected String displayedSubTitle;
  @Shadow protected int titlesTimer;
  @Shadow protected int titleDisplayTime;

  /** Set for the frame while titles are drawn; null leaves the game's own drawing alone. */
  @Unique private TitlesModule cbui$titles;
  @Unique private float cbui$x;
  @Unique private int cbui$screen;

  @Inject(method = "renderGameOverlay", at = @At("HEAD"), require = 0)
  private void cbui$titlesStart(float partialTicks, CallbackInfo ci) {
    this.cbui$titles = null;
    if (this.titlesTimer <= 0) return;
    try {
      TitlesModule m = TitlesModule.get();
      if (m == null || m.serverBlocked()) return;
      int most = Math.round(m.longest.get() * 20);
      if (m.enabled() && most > 0 && this.titleDisplayTime > most) {
        this.titlesTimer = Math.max(1, this.titlesTimer - (this.titleDisplayTime - most));
        this.titleDisplayTime = most;
      }
      this.cbui$titles = m;
    } catch (Throwable error) {
      Cbui.reportOnce("titles", error);
    }
  }

  /** The words' middle: the second move in the method (the first is the line over the hotbar, the third the chat). */
  @WrapOperation(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 1), require = 0)
  private void cbui$titlesPlace(float x, float y, float z, Operation<Void> original) {
    TitlesModule m = this.cbui$titles;
    if (m != null) {
      float[] at = m.middle();
      this.cbui$screen = new ScaledResolution(Minecraft.getMinecraft()).getScaledWidth();
      x = this.cbui$x = at[0];
      y = at[1];
    }
    original.call(x, y, z);
  }

  @WrapOperation(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;scale(FFF)V", ordinal = 0), require = 0)
  private void cbui$titleSize(float x, float y, float z, Operation<Void> original) {
    TitlesModule m = this.cbui$titles;
    float s = m == null ? 1 : m.scale() * m.titleSize.get() / 100;
    if (m != null) s *= m.fits(this.displayedTitle, x * s, this.cbui$x, this.cbui$screen);
    original.call(x * s, y * s, z);
  }

  @WrapOperation(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;scale(FFF)V", ordinal = 1), require = 0)
  private void cbui$subtitleSize(float x, float y, float z, Operation<Void> original) {
    TitlesModule m = this.cbui$titles;
    float s = m == null ? 1 : m.scale() * m.subtitleSize.get() / 100;
    if (m != null) s *= m.fits(this.displayedSubTitle, x * s, this.cbui$x, this.cbui$screen);
    original.call(x * s, y * s, z);
  }

  @WrapOperation(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;FFIZ)I", ordinal = 0), require = 0)
  private int cbui$title(FontRenderer font, String text, float x, float y, int color, boolean shadow, Operation<Integer> original) {
    TitlesModule m = this.cbui$titles;
    return m == null ? original.call(font, text, x, y, color, shadow) : cbui$words(m, m.titles.get(), font, text, x, y, color, original);
  }

  @WrapOperation(method = "renderGameOverlay", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;FFIZ)I", ordinal = 1), require = 0)
  private int cbui$subtitle(FontRenderer font, String text, float x, float y, int color, boolean shadow, Operation<Integer> original) {
    TitlesModule m = this.cbui$titles;
    return m == null ? original.call(font, text, x, y, color, shadow) : cbui$words(m, m.subtitles.get(), font, text, x, y, color, original);
  }

  @Unique
  private static int cbui$words(TitlesModule m, boolean on, FontRenderer font, String text, float x, float y, int color, Operation<Integer> original) {
    int alpha = Math.round((color >>> 24) * m.opacity.get() / 100);
    // under 4 the game's font takes the text as solid
    if (!on || alpha < 4 || !m.enabled() || !m.shownOnHud() || HudManager.editing()) return 0;
    return original.call(font, text, x, y, alpha << 24 | color & 0xFFFFFF, m.shadowed());
  }
}
