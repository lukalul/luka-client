package dev.cbui.cosmetics;

import java.util.Arrays;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResourceManager;

/**
 * A cape picture on the GPU with its smaller copies (mipmaps), so a detailed cape stays smooth when it is drawn small instead of
 * flickering. Pictures wider than 88 pixels are filtered smoothly; small pixel-art capes keep sharp pixels up close. The game's own
 * DynamicTexture set sharp filtering on every upload and had no smaller copies.
 */
public final class CapeTexture extends AbstractTexture {
  private final int width, height, levels;
  private final boolean smooth;
  /** GL_TEXTURE_LOD_BIAS (OpenGL 1.4). */
  private static final int LOD_BIAS = 0x8501;

  public CapeTexture(int width, int height) {
    this.width = width;
    this.height = height;
    this.levels = levelsFor(width, height);
    this.smooth = width > 88;
    TextureUtil.allocateTextureImpl(getGlTextureId(), levels, width, height);
  }

  /** How many halvings keep whole pixels and stay at least the 22 x 17 cape grid (at most 4). */
  public static int levelsFor(int w, int h) {
    int l = 0;
    while (l < 4 && w % 2 == 0 && h % 2 == 0 && w / 2 >= 22 && h / 2 >= 17) {
      w /= 2;
      h /= 2;
      l++;
    }
    return l;
  }

  @Override
  public void loadTexture(IResourceManager manager) {
  }

  /** Uploads one frame (ARGB rows of width x height, starting at offset) with its smaller copies. Render thread. */
  public void upload(int[] pixels, int offset) {
    int size = width * height;
    // a single frame is owned by the caller's texture holder, so it can be used as it is; a frame of a sheet is copied
    int[] frame = offset == 0 && pixels.length == size ? pixels : Arrays.copyOfRange(pixels, offset, offset + size);
    int[][] data = levels > 0 ? CapePixels.levels(frame, width, height, levels) : new int[][] {frame};
    GlStateManager.bindTexture(getGlTextureId());
    TextureUtil.uploadTextureMipmap(data, width, height, 0, 0, smooth, false);
    if (smooth && levels > 0) {
      // a little sharper than the default blend of two sizes: the nearer size only, picked a half step larger
      org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER,
          org.lwjgl.opengl.GL11.GL_LINEAR_MIPMAP_NEAREST);
      org.lwjgl.opengl.GL11.glTexParameterf(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, LOD_BIAS, -0.5F);
    }
  }
}
