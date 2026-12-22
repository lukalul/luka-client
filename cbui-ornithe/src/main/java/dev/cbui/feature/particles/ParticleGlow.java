package dev.cbui.feature.particles;

import dev.cbui.Cbui;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

/**
 * Particles card, "Glow": after the normal particles are drawn, the coloured ones on the particle sheet (crits, sharpness
 * stars, potion swirls, redstone, flames, notes...; see GLOWING) are drawn twice more as soft round lights added on top of
 * the picture: a wide halo and a small bright core. Each particle still builds its own quad (so its place, size, fade and tint stay
 * its own); during this pass the texture coordinates are moved onto a round soft spot, and the colour becomes the
 * particle's tint times the average colour of its own sprite (flames glow orange, crits keep their tint). The spot fades
 * to black at its edge and the pass adds colour (one, one), so nothing square shows around a particle on any renderer.
 */
public final class ParticleGlow {
  private static final ResourceLocation PARTICLES = new ResourceLocation("textures/particle/particles.png");
  private static final int SPOT = 64;
  /** True while the glow pass draws; read by the texture, colour and light hooks. */
  static boolean drawing;
  private static float strength = 1f;
  private static boolean fullBright;
  private static int spotTexture = -1;
  /** Average colour of each of the sheet's 16 x 16 cells, 0xRRGGBB lifted to full brightness; null = read again. */
  private static int[] cellColours;
  private static boolean listening;
  private static int vertex;
  /** Brightness of the ring being drawn: 1 for the halo, CORE_BRIGHTNESS for the core. */
  private static float intensity = 1f;
  /** The core is a little larger than the particle and brighter than the halo, so the particle itself seems to shine. */
  private static final float CORE_SIZE = 1.15f, CORE_BRIGHTNESS = 1.6f;
  /**
   * Only coloured particles glow: crits and sharpness stars, potion swirls, redstone, flames and lava sparks, notes, portal
   * and enchanting letters, firework sparks, hearts, happy villager. Smoke, explosion and death puffs, clouds, snow, rain,
   * splashes, drips, bubbles and the void haze stay plain (as halos they only whiten the screen).
   */
  private static final Class<?>[] GLOWING = {net.minecraft.client.particle.EntityCrit2FX.class, // crit and sharpness stars
      net.minecraft.client.particle.EntitySpellParticleFX.class, net.minecraft.client.particle.EntityReddustFX.class,
      net.minecraft.client.particle.EntityFlameFX.class, net.minecraft.client.particle.EntityLavaFX.class,
      net.minecraft.client.particle.EntityNoteFX.class, net.minecraft.client.particle.EntityPortalFX.class,
      net.minecraft.client.particle.EntityEnchantmentTableParticleFX.class,
      net.minecraft.client.particle.EntityFirework.SparkFX.class, net.minecraft.client.particle.EntityHeartFX.class,
      net.minecraft.client.particle.EntityAuraFX.class};
  private static final java.util.Map<Class<?>, Boolean> GLOWS = new java.util.IdentityHashMap<>();
  private static int cellColour = 0xFFFFFF;

  private ParticleGlow() {}

  /** At the end of EffectRenderer.renderParticles; layers is its fxLayers ([sheet][no depth write, depth write]). */
  public static void afterParticles(List<EntityFX>[][] layers, Entity view, float partialTicks) {
    ParticlesModule module = ParticlesModule.active();
    if (module == null || !module.glowOn() || layers == null || layers.length == 0 || layers[0] == null) return;
    if (layers[0][0].isEmpty() && layers[0][1].isEmpty()) return;
    float size = module.glowSize();
    float rotationX = ActiveRenderInfo.getRotationX() * size, rotationZ = ActiveRenderInfo.getRotationZ() * size;
    float rotationYZ = ActiveRenderInfo.getRotationYZ() * size, rotationXY = ActiveRenderInfo.getRotationXY() * size;
    float rotationXZ = ActiveRenderInfo.getRotationXZ() * size;
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    boolean begun = false;
    try {
      prepare();
      GlStateManager.enableBlend();
      GlStateManager.blendFunc(1, 1); // one, one: the spot is already black where nothing should show
      GlStateManager.alphaFunc(516, 0.0F);
      GlStateManager.depthMask(false);
      GlStateManager.bindTexture(spotTexture);
      GlStateManager.color(1F, 1F, 1F, 1F);
      strength = module.glowStrength();
      fullBright = module.glowFullBright();
      vertex = 0;
      drawing = true;
      buffer.begin(7, DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP);
      begun = true;
      // two rings per particle: the wide halo, then a small bright core over the particle itself
      for (int ring = 0; ring < 2; ring++) {
        float scale = ring == 0 ? 1f : CORE_SIZE / size;
        intensity = ring == 0 ? 1f : CORE_BRIGHTNESS;
        for (int depth = 0; depth < 2; depth++) {
          List<EntityFX> list = layers[0][depth];
          for (int i = 0; i < list.size(); i++) {
            EntityFX particle = list.get(i);
            if (!glows(particle)) continue;
            particle.renderParticle(buffer, view, partialTicks, rotationX * scale, rotationXZ * scale, rotationZ * scale,
                rotationYZ * scale, rotationXY * scale);
          }
        }
      }
      drawing = false;
      tessellator.draw();
      begun = false;
    } catch (Throwable error) {
      if (begun) {
        try { buffer.finishDrawing(); } catch (Throwable ignored) { }
      }
      Cbui.reportOnce("Particle glow", error);
    } finally {
      drawing = false;
      fullBright = false;
      intensity = 1f;
      GlStateManager.blendFunc(770, 771);
      GlStateManager.depthMask(true);
      GlStateManager.disableBlend();
      GlStateManager.alphaFunc(516, 0.1F);
      Minecraft.getMinecraft().getTextureManager().bindTexture(PARTICLES);
    }
  }

  /**
   * Texture hook (WorldRenderer.tex inside renderParticle). Outside the glow pass it passes the coordinates on. In the pass
   * the first corner notes the sprite's colour from where it points (that corner is the sprite's right/bottom edge, so it
   * steps back in to name the sprite's own cell) and the four corners land on the four corners of the round spot, in the
   * order the quad is built; the spot is round, so which corner comes first does not matter.
   */
  public static WorldRenderer tex(WorldRenderer buffer, double u, double v) {
    if (!drawing) return ParticleQuad.tex(buffer, u, v);
    int corner = vertex++ & 3;
    if (corner == 0) {
      int[] colours = cellColours;
      int column = (int) Math.min(15, Math.max(0, u * 16 - 0.01)), row = (int) Math.min(15, Math.max(0, v * 16 - 0.01));
      cellColour = colours == null ? 0xFFFFFF : colours[row * 16 + column];
    }
    return ParticleQuad.tex(buffer, corner == 0 || corner == 1 ? 1 : 0, corner == 0 || corner == 3 ? 1 : 0);
  }

  /** Colour hook in the glow pass: the particle's tint times its sprite's colour, times its fade and the strength. */
  static WorldRenderer colour(WorldRenderer buffer, float red, float green, float blue, float alpha) {
    float scale = alpha * strength * intensity / 255f;
    int c = cellColour;
    return ParticleQuad.color(buffer, red * (c >> 16 & 255) * scale, green * (c >> 8 & 255) * scale, blue * (c & 255) * scale, 1f);
  }

  private static boolean glows(EntityFX particle) {
    Class<?> type = particle.getClass();
    Boolean known = GLOWS.get(type);
    if (known == null) {
      known = false;
      for (Class<?> glowing : GLOWING) {
        if (glowing.isAssignableFrom(type)) known = true;
      }
      GLOWS.put(type, known);
    }
    return known;
  }

  /** Light hook (WorldRenderer.lightmap inside renderParticle): full light in the glow pass when "Glow in the dark" is on. */
  public static WorldRenderer light(WorldRenderer buffer, int sky, int block) {
    return drawing && fullBright ? ParticleQuad.light(buffer, 240, 240) : ParticleQuad.light(buffer, sky, block);
  }

  /** Light hook (EntityFX.getBrightnessForRender): full light while the glow pass draws, if asked for. */
  public static boolean fullBright() {
    return drawing && fullBright;
  }

  private static void prepare() {
    if (spotTexture < 0) {
      BufferedImage spot = new BufferedImage(SPOT, SPOT, BufferedImage.TYPE_INT_ARGB);
      for (int y = 0; y < SPOT; y++) {
        for (int x = 0; x < SPOT; x++) {
          double dx = (x + 0.5) / SPOT * 2 - 1, dy = (y + 0.5) / SPOT * 2 - 1;
          double falloff = 1 - Math.min(1, Math.sqrt(dx * dx + dy * dy));
          int level = (int) Math.round(255 * falloff * falloff * (3 - 2 * falloff)); // eases to black at the edge
          spot.setRGB(x, y, 0xFF000000 | level << 16 | level << 8 | level);
        }
      }
      int id = TextureUtil.glGenTextures();
      TextureUtil.uploadTextureImageAllocate(id, spot, true, true); // smooth, clamped
      spotTexture = id;
    }
    Minecraft minecraft = Minecraft.getMinecraft();
    if (!listening && minecraft.getResourceManager() instanceof IReloadableResourceManager) {
      ((IReloadableResourceManager) minecraft.getResourceManager()).registerReloadListener(manager -> cellColours = null);
      listening = true;
    }
    if (cellColours == null) cellColours = readCellColours(minecraft.getResourceManager());
  }

  /** The average colour of each sheet cell, weighted by opacity and lifted so its brightest channel is full. */
  private static int[] readCellColours(IResourceManager manager) {
    int[] colours = new int[256];
    Arrays.fill(colours, 0xFFFFFF);
    try (InputStream in = manager.getResource(PARTICLES).getInputStream()) {
      BufferedImage sheet = TextureUtil.readBufferedImage(in);
      int cellWidth = Math.max(1, sheet.getWidth() / 16), cellHeight = Math.max(1, sheet.getHeight() / 16);
      for (int cell = 0; cell < 256; cell++) {
        double r = 0, g = 0, b = 0;
        for (int y = 0; y < cellHeight; y++) {
          for (int x = 0; x < cellWidth; x++) {
            int argb = sheet.getRGB((cell % 16) * cellWidth + x, (cell / 16) * cellHeight + y);
            double a = (argb >>> 24) / 255.0;
            r += (argb >> 16 & 255) * a;
            g += (argb >> 8 & 255) * a;
            b += (argb & 255) * a;
          }
        }
        double max = Math.max(r, Math.max(g, b));
        if (max <= 0) continue;
        colours[cell] = (int) (r / max * 255) << 16 | (int) (g / max * 255) << 8 | (int) (b / max * 255);
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Particle glow colours", error);
    }
    return colours;
  }
}
