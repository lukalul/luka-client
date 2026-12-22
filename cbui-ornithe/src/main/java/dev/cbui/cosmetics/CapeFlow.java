package dev.cbui.cosmetics;

import dev.cbui.feature.Features;
import dev.cbui.feature.emotes.Emotes;
import dev.cbui.feature.online.LukaOnlineModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * The flowing cape in the game: feeds {@link CapeMotion} from the player and the pose of the model that was just drawn, and
 * sends the mesh of {@link CapeSheet} through the game's own vertex buffer, which every renderer supports. When something goes
 * wrong the caller draws the stiff cape. Render thread only.
 */
public final class CapeFlow {
  private CapeFlow() {}

  /** From the middle of the torso or a leg to its back, over the outer skin layer; and with leggings, or a chestplate or boots. */
  private static final float BARE = 2.35f, THIN = 2.65f, THICK = 3.15f;
  /** Squared distances (blocks) up to which a cape has every row, and half of them. */
  private static final double NEAR = 7 * 7, MIDDLE = 28 * 28;

  /** After this many errors the stiff cape stays until the restart. */
  private static final int GIVE_UP = 5;
  private static int errors;

  private static final int SLOTS = 1024, TRIES = 4;
  private static final CapeMotion[] motions = new CapeMotion[SLOTS];
  private static int uses;

  private static boolean on() {
    if (errors >= GIVE_UP) return false;
    LukaOnlineModule online = Features.get(LukaOnlineModule.class);
    return online != null && online.flowingCapes();
  }

  /** This player's motion. It does not hold the player, so a left world can be freed; another object with the same id starts anew. */
  private static CapeMotion motion(AbstractClientPlayer player) {
    int id = player.getEntityId(), identity = System.identityHashCode(player), free = -1;
    uses++;
    for (int i = 0; i < TRIES; i++) {
      int slot = id + i * 257 & SLOTS - 1;
      CapeMotion m = motions[slot];
      if (m != null && m.id == id && m.identity == identity) {
        m.stamp = uses;
        return m;
      }
      if (free < 0 || motions[free] != null && (m == null || uses - m.stamp > uses - motions[free].stamp)) free = slot;
    }
    CapeMotion m = motions[free];
    if (m == null) m = motions[free] = new CapeMotion();
    m.reset();
    m.id = id;
    m.identity = identity;
    m.stamp = uses;
    return m;
  }

  /** The game's own cape of this player, flowing. False: not drawn, the game draws it. */
  public static boolean game(AbstractClientPlayer player, float partialTicks, ModelBiped model) {
    if (!player.hasPlayerInfo() || player.isInvisible() || !player.isWearing(EnumPlayerModelParts.CAPE)) return false;
    ResourceLocation texture = player.getLocationCape();
    return texture != null && draw(player, partialTicks, model, texture, true);
  }

  /** Draws the cape with this texture; gameLayout: a 64 x 32 cape sheet instead of the 22 x 17 cape area. False: not drawn. */
  static boolean draw(AbstractClientPlayer player, float partialTicks, ModelBiped model, ResourceLocation texture, boolean gameLayout) {
    if (model == null || !on()) return false;
    try {
      int[] mesh = mesh(player, partialTicks, model, gameLayout);
      Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
      GlStateManager.pushMatrix();
      try {
        if (Emotes.active(player)) Emotes.attach(player);
        else if (model.bipedBody.rotateAngleY != 0) GlStateManager.rotate(model.bipedBody.rotateAngleY * (float) (180 / Math.PI), 0, 1, 0);
        // the game's model drops when sneaking
        if (player.isSneaking()) GlStateManager.translate(0, 0.2F, 0);
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        try {
          submit(mesh);
        } finally {
          GlStateManager.shadeModel(GL11.GL_FLAT);
        }
      } finally {
        GlStateManager.popMatrix();
      }
      return true;
    } catch (Throwable error) {
      errors++;
      dev.cbui.Cbui.reportOnce("flowing cape", error);
      return false;
    }
  }

  private static void submit(int[] mesh) {
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_NORMAL);
    buffer.addVertexData(mesh);
    tessellator.draw();
  }

  private static int[] mesh(AbstractClientPlayer player, float partialTicks, ModelBiped model, boolean gameLayout) {
    boolean emote = Emotes.active(player);
    // the pose the model was drawn with; an emote turns the whole torso, and the cape's space with it
    float lean = emote ? 0 : model.bipedBody.rotateAngleX, turned = emote ? model.bipedBody.rotateAngleX : 0;
    float torso = player.getCurrentArmor(2) != null ? THICK : player.getCurrentArmor(1) != null ? THIN : BARE;
    float leg = player.getCurrentArmor(0) != null ? THICK : player.getCurrentArmor(1) != null ? THIN : BARE;
    CapeSheet.body(lean, emote ? 12 : model.bipedRightLeg.rotationPointY, emote ? 0.1f : model.bipedRightLeg.rotationPointZ,
        model.bipedRightLeg.rotateAngleX - turned, model.bipedLeftLeg.rotateAngleX - turned,
        model.bipedRightArm.rotateAngleX - turned, model.bipedLeftArm.rotateAngleX - turned, torso, leg);
    if (CapeLayer.still) return CapeSheet.idle(dev.cbui.render.ReplayClock.hudMillis() / 1000.0, 0, gameLayout);

    CapeMotion motion = motion(player);
    motion.update(player.ticksExisted, player.prevPosX, player.prevPosY, player.prevPosZ, player.posX, player.posY, player.posZ,
        player.prevRenderYawOffset, player.renderYawOffset, player.isSneaking(), player.isRiding());
    float stride = player.prevLimbSwingAmount + (player.limbSwingAmount - player.prevLimbSwingAmount) * partialTicks;
    if (stride > 1) stride = 1;
    if (emote || player.isRiding()) stride = 0;
    // the leg angle's own phase, so the bounce falls on the steps
    float step = (player.limbSwing - player.limbSwingAmount * (1 - partialTicks)) * 0.6662F;
    net.minecraft.entity.Entity eye = Minecraft.getMinecraft().getRenderViewEntity();
    double far = eye == null ? 0 : player.getDistanceSqToEntity(eye);
    return CapeSheet.mesh(motion, partialTicks, step, stride, far < NEAR ? 0 : far < MIDDLE ? 1 : 2, gameLayout);
  }
}
