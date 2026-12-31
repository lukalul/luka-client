package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.gui.GuiSlot;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's scrolling lists in luka's look ({@link GameSkin}): a see-through panel instead of dirt. drawScreen fills six
 * boxes itself: the dirt (1), the shadows at the edges (2, 3), and the scroll bar's track, handle and handle light (4-6).
 */
@Mixin(GuiSlot.class)
public abstract class SkinListMixin implements dev.cbui.gui.onyx.ShowOption.Rows {
  @Shadow protected int width;
  @Shadow private int height;
  @Shadow protected int top;
  @Shadow protected int bottom;
  @Shadow protected int right;
  @Shadow protected int left;
  @Shadow @Final protected int slotHeight;
  @Shadow protected int headerPadding;
  @Shadow private float amountScrolled;

  @Shadow protected int getContentHeight() { return 0; }
  @Shadow protected int getScrollBarX() { return 0; }
  @Shadow public int getListWidth() { return 0; }
  @Shadow protected abstract boolean isSelected(int index);
  @Shadow public int m_40548658() { return 0; }
  @Shadow protected void drawSelectionBox(int x, int y, int mouseX, int mouseY) { }

  @Unique private boolean cbui$skin;
  @Unique private int cbui$box;
  @Unique private boolean cbui$down;
  @Unique private int cbui$row;

  @Override
  public void cbui$to(int index) {
    this.amountScrolled = Math.max(0, index * this.slotHeight - (this.bottom - this.top) / 3);
  }

  @Override
  public int[] cbui$row(int index) {
    int w = this.getListWidth(), y = this.top + 4 - (int) this.amountScrolled + this.headerPadding + index * this.slotHeight;
    if (y < this.top || y + this.slotHeight > this.bottom) return null;
    return new int[] {this.left + (this.width - w) / 2, y - 2, w, this.slotHeight};
  }

  /** A press on the bar beside its handle brings the handle to the pointer; the game itself only drags from where the press was. */
  @Unique
  private void cbui$jump(int mouseX, int mouseY) {
    int x = this.getScrollBarX(), view = this.bottom - this.top, most = this.m_40548658();
    if (most <= 0 || mouseX < x || mouseX > x + 6 || mouseY < this.top || mouseY > this.bottom) return;
    int length = Math.max(32, Math.min(view - 8, view * view / Math.max(1, this.getContentHeight())));
    if (view <= length) return;
    int y = Math.max(this.top, (int) this.amountScrolled * (view - length) / most + this.top);
    if (mouseY >= y && mouseY < y + length) return;
    this.amountScrolled = Math.max(0, Math.min(most, (mouseY - length / 2f - this.top) * most / (view - length)));
  }

  @Inject(method = "drawScreen", at = @At("HEAD"), require = 0)
  private void cbui$begin(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    this.cbui$skin = GameSkin.on();
    this.cbui$box = 0;
    boolean down = org.lwjgl.input.Mouse.isButtonDown(0);
    if (down && !this.cbui$down) cbui$jump(mouseX, mouseY);
    this.cbui$down = down;
  }

  @Redirect(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()I"), require = 0)
  private int cbui$boxes(Tessellator tessellator) {
    if (!this.cbui$skin) {
      return tessellator.draw();
    }
    GL11.glColorMask(false, false, false, false); // the box is started already: drawn unseen
    int drawn = tessellator.draw();
    GL11.glColorMask(true, true, true, true);
    int box = ++this.cbui$box;
    if (box == 1) {
      GameSkin.list(this.left, this.top, this.right, this.bottom, this.width, this.height);
    } else if (box == 4) {
      int view = this.bottom - this.top;
      int length = Math.max(32, Math.min(view - 8, view * view / Math.max(1, this.getContentHeight())));
      int y = Math.max(this.top, (int) this.amountScrolled * (view - length) / Math.max(1, this.m_40548658()) + this.top);
      GameSkin.scrollBar(this.getScrollBarX(), this.top, this.bottom, y, length);
    }
    return drawn;
  }

  @Redirect(method = "drawScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiSlot;drawSelectionBox(IIII)V"), require = 0)
  private void cbui$rows(GuiSlot list, int x, int y, int mouseX, int mouseY) {
    if (!this.cbui$skin) {
      this.drawSelectionBox(x, y, mouseX, mouseY);
      return;
    }
    GameSkin.clip(this.top, this.bottom);
    try {
      this.drawSelectionBox(x, y, mouseX, mouseY);
    } finally {
      GameSkin.unclip();
    }
  }

  @Redirect(method = "drawSelectionBox", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiSlot;isSelected(I)Z"), require = 0)
  private boolean cbui$which(GuiSlot list, int index) {
    this.cbui$row = index;
    return this.isSelected(index);
  }

  /** The frame around the chosen row. */
  @Redirect(method = "drawSelectionBox", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()I"), require = 0)
  private int cbui$chosen(Tessellator tessellator, int x, int y, int mouseX, int mouseY) {
    if (!this.cbui$skin) return tessellator.draw();
    GL11.glColorMask(false, false, false, false);
    int drawn = tessellator.draw();
    GL11.glColorMask(true, true, true, true);
    int w = this.getListWidth(), left = this.left + (this.width - w) / 2;
    GameSkin.chosen(left, y + this.cbui$row * this.slotHeight + this.headerPadding - 2, w, this.slotHeight);
    return drawn;
  }

  @Inject(method = "overlayBackground", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$noDirt(CallbackInfo ci) {
    if (this.cbui$skin) ci.cancel();
  }
}
