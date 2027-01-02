package dev.cbui.social;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import net.minecraft.client.Minecraft;
import dev.cbui.cosmetics.CapeFrames;
import dev.cbui.cosmetics.CapePixels;
import dev.cbui.cosmetics.CapeTexture;
import net.minecraft.util.ResourceLocation;

/**
 * Capes that luka's service hands to luka players (their rank's, or one they were given, as {@link LukaNet.CapeRef}). The picture is
 * downloaded once per picture hash on a background thread; the render thread only turns the finished picture into a texture and steps
 * through the frames of an animated cape. A picture in Minecraft's 64 x 32 cape layout (any multiple) is cut down to its 22 x 17 cape
 * area, the grid {@code CapeLayer} draws with.
 */
public final class RemoteCapes {
  private static final class Sheet {
    volatile int[] pixels;
    volatile int width, frameHeight, frames, frameMs;
    volatile boolean failed, loading;
    volatile long failedAt, used;
    volatile int tries;
    CapeFrames textures;
  }

  private static final long RETRY_MS = 120_000L;
  private static final int MAX_TRIES = 3;
  /** Capes kept on the GPU at once. One that was not drawn for a while makes room for a new one. */
  private static final int MOST = 40;
  private static final long UNSEEN_MS = 5_000L;
  private static final Map<String, Sheet> sheets = new ConcurrentHashMap<String, Sheet>();
  /** Three download threads at once, a little below normal priority, so a burst of capes does not starve the game. */
  private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(3, new ThreadFactory() {
    @Override public Thread newThread(Runnable task) {
      Thread thread = new Thread(task, "luka-cape-download");
      thread.setDaemon(true);
      thread.setPriority(Thread.NORM_PRIORITY - 1);
      return thread;
    }
  });

  private RemoteCapes() {}

  /** The texture of this player's luka cape, or null (not a luka user, no cape, capes switched off, or still downloading). Render thread only. */
  /** Test rig (callstatic): each cape picture's state, and which players are known with which cape. */
  public static String debug() {
    StringBuilder b = new StringBuilder("sheets:");
    for (Map.Entry<String, Sheet> e : sheets.entrySet()) {
      Sheet s = e.getValue();
      b.append(' ').append(e.getKey(), 0, Math.min(8, e.getKey().length())).append(s.pixels != null || s.textures != null ? "=ok" : s.failed ? "=failed" : s.loading ? "=loading" : "=new")
          .append('(').append(s.width).append('x').append(s.frameHeight).append(",t").append(s.tries).append(')');
    }
    return b.append(" | players: ").append(LukaNet.debugCapes()).toString();
  }

  public static ResourceLocation textureFor(UUID player) {
    if (!dev.cbui.Release.COSMETICS) return null;
    try {
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !module.showCapes()) return null;
      LukaNet.Info info = LukaNet.info(player);
      LukaNet.CapeRef cape = info == null ? null : info.capeRef;
      return texture(cape);
    } catch (Throwable error) {
      Cbui.reportOnce("remote cape", error);
      return null;
    }
  }

  /** Drops the cape that has not been drawn for the longest time; false when all of them are in view. */
  private static boolean makeRoom(Sheet keep) {
    String oldest = null;
    long at = System.currentTimeMillis() - UNSEEN_MS;
    for (Map.Entry<String, Sheet> e : sheets.entrySet()) {
      Sheet s = e.getValue();
      if (s == keep) continue;
      if (s.used < at && !s.loading) {
        at = s.used;
        oldest = e.getKey();
      }
    }
    if (oldest == null) return false;
    Sheet gone = sheets.remove(oldest);
    if (gone.textures != null) gone.textures.delete();
    return true;
  }

  /** Bytes of the pictures of all other sheets that are on the GPU. */
  private static long usedBytes(Sheet keep) {
    long total = 0;
    for (Sheet s : sheets.values()) {
      if (s == keep || s.textures == null) continue;
      total += CapePixels.bytes(s.width, s.frameHeight, CapeTexture.levelsFor(s.width, s.frameHeight), Math.max(1, s.frames));
    }
    return total;
  }

  public static ResourceLocation texture(LukaNet.CapeRef cape) {
    try {
      if (cape == null) return null;
      Sheet sheet = sheets.get(cape.art);
      if (sheet == null) {
        if (sheets.size() >= MOST && !makeRoom(null)) return null;
        sheet = new Sheet();
        sheets.put(cape.art, sheet);
      }
      sheet.used = System.currentTimeMillis();
      if (sheet.textures == null && sheet.pixels == null) {
        // a download that failed is tried again a little later, a few times at most (no request storm when the service is down)
        if (!sheet.loading && (sheet.tries == 0 || sheet.failed && sheet.tries < MAX_TRIES && System.currentTimeMillis() - sheet.failedAt > RETRY_MS)) {
          sheet.loading = true;
          sheet.tries++;
          load(cape, sheet);
        }
        return null;
      }
      if (sheet.textures == null) {
        int frames = Math.max(1, sheet.frames);
        int levels = CapeTexture.levelsFor(sheet.width, sheet.frameHeight);
        long needed = CapePixels.bytes(sheet.width, sheet.frameHeight, levels, frames);
        long used = usedBytes(sheet);
        while (used + needed > CapePixels.BUDGET) {
          if (!makeRoom(sheet)) break;
          used = usedBytes(sheet);
        }
        if (frames > 1 && CapePixels.framesThatFit(used, needed, frames) == 1) {
          // only the first frame fits: keep it on its own so the whole sheet can be freed
          sheet.pixels = Arrays.copyOf(sheet.pixels, sheet.width * sheet.frameHeight);
          sheet.frames = 1;
          frames = 1;
        }
        sheet.textures = new CapeFrames("cape/remote_" + cape.art.substring(0, 12).toLowerCase(java.util.Locale.ROOT),
            sheet.pixels, sheet.width, sheet.frameHeight, frames);
        sheet.pixels = null; // the textures keep it until every frame is uploaded
      }
      return sheet.textures.at(sheet.frames <= 1 ? 0 : (int) (dev.cbui.render.ReplayClock.hudMillis() / sheet.frameMs % sheet.frames));
    } catch (Throwable error) {
      Cbui.reportOnce("remote cape", error);
      return null;
    }
  }

  /**
   * The frames of a cape picture as ARGB rows, cut to the cape area: {pixels, width, frameHeight}. {@code frames} pictures are stacked
   * downwards. A frame twice as wide as tall is Minecraft's 64 x 32 layout (the cape area is its top-left 22 x 17 part); anything else is
   * taken as the cape area already. Null when the picture is not usable.
   */
  static Object[] cut(BufferedImage image, int frames) {
    if (image == null || frames < 1) return null;
    int w = image.getWidth(), fh = image.getHeight() / frames;
    if (w < 22 || w > 1024 || fh < 11 || fh * frames > image.getHeight()) return null;
    int cw = w, ch = fh;
    if (w == fh * 2) {
      if (w % 64 != 0) return null;
      int s = w / 64;
      cw = 22 * s;
      ch = 17 * s;
    }
    int[] out = new int[cw * ch * frames];
    for (int f = 0; f < frames; f++) image.getRGB(0, f * fh, cw, ch, out, f * cw * ch, cw);
    return new Object[] {out, cw, ch};
  }

  private static void load(final LukaNet.CapeRef cape, final Sheet sheet) {
    DOWNLOADS.execute(new Runnable() {
      @Override public void run() {
        try {
          BufferedImage image = CapeArt.sheet(cape);
          Object[] cut = cut(image, cape.frames);
          if (cut == null) throw new IllegalStateException("bad cape picture");
          sheet.width = (Integer) cut[1];
          sheet.frameHeight = (Integer) cut[2];
          sheet.frames = cape.frames;
          sheet.frameMs = Math.max(20, cape.frameMs);
          sheet.pixels = (int[]) cut[0];
          sheet.failed = false;
        } catch (Throwable error) {
          sheet.failed = true;
          sheet.failedAt = System.currentTimeMillis();
        } finally {
          sheet.loading = false;
        }
      }
    });
  }
}
