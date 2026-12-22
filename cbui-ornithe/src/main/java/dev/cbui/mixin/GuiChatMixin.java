package dev.cbui.mixin;

import dev.cbui.chat.ChatAccess;
import dev.cbui.feature.chat.ChatModule;
import dev.cbui.feature.ChatBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiNewChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ChatComponentText;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ctrl + left click on a chat message copies its text; the Now Playing box can be used while the chat is open. */
@Mixin(GuiChat.class)
public abstract class GuiChatMixin {
  @Inject(method = "drawScreen", at = @At("TAIL"), require = 0)
  private void cbui$music(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    try {
      ChatBox box = dev.cbui.feature.Features.chatBox;
      if (box != null) box.overChat(mouseX, mouseY);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("music in chat", error);
    }
  }

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$musicClick(int mouseX, int mouseY, int button, CallbackInfo ci) {
    try {
      ChatBox box = dev.cbui.feature.Features.chatBox;
      if (box != null && box.clickInChat(mouseX, mouseY, button)) ci.cancel();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("music in chat", error);
    }
  }

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$copy(int mouseX, int mouseY, int button, CallbackInfo ci) {
    ChatModule module = ChatModule.active();
    if (module == null || !module.copy.get() || button != 0 || !GuiScreen.isCtrlKeyDown()) return;
    try {
      Minecraft mc = Minecraft.getMinecraft();
      GuiNewChat chat = mc.ingameGUI.getChatGUI();
      String text = ((ChatAccess) chat).cbui$messageAt(Mouse.getX(), Mouse.getY());
      if (text == null || text.isEmpty()) return;
      GuiScreen.setClipboardString(text);
      mc.ingameGUI.setRecordPlaying(new ChatComponentText("Copied chat message"), false);
      ci.cancel();
    } catch (Throwable ignored) {
      // fail open: the click behaves like vanilla
    }
  }
}
