package dev.cbui.social;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** Small pictures of the capes for the cape screen: the front of the cape (its picture side) from the first frame, made off the render thread. */
public final class CapeArt {
  public static final int W = 80, H = 128; // 10 x 16, eight times
  private static final Set<String> started = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static final Map<String, BufferedImage> done = new ConcurrentHashMap<String, BufferedImage>();

  private CapeArt() {}

  // Share the decoded wing sheet between thumbnails and the world texture.
  private static final Map<String, BufferedImage> wings = new ConcurrentHashMap<>();

  public static BufferedImage sheet(LukaNet.CapeRef ref) throws java.io.IOException {
    if (ref.model == null) return ImageIO.read(new ByteArrayInputStream(LukaNet.fetch(ref.path())));
    synchronized (wings) {
      BufferedImage image = wings.get(ref.art);
      if (image == null) {
        image = ImageIO.read(new ByteArrayInputStream(LukaNet.fetch(ref.path())));
        if (image == null || !ref.model.valid(image, ref.frames)) throw new java.io.IOException("Invalid wing sheet");
        if (wings.size() < 40) wings.put(ref.art, image);
      }
      if (!ref.model.valid(image, ref.frames)) throw new java.io.IOException("Invalid wing layout");
      return image;
    }
  }

  /**
   * The front of a cape (the outer face, 10 x 16 of the 22 x 17 cape area, the side with the picture) as a W x H picture:
   * small capes get whole-pixel blocks, big ones are averaged down, so the picture stays sharp either way.
   */
  public static BufferedImage front(int[] area, int w, int h) {
    float ux = w / 22f, uy = h / 17f;
    int x0 = Math.round(ux), y0 = Math.round(uy), fw = Math.max(1, Math.round(10 * ux)), fh = Math.max(1, Math.round(16 * uy));
    BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
    for (int y = 0; y < H; y++) {
      int sy0 = y0 + y * fh / H, sy1 = Math.max(sy0 + 1, y0 + (y + 1) * fh / H);
      for (int x = 0; x < W; x++) {
        int sx0 = x0 + x * fw / W, sx1 = Math.max(sx0 + 1, x0 + (x + 1) * fw / W);
        long a = 0, r = 0, g = 0, b = 0;
        int n = 0;
        for (int sy = sy0; sy < sy1 && sy < h; sy++) {
          for (int sx = sx0; sx < sx1 && sx < w; sx++) {
            int c = area[sy * w + sx], ca = c >>> 24;
            a += ca;
            r += ((c >> 16) & 255) * ca;
            g += ((c >> 8) & 255) * ca;
            b += (c & 255) * ca;
            n++;
          }
        }
        if (n == 0 || a == 0) continue;
        out.setRGB(x, y, (int) (a / n) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a));
      }
    }
    return out;
  }

  /** Starts the download of this cape's picture once; the finished picture appears in {@code sink} under the cape id. */
  public static void load(final LukaNet.CapeRef cape, final Map<String, BufferedImage> sink) {
    if (cape == null) return;
    BufferedImage cached = done.get(cape.art);
    if (cached != null) {
      sink.put(cape.id, cached);
      return;
    }
    if (!started.add(cape.art)) return;
    Thread thread = new Thread(new Runnable() {
      @Override public void run() {
        try {
          BufferedImage sheet = sheet(cape);
          if (cape.model != null) {
            BufferedImage pair = cape.model.thumbnail(sheet, cape.frames);
            done.put(cape.art, pair);
            sink.put(cape.id, pair);
            return;
          }
          Object[] cut = RemoteCapes.cut(sheet, cape.frames);
          if (cut == null) return;
          BufferedImage small = front((int[]) cut[0], (Integer) cut[1], (Integer) cut[2]);
          done.put(cape.art, small);
          sink.put(cape.id, small);
        } catch (Throwable ignored) {
          started.remove(cape.art); // try again when the screen is opened next time
        }
      }
    }, "luka-cape-thumb");
    thread.setDaemon(true);
    thread.start();
  }
}
