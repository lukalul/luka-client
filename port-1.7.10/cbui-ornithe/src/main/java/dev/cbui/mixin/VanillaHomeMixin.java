package dev.cbui.mixin;

import dev.cbui.gui.JoinAtStart;
import dev.cbui.gui.VanillaHome;
import net.minecraft.client.gui.GuiMainMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** luka's mark on the game's own title screen ({@link VanillaHome}); luka's title screen extends the game's and is left alone. */
@Mixin(GuiMainMenu.class)
public abstract class VanillaHomeMixin {
  @Inject(method = "drawScreen", at = @At("TAIL"), require = 0)
  private void cbui$mark(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    if ((Object) this.getClass() == GuiMainMenu.class) VanillaHome.draw(mouseX, mouseY);
  }

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$markClick(int mouseX, int mouseY, int button, CallbackInfo ci) {
    if (button == 0 && (Object) this.getClass() == GuiMainMenu.class && VanillaHome.click((GuiMainMenu) (Object) this, mouseX, mouseY)) ci.cancel();
  }

  @Inject(method = "updateScreen", at = @At("TAIL"), require = 0)
  private void cbui$joinAtStart(CallbackInfo ci) {
    if ((Object) this.getClass() == GuiMainMenu.class && VanillaHome.on()) JoinAtStart.tick((GuiMainMenu) (Object) this);
  }

  @Inject(method = "initGui", at = @At("HEAD"), require = 0)
  private void cbui$listClosed(CallbackInfo ci) {
    VanillaHome.closed();
  }
}
