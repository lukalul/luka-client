package dev.cbui.feature.schematics;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.render.Draw;
import java.lang.reflect.Method;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import org.lwjgl.opengl.GL11;

/** The box of the Schematics mod's build guide: what to place next and how much is done. Without that mod there is none. */
public final class BuildGuideModule extends AbstractHudModule {
  private static final float ICON = 16, GAP = 6, LEAST = 120, ARROW = 16;
  private static Method says;

  static {
    try {
      says = Class.forName("dev.schematics.Schematics").getMethod("says");
    } catch (Throwable leftOut) {
      says = null;
    }
  }

  private Object[] now;

  public BuildGuideModule() {
    super("Build Guide", true, Anchor.TOP_CENTER, 0, 28, LEAST, 26);
  }

  /** On the Schematics screen it is switched on and off; here it is only a box to move. */
  @Override public boolean visible() { return false; }

  @Override public boolean hasHud() { return says != null; }

  @Override public void tick() { read(); }

  private void read() {
    if (says == null) return;
    try {
      now = (Object[]) says.invoke(null);
    } catch (Throwable error) {
      Cbui.reportOnce("build guide box", error);
      now = null;
    }
    fit(now);
  }

  private static Float turn(Object[] s) { return s.length > 5 ? (Float) s[5] : null; }

  private void fit(Object[] s) {
    if (s == null) return;
    float text = Math.max(textWidth((String) s[1]), textWidth((String) s[2]));
    size(Math.max(LEAST, text + (s[0] == null ? 0 : ICON + GAP) + (turn(s) == null ? 0 : ARROW)), lineHeight() * 2 + 7);
  }

  /** Points the way, up for straight ahead. */
  private static void arrow(float x, float y, float degrees) {
    GlStateManager.pushMatrix();
    GlStateManager.translate(x, y, 0);
    GlStateManager.rotate(degrees, 0, 0, 1);
    GlStateManager.disableTexture2D();
    GlStateManager.disableCull();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color(0x5A / 255f, 0xB8 / 255f, 1, 1);
    GL11.glBegin(GL11.GL_TRIANGLES);
    GL11.glVertex2f(0, -6);
    GL11.glVertex2f(-4.6f, 5);
    GL11.glVertex2f(0, 2.4f);
    GL11.glVertex2f(0, -6);
    GL11.glVertex2f(0, 2.4f);
    GL11.glVertex2f(4.6f, 5);
    GL11.glEnd();
    GlStateManager.enableCull();
    GlStateManager.enableTexture2D();
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.popMatrix();
  }

  @Override protected boolean nothingToShow() { return now == null; }

  @Override protected void draw(float partialTicks, boolean editor) {
    Object[] s = now;
    if (s == null) {
      s = new Object[] {new ItemStack(Blocks.stonebrick), "Place Stone Bricks", "Layer 3 of 12  \u00b7  312 blocks left", 0.6f, false};
      fit(s);
    }
    float x = 0, h = contentHeight(), w = contentWidth();
    if (s[0] != null) {
      GlStateManager.pushMatrix();
      RenderHelper.enableGUIStandardItemLighting();
      GlStateManager.enableRescaleNormal();
      mc.getRenderItem().renderItemAndEffectIntoGUI((ItemStack) s[0], 0, 1);
      GlStateManager.disableRescaleNormal();
      RenderHelper.disableStandardItemLighting();
      GlStateManager.disableLighting();
      GlStateManager.disableDepth();
      GlStateManager.enableBlend();
      GlStateManager.popMatrix();
      GlStateManager.color(1, 1, 1, 1);
      x = ICON + GAP;
    }
    text((String) s[1], x, 0, textColor.get());
    text((String) s[2], x, lineHeight() + 2, (Boolean) s[4] ? 0xFFFFB04D : 0xFFB4BAC6);
    if (turn(s) != null) arrow(w - 6, (h - 4) / 2, turn(s));
    float done = Math.max(0, Math.min(1, (Float) s[3]));
    Draw.rect(0, h - 2, w, h, 0x50FFFFFF);
    Draw.rect(0, h - 2, w * done, h, 0xFF4DFF7C);
  }
}
