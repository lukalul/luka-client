package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;

/**
 * "Paper Doll": your own character on the HUD, moving as you do. The picture is turned, not the player, so the head,
 * cape, wings and emotes move on it exactly as others see them.
 */
public final class PaperDollModule extends AbstractHudModule implements dev.cbui.hud.SearchWords {
  private static final int TALL = 30;
  private static final long LINGER = 1500;

  private final Setting.Choice when = grouped("Doll", add(Setting.tip(new Setting.Choice("Show", "Always", "Always", "While doing something"),
      "While doing something: sneaking, sprinting, flying, riding, an emote")));
  private final Setting.Choice side = grouped("Doll", add(new Setting.Choice("Facing", "Right", "Right", "Left", "Front", "Back")));
  private final Setting.Toggle thirdPerson = grouped("Doll", add(new Setting.Toggle("Hide in third person", true, "You see yourself there anyway")));
  private long busyAt;

  public PaperDollModule() {
    super("Paper Doll", false, Anchor.TOP_LEFT, 95, 22, 34, 62);
    background.setDefault(false);
  }

  public String searchWords() { return "character player model skin doll figure bedrock"; }

  @Override public void tick() {
    EntityPlayer me = mc.thePlayer;
    if (me != null && (me.isSneaking() || me.isSprinting() || me.capabilities.isFlying || me.isRiding() || me.isSwingInProgress
        || dev.cbui.feature.emotes.Emotes.active(me))) busyAt = System.currentTimeMillis();
  }

  @Override protected boolean nothingToShow() {
    return mc.thePlayer == null || mc.thePlayer.isPlayerSleeping() || thirdPerson.get() && mc.gameSettings.thirdPersonView != 0
        || !"Always".equals(when.get()) && System.currentTimeMillis() - busyAt > LINGER;
  }

  private float angle() {
    String s = side.get();
    return "Right".equals(s) ? 28 : "Left".equals(s) ? -28 : "Back".equals(s) ? 180 : 0;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    EntityPlayer me = mc.thePlayer;
    if (me == null) return;
    float turn = me.renderYawOffset - me.prevRenderYawOffset;
    while (turn < -180) turn += 360;
    while (turn >= 180) turn -= 360;
    float body = me.prevRenderYawOffset + turn * partialTicks;
    dev.cbui.feature.labels.LabelsModule labels = dev.cbui.feature.labels.LabelsModule.instance();
    if (labels != null) labels.modelStart();
    RenderManager rm = mc.getRenderManager();
    boolean boxes = rm.isDebugBoundingBox();
    float yaw = rm.playerViewY;
    GlStateManager.enableDepth();
    GlStateManager.depthMask(true);
    GlStateManager.enableAlpha();
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableColorMaterial();
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(contentWidth() / 2f, contentHeight() - 3, 50);
      GlStateManager.scale(-TALL, TALL, TALL);
      GlStateManager.rotate(180, 0, 0, 1);
      GlStateManager.rotate(135, 0, 1, 0);
      RenderHelper.enableStandardItemLighting();
      GlStateManager.rotate(-135, 0, 1, 0);
      GlStateManager.rotate(6, 1, 0, 0);
      GlStateManager.rotate(body + angle(), 0, 1, 0);
      rm.setPlayerViewY(180);
      rm.setDebugBoundingBox(false);
      rm.setRenderShadow(false);
      rm.renderEntityWithPosYaw(me, 0, 0, 0, 0, partialTicks);
    } finally {
      rm.setRenderShadow(true);
      rm.setDebugBoundingBox(boxes);
      rm.setPlayerViewY(yaw);
      GlStateManager.popMatrix();
      RenderHelper.disableStandardItemLighting();
      GlStateManager.disableRescaleNormal();
      GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
      GlStateManager.disableTexture2D();
      GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
      GlStateManager.enableTexture2D();
      GlStateManager.disableDepth();
      GlStateManager.enableBlend();
      if (labels != null) labels.modelEnd();
    }
  }
}
