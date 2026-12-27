package dev.cbui.social;

import dev.cbui.Cbui;
import dev.cbui.cosmetics.CapeFrames;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;

/**
 * The capes OptiFine gives its donors, for players who wear one. OptiFine keeps one picture per player name at a public address
 * (plain http, its server has no https): a cape of 46 x 22 pixels or a multiple, the top left of Minecraft's 64 x 32 cape picture.
 * Each name is asked for once per game start, when that player is first drawn, on a background thread. Off with Luka Online's
 * "Show OptiFine capes"; nothing is asked for then.
 */
public final class OptiFineCapes {
  private static final class Cape {
    volatile int[] pixels;
    volatile int width, height;
    /** 0 asked for, 1 there, 2 this player has none, 3 no answer. */
    volatile int state;
    volatile int tries = 1;
    volatile long failedAt, used;
    CapeFrames texture;
  }

  private static final String ADDRESS = "http://s.optifine.net/capes/";
  private static final long RETRY_MS = 120_000L, UNSEEN_MS = 5_000L;
  private static final int MAX_TRIES = 3, MAX_BYTES = 1 << 20;
  /** Capes kept on the GPU at once, and names remembered. */
  private static final int MOST = 40, NAMES = 4000;
  private static final Map<String, Cape> CAPES = new ConcurrentHashMap<String, Cape>();
  private static int onGpu;
  private static ThreadPoolExecutor downloads;

  private OptiFineCapes() {}

  /** For checks: names asked for, and how many of them have a cape. */
  public static String debug() {
    int there = 0, none = 0, failed = 0;
    for (Cape c : CAPES.values()) if (c.state == 1) there++; else if (c.state == 2) none++; else if (c.state == 3) failed++;
    return "asked " + CAPES.size() + ", capes " + there + ", none " + none + ", no answer " + failed + ", on the graphics card " + onGpu;
  }

  /** This player's OptiFine cape, or null (none, switched off, or not here yet). Render thread only. */
  public static ResourceLocation textureFor(AbstractClientPlayer player) {
    if (!dev.cbui.Release.COSMETICS) return null;
    try {
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !module.optiFineCapes.get()) return null;
      UUID id = player.getUniqueID();
      // a server's own figures (shop keepers and the like) carry other kinds of ids; their names belong to nobody
      if (id == null || id.version() != 4 && id.version() != 3) return null;
      String name = player.getGameProfile().getName();
      return isName(name) ? texture(name) : null;
    } catch (Throwable error) {
      Cbui.reportOnce("OptiFine cape", error);
      return null;
    }
  }

  static boolean isName(String name) {
    if (name == null || name.isEmpty() || name.length() > 16) return false;
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_')) return false;
    }
    return true;
  }

  private static ResourceLocation texture(String name) {
    Cape cape = CAPES.get(name);
    if (cape == null) {
      if (CAPES.size() >= NAMES) return null;
      CAPES.put(name, cape = new Cape());
      ask(name, cape);
      return null;
    }
    if (cape.state == 3 && cape.tries < MAX_TRIES && System.currentTimeMillis() - cape.failedAt > RETRY_MS) {
      cape.tries++;
      cape.state = 0;
      ask(name, cape);
    }
    if (cape.state != 1) return null;
    cape.used = System.currentTimeMillis();
    if (cape.texture == null) {
      if (onGpu >= MOST && !makeRoom()) return null;
      cape.texture = new CapeFrames("cape/optifine_" + name.toLowerCase(Locale.ROOT), cape.pixels.clone(), cape.width, cape.height, 1);
      onGpu++;
    }
    return cape.texture.at(0);
  }

  /** Takes the cape that was not drawn for the longest time off the GPU; false when all of them are in view. */
  private static boolean makeRoom() {
    Cape oldest = null;
    long at = System.currentTimeMillis() - UNSEEN_MS;
    for (Cape c : CAPES.values()) {
      if (c.texture != null && c.used < at) {
        at = c.used;
        oldest = c;
      }
    }
    if (oldest == null) return false;
    oldest.texture.delete();
    oldest.texture = null;
    onGpu--;
    return true;
  }

  private static void ask(final String name, final Cape cape) {
    if (downloads == null) {
      downloads = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
        @Override public Thread newThread(Runnable work) {
          Thread thread = new Thread(work, "luka-optifine-capes");
          thread.setDaemon(true);
          return thread;
        }
      });
      downloads.allowCoreThreadTimeOut(true);
    }
    downloads.execute(new Runnable() {
      @Override public void run() {
        try {
          byte[] file = download(name);
          Object[] cut = file == null ? null : cut(javax.imageio.ImageIO.read(new ByteArrayInputStream(file)));
          if (cut == null) {
            cape.state = 2;
            return;
          }
          cape.pixels = (int[]) cut[0];
          cape.width = (Integer) cut[1];
          cape.height = (Integer) cut[2];
          cape.state = 1;
        } catch (Throwable error) {
          cape.failedAt = System.currentTimeMillis();
          cape.state = 3;
        }
      }
    });
  }

  /** The picture file, or null when this name has none. */
  private static byte[] download(String name) throws java.io.IOException {
    HttpURLConnection connection = (HttpURLConnection) new URL(ADDRESS + name + ".png").openConnection();
    connection.setConnectTimeout(8000);
    connection.setReadTimeout(8000);
    connection.setInstanceFollowRedirects(false);
    try {
      int answer = connection.getResponseCode();
      if (answer >= 500 || answer == 429) throw new java.io.IOException("answer " + answer);
      if (answer != 200) return null;
      InputStream in = connection.getInputStream();
      try {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) {
          if (out.size() + n > MAX_BYTES) return null;
          out.write(buffer, 0, n);
        }
        return out.toByteArray();
      } finally {
        in.close();
      }
    } finally {
      connection.disconnect();
    }
  }

  /** The 22 x 17 cape area luka draws with, from the top left of a cape picture of any multiple: {pixels, width, height}. */
  static Object[] cut(BufferedImage image) {
    if (image == null) return null;
    int w = image.getWidth(), h = image.getHeight();
    if (w < 22 || h < 17 || w > 2048 || h > 1024) return null;
    int scale = 1;
    while (64 * scale < w || 32 * scale < h) scale *= 2;
    int cw = 22 * scale, ch = 17 * scale;
    if (w < cw || h < ch) return null;
    return new Object[] {image.getRGB(0, 0, cw, ch, null, 0, cw), cw, ch};
  }
}
