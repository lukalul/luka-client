package dev.cbui.cosmetics;

import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import dev.cbui.render.ReplayClock;
import dev.cbui.social.CapeArt;
import dev.cbui.social.LukaNet;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Hats: a retained shape on the head bone, so it follows every turn, nod, sneak and emote of the head. */
public final class HatLayer {
  /** How far a helmet stands off the head, in pixels, and how much it pushes a hat outwards. */
  private static final float HELMET = 1.1f, HELMET_SCALE = 1.2f;

  private static final Map<String, Asset> library = new HashMap<String, Asset>();

  private HatLayer() {}

  /** One design: its picture on the way in, then a list of its plain boxes and one of its glowing boxes. */
  private static final class Asset implements HatModel.Quads {
    volatile BufferedImage image;
    volatile long retry;
    int tries, shape, glow, size;
    boolean ready, lit;
    ResourceLocation texture;

    void load(final LukaNet.CapeRef ref) {
      retry = Long.MAX_VALUE;
      tries++;
      Thread loader = new Thread(new Runnable() {
        @Override public void run() {
          try {
            image = CapeArt.sheet(ref);
          } catch (IOException failure) {
            retry = System.currentTimeMillis() + 120_000L;
          }
        }
      }, "luka-hat-art");
      loader.setDaemon(true);
      loader.start();
    }

    void build(HatModel m, BufferedImage sheet) {
      size = sheet.getWidth();
      texture = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("luka_hat", new DynamicTexture(sheet));
      shape = list(m, false);
      glow = list(m, true);
      ready = true;
    }

    private int list(HatModel m, boolean glowing) {
      boolean any = false;
      for (HatModel.Box b : m.boxes) any |= b.glow == glowing;
      if (!any) return 0;
      lit = glowing;
      int id = GL11.glGenLists(1);
      if (id == 0) throw new IllegalStateException("Hat list unavailable");
      GL11.glNewList(id, GL11.GL_COMPILE);
      GL11.glBegin(GL11.GL_QUADS);
      for (HatModel.Box b : m.boxes) if (b.glow == glowing) m.faces(b, m.unit, this);
      GL11.glEnd();
      GL11.glEndList();
      return id;
    }

    @Override public void quad(float[] c, float nx, float ny, float nz, int u, int v, int w, int h) {
      if (lit) GL11.glNormal3f(0, -1, 0); // light needs no shading: every side as bright as the top
      else GL11.glNormal3f(nx, ny, nz);
      for (int i = 0; i < 4; i++) {
        boolean right = i >= 2, down = i == 1 || i == 2;
        GL11.glTexCoord2f((u + (right ? w - .005f : .005f)) / size, (v + (down ? h - .005f : .005f)) / size);
        GL11.glVertex3f(c[i * 3] / 16, c[i * 3 + 1] / 16, c[i * 3 + 2] / 16);
      }
    }
  }

  private static Asset resolve(LukaNet.CapeRef ref) {
    Asset a = library.get(ref.meshKey);
    if (a == null) {
      if (library.size() >= 64) return null;
      a = new Asset();
      library.put(ref.meshKey, a);
    }
    if (a.ready) return a;
    BufferedImage sheet = a.image;
    if (sheet == null) {
      if (a.tries < 3 && System.currentTimeMillis() >= a.retry) a.load(ref);
      return null;
    }
    a.image = null;
    a.build(ref.hat, sheet);
    return a;
  }

  /** How far the worn hat stands above the head, in blocks (0 when none): previews leave room for it. */
  public static float height(java.util.UUID id) {
    LukaNet.CapeRef ref = id == null ? null : LukaNet.hatFor(id);
    if (ref == null) return 0;
    return ref.hat.top / 16;
  }

  /** Pixels between a head and the bottom of the name above it. */
  private static final float NAME_GAP = 3;

  /** How much higher the name of this entity goes, in blocks, so its hat does not cover it. */
  public static double nameLift(Entity e) {
    if (!(e instanceof AbstractClientPlayer)) return 0;
    LukaNet.CapeRef ref = worn((AbstractClientPlayer) e);
    if (ref == null) return 0;
    boolean helmet = ((AbstractClientPlayer) e).getCurrentArmor(3) != null;
    float above = ref.hat.top * (helmet && ref.hat.tight ? HELMET_SCALE : 1) + (helmet ? HELMET : 0) - NAME_GAP;
    return above <= 0 ? 0 : above / 16 * 0.9375;
  }

  /** The hat to draw on this player, or null: none, switched off, invisible, or a skull or pumpkin on the head. */
  private static LukaNet.CapeRef worn(AbstractClientPlayer e) {
    if (!dev.cbui.Release.COSMETICS || e.isInvisible()) return null;
    LukaOnlineModule online = Features.get(LukaOnlineModule.class);
    if (online == null || !online.enabled() || !online.hats.get()) return null;
    LukaNet.CapeRef ref = LukaNet.hatFor(e.getUniqueID());
    if (ref == null) return null;
    ItemStack helmet = e.getCurrentArmor(3);
    return helmet != null && !(helmet.getItem() instanceof ItemArmor) ? null : ref;
  }

  public static void render(AbstractClientPlayer e, float partial, ModelRenderer head) {
    LukaNet.CapeRef ref = head == null ? null : worn(e);
    if (ref == null) return;
    boolean helmet = e.getCurrentArmor(3) != null;
    int previous = WingLayer.bound;
    try {
      Asset a = resolve(ref);
      if (a == null) return;
      HatModel m = ref.hat;
      Minecraft mc = Minecraft.getMinecraft();
      mc.getTextureManager().bindTexture(a.texture);
      GlStateManager.color(1, 1, 1, 1);
      GlStateManager.pushMatrix();
      try {
        // the game's model drops with the body when sneaking; the head's own offset is in its bone
        if (!CapeLayer.still && e.isSneaking()) GlStateManager.translate(0, 0.2f, 0);
        head.postRender(0.0625f);
        float rise = 0;
        if (m.bob != 0) rise = m.bob * (float) Math.sin(ReplayClock.hudMillis() % 3000L * (Math.PI * 2 / 3000));
        if (helmet) rise -= HELMET;
        if (helmet && m.tight) {
          // about the head's middle: the sides clear the helmet, the seat ends up on its top
          GlStateManager.translate(0, (rise + 8 * (HELMET_SCALE - 1)) / 16, 0);
          GlStateManager.scale(HELMET_SCALE, HELMET_SCALE, HELMET_SCALE);
        } else if (rise != 0) GlStateManager.translate(0, rise / 16, 0);
        if (m.spin != 0) GlStateManager.rotate(ReplayClock.hudMillis() % 360_000L * m.spin / 1000f, 0, 1, 0);
        if (a.shape != 0) GL11.glCallList(a.shape);
        if (a.glow != 0) {
          float u = WingLayer.lightX, v = WingLayer.lightY;
          OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
          try {
            GL11.glCallList(a.glow);
          } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v);
          }
        }
      } finally {
        GlStateManager.popMatrix();
      }
    } finally {
      if (previous != WingLayer.bound) GlStateManager.bindTexture(previous);
      WingLayer.bound = previous;
    }
  }
}
