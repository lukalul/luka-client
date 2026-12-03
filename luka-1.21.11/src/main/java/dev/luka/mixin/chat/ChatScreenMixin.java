package dev.luka.mixin.chat;

import dev.luka.Luka;
import dev.luka.module.chat.ChatLines;
import dev.luka.module.chat.ChatModule;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Chat: Ctrl + left click on a message copies it. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$copy(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT || !event.hasControlDown() || !ChatModule.copyOn()) return;
            Minecraft mc = Minecraft.getInstance();
            String text = ((ChatLines) mc.gui.getChat()).luka$messageAt(event.x(), event.y());
            if (text == null || text.isEmpty()) return;
            mc.keyboardHandler.setClipboard(text);
            mc.gui.setOverlayMessage(Component.literal("Message copied").withStyle(ChatFormatting.GRAY), false);
            cir.setReturnValue(true);
        } catch (Throwable t) {
            Luka.report("chat copy", t);
        }
    }
}
