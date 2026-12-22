package dev.cbui.cosmetics;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

/**
 * The frames of a cape on the GPU, a texture for each. A frame is uploaded once, when it is first shown: uploading the same
 * texture again for every step of an animation stops the renderer for a moment each time (2 ms a cape on Vulkan). Render thread.
 */
public final class CapeFrames {
  /** Not more than one upload in this time, over all capes, so that several new capes do not add up to a hitch. */
  private static final long APART_NS = 8_000_000L;
  private static long lastUpload;

  private final String name;
  private final int width, height;
  private final ResourceLocation[] locations;
  private int[] pixels;
  private int left, shown = -1;

  /** pixels: ARGB rows, the frames one after another. name: a texture name of its own. */
  public CapeFrames(String name, int[] pixels, int width, int height, int frames) {
    this.name = name;
    this.pixels = pixels;
    this.width = width;
    this.height = height;
    this.locations = new ResourceLocation[frames];
    this.left = frames;
  }

  /** The texture of this frame; the one shown before while the frame waits for its upload. */
  public ResourceLocation at(int frame) {
    if (locations[frame] == null) {
      long now = System.nanoTime();
      if (shown >= 0 && now - lastUpload < APART_NS && !dev.cbui.social.LukaNet.inReplay()) return locations[shown];
      lastUpload = now;
      CapeTexture texture = new CapeTexture(width, height);
      ResourceLocation location = new ResourceLocation("luka", name + "_" + frame);
      Minecraft.getMinecraft().getTextureManager().loadTexture(location, texture);
      texture.upload(pixels, frame * width * height);
      locations[frame] = location;
      if (--left == 0) pixels = null;
    }
    shown = frame;
    return locations[frame];
  }

  public void delete() {
    for (int i = 0; i < locations.length; i++) {
      if (locations[i] != null) Minecraft.getMinecraft().getTextureManager().deleteTexture(locations[i]);
      locations[i] = null;
    }
  }
}
