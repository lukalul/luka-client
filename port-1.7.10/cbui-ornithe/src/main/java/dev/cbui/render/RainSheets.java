package dev.cbui.render;

import dev.cbui.config.GlobalOptions;
import dev.cbui.feature.customweather.CustomWeatherModule;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import org.lwjgl.opengl.GL11;

/**
 * The falling rain and snow, looking the same as the game's. The game looks up ground, biome, temperature and light of all
 * 441 columns in every frame; here that is done once a tick and a frame only moves the texture down. The light is put into
 * the colour, so the graphics card reads one texture for a pixel instead of two. {@code -Dluka.rainSheets=false}: the game's own.
 */
public final class RainSheets {
  private static final boolean ON = !"false".equals(System.getProperty("luka.rainSheets"));
  private static final ResourceLocation RAIN = new ResourceLocation("textures/environment/rain.png");
  private static final ResourceLocation SNOW = new ResourceLocation("textures/environment/snow.png");
  private static final int MOST = 21 * 21;

  private static final Sheets rain = new Sheets(RAIN), snow = new Sheets(SNOW);
  private static final Random random = new Random();
  private static long[] built = new long[6], now = new long[6];
  private static boolean valid;

  private RainSheets() {}

  /** One kind of column: corners, and how far each column's texture is and moves within a tick. */
  private static final class Sheets {
    final ResourceLocation texture;
    final float[] u = new float[MOST], uRate = new float[MOST], v = new float[MOST], vRate = new float[MOST];
    final float[] x = new float[MOST], z = new float[MOST], dx = new float[MOST], dz = new float[MOST], bottom = new float[MOST], top = new float[MOST];
    final float[] low = new float[MOST], high = new float[MOST];
    final int[] colour = new int[MOST];
    int count;

    Sheets(ResourceLocation texture) { this.texture = texture; }

    void add(float x, float z, float dx, float dz, int bottom, int top, int originY, int colour, double u, double uRate, double v, double vRate) {
      int c = count++;
      this.x[c] = x;
      this.z[c] = z;
      this.dx[c] = dx;
      this.dz[c] = dz;
      this.bottom[c] = bottom - originY;
      this.top[c] = top - originY;
      this.colour[c] = colour;
      // whole turns of the texture change nothing and cost precision
      this.u[c] = (float) (u - Math.floor(u));
      this.uRate[c] = (float) uRate;
      this.v[c] = (float) (v - Math.floor(v));
      this.vRate[c] = (float) vRate;
      low[c] = bottom * 0.25F;
      high[c] = top * 0.25F;
    }

    void draw(Minecraft mc, float partial) {
      if (count == 0) return;
      mc.getTextureManager().bindTexture(texture);
      Tessellator tessellator = Tessellator.instance;
      tessellator.startDrawingQuads();
      for (int c = 0; c < count; c++) {
        float left = u[c] + uRate[c] * partial, shift = v[c] + vRate[c] * partial, v0 = low[c] + shift, v1 = high[c] + shift;
        float x0 = x[c] - dx[c], x1 = x[c] + dx[c], z0 = z[c] - dz[c], z1 = z[c] + dz[c];
        int rgba = colour[c];
        tessellator.setColorRGBA(rgba & 255, rgba >> 8 & 255, rgba >> 16 & 255, rgba >>> 24);
        tessellator.addVertexWithUV(x0, bottom[c], z0, left, v0);
        tessellator.addVertexWithUV(x1, bottom[c], z1, left + 1F, v0);
        tessellator.addVertexWithUV(x1, top[c], z1, left + 1F, v1);
        tessellator.addVertexWithUV(x0, top[c], z0, left, v1);
      }
      tessellator.draw();
    }
  }

  /** False: the game shall draw (switched off, or a shader pack that lights the rain itself). */
  public static boolean draw(float partial, int updates, int[] light) {
    if (!ON || !GlobalOptions.animationEnabled("rain_snow") && !CustomWeatherModule.replayFalls()) return false;
    Minecraft mc = Minecraft.getMinecraft();
    Entity viewer = mc.renderViewEntity;
    World world = mc.theWorld;
    if (viewer == null || world == null || VulkanApi.packDraws()) return false;
    float strength = CustomWeatherModule.drawnStrength(world.getRainStrength(partial));
    if (strength <= 0F) return true;
    double x = viewer.lastTickPosX + (viewer.posX - viewer.lastTickPosX) * partial;
    double y = viewer.lastTickPosY + (viewer.posY - viewer.lastTickPosY) * partial;
    double z = viewer.lastTickPosZ + (viewer.posZ - viewer.lastTickPosZ) * partial;
    int eyeY = MathHelper.floor_double(y), reach = mc.gameSettings.fancyGraphics ? 10 : 5;
    now[0] = (long) updates << 32 | System.identityHashCode(world) & 0xFFFFFFFFL;
    now[1] = Double.doubleToRawLongBits(viewer.posX);
    now[2] = Double.doubleToRawLongBits(viewer.posY);
    now[3] = Double.doubleToRawLongBits(viewer.posZ);
    now[4] = (long) eyeY << 32 | (long) (strength * 512F) << 8 | reach;
    now[5] = (long) CustomWeatherModule.look() << 32 | (light[0] * 31 + light[15] * 17 + light[240] * 7 + light[255]) & 0xFFFFFFFFL;
    if (!valid || !java.util.Arrays.equals(now, built)) {
      valid = false;
      build(world, viewer, eyeY, reach, strength, updates, light);
      long[] keep = built;
      built = now;
      now = keep;
      valid = true;
    }
    if (rain.count + snow.count == 0) return true;
    GL11.glDisable(GL11.GL_CULL_FACE);
    GL11.glNormal3f(0F, 1F, 0F);
    GL11.glEnable(GL11.GL_BLEND);
    OpenGlHelper.glBlendFunc(770, 771, 1, 0);
    GL11.glAlphaFunc(516, CustomWeatherModule.alphaCutoff(0.1F));
    GL11.glColor4f(1F, 1F, 1F, 1F);
    GL11.glPushMatrix();
    GL11.glTranslated(MathHelper.floor_double(viewer.posX) - x, MathHelper.floor_double(viewer.posY) - y, MathHelper.floor_double(viewer.posZ) - z);
    rain.draw(mc, partial);
    snow.draw(mc, partial);
    GL11.glPopMatrix();
    GL11.glEnable(GL11.GL_CULL_FACE);
    GL11.glDisable(GL11.GL_BLEND);
    GL11.glAlphaFunc(516, 0.1F);
    return true;
  }

  private static void build(World world, Entity viewer, int eyeY, int reach, float strength, int updates, int[] light) {
    int px = MathHelper.floor_double(viewer.posX), py = MathHelper.floor_double(viewer.posY), pz = MathHelper.floor_double(viewer.posZ);
    rain.count = snow.count = 0;
    for (int z = pz - reach; z <= pz + reach; z++) {
      for (int x = px - reach; x <= px + reach; x++) {
        int ix = x - px, iz = z - pz;
        if (ix == 0 && iz == 0) continue;  // the viewer's own column: the game's corners there are no numbers
        BiomeGenBase biome = world.getBiomeGenForCoords(x, z);
        if (!CustomWeatherModule.biomeFalls(biome.canSpawnLightningBolt()) && !biome.getEnableSnow()) continue;
        int ground = CustomWeatherModule.columnGround(x, world.getPrecipitationHeight(x, z), z, viewer);
        int bottom = Math.max(py - reach, ground), top = Math.max(py + reach, ground);
        if (bottom == top) continue;
        random.setSeed((long) (x * x * 3121 + x * 45238971 ^ z * z * 418711 + z * 13761));
        boolean rains = world.getWorldChunkManager().getTemperatureAtHeight(CustomWeatherModule.columnTemperature(biome.getFloatTemperature(x, bottom, z)), ground) >= 0.15F;
        double ox = x + 0.5F - viewer.posX, oz = z + 0.5F - viewer.posZ;
        float far = MathHelper.sqrt_double(ox * ox + oz * oz) / reach;
        int bright = world.getLightBrightnessForSkyBlocks(x, Math.max(ground, eyeY), z, 0);
        float length = MathHelper.sqrt_float(ix * ix + iz * iz), dx = -iz / length * 0.5F, dz = ix / length * 0.5F;
        if (rains) {
          double rate = (3D + random.nextFloat()) / 32D;
          int turn = updates + x * x * 3121 + x * 45238971 + z * z * 418711 + z * 13761 & 31;
          rain.add(ix + 0.5F, iz + 0.5F, dx, dz, bottom, top, py, colour(light, bright, ((1F - far * far) * 0.5F + 0.5F) * strength), 0D, 0D, turn * rate, rate);
        } else {
          double u = random.nextFloat(), uRate = 0.01D * (float) random.nextGaussian();
          double v = random.nextFloat(), vRate = 0.001D * (float) random.nextGaussian();
          snow.add(ix + 0.5F, iz + 0.5F, dx, dz, bottom, top, py, colour(light, (bright * 3 + 15728880) / 4, ((1F - far * far) * 0.3F + 0.5F) * strength),
              u + updates * uRate, uRate, (updates & 511) / 512D + v + updates * vRate, 1D / 512D + vRate);
        }
      }
    }
  }

  /** White in this light, read from the light table the way the graphics card would, with the given alpha. */
  private static int colour(int[] light, int bright, float alpha) {
    float block = Math.min(240, bright & 0xFFFF) / 16F, sky = Math.min(240, bright >> 16 & 0xFFFF) / 16F;
    int b0 = (int) block, s0 = (int) sky, b1 = Math.min(15, b0 + 1), s1 = Math.min(15, s0 + 1);
    float fb = block - b0, fs = sky - s0;
    int c00 = light[s0 * 16 + b0], c01 = light[s0 * 16 + b1], c10 = light[s1 * 16 + b0], c11 = light[s1 * 16 + b1], out = 0;
    for (int shift = 0; shift <= 16; shift += 8) {
      float low = (c00 >> shift & 255) * (1F - fb) + (c01 >> shift & 255) * fb, high = (c10 >> shift & 255) * (1F - fb) + (c11 >> shift & 255) * fb;
      out |= Math.round(low * (1F - fs) + high * fs) << 16 - shift;  // the table is blue first, a corner red first
    }
    return out | Math.max(0, Math.min(255, (int) (alpha * 255F))) << 24;
  }
}
