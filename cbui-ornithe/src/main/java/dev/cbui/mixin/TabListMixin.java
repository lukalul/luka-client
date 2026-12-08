package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.tablist.TabListModule;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.network.NetworkPlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Tab List options. Each hook only hands a value to {@link TabListModule}, which decides. */
@Mixin(GuiPlayerTabOverlay.class)
public abstract class TabListMixin {
  /** Start of the list: the players are sorted once per frame. */
  @ModifyArg(
      method = "renderPlayerlist",
      at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Ordering;sortedCopy(Ljava/lang/Iterable;)Ljava/util/List;"),
      index = 0,
      require = 0)
  private Iterable<?> cbui$begin(Iterable<?> players) {
    TabListModule.begin();
    return players;
  }

  /** The first loop measures every name in row order: note which player each row will be. */
  @ModifyArg(
      method = "renderPlayerlist",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiPlayerTabOverlay;getPlayerName(Lnet/minecraft/client/network/NetworkPlayerInfo;)Ljava/lang/String;", ordinal = 0),
      index = 0,
      require = 0)
  private NetworkPlayerInfo cbui$record(NetworkPlayerInfo info) {
    TabListModule.record(info);
    return info;
  }

  /** 13 = the ping bars plus their gap in each column's width. */
  @ModifyConstant(method = "renderPlayerlist", constant = @Constant(intValue = 13), require = 0)
  private int cbui$pingColumn(int width) {
    return TabListModule.pingColumn(width);
  }

  /**
   * Room for the ping bars: vanilla keeps the list within the screen width minus 50 and squeezes
   * the columns when the names are wider, so long names ("[Member] name", a large GUI scale) ran under the ping bars.
   * Instead the columns keep their full width and the whole list is drawn smaller to fit. The second Math.min argument is
   * that limit (the first Math.min, the 80-player cut, never equals it).
   */
  @org.spongepowered.asm.mixin.Unique private int cbui$listWidth;
  @org.spongepowered.asm.mixin.Unique private boolean cbui$fitPushed;

  @org.spongepowered.asm.mixin.injection.Inject(method = "renderPlayerlist", at = @At("HEAD"), require = 0)
  private void cbui$fitStart(int width, net.minecraft.scoreboard.Scoreboard scoreboard, net.minecraft.scoreboard.ScoreObjective objective,
      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    cbui$listWidth = width;
  }

  @ModifyArg(method = "renderPlayerlist", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"), index = 1, require = 0)
  private int cbui$fitWidth(int natural, int limit) {
    int width = cbui$listWidth;
    if (limit != width - 50 || natural <= limit || limit <= 0 || cbui$fitPushed) return limit;
    if (!TabListModule.fitToScreen()) return limit; // Auto scale off: the game's own column squeeze at full size
    float scale = limit / (float) natural;
    net.minecraft.client.renderer.GlStateManager.pushMatrix();
    net.minecraft.client.renderer.GlStateManager.translate(width / 2f, 10f, 0f);
    net.minecraft.client.renderer.GlStateManager.scale(scale, scale, 1f);
    net.minecraft.client.renderer.GlStateManager.translate(-width / 2f, -10f, 0f);
    cbui$fitPushed = true;
    return natural;
  }

  @org.spongepowered.asm.mixin.injection.Inject(method = "renderPlayerlist", at = @At("RETURN"), require = 0)
  private void cbui$fitDone(int width, net.minecraft.scoreboard.Scoreboard scoreboard, net.minecraft.scoreboard.ScoreObjective objective,
      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    if (!cbui$fitPushed) return;
    cbui$fitPushed = false;
    net.minecraft.client.renderer.GlStateManager.popMatrix();
  }

  @ModifyArg(
      method = "renderPlayerlist",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiPlayerTabOverlay;drawRect(IIIII)V"),
      index = 4,
      require = 0)
  private int cbui$box(int left, int top, int right, int bottom, int color) {
    dev.cbui.hud.TabCache.mark(left, top, right, bottom);
    return TabListModule.box(color);
  }

  /** Through the cached picture at the HUD refresh rate (TabCache); the inner call while painting draws for real. */
  @org.spongepowered.asm.mixin.injection.Inject(method = "renderPlayerlist", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$cached(int width, net.minecraft.scoreboard.Scoreboard scoreboard, net.minecraft.scoreboard.ScoreObjective objective,
      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    if (!dev.cbui.hud.TabCache.active()) return;
    final GuiPlayerTabOverlay self = (GuiPlayerTabOverlay) (Object) this;
    dev.cbui.hud.TabCache.draw(() -> self.renderPlayerlist(width, scoreboard, objective));
    ci.cancel();
  }

  @ModifyArg(
      method = "drawPing",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiPlayerTabOverlay;drawTexturedModalRect(IIIIII)V"),
      index = 4,
      require = 0)
  private int cbui$ping(int x, int y, int u, int v, int width, int height) {
    return TabListModule.ping(x, y, width);
  }

  /**
   * The luka logo in the tab list: a luka player's name gets a small gap in front (measured with the
   * name, so the columns make room), and the logo in their rank colour is drawn in it, as on their name tag. Follows Luka
   * Online's icon switch. The names given a gap this frame, to the colour of their logo.
   */
  @org.spongepowered.asm.mixin.Unique private static final String CBUI_ICON_GAP = "   ";
  @org.spongepowered.asm.mixin.Unique private static final java.util.Map<String, Integer> CBUI_ICONS = new java.util.HashMap<>();

  // Only the tab list's own drawing sees the gap (Loam's overlay broke otherwise): it used to be added
  // at getPlayerName's return, so every other mod that asks the tab list for a name (Loam's Bedwars stats overlay does)
  // got a luka player's name with three spaces in front, your own included.
  @WrapOperation(
      method = "renderPlayerlist",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiPlayerTabOverlay;getPlayerName(Lnet/minecraft/client/network/NetworkPlayerInfo;)Ljava/lang/String;"),
      require = 0)
  private String cbui$lukaGap(GuiPlayerTabOverlay self, NetworkPlayerInfo info, Operation<String> original) {
    String name = original.call(self, info);
    try {
      if (info == null || info.getGameProfile() == null || name == null) return name;
      int rgb = dev.cbui.social.RankIcon.colorFor(info.getGameProfile().getId());
      if (rgb < 0) return name;
      String padded = CBUI_ICON_GAP + name;
      if (CBUI_ICONS.size() > 512) CBUI_ICONS.clear();
      CBUI_ICONS.put(padded, rgb);
      return padded;
    } catch (Throwable ignored) {
      return name; // the plain name
    }
  }

  /** Header, names, footer and scores: drawn without the drop shadow when the Text shadow row is off. */
  @WrapOperation(
      method = {"renderPlayerlist", "drawScoreboardValues"},
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawStringWithShadow(Ljava/lang/String;FFI)I"),
      require = 0)
  private int cbui$shadow(FontRenderer font, String text, float x, float y, int color, Operation<Integer> original) {
    Integer logo = text == null ? null : CBUI_ICONS.get(text);
    if (logo != null) { // a luka player's name: the logo in the gap in front of it
      try {
        dev.cbui.social.RankIcon.blit(x + 1, y, 8, logo, 1f);
      } catch (Throwable ignored) {
        // the name still draws
      }
    }
    if (TabListModule.shadow()) return original.call(font, text, x, y, color);
    return font.drawString(text, x, y, color, false);
  }
}
