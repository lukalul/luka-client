package dev.cbui.render;

import dev.cbui.config.ArgentumExtrasBridge;
import dev.cbui.config.GlobalOptions;
import dev.cbui.feature.customweather.CustomWeatherModule;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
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
  /** Ints of a column: four corners of x, y, z, u, v, colour. */
  private static final int COLUMN = 24;
  /** As far as the weather distance goes: 15 blocks each way. */
  private static final int MOST = 31 * 31;

  private static final Sheets rain = new Sheets(RAIN), snow = new Sheets(SNOW);
  private static final Random random = new Random();
  private static final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
  private static long[] built = new long[6], now = new long[6];
  private static boolean valid;

  /** Argentum draws the world's own weather quickly itself; it steps aside only for a chosen one. */
  private static final boolean ARGENTUM = there("dev.rdh.argentum.impl.render.environment.WeatherRenderer");

  private RainSheets() {}

  private static boolean there(String type) {
    try {
      Class.forName(type, false, RainSheets.class.getClassLoader());
      return true;
    } catch (Throwable missing) {
      return false;
    }
  }

  /** One kind of column: corners, and how far each column's texture is and moves within a tick. */
  private static final class Sheets {
    final ResourceLocation texture;
    final float[] u = new float[MOST], uRate = new float[MOST], v = new float[MOST], vRate = new float[MOST];
    final float[] low = new float[MOST], high = new float[MOST];
    int[] data = new int[0];
    final int[] scratch = new int[MOST * COLUMN];
    int count;

    Sheets(ResourceLocation texture) { this.texture = texture; }

    void corner(int at, float x, float y, float z, int colour) {
      scratch[at] = Float.floatToRawIntBits(x);
      scratch[at + 1] = Float.floatToRawIntBits(y);
      scratch[at + 2] = Float.floatToRawIntBits(z);
      scratch[at + 5] = colour;
    }

    void add(float x, float z, float dx, float dz, int bottom, int top, int originY, int colour, double u, double uRate, double v, double vRate) {
      int p = count * COLUMN;
      corner(p, x - dx, bottom - originY, z - dz, colour);
      corner(p + 6, x + dx, bottom - originY, z + dz, colour);
      corner(p + 12, x + dx, top - originY, z + dz, colour);
      corner(p + 18, x - dx, top - originY, z - dz, colour);
      // whole turns of the texture change nothing and cost precision
      this.u[count] = (float) (u - Math.floor(u));
      this.uRate[count] = (float) uRate;
      this.v[count] = (float) (v - Math.floor(v));
      this.vRate[count] = (float) vRate;
      low[count] = bottom * 0.25F;
      high[count++] = top * 0.25F;
    }

    void end() {
      int length = count * COLUMN;
      if (data.length != length) data = new int[length];
      System.arraycopy(scratch, 0, data, 0, length);
    }

    void draw(Minecraft mc, float partial) {
      if (count == 0) return;
      int[] data = this.data;
      for (int c = 0, p = 0; c < count; c++, p += COLUMN) {
        float left = u[c] + uRate[c] * partial, shift = v[c] + vRate[c] * partial;
        int u0 = Float.floatToRawIntBits(left), u1 = Float.floatToRawIntBits(left + 1F);
        int v0 = Float.floatToRawIntBits(low[c] + shift), v1 = Float.floatToRawIntBits(high[c] + shift);
        data[p + 3] = u0;
        data[p + 4] = v0;
        data[p + 9] = u1;
        data[p + 10] = v0;
        data[p + 15] = u1;
        data[p + 16] = v1;
        data[p + 21] = u0;
        data[p + 22] = v1;
      }
      mc.getTextureManager().bindTexture(texture);
      Tessellator tessellator = Tessellator.getInstance();
      WorldRenderer renderer = tessellator.getWorldRenderer();
      renderer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
      renderer.addVertexData(data);
      tessellator.draw();
    }
  }

  /** False: the game shall draw (switched off, or a shader pack that lights the rain itself). */
  public static boolean draw(float partial, int updates, int[] light) {
    if (!ON || !GlobalOptions.animationEnabled("rain_snow") && !CustomWeatherModule.replayFalls()) return false;
    if (ARGENTUM && !CustomWeatherModule.steered()) return false;
    Minecraft mc = Minecraft.getMinecraft();
    Entity viewer = mc.getRenderViewEntity();
    World world = mc.theWorld;
    if (viewer == null || world == null || VulkanApi.packDraws()) return false;
    float strength = CustomWeatherModule.drawnStrength(world.getRainStrength(partial));
    if (strength <= 0F) return true;
    double x = viewer.lastTickPosX + (viewer.posX - viewer.lastTickPosX) * partial;
    double y = viewer.lastTickPosY + (viewer.posY - viewer.lastTickPosY) * partial;
    double z = viewer.lastTickPosZ + (viewer.posZ - viewer.lastTickPosZ) * partial;
    int eyeY = MathHelper.floor_double(y), reach = ArgentumExtrasBridge.weatherReach();
    if (reach <= 0) reach = mc.gameSettings.fancyGraphics ? 10 : 5;
    else if (reach > 15) return false;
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
    GlStateManager.disableCull();
    GL11.glNormal3f(0F, 1F, 0F);
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.alphaFunc(516, CustomWeatherModule.alphaCutoff(0.1F));
    GlStateManager.color(1F, 1F, 1F, 1F);
    GlStateManager.pushMatrix();
    GlStateManager.translate(MathHelper.floor_double(viewer.posX) - x, MathHelper.floor_double(viewer.posY) - y, MathHelper.floor_double(viewer.posZ) - z);
    rain.draw(mc, partial);
    snow.draw(mc, partial);
    GlStateManager.popMatrix();
    GlStateManager.enableCull();
    GlStateManager.disableBlend();
    GlStateManager.alphaFunc(516, 0.1F);
    return true;
  }

  private static void build(World world, Entity viewer, int eyeY, int reach, float strength, int updates, int[] light) {
    int px = MathHelper.floor_double(viewer.posX), py = MathHelper.floor_double(viewer.posY), pz = MathHelper.floor_double(viewer.posZ);
    rain.count = snow.count = 0;
    for (int z = pz - reach; z <= pz + reach; z++) {
      for (int x = px - reach; x <= px + reach; x++) {
        int ix = x - px, iz = z - pz;
        if (ix == 0 && iz == 0) continue;  // the viewer's own column: the game's corners there are no numbers
        at.set(x, 0, z);
        BiomeGenBase biome = world.getBiomeGenForCoords(at);
        if (!CustomWeatherModule.biomeFalls(biome.canRain()) && !biome.getEnableSnow()) continue;
        int ground = CustomWeatherModule.columnGround(x, world.getPrecipitationHeight(at).getY(), z, viewer);
        int bottom = Math.max(py - reach, ground), top = Math.max(py + reach, ground);
        if (bottom == top) continue;
        random.setSeed((long) (x * x * 3121 + x * 45238971 ^ z * z * 418711 + z * 13761));
        at.set(x, bottom, z);
        boolean rains = world.getWorldChunkManager().getTemperatureAtHeight(CustomWeatherModule.columnTemperature(biome.getFloatTemperature(at)), ground) >= 0.15F;
        double ox = x + 0.5F - viewer.posX, oz = z + 0.5F - viewer.posZ;
        float far = MathHelper.sqrt_double(ox * ox + oz * oz) / reach;
        at.set(x, Math.max(ground, eyeY), z);
        int bright = world.getCombinedLight(at, 0);
        float length = MathHelper.sqrt_float(ix * ix + iz * iz), dx = -iz / length * 0.5F, dz = ix / length * 0.5F;
        if (rains) {
          double rate = (3D + random.nextDouble()) / 32D;
          int turn = updates + x * x * 3121 + x * 45238971 + z * z * 418711 + z * 13761 & 31;
          rain.add(ix + 0.5F, iz + 0.5F, dx, dz, bottom, top, py, colour(light, bright, ((1F - far * far) * 0.5F + 0.5F) * strength), 0D, 0D, turn * rate, rate);
        } else {
          double u = random.nextDouble(), uRate = 0.01D * (float) random.nextGaussian();
          double v = random.nextDouble(), vRate = 0.001D * (float) random.nextGaussian();
          snow.add(ix + 0.5F, iz + 0.5F, dx, dz, bottom, top, py, colour(light, (bright * 3 + 15728880) / 4, ((1F - far * far) * 0.3F + 0.5F) * strength),
              u + updates * uRate, uRate, (updates & 511) / 512D + v + updates * vRate, 1D / 512D + vRate);
        }
      }
    }
    rain.end();
    snow.end();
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
