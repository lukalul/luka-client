package dev.cbui.mixin;

import dev.cbui.Cbui;
import dev.cbui.gui.servers.ServerGrid;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ServerSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts luka's server grid and categories ({@link ServerGrid}) into the vanilla multiplayer screen, so every way into
 * it (main menu, disconnect screen, other mods) gets them, and the vanilla buttons, dialogs and server pinging stay as
 * they are. The grid draws the server area and the header in place of the vanilla list and title, and takes the
 * clicks, wheel and arrow keys there. -Dluka.vanillaServerList=true leaves the screen vanilla.
 */
@Mixin(GuiMultiplayer.class)
public abstract class ServerGridMultiplayerMixin extends GuiScreen implements ServerGrid.Host {
  @Shadow private ServerSelectionList serverListSelector;
  @Shadow private boolean deletingServer;
  @Shadow private boolean addingServer;
  @Shadow private boolean editingServer;

  @Unique private ServerGrid cbui$grid;
  @Unique private boolean cbui$adding;

  @Unique
  private ServerGrid cbui$grid() {
    return ServerGrid.enabled() && serverListSelector != null ? cbui$grid : null;
  }

  @Override
  public void press(int buttonId) {
    for (Object o : this.buttonList) {
      GuiButton b = (GuiButton) o;
      if (b.id == buttonId && b.enabled) {
        try {
          this.actionPerformed(b);
        } catch (Throwable error) {
          Cbui.reportOnce("server list button", error);
        }
        return;
      }
    }
  }

  @Inject(method = "initGui", at = @At("TAIL"), require = 0)
  private void cbui$init(CallbackInfo ci) {
    if (!ServerGrid.enabled() || serverListSelector == null) return;
    if (cbui$grid == null) cbui$grid = new ServerGrid((GuiMultiplayer) (Object) this, this);
    cbui$grid.resize(serverListSelector, this.width, this.height);
    // the two rows of buttons as wide as each other, with the same gaps
    int[] ids = {1, 4, 3, 7, 2, 8, 0};
    int left = this.width / 2 - 154;
    for (Object o : this.buttonList) {
      GuiButton b = (GuiButton) o;
      for (int i = 0; i < ids.length; i++) {
        if (b.id != ids[i] || !((Object) b instanceof dev.cbui.gui.onyx.GameSkin.Sized)) continue;
        boolean first = i < 3;
        ((dev.cbui.gui.onyx.GameSkin.Sized) (Object) b).cbui$size(first ? 100 : 74, 20);
        b.xPosition = left + (first ? i * 104 : (i - 3) * 78);
      }
    }
  }

  @Redirect(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/ServerSelectionList;drawScreen(IIF)V"), require = 0)
  private void cbui$drawList(ServerSelectionList list, int mouseX, int mouseY, float partialTicks) {
    ServerGrid g = cbui$grid();
    if (g == null) list.drawScreen(mouseX, mouseY, partialTicks);
    else g.draw(mouseX, mouseY, partialTicks);
  }

  @Redirect(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiMultiplayer;drawCenteredString(Lnet/minecraft/client/gui/FontRenderer;Ljava/lang/String;III)V"), require = 0)
  private void cbui$title(GuiMultiplayer self, FontRenderer font, String text, int x, int y, int color) {
    // the grid's header (category tabs) takes the title's place
    if (cbui$grid() == null) self.drawCenteredString(font, text, x, y, color);
  }

  @Inject(method = "drawScreen", at = @At("TAIL"), require = 0)
  private void cbui$overlay(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null) g.drawOverlay(mouseX, mouseY);
  }

  // 1.7.10's screen has no handleMouseInput of its own (the vanilla list read the wheel while drawing)
  @Override
  public void handleMouseInput() {
    super.handleMouseInput();
    ServerGrid g = cbui$grid();
    if (g != null) g.wheel();
  }

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$click(int mouseX, int mouseY, int button, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null && g.mouseClicked(mouseX, mouseY, button)) ci.cancel();
  }

  @Redirect(method = "mouseClicked", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/ServerSelectionList;m_29843171(III)Z"), require = 0)
  private boolean cbui$listClick(ServerSelectionList list, int mouseX, int mouseY, int button) {
    return cbui$grid() == null && list.m_29843171(mouseX, mouseY, button);
  }

  @Inject(method = "mouseReleased", at = @At("HEAD"), require = 0)
  private void cbui$release(int mouseX, int mouseY, int button, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null) g.mouseReleased(mouseX, mouseY, button);
  }

  @Override
  protected void mouseClickMove(int mouseX, int mouseY, int button, long held) {
    super.mouseClickMove(mouseX, mouseY, button, held);
    ServerGrid g = cbui$grid();
    if (g != null) g.mouseDragged(mouseX, mouseY, button);
  }

  @Inject(method = "keyTyped", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$key(char c, int key, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null && g.keyTyped(c, key)) ci.cancel();
  }

  @Inject(method = "updateScreen", at = @At("TAIL"), require = 0)
  private void cbui$tick(CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null) g.update();
  }

  @Inject(method = "onGuiClosed", at = @At("TAIL"), require = 0)
  private void cbui$closed(CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null) g.closed();
  }

  @Inject(method = "confirmClicked", at = @At("HEAD"), require = 0)
  private void cbui$beforeConfirm(boolean result, int id, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    cbui$adding = addingServer;
    if (g != null) {
      try {
        g.beforeConfirm(addingServer, editingServer, deletingServer, result);
      } catch (Throwable error) {
        Cbui.reportOnce("server categories (dialog)", error);
      }
    }
  }

  @Inject(method = "confirmClicked", at = @At("TAIL"), require = 0)
  private void cbui$afterConfirm(boolean result, int id, CallbackInfo ci) {
    ServerGrid g = cbui$grid();
    if (g != null) {
      try {
        g.afterConfirm(cbui$adding && result);
      } catch (Throwable error) {
        Cbui.reportOnce("server categories (dialog)", error);
      }
    }
  }
}
