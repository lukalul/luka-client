package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.account.SkinApi;
import dev.cbui.gui.TwoStep;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.ImageBufferDownload;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The account's skin, from the title screen: the skin worn now on a turning player, and a new one picked from another
 * player's name, a link to a PNG, a PNG file or the skins folder; slim or classic arms are read from the picture. "Wear this skin" uploads it to the account
 * (so it shows in every client), "Default skin" takes it off. Needs a signed-in Microsoft account.
 */
public final class OnyxSkins extends GuiScreen {
  private static final float W = 780, H = 470;
  private static final int MAX_FILES = 3, MAX_RECENT = 16;

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) {
      this.x = x; this.y = y; this.w = w; this.h = h; this.action = action;
    }
  }

  /** A skin ready to show: the picture as read (for the upload) and as the game draws it (64 x 64). */
  private static final class Picked {
    final byte[] png;
    final BufferedImage drawn;
    final boolean slim;
    final String from;
    Picked(byte[] png, BufferedImage drawn, boolean slim, String from) {
      this.png = png; this.drawn = drawn; this.slim = slim; this.from = from;
    }
  }

  private final GuiScreen parent;
  private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "luka skin");
    t.setDaemon(true);
    return t;
  });
  private final String token;
  private final TwoStep resetConfirm = new TwoStep();
  private List<Hit> hits = new ArrayList<>();
  private float px, py;

  private String name = "";
  private boolean focus;
  /** The skin worn now (null: none or not known yet), and whether it is still being read. */
  private volatile Picked current;
  private volatile boolean loadingCurrent = true;
  /** The new skin, if one was picked; its arm model as chosen. */
  private volatile Picked candidate;
  private volatile boolean busy;
  private volatile String status = "";
  private volatile boolean statusBad;
  private List<File> files = new ArrayList<>();
  /** Skins worn before (newest first), kept in the skins folder's "recent" folder; their face textures by file. */
  private volatile List<Picked> recent = new ArrayList<>();
  private final java.util.Map<Picked, ResourceLocation> faces = new java.util.HashMap<>();

  /** The preview's texture and what it shows. */
  private DynamicTexture texture;
  private ResourceLocation textureLocation;
  private Picked shown;
  private ModelPlayer classicModel, slimModel;
  /** Turning: the angle, and a drag in progress (the pointer's x when it began, the angle then). */
  private float spin = 20, dragFrom = Float.NaN, dragSpin;
  private long lastFrame;
  private float[] preview = new float[4];

  public OnyxSkins(GuiScreen parent) {
    this.parent = parent;
    this.token = net.minecraft.client.Minecraft.getMinecraft().getSession().getToken();
  }

  private static File folder() {
    return new File(net.minecraft.client.Minecraft.getMinecraft().mcDataDir, "luka/skins");
  }

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    listFiles();
    worker.submit(this::loadRecent);
    if (!SkinApi.usable(token)) {
      loadingCurrent = false;
      say("Sign in with a Microsoft account in the launcher to change your skin.", true);
      return;
    }
    worker.submit(() -> {
      try {
        SkinApi.Skin s = SkinApi.current(token);
        current = s == null ? null : read(s.png, "Your skin now");
        // the skin worn when the screen opened is kept too, so it can be put back
        if (s != null) remember(s.png);
      } catch (Throwable error) {
        say(message(error), true);
      } finally {
        loadingCurrent = false;
      }
    });
  }

  @Override public void updateScreen() {
    if (parent instanceof dev.cbui.gui.LukaMainMenu) ((dev.cbui.gui.LukaMainMenu) parent).tickBackdrop();
  }

  @Override public void onGuiClosed() {
    if (parent instanceof dev.cbui.gui.LukaMainMenu) ((dev.cbui.gui.LukaMainMenu) parent).releaseBackdrop();
    Keyboard.enableRepeatEvents(false);
    worker.shutdownNow();
    if (textureLocation != null) mc.getTextureManager().deleteTexture(textureLocation);
    textureLocation = null;
    texture = null;
    for (ResourceLocation r : faces.values()) mc.getTextureManager().deleteTexture(r);
    faces.clear();
  }

  private static File recentFolder() {
    return new File(folder(), "recent");
  }

  /** Keeps a worn skin in the recent folder (named by its contents, so wearing it again only moves it to the front). */
  private void remember(byte[] png) {
    try {
      File dir = recentFolder();
      dir.mkdirs();
      StringBuilder name = new StringBuilder();
      for (byte b : java.security.MessageDigest.getInstance("SHA-1").digest(png)) name.append(String.format("%02x", b));
      File f = new File(dir, name + ".png");
      if (!f.exists()) Files.write(f.toPath(), png);
      f.setLastModified(System.currentTimeMillis());
      File[] all = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
      if (all != null && all.length > MAX_RECENT) {
        Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = MAX_RECENT; i < all.length; i++) all[i].delete();
      }
    } catch (Throwable error) {
      Cbui.reportOnce("recent skins", error);
    }
    loadRecent();
  }

  /** The recent skins, read again (on the worker). */
  private void loadRecent() {
    List<Picked> out = new ArrayList<>();
    File[] all = recentFolder().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
    if (all != null) {
      Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
      for (int i = 0; i < Math.min(MAX_RECENT, all.length); i++) {
        try { out.add(read(Files.readAllBytes(all[i].toPath()), "a skin you wore")); }
        catch (Throwable ignored) { }
      }
    }
    recent = out;
  }

  /** A recent skin's face texture (made on the game thread; the old ones dropped when the list changes). */
  private ResourceLocation face(Picked p, List<Picked> list) {
    ResourceLocation r = faces.get(p);
    if (r != null) return r;
    if (faces.size() > list.size() * 2) {
      for (java.util.Iterator<java.util.Map.Entry<Picked, ResourceLocation>> it = faces.entrySet().iterator(); it.hasNext();) {
        java.util.Map.Entry<Picked, ResourceLocation> e = it.next();
        if (!list.contains(e.getKey())) { mc.getTextureManager().deleteTexture(e.getValue()); it.remove(); }
      }
    }
    r = mc.getTextureManager().getDynamicTextureLocation("luka-skin-recent", new DynamicTexture(p.drawn));
    faces.put(p, r);
    return r;
  }

  private void listFiles() {
    List<File> out = new ArrayList<>();
    File[] all = folder().listFiles((dir, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
    if (all != null) {
      Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
      for (int i = 0; i < Math.min(MAX_FILES, all.length); i++) out.add(all[i]);
    }
    files = out;
  }

  private void say(String s, boolean bad) {
    status = s;
    statusBad = bad;
  }

  private static String message(Throwable error) {
    if (error instanceof SkinApi.Refused) return error.getMessage();
    return "Could not reach Minecraft's skin service. Try again in a moment.";
  }

  /** A skin picture checked and made ready to draw: 64 x 64 or the old 64 x 32. */
  private static Picked read(byte[] png, String from) throws Exception {
    BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
    if (image == null) throw new SkinApi.Refused("That file is not a picture.");
    int w = image.getWidth(), h = image.getHeight();
    if (w != 64 || (h != 64 && h != 32)) throw new SkinApi.Refused("A skin is 64 x 64 (or the old 64 x 32); that picture is " + w + " x " + h + ".");
    // Slim arms are 3 pixels wide: the strip a 4-pixel arm fills (right arm, x 54-55, rows 20-31) is left empty.
    boolean slim = h == 64;
    for (int yy = 20; yy < 32 && slim; yy++) slim = clear(image, 54, yy) && clear(image, 55, yy);
    BufferedImage drawn = new ImageBufferDownload().parseUserSkin(image);
    return new Picked(png, drawn, slim, from);
  }

  private static boolean clear(BufferedImage image, int x, int y) {
    return (image.getRGB(x, y) >>> 24) == 0;
  }

  private void pick(Picked p) {
    candidate = p;
    say("", false);
  }

  private static boolean link(String s) {
    String l = s.toLowerCase(Locale.ROOT);
    return l.startsWith("http://") || l.startsWith("https://");
  }

  private void lookUp() {
    final String n = name.trim();
    if (n.isEmpty() || busy) return;
    if (!link(n) && !n.matches("[A-Za-z0-9_]{1,16}")) { say("Type a player's name or a link to a skin PNG.", true); return; }
    focus = false;
    busy = true;
    say(link(n) ? "Getting the skin..." : "Looking up " + n + "...", false);
    worker.submit(() -> {
      try {
        if (link(n)) {
          pick(read(SkinApi.fromLink(n), "skin from a link"));
          return;
        }
        SkinApi.Skin s = SkinApi.ofPlayer(n);
        if (s == null) say(n + " wears the default skin.", true);
        else pick(read(s.png, n + "'s skin"));
      } catch (Throwable error) {
        say(message(error), true);
      } finally {
        busy = false;
      }
    });
  }

  private void loadFile(File f) {
    if (busy) return;
    busy = true;
    worker.submit(() -> {
      try {
        if (f.length() > 64 * 1024) throw new SkinApi.Refused("That file is too big for a skin.");
        pick(read(Files.readAllBytes(f.toPath()), f.getName()));
      } catch (Throwable error) {
        say(error instanceof SkinApi.Refused ? error.getMessage() : "Could not read " + f.getName() + ".", true);
      } finally {
        busy = false;
      }
    });
  }

  /** The system's file picker, on its own thread (the game keeps drawing). */
  private void chooseFile() {
    if (busy) return;
    busy = true;
    Thread t = new Thread(() -> {
      try {
        String path = pickPng();
        busy = false;
        if (path != null) loadFile(new File(path));
      } catch (Throwable error) {
        busy = false;
        say("The file picker did not open: put the PNG in the skins folder instead.", true);
      }
    }, "luka skin picker");
    t.setDaemon(true);
    t.start();
  }

  private static final String WINDOWS_PICKER = "[Console]::OutputEncoding = [Text.Encoding]::UTF8;"
      + "Add-Type -AssemblyName System.Windows.Forms;"
      + "$o = New-Object System.Windows.Forms.Form; $o.TopMost = $true;"
      + "$d = New-Object System.Windows.Forms.OpenFileDialog; $d.Title = 'Pick a skin (PNG)'; $d.Filter = 'PNG images (*.png)|*.png';"
      + "if ($d.ShowDialog($o) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Out.Write($d.FileName) }";

  /**
   * Asks the system's own file picker for a PNG (the game runs without Java's desktop toolkit, so its file dialog cannot
   * open): the Windows dialog through PowerShell, zenity or kdialog on Linux, AppleScript on macOS. Null when cancelled.
   */
  private static String pickPng() throws java.io.IOException, InterruptedException {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    List<List<String>> tries = new ArrayList<>();
    if (os.contains("win")) {
      tries.add(Arrays.asList("powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command", WINDOWS_PICKER));
    } else if (os.contains("mac")) {
      tries.add(Arrays.asList("osascript", "-e", "POSIX path of (choose file with prompt \"Pick a skin (PNG)\" of type {\"png\", \"public.png\"})"));
    } else {
      tries.add(Arrays.asList("zenity", "--file-selection", "--title=Pick a skin (PNG)", "--file-filter=PNG images | *.png *.PNG"));
      tries.add(Arrays.asList("kdialog", "--title", "Pick a skin (PNG)", "--getopenfilename", System.getProperty("user.home", "."), "*.png *.PNG|PNG images"));
    }
    java.io.IOException missing = null;
    for (List<String> command : tries) {
      Process p;
      try {
        p = new ProcessBuilder(command).redirectErrorStream(false).start();
      } catch (java.io.IOException notInstalled) {
        missing = notInstalled;
        continue;
      }
      p.getOutputStream().close();
      byte[] out = readAll(p.getInputStream());
      p.waitFor();
      String path = new String(out, java.nio.charset.StandardCharsets.UTF_8).trim();
      int line = path.indexOf('\n');
      if (line >= 0) path = path.substring(0, line).trim();
      return path.isEmpty() ? null : path;
    }
    throw missing != null ? missing : new java.io.IOException("no file picker");
  }

  private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buf = new byte[4096];
    for (int n; (n = in.read(buf)) > 0;) out.write(buf, 0, n);
    return out.toByteArray();
  }

  private void openFolder() {
    File f = folder();
    f.mkdirs();
    try {
      dev.cbui.feature.shotchat.ShotDesktop.open(f);
    } catch (Throwable error) {
      say("The folder is " + f.getAbsolutePath(), false);
    }
  }

  private void wear() {
    final Picked p = candidate;
    if (p == null || busy || !SkinApi.usable(token)) return;
    final boolean arms = p.slim;
    busy = true;
    say("Changing your skin...", false);
    worker.submit(() -> {
      try {
        SkinApi.upload(token, p.png, arms);
        current = new Picked(p.png, p.drawn, arms, "Your skin now");
        candidate = null;
        OnyxMainMenu.wearing(p.drawn);
        remember(p.png);
        say("Done. Servers show it after you join again.", false);
      } catch (Throwable error) {
        say(message(error), true);
      } finally {
        busy = false;
      }
    });
  }

  private void reset() {
    if (busy || !SkinApi.usable(token)) return;
    if (!resetConfirm.click("reset")) return;
    busy = true;
    say("Taking your skin off...", false);
    worker.submit(() -> {
      try {
        SkinApi.reset(token);
        current = null;
        candidate = null;
        OnyxMainMenu.wearing(null);
        say("Done: you wear the default skin.", false);
      } catch (Throwable error) {
        say(message(error), true);
      } finally {
        busy = false;
      }
    });
  }

  // ---- drawing

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null && parent instanceof dev.cbui.gui.LukaMainMenu) {
        GlStateManager.disableAlpha();
        ((dev.cbui.gui.LukaMainMenu) parent).drawBackdrop(width, height, partialTicks);
        GlStateManager.enableAlpha();
        drawRect(0, 0, width, height, 0x99000000);
      } else if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      else drawDefaultBackground();
      draw(mouseX, mouseY);
      drawPlayer();
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("onyx skins", error);
    }
  }

  private void hit(float x, float y, float w, float h, Runnable action) {
    hits.add(new Hit(x, y, w, h, action));
  }

  private void button(Onyx.Theme th, float x, float y, float w, float h, String label, boolean primary, boolean enabled, Runnable action) {
    boolean over = enabled && Onyx.inside(px, py, x, y, w, h);
    if (enabled) {
      Onyx.button(th, x, y, w, h, label, primary, over);
      hit(x, y, w, h, action);
    } else {
      Onyx.round(x, y, w, h, th.rs, th.button);
      Onyx.outline(x, y, w, h, th.rs, 1, th.line);
      Onyx.label(label, x, y, w, h, 14, true, th.muted);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
    lastFrame = now;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    float w = Math.min(W, sw - 40), h = Math.min(H, sh - 40);
    float x = (sw - w) / 2, y = (sh - h) / 2;
    hits = new ArrayList<>();
    Onyx.panel(th, x, y, w, h, th.r);
    hit(x, y, w, h, null);
    boolean blink = (now / 500) % 2 == 0;
    boolean signedIn = SkinApi.usable(token);

    // Header.
    Onyx.backArrow(x + 23, y + 31, Onyx.inside(px, py, x + 8, y + 16, 30, 30) ? th.text : th.muted);
    hit(x + 8, y + 16, 30, 30, () -> mc.displayGuiScreen(parent));
    Onyx.text("Skin", x + 44, y + 20, 20, true, th.text);
    Onyx.text("Changes your Minecraft skin, in every client.", x + 44, y + 46, 12, false, th.muted);

    // The preview, left.
    float bx = x + 24, by = y + 78, bw = Math.min(300, w * 0.4f), bh = h - 78 - 24;
    preview = new float[] { bx, by, bw, bh };
    Onyx.round(bx, by, bw, bh, th.rs, Onyx.alpha(th.text, 0x0C));
    Onyx.outline(bx, by, bw, bh, th.rs, 1, th.line);
    Picked p = candidate != null ? candidate : current;
    String caption = candidate != null ? "New: " + candidate.from : loadingCurrent ? "Reading your skin..." : current != null ? "Your skin now" : signedIn ? "Default skin" : "";
    Onyx.label(caption, bx, by + 10, bw, 20, 13, true, candidate != null ? th.accent : th.muted);
    if (p != null) Onyx.label(p.slim ? "Slim arms" : "Classic arms", bx, by + bh - 28, bw, 20, 12, false, th.muted);
    hit(bx, by, bw, bh, null);
    if (Float.isNaN(dragFrom)) spin += dt * 30;
    showTexture(p);

    // The choices, right.
    float rx = bx + bw + 28, rw = x + w - 24 - rx, yy = by;
    Onyx.text("A PLAYER OR A LINK", rx, yy, 12, false, th.muted);
    yy += 20;
    float lw = 110;
    Onyx.field(th, rx, yy, rw - lw - 10, 36, name, "Name, or a link to a skin PNG", focus, blink);
    hit(rx, yy, rw - lw - 10, 36, () -> focus = true);
    button(th, rx + rw - lw, yy, lw, 36, "Look up", false, !busy && !name.trim().isEmpty(), this::lookUp);
    yy += 36 + 22;

    Onyx.text("FROM A FILE", rx, yy, 12, false, th.muted);
    yy += 20;
    float half = (rw - 10) / 2;
    button(th, rx, yy, half, 34, "Choose PNG...", false, !busy, this::chooseFile);
    button(th, rx + half + 10, yy, half, 34, "Skins folder", false, true, () -> { openFolder(); listFiles(); });
    yy += 34 + 8;
    if (files.isEmpty()) {
      Onyx.text(Onyx.fit("PNG files in the skins folder show here.", 12, false, rw), rx + 2, yy + 4, 12, false, th.muted);
      yy += 24;
    }
    for (File f : files) {
      boolean over = Onyx.inside(px, py, rx, yy, rw, 26);
      if (over) Onyx.round(rx, yy, rw, 26, th.rs, Onyx.alpha(th.text, 0x14));
      Onyx.text(Onyx.fit(f.getName(), 13, false, rw - 20), rx + 10, yy + 5, 13, false, over ? th.text : th.muted);
      hit(rx, yy, rw, 26, () -> loadFile(f));
      yy += 28;
    }
    yy += 10;

    // Skins worn before: faces, newest first (as many as fit).
    float ay = y + h - 24 - 40;
    List<Picked> worn = recent;
    float tile = 34, gap = 8;
    if (!worn.isEmpty() && ay - 30 - yy >= 20 + tile) {
      Onyx.text("WORN BEFORE", rx, yy, 12, false, th.muted);
      yy += 20;
      int fit = (int) ((rw + gap) / (tile + gap));
      for (int i = 0; i < Math.min(fit, worn.size()); i++) {
        final Picked r = worn.get(i);
        float tx = rx + i * (tile + gap);
        boolean over = Onyx.inside(px, py, tx, yy, tile, tile);
        boolean on = candidate == r || (candidate == null && current != null && java.util.Arrays.equals(current.png, r.png));
        Onyx.round(tx, yy, tile, tile, th.rs, on ? th.selected : Onyx.alpha(th.text, over ? 0x24 : 0x10));
        if (on || over) Onyx.outline(tx, yy, tile, tile, th.rs, 1, on ? th.accent : th.line);
        ResourceLocation f = face(r, worn);
        Onyx.image(f, tx + 5, yy + 5, tile - 10, tile - 10, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f);
        Onyx.image(f, tx + 4, yy + 4, tile - 8, tile - 8, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f);
        hit(tx, yy, tile, tile, () -> pick(r));
      }
    }

    // Status and the two actions, at the bottom.
    String s = status;
    if (!s.isEmpty()) Onyx.text(Onyx.fit(s, 13, false, rw), rx, ay - 26, 13, false, statusBad ? 0xFFFF8A9A : th.text);
    boolean armed = resetConfirm.armed("reset");
    button(th, rx, ay, half, 40, armed ? "Click again" : "Default skin", false, signedIn && !busy && (current != null || loadingCurrent), this::reset);
    button(th, rx + half + 10, ay, half, 40, busy ? "Working..." : "Wear this skin", true, signedIn && !busy && candidate != null, this::wear);
    Onyx.end();
  }

  /** The preview texture follows the skin shown (made on the game thread). */
  private void showTexture(Picked p) {
    if (p == shown) return;
    shown = p;
    if (textureLocation != null) mc.getTextureManager().deleteTexture(textureLocation);
    textureLocation = null;
    texture = null;
    if (p == null) return;
    texture = new DynamicTexture(p.drawn);
    textureLocation = mc.getTextureManager().getDynamicTextureLocation("luka-skin-preview", texture);
  }

  /** The player in the preview box, turning (drag to turn it by hand). Default skin: Steve or Alex by the account. */
  private void drawPlayer() {
    boolean arms = candidate != null ? candidate.slim : current != null && current.slim;
    ResourceLocation skin = textureLocation;
    if (skin == null) {
      if (loadingCurrent || !SkinApi.usable(token)) return;
      java.util.UUID id = mc.getSession().getProfile().getId();
      skin = id == null ? net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkinLegacy() : net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin(id);
      arms = id != null && "slim".equals(net.minecraft.client.resources.DefaultPlayerSkin.getSkinType(id));
    }
    if (classicModel == null) {
      classicModel = new ModelPlayer(0, false);
      slimModel = new ModelPlayer(0, true);
    }
    ModelPlayer model = arms ? slimModel : classicModel;
    // Onyx units to the GUI's own scaled pixels.
    float toGui = Onyx.k() / new ScaledResolution(mc).getScaleFactor();
    float cx = (preview[0] + preview[2] / 2) * toGui;
    float feet = (preview[1] + preview[3] - 34) * toGui;
    float size = (preview[3] - 90) / 2.0f * toGui;
    GlStateManager.pushMatrix();
    GlStateManager.enableDepth();
    GlStateManager.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
    GlStateManager.translate(cx, feet, 200);
    GlStateManager.scale(size, size, -size);
    GlStateManager.rotate(-12, 1, 0, 0);
    GlStateManager.rotate(spin, 0, 1, 0);
    GlStateManager.translate(0, -1.5f, 0);
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableRescaleNormal();
    GlStateManager.enableAlpha();
    GlStateManager.alphaFunc(516, 0.1f);
    GlStateManager.enableBlend();
    GlStateManager.disableCull();
    RenderHelper.enableStandardItemLighting();
    mc.getTextureManager().bindTexture(skin);
    pose(model);
    float scale = 0.0625f;
    for (ModelRenderer part : new ModelRenderer[] { model.bipedHead, model.bipedBody, model.bipedRightArm, model.bipedLeftArm,
        model.bipedRightLeg, model.bipedLeftLeg, model.bipedHeadwear, model.bipedBodyWear, model.bipedRightArmwear,
        model.bipedLeftArmwear, model.bipedRightLegwear, model.bipedLeftLegwear })
      part.render(scale);
    RenderHelper.disableStandardItemLighting();
    GlStateManager.enableCull();
    GlStateManager.disableRescaleNormal();
    GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
    GlStateManager.disableTexture2D();
    GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
    GlStateManager.disableDepth();
    GlStateManager.popMatrix();
    GlStateManager.color(1, 1, 1, 1);
  }

  /** Standing, arms a little out, every layer showing. */
  private static void pose(ModelPlayer m) {
    ModelRenderer[] all = { m.bipedHead, m.bipedHeadwear, m.bipedBody, m.bipedBodyWear, m.bipedRightArm, m.bipedRightArmwear,
        m.bipedLeftArm, m.bipedLeftArmwear, m.bipedRightLeg, m.bipedRightLegwear, m.bipedLeftLeg, m.bipedLeftLegwear };
    for (ModelRenderer r : all) {
      r.rotateAngleX = 0;
      r.rotateAngleY = 0;
      r.rotateAngleZ = 0;
      r.showModel = true;
      r.isHidden = false;
    }
    m.bipedRightArm.rotateAngleZ = m.bipedRightArmwear.rotateAngleZ = 0.1f;
    m.bipedLeftArm.rotateAngleZ = m.bipedLeftArmwear.rotateAngleZ = -0.1f;
  }

  // ---- input

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      if (button != 0) return;
      if (Onyx.inside(px, py, preview[0], preview[1], preview[2], preview[3])) {
        dragFrom = px;
        dragSpin = spin;
      }
      Hit h = null;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit c = hits.get(i);
        if (Onyx.inside(px, py, c.x, c.y, c.w, c.h)) { h = c; break; }
      }
      focus = false;
      if (h == null || h.action == null) return;
      mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0f));
      h.action.run();
    } catch (Throwable error) {
      Cbui.reportOnce("onyx skins click", error);
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long held) {
    if (!Float.isNaN(dragFrom)) spin = dragSpin + (Onyx.units(mouseX) - dragFrom) * 1.2f;
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    dragFrom = Float.NaN;
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    if (!Mouse.isButtonDown(0)) dragFrom = Float.NaN;
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) { mc.displayGuiScreen(parent); return; }
    boolean enter = key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER;
    if (enter) { if (focus) lookUp(); return; }
    if (!focus) return;
    if (key == Keyboard.KEY_BACK) { if (!name.isEmpty()) name = name.substring(0, name.length() - 1); return; }
    boolean paste = key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown();
    String add = paste ? GuiScreen.getClipboardString() : String.valueOf(c);
    for (int i = 0; add != null && i < add.length() && name.length() < 400; i++) {
      char ch = add.charAt(i);
      if (ch > 32 && ch != 127) name += ch;
    }
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }
}
