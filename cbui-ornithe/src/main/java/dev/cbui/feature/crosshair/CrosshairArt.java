package dev.cbui.feature.crosshair;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Crosshair pictures left in {@code <game dir>/luka/crosshair} by older versions (the "Imported art" shape, removed
 * 2026-12-09). They are only read once, to turn a profile that used one into a drawing on its canvas.
 */
final class CrosshairArt {
  /** File names per profile slot (Default, Ally, Foe). They are player data on disk; keep them. */
  static final String[] FILES = {"normal", "friendly", "enemy"};
  private static final int MAX_SIDE = 256;
  /** The folder's name before 2026-11-22. */
  private static final String OLD_FOLDER = "polycrosshair";

  /** A square picture, one pixel per canvas cell. */
  static final class Picture {
    final int side;
    final int[] argb;

    Picture(int side, int[] argb) {
      this.side = side;
      this.argb = argb;
    }
  }

  private final File gameDir;

  CrosshairArt(File gameDir) {
    this.gameDir = gameDir;
  }

  private File folder() {
    File luka = new File(gameDir, "luka"), folder = new File(luka, "crosshair"), old = new File(luka, OLD_FOLDER);
    return !folder.exists() && old.isDirectory() ? old : folder;
  }

  /** Renames a slot's picture to .png.old once it has been turned into a drawing, so it is never applied again. */
  void retire(int slot) {
    try {
      File file = new File(folder(), FILES[slot] + ".png");
      if (file.isFile()) file.renameTo(new File(file.getPath() + ".old"));
    } catch (Throwable ignored) {
      // the drawing is already saved; a second conversion would only redo it
    }
  }

  /** The picture of a profile slot, or null when there is none (or it is unreadable). */
  Picture picture(int slot) {
    try {
      File file = new File(folder(), FILES[slot] + ".png");
      if (!file.isFile()) return null;
      BufferedImage image = ImageIO.read(file);
      if (image == null) return null;
      int side = image.getWidth();
      if (side < 1 || side > MAX_SIDE || image.getHeight() != side) return null;
      return new Picture(side, image.getRGB(0, 0, side, side, null, 0, side));
    } catch (Throwable error) {
      return null;
    }
  }
}
