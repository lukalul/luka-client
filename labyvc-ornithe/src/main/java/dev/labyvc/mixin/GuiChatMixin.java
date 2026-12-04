package dev.labyvc.mixin;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.command.LabyVcCommand;
import dev.labyvc.gui.VoiceChatHud;
import dev.labyvc.luka.LukaBridge;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiChat.class)
public abstract class GuiChatMixin extends GuiScreen {
    @Shadow protected GuiTextField inputField;
    @Shadow private boolean waitingOnAutocomplete;

    @Shadow public abstract void onAutocompleteResponse(String[] completions);

    @Unique private boolean labyvc$dragging;
    @Unique private int labyvc$dragOffX;
    @Unique private int labyvc$dragOffY;

    @Inject(method = "sendAutocompleteRequest", at = @At("HEAD"), cancellable = true, require = 0)
    private void labyvc$tabComplete(String leftOfCursor, String fullText, CallbackInfo ci) {
        if (leftOfCursor == null) return;
        String lower = leftOfCursor.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("/labyvc")) return;
        List<String> matches = LabyVcCommand.tabComplete(leftOfCursor);
        waitingOnAutocomplete = true;
        onAutocompleteResponse(matches.toArray(new String[0]));
        ci.cancel();
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
    private void labyvc$dragStart(int mouseX, int mouseY, int button, CallbackInfo ci) {
        if (button != 0 || LukaBridge.isPresent()) return;
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled() || !mod.settings.hudEnabled) return;
        int[] b = VoiceChatHud.computeBounds(Minecraft.getMinecraft(), false);
        if (mouseX >= b[0] && mouseX <= b[0] + b[2] && mouseY >= b[1] && mouseY <= b[1] + b[3]) {
            labyvc$dragging = true;
            labyvc$dragOffX = mouseX - b[0];
            labyvc$dragOffY = mouseY - b[1];
            ci.cancel();
        }
    }

    @Inject(method = "drawScreen", at = @At("RETURN"), require = 0)
    private void labyvc$dragUpdate(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (!labyvc$dragging) return;
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !Mouse.isButtonDown(0)) {
            labyvc$dragging = false;
            if (mod != null) mod.settings.save();
            return;
        }
        int[] b = VoiceChatHud.computeBounds(Minecraft.getMinecraft(), false);
        mod.settings.hudX = Math.max(0, Math.min(width - b[2], mouseX - labyvc$dragOffX));
        mod.settings.hudY = Math.max(0, Math.min(height - b[3], mouseY - labyvc$dragOffY));
    }

    @Inject(method = "onGuiClosed", at = @At("HEAD"), require = 0)
    private void labyvc$dragEnd(CallbackInfo ci) {
        if (labyvc$dragging) {
            labyvc$dragging = false;
            if (VoiceChatModule.INSTANCE != null) VoiceChatModule.INSTANCE.settings.save();
        }
    }
}
