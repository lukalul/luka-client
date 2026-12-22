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
  private static final int COLS = 8;
  private static final Set<String> started = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static final Map<String, BufferedImage> done = new ConcurrentHashMap<String, BufferedImage>();

  /** A few downloads at a time: a page of cards at once is more than some connections take. */
  private static final java.util.concurrent.ThreadPoolExecutor LOADER = new java.util.concurrent.ThreadPoolExecutor(4, 4, 20,
      java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
        @Override public Thread newThread(Runnable work) {
          Thread thread = new Thread(work, "luka-cape-thumb");
          thread.setDaemon(true);
          return thread;
        }
      });
  static { LOADER.allowCoreThreadTimeOut(true); }

  private CapeArt() {}

  // Share the decoded wing sheet between thumbnails and the world texture.
  private static final Map<String, BufferedImage> wings = new ConcurrentHashMap<>();

  public static BufferedImage sheet(LukaNet.CapeRef ref) throws java.io.IOException {
    if (ref.hat != null) {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(LukaNet.fetch(ref.path())));
      if (image == null || !ref.hat.valid(image)) throw new java.io.IOException("Invalid hat texture");
      return image;
    }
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

  /** The fronts of an animated cape's frames in one picture, up to eight side by side; {@link #cell} finds a frame in it. */
  public static BufferedImage fronts(int[] pixels, int w, int h, int frames) {
    int cols = Math.min(COLS, frames), rows = (frames + COLS - 1) / COLS;
    BufferedImage out = new BufferedImage(W * cols, H * rows, BufferedImage.TYPE_INT_ARGB);
    int[] one = new int[w * h], front = new int[W * H];
    for (int f = 0; f < frames; f++) {
      System.arraycopy(pixels, f * w * h, one, 0, w * h);
      front(one, w, h).getRGB(0, 0, W, H, front, 0, W);
      out.setRGB(f % COLS * W, f / COLS * H, W, H, front, 0, W);
    }
    return out;
  }

  /** The part {u0, v0, u1, v1} of a {@link #fronts} picture that shows now, half a pixel inside so that no neighbour bleeds in. */
  public static float[] cell(int frames, int frameMs) {
    if (frames <= 1) return new float[] {0, 0, 1, 1};
    int f = (int) (dev.cbui.render.ReplayClock.hudMillis() / Math.max(1, frameMs) % frames);
    float w = W * Math.min(COLS, frames), h = H * ((frames + COLS - 1) / COLS);
    int x = f % COLS * W, y = f / COLS * H;
    return new float[] {(x + 0.5f) / w, (y + 0.5f) / h, (x + W - 0.5f) / w, (y + H - 0.5f) / h};
  }

  public static void load(LukaNet.CapeRef cape, Map<String, BufferedImage> sink) {
    load(cape, sink, false);
  }

  /**
   * Starts the download of this cape's picture once; the finished picture appears in {@code sink} under the cape id.
   * moving: an animated cape gives its {@link #fronts} instead of the first frame.
   */
  public static void load(final LukaNet.CapeRef cape, final Map<String, BufferedImage> sink, final boolean moving) {
    if (cape == null) return;
    final String key = moving && cape.frames > 1 && cape.model == null && cape.hat == null ? cape.art + "*" : cape.art;
    BufferedImage cached = done.get(key);
    if (cached != null) {
      sink.put(cape.id, cached);
      return;
    }
    if (!started.add(key)) return;
    LOADER.execute(new Runnable() {
      @Override public void run() {
        try {
          BufferedImage sheet = patiently(cape);
          if (cape.model != null || cape.hat != null) {
            BufferedImage pair = cape.hat != null ? cape.hat.thumbnail(sheet) : cape.model.thumbnail(sheet, cape.frames);
            done.put(cape.art, pair);
            sink.put(cape.id, pair);
            return;
          }
          Object[] cut = RemoteCapes.cut(sheet, cape.frames);
          if (cut == null) return;
          int w = (Integer) cut[1], h = (Integer) cut[2];
          BufferedImage small = key.equals(cape.art) ? front((int[]) cut[0], w, h) : fronts((int[]) cut[0], w, h, cape.frames);
          done.put(key, small);
          sink.put(cape.id, small);
        } catch (Throwable ignored) {
          started.remove(key); // try again when the screen is opened next time
        }
      }
    });
  }

  /** The picture, asked for up to three times: a card whose download failed would stay empty until the screen is opened again. */
  private static BufferedImage patiently(LukaNet.CapeRef cape) throws java.io.IOException {
    for (int tries = 1; ; tries++) {
      try {
        return sheet(cape);
      } catch (java.io.IOException failed) {
        if (tries == 3) throw failed;
        try {
          Thread.sleep(1_000L * tries);
        } catch (InterruptedException stop) {
          throw failed;
        }
      }
    }
  }
}
