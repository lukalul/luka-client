package dev.luka.mixin.chat;

import dev.luka.Luka;
import dev.luka.module.chat.ChatLines;
import dev.luka.module.chat.ChatModule;
import dev.luka.module.chat.ScreenshotModule;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat, Screenshot Message Enhancer: hide chat, the chat box (background, rounding, padding, border), longer history, stacking, mentions, timestamps, ctrl+click copy. */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin implements ChatLines {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private List<GuiMessage> allMessages;
    @Shadow @Final private List<GuiMessage.Line> trimmedMessages;
    @Shadow private int chatScrollbarPos;

    @Shadow private double getScale() { return 1; }
    @Shadow private int getWidth() { return 320; }
    @Shadow private int getLineHeight() { return 9; }
    @Shadow public abstract int getLinesPerPage();

    @Unique private Component luka$lastRaw;
    @Unique private int luka$count;
    @Unique private GuiMessage luka$lastMessage;
    @Unique private GuiMessage luka$firstBefore;

    // ---- switched off: no chat at all ----

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hide(CallbackInfo ci) {
        if (ChatModule.hidden()) ci.cancel();
    }

    // ---- the chat lines' text shadow (drawn by the shared text collector; see ChatTextShadowMixin) ----

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("HEAD"), require = 0)
    private void luka$chatBegin(CallbackInfo ci) {
        ChatModule.drawing = true;
        dev.luka.gui.ChatTextCache.begin();
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("RETURN"), require = 0)
    private void luka$chatEnd(CallbackInfo ci) {
        ChatModule.drawing = false;
    }

    @Inject(method = "captureClickableText", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hideClicks(CallbackInfo ci) {
        if (ChatModule.hidden()) ci.cancel();
    }

    // ---- the chat box (luka V2: Background, its colour, corner radius, padding, border; ChatModule decides) ----
    // 1.21.11 draws chat in two passes over the shown lines: every line's box first (forEachLine #0), then the text.

    private static final String ACCESS_RENDER = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V";
    private static final String FOR_EACH_LINE = "Lnet/minecraft/client/gui/components/ChatComponent;forEachLine(Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;)I";

    @Inject(method = ACCESS_RENDER, at = @At("HEAD"), require = 0)
    private void luka$boxBegin(ChatComponent.ChatGraphicsAccess out, int a, int b, boolean c, CallbackInfo ci) {
        ChatModule.boxBegin();
    }

    @Redirect(method = "method_75802", // 1.21.11 per-line box lambda (26.3: lambda$render$1)
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;fill(IIIII)V"),
            require = 0)
    private static void luka$lineBackground(ChatComponent.ChatGraphicsAccess out, int x1, int y1, int x2, int y2, int color) {
        int c = color;
        try {
            c = ChatModule.lineBox(x1, y1, x2, y2, color);
        } catch (Throwable t) {
            Luka.report("chat box", t);
        }
        if (c != 0) out.fill(x1, y1, x2, y2, c);
    }

    /** After the line boxes, before the text: the one rounded / padded / bordered box around them (when asked for). */
    @Inject(method = ACCESS_RENDER, at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private void luka$boxEnd(ChatComponent.ChatGraphicsAccess out, int a, int b, boolean c, CallbackInfo ci) {
        try {
            ChatModule.boxEnd(out);
        } catch (Throwable t) {
            Luka.report("chat box", t);
        }
    }

    // ---- long history ----

    @ModifyConstant(method = {"addMessageToDisplayQueue", "addMessageToQueue"}, constant = @Constant(intValue = 100), require = 0)
    private int luka$history(int vanilla) {
        return ChatModule.history(vanilla);
    }

    // ---- new messages: screenshot line, stacking, mentions, timestamps ----

    @ModifyVariable(method = "addMessage", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private Component luka$message(Component message) {
        luka$firstBefore = allMessages.isEmpty() ? null : allMessages.get(0);
        try {
            message = ScreenshotModule.replace(message);
            ChatModule chat = ChatModule.active();
            if (chat == null) return message;
            if (chat.stack.on()) message = luka$stack(message);
            return chat.decorate(message);
        } catch (Throwable t) {
            Luka.report("chat message", t);
            return message;
        }
    }

    @Unique
    private Component luka$stack(Component message) {
        GuiMessage previous = luka$lastMessage;
        if (luka$lastRaw != null && previous != null && message.equals(luka$lastRaw)
                && !allMessages.isEmpty() && allMessages.get(0) == previous) {
            luka$count++;
            allMessages.remove(0);
            // 1.21.11 lines do not point at their message: the newest message is the lines in front, its first one
            // (inserted last) marked endOfEntry
            if (!trimmedMessages.isEmpty()) {
                trimmedMessages.remove(0);
                while (!trimmedMessages.isEmpty() && !trimmedMessages.get(0).endOfEntry()) trimmedMessages.remove(0);
            }
            luka$firstBefore = allMessages.isEmpty() ? null : allMessages.get(0);
            return ChatModule.stacked(message, luka$count);
        }
        luka$lastRaw = message;
        luka$count = 1;
        return message;
    }

    @Unique private GuiMessage.Line luka$newestLine;
    @Unique private boolean luka$clipping;

    @Inject(method = "addMessage", at = @At("HEAD"), require = 0)
    private void luka$beforeAdd(CallbackInfo ci) {
        luka$newestLine = trimmedMessages.isEmpty() ? null : trimmedMessages.get(0);
    }

    @Inject(method = "addMessage", at = @At("TAIL"), require = 0)
    private void luka$slideNew(CallbackInfo ci) {
        try {
            if (chatScrollbarPos != 0) return;
            int added = 0;
            while (added < trimmedMessages.size() && trimmedMessages.get(added) != luka$newestLine) added++;
            ChatModule.linesAdded(added, getLineHeight());
        } catch (Throwable t) {
            dev.luka.Luka.report("smooth chat", t);
        }
    }

    /** Lines below their place are clipped above the hotbar while they slide in (1.8.9 clips 28 GUI pixels from the bottom). */
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("HEAD"), require = 0)
    private void luka$slideClip(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.gui.Font font, int a, int b, int c,
            boolean focused, boolean d, CallbackInfo ci) {
        luka$clipping = chatScrollbarPos == 0 && ChatModule.slideLeft() > 0f;
        if (luka$clipping) g.enableScissor(0, 0, g.guiWidth(), Math.max(0, g.guiHeight() - 28));
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("RETURN"), require = 0)
    private void luka$slideUnclip(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.gui.Font font, int a, int b, int c,
            boolean focused, boolean d, CallbackInfo ci) {
        if (luka$clipping) g.disableScissor();
        luka$clipping = false;
    }

    /** The chat's pose (scale, then 4 pixels in): the lines are moved down by what is left of the slide. */
    @Inject(method = "method_75801", at = @At("TAIL"), require = 0) // 1.21.11 pose lambda (26.3: lambda$render$0)
    private static void luka$slidePose(float scale, org.joml.Matrix3x2f pose, CallbackInfo ci) {
        float left = ChatModule.slideLeft();
        if (left > 0f) pose.translate(0f, left);
    }

    @Inject(method = "addMessage", at = @At("TAIL"), require = 0)
    private void luka$added(CallbackInfo ci) {
        GuiMessage first = allMessages.isEmpty() ? null : allMessages.get(0);
        luka$lastMessage = first != luka$firstBefore ? first : null;
    }

    @Inject(method = "clearMessages", at = @At("HEAD"), require = 0)
    private void luka$cleared(CallbackInfo ci) {
        luka$lastRaw = null;
        luka$lastMessage = null;
        luka$count = 0;
    }

    // ---- message under the mouse (ctrl+click copy) ----

    @Override
    public String luka$messageAt(double x, double y) {
        if (trimmedMessages.isEmpty()) return null;
        double scale = getScale();
        if (scale <= 0) return null;
        int lineHeight = Math.max(1, getLineHeight());
        int bottom = Mth.floor((minecraft.getWindow().getGuiScaledHeight() - 40) / (float) scale);
        double cx = x / scale - 4, cy = y / scale;
        int width = Mth.ceil(getWidth() / (float) scale);
        if (cx < -4 || cx > width + 8 || cy > bottom) return null;
        int index = (int) Math.floor((bottom - cy) / lineHeight);
        int visible = Math.min(trimmedMessages.size() - chatScrollbarPos, getLinesPerPage());
        if (index < 0 || index >= visible) return null;
        int at = index + chatScrollbarPos;
        if (at < 0 || at >= trimmedMessages.size()) return null;
        // the message a line belongs to: one message per endOfEntry line from the newest down to this one
        int message = -1;
        for (int i = 0; i <= at; i++) if (trimmedMessages.get(i).endOfEntry()) message++;
        if (message < 0 || message >= allMessages.size()) return null;
        return allMessages.get(message).content().getString();
    }
}
