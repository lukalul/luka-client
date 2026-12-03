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

  /** Header, names, footer and scores: drawn without the drop shadow when the Text shadow row is off. */
  @WrapOperation(
      method = {"renderPlayerlist", "drawScoreboardValues"},
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawStringWithShadow(Ljava/lang/String;FFI)I"),
      require = 0)
  private int cbui$shadow(FontRenderer font, String text, float x, float y, int color, Operation<Integer> original) {
    if (TabListModule.shadow()) return original.call(font, text, x, y, color);
    return font.drawString(text, x, y, color, false);
  }
}
