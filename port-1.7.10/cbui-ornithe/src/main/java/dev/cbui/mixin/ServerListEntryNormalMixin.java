package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import dev.cbui.social.ServerFriends;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ServerListEntryNormal;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A saved server in the multiplayer list: marks the servers luka friends are on right now, and keeps the player count
 * or version text (drawn right-aligned on the name's line) from running over the server's name, which happened with
 * long version texts ("WE support: 1.20-1.21") and in luka's narrower grid tiles: it is shortened with "..." instead.
 */
@Mixin(ServerListEntryNormal.class)
public abstract class ServerListEntryNormalMixin {
  @Shadow @Final private ServerData f_95334384;
  @Unique private int cbui$x;
  @Unique private boolean cbui$font;

  @Inject(method = "drawEntry", at = @At("HEAD"), require = 0)
  private void cbui$where(int slotIndex, int x, int y, int listWidth, int slotHeight, Tessellator tessellator, int mouseX, int mouseY, boolean isSelected, CallbackInfo ci) {
    cbui$x = x;
  }

  /** The message of the day keeps the game's font: servers centre it with spaces measured in that font. */
  @Inject(method = "drawEntry", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;listFormattedStringToWidth(Ljava/lang/String;I)Ljava/util/List;"), require = 0)
  private void cbui$motdBegins(CallbackInfo ci) {
    cbui$font = GameSkin.font;
    GameSkin.font = false;
  }

  @Inject(method = "drawEntry", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;getStringWidth(Ljava/lang/String;)I", ordinal = 0), require = 0)
  private void cbui$motdEnds(CallbackInfo ci) {
    if (cbui$font) GameSkin.font = true;
    cbui$font = false;
  }

  @Redirect(method = "drawEntry", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I", ordinal = 2), require = 0)
  private int cbui$count(FontRenderer font, String text, int x, int y, int color) {
    try {
      int right = x + font.getStringWidth(text);
      int nameEnd = cbui$x + 35 + font.getStringWidth(f_95334384.serverName == null ? "" : f_95334384.serverName) + 6;
      if (x < nameEnd) {
        int room = right - nameEnd - font.getStringWidth("...");
        if (room < 6) return 0;
        // trimmed from the left: the end ("1.20-1.21") says the most; a leading colour code is kept
        String colour = text.length() >= 2 && text.charAt(0) == '§' ? text.substring(0, 2) : "";
        text = colour + "..." + font.trimStringToWidth(text.substring(colour.length()), room, true);
        x = right - font.getStringWidth(text);
      }
    } catch (Throwable ignored) {
      // draw it as vanilla does
    }
    return font.drawString(text, x, y, color);
  }

  @Inject(method = "drawEntry", at = @At("TAIL"), require = 0)
  private void cbui$friendsHere(int slotIndex, int x, int y, int listWidth, int slotHeight, Tessellator tessellator, int mouseX, int mouseY, boolean isSelected, CallbackInfo ci) {
    ServerFriends.draw(this.f_95334384, x, y);
  }
}
