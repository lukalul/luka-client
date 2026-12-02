package dev.luka.launcher;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/**
 * Test: the launcher window with a throwaway home folder, never shown, its Home, Settings and About pages drawn into
 * PNGs (<png prefix>-home.png, -settings.png, -about.png).
 *   java -cp <launcher classes>;res;<this> dev.luka.launcher.LauncherPreview <empty home dir> <png prefix>
 */
public final class LauncherPreview {
  private static final String[] PAGES = {"home", "settings", "about"}; // in the order of LauncherFrame.TABS

  public static void main(String[] args) throws Exception {
    File root = new File(args[0]);
    root.mkdirs();
    LauncherFrame[] f = new LauncherFrame[1];
    SwingUtilities.invokeAndWait(() -> {
      f[0] = new LauncherFrame(root, false);
      f[0].addNotify();
      f[0].validate();
    });
    Thread.sleep(1500);
    Field tab = LauncherFrame.class.getDeclaredField("tab");
    tab.setAccessible(true);
    for (int i = 0; i < PAGES.length; i++) {
      final int page = i;
      BufferedImage img = new BufferedImage(f[0].getContentPane().getWidth(), f[0].getContentPane().getHeight(), BufferedImage.TYPE_INT_RGB);
      SwingUtilities.invokeAndWait(() -> {
        try {
          tab.setInt(f[0], page);
        } catch (IllegalAccessException e) {
          throw new IllegalStateException(e);
        }
        Graphics2D g = img.createGraphics();
        f[0].getContentPane().printAll(g);
        g.dispose();
      });
      File png = new File(args[1] + "-" + PAGES[i] + ".png");
      ImageIO.write(img, "png", png);
      System.out.println("wrote " + png.getAbsolutePath());
    }
    // -Dluka.previewNotes=<CHANGELOG.md>: the WHAT'S NEW page with those notes, at the top and scrolled down
    String notes = System.getProperty("luka.previewNotes");
    if (notes != null) {
      java.util.List<java.util.List<String>> releases = new java.util.ArrayList<>();
      for (String line : java.nio.file.Files.readAllLines(new File(notes).toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
        line = line.trim();
        if (line.startsWith("## ")) releases.add(new java.util.ArrayList<>(java.util.Collections.singletonList(line.substring(3))));
        else if (line.startsWith("- ") && !releases.isEmpty()) releases.get(releases.size() - 1).add(line.substring(2));
      }
      Field log = Manifests.class.getDeclaredField("changelog");
      log.setAccessible(true);
      log.set(null, releases.subList(0, Math.min(5, releases.size())));
      Field overlay = LauncherFrame.class.getDeclaredField("overlay"), scroll = LauncherFrame.class.getDeclaredField("notesScroll");
      overlay.setAccessible(true);
      scroll.setAccessible(true);
      for (int px : new int[] {0, 100000}) {
        BufferedImage img = new BufferedImage(f[0].getContentPane().getWidth(), f[0].getContentPane().getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int pass = 0; pass < 2; pass++) { // the first pass works out how far the notes can scroll
          SwingUtilities.invokeAndWait(() -> {
            try {
              Field max = LauncherFrame.class.getDeclaredField("notesMax");
              max.setAccessible(true);
              overlay.setInt(f[0], 3);
              scroll.setInt(f[0], Math.min(px, max.getInt(f[0])));
            } catch (ReflectiveOperationException e) {
              throw new IllegalStateException(e);
            }
            Graphics2D g = img.createGraphics();
            f[0].getContentPane().printAll(g);
            g.dispose();
          });
        }
        File png = new File(args[1] + "-whatsnew-" + (px == 0 ? "top" : "end") + ".png");
        ImageIO.write(img, "png", png);
        System.out.println("wrote " + png.getAbsolutePath());
      }
    }
    System.exit(0);
  }
}
