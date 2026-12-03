package dev.luka.mixin.chat;

import dev.luka.module.chat.TabListModule;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tab List. In render vanilla fills, in order: the header backdrop (0), the list backdrop (1), one row box per
 * slot (2, inside the slot loop) and the footer backdrop (3); 13 is the room kept for the ping bars. Text (header, footer,
 * names, scores) is drawn with or without its shadow by the module's Text shadow.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Shadow private List<PlayerInfo> getPlayerInfos() { return List.of(); }

    private static final String RENDER = "render";
    private static final String FILL = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V";

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;getPlayerInfos()Ljava/util/List;"), require = 0)
    private List<PlayerInfo> luka$players(PlayerTabOverlay self) {
        List<PlayerInfo> players = getPlayerInfos();
        TabListModule.begin(players);
        return players;
    }

    @ModifyConstant(method = RENDER, constant = @Constant(intValue = 13), require = 0)
    private int luka$pingColumn(int vanilla) {
        return TabListModule.pingColumn(vanilla);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = FILL, ordinal = 0), index = 4, require = 0)
    private int luka$header(int color) {
        return TabListModule.backdrop(color);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = FILL, ordinal = 1), index = 4, require = 0)
    private int luka$list(int color) {
        return TabListModule.backdrop(color);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = FILL, ordinal = 2), index = 4, require = 0)
    private int luka$row(int color) {
        return TabListModule.rowBox(color);
    }

    @ModifyArg(method = RENDER, at = @At(value = "INVOKE", target = FILL, ordinal = 3), index = 4, require = 0)
    private int luka$footer(int color) {
        return TabListModule.backdrop(color);
    }

    // ---- the text's drop shadow: vanilla draws every line with GuiGraphics' shadowed drawString (no shadow argument) ----

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)V"),
            require = 0)
    private void luka$lineText(GuiGraphics g, Font font, FormattedCharSequence text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, TabListModule.textShadow());
    }

    @Redirect(method = {RENDER, "renderTablistScore", "renderTablistHearts"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"),
            require = 0)
    private void luka$nameText(GuiGraphics g, Font font, Component text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, TabListModule.textShadow());
    }

    @Inject(method = "renderPingIcon", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$ping(GuiGraphics g, int width, int x, int y, PlayerInfo info, CallbackInfo ci) {
        if (TabListModule.ping(g, width, x, y, info)) ci.cancel();
    }
}
