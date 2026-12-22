package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every plain button and slider in luka's look ({@link GameSkin}). A slider tells where its handle is by drawing it. */
@Mixin(GuiButton.class)
public abstract class SkinButtonMixin extends Gui implements GameSkin.Sized {
  @Shadow public int xPosition;
  @Shadow public int yPosition;
  @Shadow protected int width;
  @Shadow protected int height;
  @Shadow public boolean enabled;
  @Shadow public boolean visible;
  @Shadow protected boolean hovered;
  @Shadow public String displayString;

  @Shadow protected void mouseDragged(Minecraft mc, int mouseX, int mouseY) { }

  @Unique private boolean cbui$asking;
  @Unique private float cbui$knob;
  @Unique private float cbui$glow;
  @Unique private long cbui$drawnAt;

  @Inject(method = "drawButton", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$skin(Minecraft mc, int mouseX, int mouseY, CallbackInfo ci) {
    if (!this.visible || !GameSkin.on()) return;
    this.hovered = mouseX >= this.xPosition && mouseY >= this.yPosition && mouseX < this.xPosition + this.width && mouseY < this.yPosition + this.height;
    this.cbui$knob = -1;
    this.cbui$asking = true;
    try {
      this.mouseDragged(mc, mouseX, mouseY);
    } finally {
      this.cbui$asking = false;
    }
    long now = System.currentTimeMillis();
    float step = Math.min(1f, (now - this.cbui$drawnAt) / 110f);
    boolean lit = this.hovered && (this.enabled || this.cbui$knob >= 0);
    this.cbui$glow = lit ? Math.min(1f, this.cbui$glow + step) : Math.max(0f, this.cbui$glow - step);
    this.cbui$drawnAt = now;
    if (GameSkin.button(this.displayString, this.xPosition, this.yPosition, this.width, this.height, this.enabled, this.cbui$glow, this.cbui$knob)) ci.cancel();
  }

  @Override
  public void cbui$size(int width, int height) {
    if (width > 0) this.width = width;
    this.height = height;
  }

  @Override
  public void drawTexturedModalRect(int x, int y, int u, int v, int w, int h) {
    if (this.cbui$asking && v == 66 && w == 4) { // the two halves of a slider's handle
      if (u == 0) this.cbui$knob = x - this.xPosition + 4;
      return;
    }
    super.drawTexturedModalRect(x, y, u, v, w, h);
  }
}
