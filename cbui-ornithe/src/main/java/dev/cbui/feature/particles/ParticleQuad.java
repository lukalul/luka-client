package dev.cbui.feature.particles;

import dev.cbui.mixin.WorldRendererAccessor;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;

/**
 * Writes the corners of particle quads straight into the vertex buffer. The game's buffer looks up the vertex format for
 * every single value (28 times a particle), which was half the work of drawing one. Same numbers in the same places; any
 * other vertex format goes through the buffer as before. Render thread only.
 */
public final class ParticleQuad {
  /** Rig switch. */
  public static boolean enabled = !"false".equalsIgnoreCase(System.getProperty("luka.particlequad"));

  private static final int STRIDE = 7;
  private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
  private static IntBuffer ints;
  private static int at;
  private static boolean direct;

  private ParticleQuad() {}

  public static WorldRenderer pos(WorldRenderer buffer, double x, double y, double z) {
    direct = enabled && LITTLE && buffer.getVertexFormat() == DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP;
    if (!direct) return buffer.pos(x, y, z);
    WorldRendererAccessor inside = (WorldRendererAccessor) buffer;
    int start = buffer.getVertexCount() * STRIDE;
    IntBuffer raw = inside.cbui$ints();
    if (start + 2 * STRIDE > raw.limit()) {
      raw = grow(inside, raw, start + 2 * STRIDE);
    }
    raw.put(start, Float.floatToRawIntBits((float) (x + inside.cbui$offsetX())));
    raw.put(start + 1, Float.floatToRawIntBits((float) (y + inside.cbui$offsetY())));
    raw.put(start + 2, Float.floatToRawIntBits((float) (z + inside.cbui$offsetZ())));
    ints = raw;
    at = start;
    return buffer;
  }

  private static IntBuffer grow(WorldRendererAccessor inside, IntBuffer raw, int needed) {
    int position = raw.position();
    raw.position(0);
    inside.cbui$grow(needed);
    inside.cbui$ints().position(position);
    return inside.cbui$ints();
  }

  static WorldRenderer tex(WorldRenderer buffer, double u, double v) {
    if (!direct) return buffer.tex(u, v);
    ints.put(at + 3, Float.floatToRawIntBits((float) u));
    ints.put(at + 4, Float.floatToRawIntBits((float) v));
    return buffer;
  }

  static WorldRenderer color(WorldRenderer buffer, float red, float green, float blue, float alpha) {
    if (!direct) return buffer.color(red, green, blue, alpha);
    ints.put(at + 5, (int) (red * 255f) & 255 | ((int) (green * 255f) & 255) << 8 | ((int) (blue * 255f) & 255) << 16
        | (int) (alpha * 255f) << 24);
    return buffer;
  }

  static WorldRenderer light(WorldRenderer buffer, int sky, int block) {
    if (!direct) return buffer.lightmap(sky, block);
    ints.put(at + 6, sky & 65535 | block << 16);
    return buffer;
  }

  public static void end(WorldRenderer buffer) {
    if (!direct) {
      buffer.endVertex();
      return;
    }
    direct = false;
    ((WorldRendererAccessor) buffer).cbui$setVertexCount(at / STRIDE + 1);
  }
}
