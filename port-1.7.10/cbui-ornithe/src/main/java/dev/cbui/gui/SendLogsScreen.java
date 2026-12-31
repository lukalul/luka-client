package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.report.LogSender;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiScreen;
import dev.luka.compat.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;

/**
 * "Send logs" (luka's title screen): the player ticks what to send (LogSender.Part), may write what went
 * wrong, and presses SEND; the zip goes to luka's team (api.luka.wtf, then Discord). Shows the report id to quote, puts it on
 * the clipboard and offers a COPY ID button.
 */
public final class SendLogsScreen extends GuiScreen {
  private static final float PANEL_W = 460, HEAD = 84, ROW_H = 36, FOOT = 176;
  private static final int GREEN = 0xFF32D38F, RED = 0xFFFF6B6B;
  private static final int LONGEST = 300;

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) { this.x = x; this.y = y; this.w = w; this.h = h; this.action = action; }
  }

  private final GuiScreen parent;
  private final Set<LogSender.Part> picked = EnumSet.allOf(LogSender.Part.class);
  private final float[] shown = new float[LogSender.Part.values().length];
  private List<Hit> hits = new ArrayList<Hit>();
  private String note = "";
  private boolean focus;
  private float px, py;
  private long last;
  private String gpu = "";
  private volatile boolean sending;
  private volatile String status = "";
  private volatile int statusColor; // 0: the menu's quiet grey
  private volatile String sentId;
  private volatile boolean copyPending; // the send thread asks, the game thread copies
  private long copiedAt;

  public SendLogsScreen(GuiScreen parent) {
    this.parent = parent;
  }

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    try {
      gpu = String.valueOf(org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER));
    } catch (Throwable ignored) {
      gpu = "";
    }
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
  }

  @Override public void updateScreen() {
    if (copyPending) {
      copyPending = false;
      copyId();
    }
  }

  @Override public boolean doesGuiPauseGame() { return false; }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null && parent instanceof LukaMainMenu) {
        GlStateManager.disableAlpha();
        ((LukaMainMenu) parent).drawBackdrop(width, height, partialTicks);
        GlStateManager.enableAlpha();
        drawRect(0, 0, width, height, 0x99000000);
      } else if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0D, 0xFF141416);
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("send logs screen", error);
      mc.displayGuiScreen(parent);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float step = last == 0 ? 1 : Math.min(1, (now - last) / 110f);
    last = now;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, th.dim);
    hits = new ArrayList<Hit>();
    LogSender.Part[] parts = LogSender.Part.values();
    float w = Math.min(PANEL_W, sw - 24), room = sh - 24 - HEAD - FOOT;
    // on a low window the rows move together
    float rowH = Math.min(ROW_H, room / parts.length), h = HEAD + parts.length * rowH + FOOT;
    float x = (sw - w) / 2, y = (sh - h) / 2, in = w - 40;
    Onyx.panel(th, x, y, w, h, th.r);

    boolean back = over(x + 12, y + 14, 160, 32);
    Onyx.backArrow(x + 26, y + 31, back ? th.text : th.muted);
    Onyx.text("Send logs", x + 42, y + 19, 18, true, th.text);
    hit(x + 12, y + 14, 160, 32, this::close);
    Onyx.text(Onyx.fit("Never sent: account details, passwords, game chat", 12.5f, false, in), x + 20, y + 54, 12.5f, false, th.muted);

    float ry = y + HEAD;
    for (int i = 0; i < parts.length; i++, ry += rowH) {
      final LogSender.Part part = parts[i];
      boolean on = picked.contains(part);
      shown[i] = on ? Math.min(1, shown[i] + step) : Math.max(0, shown[i] - step);
      if (over(x + 10, ry, w - 20, rowH - 2)) Onyx.round(x + 10, ry, w - 20, rowH - 2, th.rs, th.selected);
      Onyx.text(Onyx.fit(part.label, 14, false, in - 52), x + 20, Onyx.middle(ry + rowH / 2 - 1, 14), 14, false, on ? th.text : th.muted);
      Onyx.toggle(th, x + w - 20 - 38, ry + rowH / 2 - 12, shown[i]);
      hit(x + 10, ry, w - 20, rowH - 2, () -> { if (!picked.remove(part)) picked.add(part); });
    }

    float fy = y + h - FOOT + 10;
    Onyx.field(th, x + 20, fy, in, 38, note, "What went wrong? (optional)", focus, now / 500 % 2 == 0);
    hit(x + 20, fy, in, 38, () -> focus = true);
    float sy = fy + 48;
    for (String line : wrap(status, in)) {
      Onyx.text(line, x + 20, sy, 12.5f, false, statusColor == 0 ? th.muted : statusColor);
      sy += 18;
    }
    float by = y + h - 58, bw = (in - 8) / 2;
    if (sentId != null) {
      Onyx.button(th, x + 20, by, bw, 38, now - copiedAt < 1500 ? "Copied" : "Copy report id", false, over(x + 20, by, bw, 38));
      hit(x + 20, by, bw, 38, this::copyId);
    } else {
      Onyx.button(th, x + 20, by, bw, 38, "Cancel", false, over(x + 20, by, bw, 38));
      hit(x + 20, by, bw, 38, this::close);
    }
    boolean can = !sending && !picked.isEmpty();
    Onyx.button(th, x + 28 + bw, by, bw, 38, sending ? "Sending..." : sentId != null ? "Send again" : "Send", can, can && over(x + 28 + bw, by, bw, 38));
    if (can) hit(x + 28 + bw, by, bw, 38, this::send);
    Onyx.end();
  }

  private boolean over(float x, float y, float w, float h) {
    return Onyx.inside(px, py, x, y, w, h);
  }

  private void hit(float x, float y, float w, float h, Runnable action) {
    hits.add(new Hit(x, y, w, h, action));
  }

  private void close() {
    mc.displayGuiScreen(parent);
  }

  private static List<String> wrap(String text, float width) {
    List<String> out = new ArrayList<String>();
    StringBuilder line = new StringBuilder();
    for (String word : text.split(" ")) {
      String trial = line.length() == 0 ? word : line + " " + word;
      if (Onyx.width(trial, 12.5f, false) > width && line.length() > 0) {
        out.add(line.toString());
        line = new StringBuilder(word);
      } else {
        line = new StringBuilder(trial);
      }
    }
    if (line.length() > 0) out.add(Onyx.fit(line.toString(), 12.5f, false, width));
    return out.size() > 2 ? out.subList(0, 2) : out;
  }

  private void send() {
    if (sending) return;
    sending = true;
    sentId = null;
    status = "Sending...";
    statusColor = 0;
    final String text = note;
    final Set<LogSender.Part> parts = EnumSet.noneOf(LogSender.Part.class);
    parts.addAll(picked);
    final String renderer = dev.cbui.render.VulkanApi.loaded() ? "vulkan" : "normal";
    final List<String> mods = new ArrayList<String>();
    try {
      for (net.fabricmc.loader.api.ModContainer m : net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods()) {
        mods.add(m.getMetadata().getId() + " " + m.getMetadata().getVersion().getFriendlyString());
      }
      java.util.Collections.sort(mods);
    } catch (Throwable ignored) {
      // not on Fabric's loader: no mod list
    }
    final java.io.File game = mc.mcDataDir;
    final String card = gpu;
    Thread t = new Thread(new Runnable() {
      @Override public void run() {
        try {
          LogSender sender = new LogSender(game);
          byte[] zip = sender.build(text, parts, renderer, card, mods);
          String id = sender.send(zip);
          sentId = id;
          copyPending = true;
          status = "Sent. Your report id is " + id + " (copied). Paste it to luka's team on Discord.";
          statusColor = GREEN;
        } catch (Throwable e) {
          status = "Could not send the logs: " + (e.getMessage() == null ? e.toString() : e.getMessage());
          statusColor = RED;
        } finally {
          sending = false;
        }
      }
    }, "luka-send-logs");
    t.setDaemon(true);
    t.start();
  }

  private void copyId() {
    String id = sentId;
    if (id == null) return;
    try {
      GuiScreen.setClipboardString(id);
      copiedAt = System.currentTimeMillis();
    } catch (Throwable ignored) {
      // no clipboard: the id is still on screen
    }
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      focus = false;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit h = hits.get(i);
        if (!over(h.x, h.y, h.w, h.h)) continue;
        mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("gui.button.press"), 1.0f));
        h.action.run();
        return;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("send logs click", error);
    }
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      close();
      return;
    }
    if (!focus) return;
    if (key == Keyboard.KEY_BACK) {
      if (!note.isEmpty()) note = note.substring(0, note.length() - 1);
      return;
    }
    String add = key == Keyboard.KEY_V && isCtrlKeyDown() ? getClipboardString() : String.valueOf(c);
    StringBuilder text = new StringBuilder(note);
    for (int i = 0; add != null && i < add.length() && text.length() < LONGEST; i++) {
      if (net.minecraft.util.ChatAllowedCharacters.isAllowedCharacter(add.charAt(i))) text.append(add.charAt(i));
    }
    note = text.toString();
  }
}
