package dev.cbui.social;

import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/** Small pictures of the service's capes for the cape screen: the cape area of the first frame, shrunk to 66 x 51, made off the render thread. */
public final class CapeArt {
  public static final int W = 66, H = 51;
  private static final Set<String> started = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private static final Map<String, BufferedImage> done = new ConcurrentHashMap<String, BufferedImage>();

  private CapeArt() {}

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
          BufferedImage sheet = ImageIO.read(new ByteArrayInputStream(LukaNet.fetch(cape.path())));
          Object[] cut = RemoteCapes.cut(sheet, cape.frames);
          if (cut == null) return;
          int w = (Integer) cut[1], h = (Integer) cut[2];
          BufferedImage frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
          frame.setRGB(0, 0, w, h, (int[]) cut[0], 0, w);
          BufferedImage small = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
          Graphics2D g = small.createGraphics();
          g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
          g.drawImage(frame, 0, 0, W, H, null);
          g.dispose();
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
