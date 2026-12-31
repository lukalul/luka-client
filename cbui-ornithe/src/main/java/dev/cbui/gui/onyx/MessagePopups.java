package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import dev.cbui.social.LukaNet;
import dev.cbui.social.MessageLimit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ResourceLocation;

/**
 * A friend's message as a small pop-up at the top right (or a chat line): their face, name and what they wrote. More
 * messages of the same friend go into the pop-up that is there; {@link MessageLimit} holds back what would be too much.
 */
public final class MessagePopups {
  private static final float W = 300, H = 58, GAP = 8;
  private static final long SHOW = 6000, LONGEST = 15_000, SLIDE = 220;
  private static final int MOST = 3;

  private static final class Popup {
    final LukaNet.Person from;
    String name, text;
    int count;
    /** Not a friend's message: shown whatever the message settings say. */
    boolean notice;
    final long born = System.currentTimeMillis();
    long until = born + SHOW;
    Popup(LukaNet.Person from, String name, String text, int count) {
      this.from = from; this.name = name; this.text = text; this.count = count;
    }
  }

  private static final List<Popup> popups = new ArrayList<>();
  private static final List<String> lines = new ArrayList<>();
  private static final MessageLimit limit = new MessageLimit();
  private static boolean sound;

  private MessagePopups() {}

  private static LukaOnlineModule module() {
    LukaOnlineModule m = Features.get(LukaOnlineModule.class);
    return m != null && m.enabled() && m.messagesShown() ? m : null;
  }

  /** New messages of one friend, the last one's text; from any thread. */
  public static synchronized void arrived(LukaNet.Person from, String text, int count) {
    LukaOnlineModule m = module();
    if (m == null) return;
    long now = System.currentTimeMillis();
    for (Popup p : popups) {
      if (p.from == null || !p.from.uuid.equals(from.uuid) || now >= p.until) continue;
      p.text = text;
      p.count += count;
      p.until = Math.min(p.born + LONGEST, now + SHOW);
      return;
    }
    if (!limit.allow(from.uuid, count, now, m.messagesPerMinute())) return;
    if (m.messagesInChat()) lines.add("\u00a75[luka] \u00a7f" + from.name + "\u00a77: \u00a7f" + text + (count > 1 ? " \u00a77(+" + (count - 1) + ")" : ""));
    else add(new Popup(from, from.name, text, count));
    if (m.messageSound() && limit.sound(now)) sound = true;
  }

  /** A short notice of luka's own in the same place. */
  public static synchronized void notice(String title, String text) {
    Popup p = new Popup(null, title, text, 1);
    p.notice = true;
    add(p);
  }

  private static void add(Popup p) {
    popups.add(p);
    while (popups.size() > MOST) popups.remove(0);
  }

  /** That conversation was opened. */
  public static synchronized void read(String uuid) {
    limit.read(uuid);
    for (Iterator<Popup> it = popups.iterator(); it.hasNext(); ) {
      Popup p = it.next();
      if (p.from != null && p.from.uuid.equals(uuid)) it.remove();
    }
  }

  public static synchronized void clear() {
    popups.clear();
    lines.clear();
    limit.clear();
    sound = false;
  }

  /** Every client tick: the sound, the chat lines and, once a minute, how many were held back. */
  public static synchronized void tick() {
    LukaOnlineModule m = module();
    if (m == null) {
      if (!popups.isEmpty() || !lines.isEmpty()) {
        List<Popup> notices = new ArrayList<>();
        for (Popup p : popups) if (p.notice) notices.add(p);
        clear();
        popups.addAll(notices);
      }
      return;
    }
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null) return;
    Map<String, Integer> held = limit.report(System.currentTimeMillis());
    if (!held.isEmpty()) {
      int n = 0;
      for (int c : held.values()) n += c;
      String who = held.size() == 1 ? LukaNet.nameOf(held.keySet().iterator().next()) : held.size() + " friends";
      String said = n + " more message" + (n == 1 ? "" : "s");
      if (m.messagesInChat()) lines.add("\u00a75[luka] \u00a77" + said + " from " + who + " in Friends");
      else add(new Popup(null, who, said, n));
    }
    for (String line : lines) mc.thePlayer.addChatMessage(new ChatComponentText(line));
    lines.clear();
    if (sound) {
      sound = false;
      mc.getSoundHandler().playSound(PositionedSoundRecord.create(new ResourceLocation("random.pop"), 1.4f));
    }
  }

  /** Over the HUD, every frame. */
  public static void draw() {
    if (popups.isEmpty() || dev.cbui.input.InputTrack.replaying()) return;
    try {
      List<Popup> now;
      synchronized (MessagePopups.class) {
        long t = System.currentTimeMillis();
        for (Iterator<Popup> it = popups.iterator(); it.hasNext(); ) if (t >= it.next().until + SLIDE) it.remove();
        now = new ArrayList<>(popups);
      }
      if (now.isEmpty() || Minecraft.getMinecraft().currentScreen instanceof OnyxFriends) return;
      Onyx.begin(Onyx.OVERLAY);
      Onyx.Theme th = Onyx.theme();
      float y = 14;
      for (Popup p : now) y += one(th, p, y);
      Onyx.end();
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("message popups", error);
    }
  }

  private static float one(Onyx.Theme th, Popup p, float y) {
    long t = System.currentTimeMillis();
    float in = Math.min(1, (t - p.born) / (float) SLIDE), out = Math.min(1, Math.max(0, t - p.until) / (float) SLIDE);
    float show = Math.min(1 - (1 - in) * (1 - in), 1 - out * out);
    float x = Onyx.width() - 14 - W + (1 - show) * (W + 30);
    Onyx.round(x, y, W, H, th.r, 0xB0000000);
    Onyx.round(x, y, W, H, th.r, th.panel);
    Onyx.outline(x, y, W, H, th.r, 1, th.line);
    float tx = x + 14;
    if (p.from != null) {
      OnyxFriends.head(p.from, x + 13, y + 14, 30, false);
      tx = x + 54;
    }
    float room = x + W - 14 - tx;
    if (p.count > 1 && p.from != null) {
      String n = p.count > 99 ? "99+" : String.valueOf(p.count);
      float bw = Onyx.width(n, 11, true) + 12;
      Onyx.round(x + W - 12 - bw, y + 9, bw, 17, 8.5f, 0xFFB26FFF);
      Onyx.centred(n, x + W - 12 - bw / 2, y + 11, 11, true, 0xFFFFFFFF);
      Onyx.text(Onyx.fit(p.name, 13.5f, true, room - bw - 6), tx, y + 10, 13.5f, true, th.text);
    } else {
      Onyx.text(Onyx.fit(p.name, 13.5f, true, room), tx, y + 10, 13.5f, true, th.text);
    }
    Onyx.text(Onyx.fit(p.text, 12.5f, false, room), tx, y + 31, 12.5f, false, th.muted);
    return (H + GAP) * show;
  }

  /** Test aid: as if {@code from} had sent this many messages. */
  public static void test(String many) {
    com.google.gson.JsonObject o = new com.google.gson.JsonObject();
    o.addProperty("uuid", "069a79f4-44e9-4726-a5be-fca90e38aaf5");
    o.addProperty("name", "Notch");
    int n = Integer.parseInt(many);
    for (int i = 1; i <= n; i++) arrived(new LukaNet.Person(o), "Message " + i + ": are you coming to the next game?", 1);
  }
}
