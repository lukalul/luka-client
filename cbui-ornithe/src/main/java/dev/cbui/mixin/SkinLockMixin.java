package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiLockIconButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The difficulty lock in luka's look ({@link GameSkin#lock}). */
@Mixin(GuiLockIconButton.class)
public abstract class SkinLockMixin extends GuiButton {
  @Shadow private boolean f_82989169;

  private SkinLockMixin() { super(0, 0, 0, ""); }

  @Inject(method = "drawButton", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$skin(Minecraft mc, int mouseX, int mouseY, CallbackInfo ci) {
    if (!this.visible || !GameSkin.on()) return;
    boolean over = mouseX >= this.xPosition && mouseY >= this.yPosition && mouseX < this.xPosition + this.width && mouseY < this.yPosition + this.height;
    if (GameSkin.lock(this.xPosition, this.yPosition, this.width, this.height, this.f_82989169, this.enabled, over)) ci.cancel();
  }
}
