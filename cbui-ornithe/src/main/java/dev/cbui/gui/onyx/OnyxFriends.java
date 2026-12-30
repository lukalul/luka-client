package dev.cbui.gui.onyx;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import dev.cbui.gui.FriendsScreen;
import dev.cbui.gui.TwoStep;
import dev.cbui.social.LukaNet;
import dev.cbui.social.Ranks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Luka Online's friends as an overlay in the Onyx look (as idek draws it): a panel sliding in at the right over the game,
 * opened and closed with Shift+Tab. Adding by name at the top; requests, then online and offline friends, each row a skin
 * face, the name and where they are. A row's buttons show on hover: Join their server, Remove (a second click).
 * A click on a friend opens the conversation in the same panel (200 characters, friends only), with a count of unread
 * messages on the row. A click beside the panel, Esc or Shift+Tab again closes it (Esc in a conversation goes back).
 */
public final class OnyxFriends extends GuiScreen {
  private static final float PANEL_W = 340, ROW_H = 46;
  private static final int GREEN = 0xFF4DDB6A, RED = 0xFFFF6B6B, UNREAD = 0xFFB26FFF;
  /** Rows of a skin texture: 1.8.9 skins are 64 x 64 (old 64 x 32 ones are converted when loaded). */
  private static final float SKIN_H = 64;

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    final boolean sound;
    Hit(float x, float y, float w, float h, Runnable action, boolean sound) {
      this.x = x; this.y = y; this.w = w; this.h = h; this.action = action; this.sound = sound;
    }
  }

  private final GuiScreen parent;
  private List<Hit> hits = new ArrayList<>();
  private float bandTop = 0, bandBottom = -1;
  private float px, py;
  private long opened;
  private float scroll;
  /** The mouse is on a friend whose conversation a click opens. */
  private boolean hint;
  private String name = "";
  private boolean focus;
  private final TwoStep removeConfirm = new TwoStep();
  /** The open conversation (null: the list), the message being written, its focus, how far it is scrolled up. */
  private LukaNet.Person chat;
  private String draft = "";
  private boolean draftFocus;
  private float chatScroll;
  /** A message was sent and its outcome is not known yet; the last refusal shown in the conversation. */
  private boolean awaiting;
  private String chatError = "";
  /** The conversation's bubbles as last laid out, and for which messages and width. */
  private List<Object[]> laid = Collections.emptyList();
  private long laidKey = Long.MIN_VALUE;

  public OnyxFriends(GuiScreen parent) {
    this.parent = parent;
  }

  // ---- Shift+Tab

  private static volatile boolean wanted;

  /** Every key press in the game (KeyBinding.onTick): Shift+Tab with no screen open asks for the panel. */
  public static void keyDown(int key) {
    if (key != Keyboard.KEY_TAB || !shiftTab()) return;
    if (!Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) && !Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.currentScreen == null && mc.theWorld != null) wanted = true;
  }

  /** Settings > General > Keys: Shift+Tab opens the panel (on unless turned off). */
  public static boolean shiftTab() {
    return OnyxOptions.flag("friendsShiftTab", true);
  }

  /**
   * Every client tick: opens the panel asked for by {@link #keyDown}. Opened here, after the key loop, so the same Tab
   * press does not reach the new screen and close it again.
   */
  public static void tick() {
    if (!wanted) return;
    wanted = false;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.currentScreen == null && mc.theWorld != null) mc.displayGuiScreen(new FriendsScreen(null)); // Onyx.swap makes it this panel
  }

  // ---- skin faces

  private static final Map<String, ResourceLocation> FACES = new ConcurrentHashMap<>();
  private static final Map<String, MinecraftProfileTexture> FACE_READY = new ConcurrentHashMap<>();
  private static final Set<String> FACE_ASKED = ConcurrentHashMap.newKeySet();
  private static ExecutorService faceWorker;

  /** The player's skin (their own, else the default one of their UUID while it loads or without one). */
  private static ResourceLocation skin(String uuid, String playerName) {
    ResourceLocation done = FACES.get(uuid);
    if (done != null) return done;
    Minecraft mc = Minecraft.getMinecraft();
    UUID id;
    try { id = UUID.fromString(uuid); } catch (RuntimeException bad) { return net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkinLegacy(); }
    MinecraftProfileTexture ready = FACE_READY.remove(uuid);
    if (ready != null) {
      try {
        ResourceLocation loaded = mc.getSkinManager().loadSkin(ready, MinecraftProfileTexture.Type.SKIN);
        FACES.put(uuid, loaded);
        return loaded;
      } catch (Throwable error) {
        Cbui.reportOnce("onyx friends face", error);
      }
    }
    // a player in this server's tab list: their skin is here already
    try {
      if (mc.getNetHandler() != null) {
        net.minecraft.client.network.NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(id);
        if (info != null && info.hasLocationSkin()) return info.getLocationSkin();
      }
    } catch (Throwable ignored) { }
    if (FACE_ASKED.add(uuid)) {
      final com.mojang.authlib.minecraft.MinecraftSessionService service = mc.getSessionService();
      final GameProfile profile = new GameProfile(id, playerName == null || playerName.isEmpty() ? "?" : playerName);
      synchronized (FACES) {
        if (faceWorker == null) faceWorker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "luka friend faces"); t.setDaemon(true); return t; });
      }
      faceWorker.execute(() -> {
        try {
          GameProfile filled = service.fillProfileProperties(profile, false);
          MinecraftProfileTexture t = service.getTextures(filled, false).get(MinecraftProfileTexture.Type.SKIN);
          if (t != null) FACE_READY.put(uuid, t);
        } catch (Throwable ignored) {
          // asked once a run: no skin (or no answer) keeps the default face
        }
      });
    }
    return net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin(id);
  }

  /** The skin face with its hat layer; dimmed for offline friends. */
  static void head(LukaNet.Person p, float x, float y, float s, boolean dim) {
    face(p.uuid, p.name, x, y, s);
    if (dim) Onyx.rect(x - 1, y - 1, s + 2, s + 2, 0x80000000);
  }

  /** A player's face; without a UUID the default one. */
  static void face(String uuid, String playerName, float x, float y, float s) {
    ResourceLocation skin = skin(uuid, playerName);
    if (skin == null) return;
    Onyx.image(skin, x, y, s, s, 8 / 64f, 8 / SKIN_H, 16 / 64f, 16 / SKIN_H);
    Onyx.image(skin, x - 1, y - 1, s + 2, s + 2, 40 / 64f, 8 / SKIN_H, 48 / 64f, 16 / SKIN_H);
  }

  // ---- screen

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    if (opened == 0) opened = System.currentTimeMillis();
    LukaNet.fastFriends(true);
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    LukaNet.fastFriends(false);
    LukaNet.openChat("");
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }

  private static boolean moduleOn() {
    LukaOnlineModule m = Features.get(LukaOnlineModule.class);
    return m != null && m.enabled();
  }

  private void hit(float x, float y, float w, float h, Runnable action, boolean sound) {
    if (bandBottom > bandTop) {
      float y0 = Math.max(y, bandTop), y1 = Math.min(y + h, bandBottom);
      if (y1 <= y0) return;
      y = y0;
      h = y1 - y0;
    }
    hits.add(new Hit(x, y, w, h, action, sound));
  }

  private boolean over(float x, float y, float w, float h) {
    return Onyx.inside(px, py, x, y, w, h);
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("onyx friends", error);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    // the game stays in view: only a shade towards the panel
    if (mc.theWorld != null) Onyx.gradientAcross(sw * 0.45f, 0, sw * 0.55f, sh, 0x00000000, 0x70000000);
    hits = new ArrayList<>();
    bandBottom = -1;
    float t = dev.cbui.config.GlobalOptions.menuAnimations ? Math.min(1, (now - opened) / 160f) : 1;
    float ease = 1 - (1 - t) * (1 - t) * (1 - t);
    float w = PANEL_W, h = sh - 40;
    float x = sw - 20 - w + (1 - ease) * (w + 30), y = 20;
    // darker under the glass over a world: the HUD drawn below the screen (keystrokes, CPS) stays out of the way
    if (mc.theWorld != null) Onyx.round(x, y, w, h, th.r, 0xB0000000);
    Onyx.panel(th, x, y, w, h, th.r);
    hit(x, y, w, h, null, false);
    boolean blink = (now / 500) % 2 == 0;
    if (chat != null) drawChat(th, x, y, w, h, blink);
    else drawList(th, x, y, w, h, blink);
    Onyx.end();
  }

  private static List<LukaNet.Person> sorted(List<LukaNet.Person> in) {
    List<LukaNet.Person> out = new ArrayList<>(in);
    Collections.sort(out, new Comparator<LukaNet.Person>() {
      @Override public int compare(LukaNet.Person a, LukaNet.Person b) {
        if (a.online != b.online) return a.online ? -1 : 1;
        int pa = Ranks.get(a.rank).priority, pb = Ranks.get(b.rank).priority;
        if (pa != pb) return pb - pa;
        return a.name.compareToIgnoreCase(b.name);
      }
    });
    return out;
  }

  /** A row: who, and what kind (0 request to me, 1 request I sent, 2 online friend, 3 offline friend). */
  private static final class Row {
    final LukaNet.Person p;
    final int kind;
    Row(LukaNet.Person p, int kind) { this.p = p; this.kind = kind; }
  }

  private void drawList(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    boolean on = moduleOn();
    boolean connected = on && LukaNet.connected();
    LukaNet.FriendsData data = LukaNet.friends();
    int onlineN = 0;
    for (LukaNet.Person f : data.friends) if (f.online) onlineN++;

    // header: the title and how many are online (or the service's state)
    Onyx.text("Friends", x + 18, y + 18, 18, true, th.text);
    String label = !on ? "Off" : connected ? onlineN + " online" : LukaNet.status();
    label = Onyx.fit(label == null ? "" : label, 12.5f, false, w - 140);
    float lw = Onyx.width(label, 12.5f, false);
    Onyx.text(label, x + w - 18 - lw, y + 22, 12.5f, false, th.muted);
    Onyx.circle(x + w - 28 - lw, y + 29.5f, 3.5f, connected ? GREEN : 0xFF6B7280);

    // adding by name
    float fx = x + 14, fy = y + 52, fw = w - 28 - 70;
    Onyx.field(th, fx, fy, fw, 34, name, "Add a friend by name", focus, blink);
    hit(fx, fy, fw, 34, () -> focus = true, false);
    float bx = fx + fw + 8;
    Onyx.button(th, bx, fy, 62, 34, "Add", true, over(bx, fy, 62, 34));
    hit(bx, fy, 62, 34, this::sendRequest, true);

    // the rows: requests, then online, then offline friends
    List<String> titles = new ArrayList<>();
    List<List<Row>> sections = new ArrayList<>();
    if (on) {
      List<Row> requests = new ArrayList<>();
      for (LukaNet.Person p : sorted(data.incoming)) requests.add(new Row(p, 0));
      for (LukaNet.Person p : sorted(data.outgoing)) requests.add(new Row(p, 1));
      List<Row> ons = new ArrayList<>(), offs = new ArrayList<>();
      for (LukaNet.Person p : sorted(data.friends)) (p.online ? ons : offs).add(new Row(p, p.online ? 2 : 3));
      if (!requests.isEmpty()) { titles.add("REQUESTS  " + requests.size()); sections.add(requests); }
      if (!ons.isEmpty()) { titles.add("ONLINE  " + ons.size()); sections.add(ons); }
      if (!offs.isEmpty()) { titles.add("OFFLINE  " + offs.size()); sections.add(offs); }
    }
    float lx = x + 8, ly = y + 100, lw2 = w - 16, lh = h - 100 - 40;
    String a = null, b = "";
    if (!on) { a = "Luka Online is off"; b = "Switch it on in Mods to see friends."; }
    else if (sections.isEmpty()) {
      if (LukaNet.friendsLoaded()) { a = "No friends yet"; b = "Add one by name above."; }
      else if (connected) a = "Loading...";
      else if (LukaNet.needsMicrosoftAccount()) { a = "Needs a Microsoft account"; b = "Offline accounts can't sign in."; }
      else { a = "Can't reach luka online"; b = "Trying again shortly."; }
    }
    if (a != null) {
      Onyx.centred(Onyx.fit(a, 15, true, w - 30), x + w / 2, ly + lh / 2 - 30, 15, true, th.text);
      if (!b.isEmpty()) Onyx.centred(Onyx.fit(b, 12.5f, false, w - 30), x + w / 2, ly + lh / 2 - 8, 12.5f, false, th.muted);
    }
    float content = 0;
    for (List<Row> rows : sections) content += 26 + rows.size() * ROW_H + 6;
    scroll = Math.max(0, Math.min(scroll, Math.max(0, content - lh)));
    Onyx.clip(lx, ly, lw2, lh);
    bandTop = ly;
    bandBottom = ly + lh;
    boolean inList = over(lx, ly, lw2, lh);
    hint = false;
    float ry = ly - scroll;
    for (int s = 0; s < sections.size(); s++) {
      Onyx.text(titles.get(s), lx + 10, ry + 8, 11, true, th.muted);
      ry += 26;
      for (Row row : sections.get(s)) {
        if (ry + ROW_H >= ly && ry <= ly + lh) drawRow(th, row, lx, ry, lw2, inList);
        ry += ROW_H;
      }
      ry += 6;
    }
    bandBottom = -1;
    Onyx.unclip();

    // the last action's outcome, and the key
    String note = LukaNet.lastAction();
    String foot = note == null || note.isEmpty() || note.equals("...") ? hint ? "Click to chat" : "Shift+Tab to close" : note;
    Onyx.text(Onyx.fit(foot, 12, false, w - 36), x + 18, y + h - 28, 12, false, th.muted);
  }

  private void drawRow(Onyx.Theme th, Row row, float lx, float ry, float lw2, boolean inList) {
    final LukaNet.Person f = row.p;
    boolean hover = inList && over(lx, ry, lw2, ROW_H);
    if (hover) Onyx.round(lx, ry, lw2, ROW_H, th.rs, th.selected);
    boolean friend = row.kind >= 2;
    boolean messages = friend && dev.cbui.Release.MESSAGES;
    if (messages) hit(lx, ry, lw2, ROW_H, () -> openChat(f), true);
    int unread = messages ? LukaNet.unread(f.uuid) : 0;
    boolean dim = row.kind == 3;
    head(f, lx + 10, ry + 9, 28, dim);
    Ranks.Rank r = Ranks.get(f.rank);
    String line;
    int col;
    switch (row.kind) {
      case 0: line = "Wants to be your friend"; col = th.muted; break;
      case 1: line = "Request sent"; col = th.muted; break;
      case 2: line = f.server.isEmpty() ? "Online" : f.server; col = GREEN; break;
      default: line = "Offline"; col = th.muted; break;
    }
    // buttons from the right: always for requests, on hover for friends
    float bx = lx + lw2 - 8;
    if (unread > 0) {
      String n = unread > 99 ? "99+" : Integer.toString(unread);
      float bw = Onyx.width(n, 11, true) + 14;
      bx -= bw;
      Onyx.round(bx, ry + 14, bw, 18, 9, UNREAD);
      Onyx.centred(n, bx + bw / 2, ry + 16, 11, true, 0xFFFFFFFF);
      bx -= 6;
    }
    if (row.kind == 0) {
      bx = rowButton(th, "Decline", 64, bx, ry, false, false, () -> LukaNet.decline(f));
      bx = rowButton(th, "Accept", 60, bx, ry, true, false, () -> LukaNet.accept(f));
    } else if (row.kind == 1) {
      bx = rowButton(th, "Cancel", 60, bx, ry, false, false, () -> LukaNet.decline(f));
    } else if (hover) {
      if (messages) hint = true; // a click on the row opens the conversation
      final String key = "remove:" + f.uuid;
      boolean sure = removeConfirm.armed(key);
      bx = rowButton(th, sure ? "Remove?" : "Remove", 70, bx, ry, false, sure, () -> { if (removeConfirm.click(key)) LukaNet.remove(f); });
      if (f.online && !f.server.isEmpty()) {
        final String server = f.server;
        bx = rowButton(th, "Join", 48, bx, ry, true, false, () -> join(server));
      }
    }
    // the text ends before the buttons; the rank only shows where the whole of it has room
    float room = bx - 4 - (lx + 48);
    String who = Onyx.fit(f.name, 13.5f, true, room);
    float wide = Onyx.width(who, 13.5f, true);
    Onyx.text(who, lx + 48, ry + 8, 13.5f, true, dim ? th.muted : th.text);
    if (!"member".equals(r.id) && wide + 6 + Onyx.width(r.label, 11, false) <= room) Onyx.text(r.label, lx + 54 + wide, ry + 9.5f, 11, false, 0xFF000000 | r.color);
    Onyx.text(Onyx.fit(line, 12, false, room), lx + 48, ry + 25, 12, false, col);
  }

  /** A button ending at {@code right}; returns where the next one (to its left) ends. */
  private float rowButton(Onyx.Theme th, String label, float bw, float right, float ry, boolean primary, boolean danger, Runnable action) {
    float bx = right - bw, by = ry + 9;
    boolean hot = over(bx, by, bw, 28) && (bandBottom <= bandTop || (py >= bandTop && py < bandBottom));
    if (danger) {
      Onyx.button(th, bx, by, bw, 28, "", false, hot);
      Onyx.label(label, bx, by, bw, 28, 14, true, RED);
    } else {
      Onyx.button(th, bx, by, bw, 28, label, primary, hot);
    }
    hit(bx, by, bw, 28, action, true);
    return bx - 6;
  }

  // ---- the conversation

  private void openChat(LukaNet.Person f) {
    chat = f;
    LukaNet.openChat(f == null ? "" : f.uuid);
    draft = "";
    draftFocus = f != null;
    chatScroll = 0;
    focus = false;
    awaiting = false;
    chatError = "";
    laidKey = Long.MIN_VALUE;
  }

  private void say() {
    String text = draft.trim();
    if (chat == null || text.isEmpty() || !LukaNet.connected()) return;
    LukaNet.sendMessage(chat.uuid, text);
    draft = "";
    chatScroll = 0;
    awaiting = true;
    chatError = "";
  }

  private void drawChat(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    // the friend as they are now (online, server) while still a friend
    LukaNet.Person f = chat;
    for (LukaNet.Person o : LukaNet.friends().friends) if (o.uuid.equals(chat.uuid)) { f = o; break; }
    if (over(x + 10, y + 14, 26, 34)) Onyx.round(x + 10, y + 16, 26, 30, th.rs, th.selected);
    Onyx.backArrow(x + 23, y + 31, th.text);
    hit(x + 10, y + 14, 26, 34, () -> openChat(null), true);
    head(f, x + 44, y + 17, 28, !f.online);
    Onyx.text(f.name, x + 82, y + 15, 14.5f, true, th.text);
    Ranks.Rank r = Ranks.get(f.rank);
    if (!"member".equals(r.id)) Onyx.text(r.label, x + 88 + Onyx.width(f.name, 14.5f, true), y + 17, 11, false, 0xFF000000 | r.color);
    String line = f.online ? (f.server.isEmpty() ? "Online" : "Online - " + f.server) : "Offline";
    Onyx.text(Onyx.fit(line, 12, false, w - 100), x + 82, y + 34, 12, false, f.online ? GREEN : th.muted);
    Onyx.rect(x + 14, y + 62, w - 28, 1, th.line);

    // the messages, newest at the bottom: own on the right, light; theirs on the left
    LukaNet.Info me = LukaNet.self();
    String mine = me == null ? "" : me.uuid;
    List<LukaNet.Message> messages = LukaNet.conversation(chat.uuid);
    float lx = x + 12, ly = y + 70, lw = w - 24, lh = h - 70 - 78;
    float size = 13, lineH = 17, maxW = lw * 0.8f;
    long key = messages.size() * 1_000_003L + (messages.isEmpty() ? 0 : messages.get(messages.size() - 1).id) + Float.floatToIntBits(maxW);
    if (key != laidKey) {
      laidKey = key;
      laid = new ArrayList<>();
      for (LukaNet.Message m : messages) {
        List<String> lines = wrap(m.text, size, maxW - 20);
        float bw = 0;
        for (String l : lines) bw = Math.max(bw, Onyx.width(l, size, false));
        laid.add(new Object[] {m.from.equals(mine), lines, bw + 20});
      }
    }
    float content = 0;
    for (Object[] m : laid) content += Math.max(1, ((List<?>) m[1]).size()) * lineH + 12 + 6;
    chatScroll = Math.max(0, Math.min(chatScroll, Math.max(0, content - lh)));
    if (laid.isEmpty()) {
      Onyx.centred("No messages yet", x + w / 2, ly + lh / 2 - 24, 15, true, th.text);
      Onyx.centred("Say hi.", x + w / 2, ly + lh / 2 - 2, 12.5f, false, th.muted);
    }
    Onyx.clip(lx, ly, lw, lh);
    float by = ly + lh + chatScroll;
    for (int i = laid.size() - 1; i >= 0; i--) {
      Object[] m = laid.get(i);
      boolean own = (Boolean) m[0];
      @SuppressWarnings("unchecked") List<String> lines = (List<String>) m[1];
      float bw = (Float) m[2], bh = Math.max(1, lines.size()) * lineH + 12;
      by -= bh + 6;
      if (by + bh < ly) break;
      if (by > ly + lh) continue;
      float bx = own ? lx + lw - bw : lx;
      Onyx.round(bx, by, bw, bh, Math.min(th.rs, 12), own ? th.primary : th.selected);
      for (int k = 0; k < lines.size(); k++) Onyx.text(lines.get(k), bx + 10, by + 6 + k * lineH, size, false, own ? th.primaryText : th.text);
    }
    Onyx.unclip();

    // writing: the field and Send; the last refusal and the characters left above them
    if (awaiting) {
      String note = LukaNet.lastAction();
      if (note == null || note.isEmpty()) awaiting = false;
      else if (!note.equals("...")) { chatError = note; awaiting = false; }
    }
    if (!chatError.isEmpty()) Onyx.text(Onyx.fit(chatError, 12, false, w - 36), x + 18, y + h - 72, 12, false, RED);
    float fx = x + 14, fy = y + h - 50, fw = w - 28 - 70;
    Onyx.field(th, fx, fy, fw, 36, draft, "Write a message", draftFocus, blink);
    hit(fx, fy, fw, 36, () -> draftFocus = true, false);
    float sx = fx + fw + 8;
    Onyx.button(th, sx, fy, 62, 36, "Send", true, over(sx, fy, 62, 36));
    hit(sx, fy, 62, 36, () -> { say(); draftFocus = true; }, true);
    int usedChars = draft.length();
    if (usedChars > LukaNet.MESSAGE_MAX - 30) Onyx.right(Integer.toString(LukaNet.MESSAGE_MAX - usedChars), fx + fw, fy - 18, 11, false, th.muted);
  }

  /** {@code s} in lines no wider than {@code max} (a word too long for a line is cut). */
  private static List<String> wrap(String s, float size, float max) {
    List<String> lines = new ArrayList<>();
    String line = "";
    for (String word : s.split("\\s+")) {
      if (word.isEmpty()) continue;
      while (Onyx.width(word, size, false) > max && word.length() > 1) {
        if (!line.isEmpty()) { lines.add(line); line = ""; }
        int n = 1;
        while (n < word.length() && Onyx.width(word.substring(0, n + 1), size, false) <= max) n++;
        lines.add(word.substring(0, n));
        word = word.substring(n);
      }
      if (word.isEmpty()) continue;
      String next = line.isEmpty() ? word : line + " " + word;
      if (Onyx.width(next, size, false) > max && !line.isEmpty()) { lines.add(line); line = word; }
      else line = next;
    }
    if (!line.isEmpty()) lines.add(line);
    return lines;
  }

  // ---- actions

  private void sendRequest() {
    String n = name.trim();
    if (n.isEmpty() || !LukaNet.connected()) return;
    LukaNet.sendRequest(n);
    name = "";
  }

  private void join(String server) {
    try {
      if (mc.theWorld != null) {
        mc.theWorld.sendQuittingDisconnectingPacket();
        mc.loadWorld(null);
      }
      mc.displayGuiScreen(new GuiConnecting(new net.minecraft.client.gui.GuiMainMenu(), mc, new ServerData("Friend", server, false)));
    } catch (Throwable error) {
      Cbui.reportOnce("onyx friends join", error);
    }
  }

  private void close() {
    mc.displayGuiScreen(parent);
  }

  // ---- input

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      if (button != 0) return;
      Hit h = null;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit c = hits.get(i);
        if (Onyx.inside(px, py, c.x, c.y, c.w, c.h)) { h = c; break; }
      }
      if (h == null) { close(); return; }
      focus = false;
      draftFocus = false;
      if (h.action == null) return;
      if (h.sound) mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0f));
      h.action.run();
    } catch (Throwable error) {
      Cbui.reportOnce("onyx friends click", error);
    }
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel == 0) return;
    if (chat != null) chatScroll += Math.signum(wheel) * 40;
    else scroll -= Math.signum(wheel) * ROW_H;
  }

  private static boolean repeat() {
    try {
      return Keyboard.isRepeatEvent();
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static boolean shift() {
    return Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
  }

  @Override protected void keyTyped(char c, int key) {
    boolean enter = key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER;
    boolean paste = key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown();
    if (chat != null) {
      if (key == Keyboard.KEY_ESCAPE) { if (!repeat()) openChat(null); return; }
      if (key == Keyboard.KEY_TAB) { if (!repeat() && (shift() || !draftFocus)) close(); return; }
      if (enter) { if (!repeat()) say(); return; }
      if (!draftFocus) return;
      if (key == Keyboard.KEY_BACK) { if (!draft.isEmpty()) draft = draft.substring(0, draft.length() - 1); return; }
      String add = paste ? GuiScreen.getClipboardString() : c >= 32 && c != 127 ? String.valueOf(c) : "";
      for (int i = 0; i < add.length() && draft.length() < LukaNet.MESSAGE_MAX; i++) {
        char ch = add.charAt(i);
        if (ch >= 32 && ch != 127) draft += ch;
      }
      return;
    }
    if (key == Keyboard.KEY_ESCAPE) { if (!repeat()) close(); return; }
    // Shift+Tab again (or Tab outside the field) closes it
    if (key == Keyboard.KEY_TAB) { if (!repeat() && (shift() || !focus)) close(); return; }
    if (enter) { if (!repeat() && focus) sendRequest(); return; }
    if (!focus) return;
    if (key == Keyboard.KEY_BACK) { if (!name.isEmpty()) name = name.substring(0, name.length() - 1); return; }
    String add = paste ? GuiScreen.getClipboardString() : String.valueOf(c);
    for (int i = 0; i < add.length() && name.length() < 16; i++) {
      char ch = add.charAt(i);
      if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || ch == '_') name += ch;
    }
  }
}
