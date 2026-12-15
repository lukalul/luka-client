package dev.cbui.feature.hypixel;

import dev.cbui.feature.FeatureModule;
import dev.cbui.hud.Setting;
import java.util.List;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.IChatComponent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * "Hypixel Utilities": the chat helpers Hypixel allows (AutoGG, AutoGL, AutoTip, accepting friend requests), Bed Wars
 * bed notes, chat filters and shortcut keys. Everything here only runs while connected to Hypixel, and
 * nothing plays the game: the only things sent are chat lines and commands, each with a delay and at most once per game.
 * The Bed Wars HUD, Bed Wars Stats and Hypixel Notifications boxes are separate cards.
 */
public final class HypixelModule extends FeatureModule {
  static volatile HypixelModule instance;

  // auto replies
  private final Setting.Toggle autoGg = grouped("Auto replies", add(new Setting.Toggle("AutoGG", false, "Says the message below once when a game ends")));
  private final Setting.Text ggText = grouped("Auto replies", add(new Setting.Text("GG message", "gg", "")));
  private final Setting.Toggle autoGl = grouped("Auto replies", add(new Setting.Toggle("AutoGL", false, "Says the message below once when a game starts")));
  private final Setting.Text glText = grouped("Auto replies", add(new Setting.Text("GL message", "glhf", "")));
  private final Setting.Slider delay = grouped("Auto replies", add(new Setting.Slider("Reply delay (s)", 1.5f, 0.5f, 5f, 0.5f, "")));

  // AutoTip
  private final Setting.Toggle autoTip = grouped("AutoTip", add(new Setting.Toggle("AutoTip", false, "Runs /tip all now and then while on Hypixel")));
  private final Setting.Slider tipMinutes = grouped("AutoTip", add(new Setting.Slider("Every (minutes)", 20, 15, 60, 5, "")));
  private final Setting.Toggle hideTipReplies = grouped("AutoTip", add(new Setting.Toggle("Hide tip replies", true, "Hides the server's answer to /tip")));

  // friends
  private final Setting.Toggle autoFriend = grouped("Friends", add(new Setting.Toggle("AutoFriend", false, "Accepts friend requests a moment after they arrive")));

  // Bed Wars
  private final Setting.Toggle bedNotes = grouped("Bed Wars", add(new Setting.Toggle("Bed destroyed notes", true, "")));

  // notifications
  private final Setting.Toggle boosterNotes = grouped("Notifications", add(new Setting.Toggle("Booster notes", true, "")));
  private final Setting.Toggle questNotes = grouped("Notifications", add(new Setting.Toggle("Quest notes", true, "")));

  // chat filters
  private final Setting.Toggle hideJoins = grouped("Chat filters", add(new Setting.Toggle("Hide lobby join messages", false, "")));
  private final Setting.Toggle hideAds = grouped("Chat filters", add(new Setting.Toggle("Hide chat ads", false, "Chat lines with /visit, guild invites or Discord links")));
  private final Setting.Toggle hideBoxes = grouped("Chat filters", add(new Setting.Toggle("Hide Mystery Box finds", false, "")));
  private final Setting.Text customFilter = grouped("Chat filters", add(new Setting.Text("Hide messages with", "",
      "Words separated by commas (case ignored); start one with re: for a regular expression")));

  // shortcut keys: the codes are kept in hidden rows so they are saved with the config
  private final Setting.Key menuKey = keyRow("Hypixel menu key", "Opens the quick play and party menu");
  private final Setting.Key warpKey = keyRow("Party warp key", "/p warp");
  private final Setting.Key listKey = keyRow("Party list key", "/p list");
  private final boolean[] keyDown = new boolean[3];

  private final HypixelText.Filter filter = new HypixelText.Filter();
  private final String[] pending = new String[6];
  private final long[] pendingAt = new long[6];
  private boolean ggDone, glDone;
  private long nextTip;
  private long lastFriend;

  public HypixelModule() {
    super("Hypixel Utilities", true);
    shownWith("AutoGG", "GG message");
    shownWith("AutoGL", "GL message");
    shownWith("AutoTip", "Every (minutes)", "Hide tip replies");
    fold("Notifications", "Chat filters", "Shortcuts");
    instance = this;
  }

  private Setting.Key keyRow(String name, String tip) {
    final Setting.Slider store = Setting.showWhen(add(new Setting.Slider(name + " code", 0, -100, 256, 1, "")), () -> false);
    Setting.Key key = grouped("Shortcuts", add(new Setting.Key(name, 0, tip)));
    key.bind(new Setting.Key.Binding() {
      @Override public int get() { return Math.round(store.get()); }
      @Override public void set(int code) { store.set((float) code); }
    });
    return key;
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() {
    return "hypixel autogg autogl autotip autofriend friend quickplay quick play party warp bedwars bed wars height limit booster filter lobby ads";
  }

  /** The card when it is on, else null. */
  static HypixelModule active() {
    HypixelModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** A new world (lobby or game): the once-per-game replies may fire again. */
  void newWorld() {
    ggDone = glDone = false;
    for (int i = 0; i < pending.length; i++) pending[i] = null;
  }

  @Override public void tick() {
    HypixelState.tick();
    if (!HypixelState.onHypixel || mc.thePlayer == null) {
      nextTip = 0L;
      return;
    }
    long now = System.currentTimeMillis();
    for (int i = 0; i < pending.length; i++) {
      if (pending[i] != null && now >= pendingAt[i]) {
        String msg = pending[i];
        pending[i] = null;
        mc.thePlayer.sendChatMessage(msg);
        break; // one line per tick at most
      }
    }
    if (autoTip.get()) {
      if (nextTip == 0L) nextTip = now + 60000L;
      else if (now >= nextTip) {
        nextTip = now + (long) (tipMinutes.get() * 60000f);
        queue("/tip all", 0);
      }
    } else nextTip = 0L;
    keys();
  }

  private void keys() {
    boolean free = mc.currentScreen == null;
    if (pressed(0, menuKey.code(), free)) mc.displayGuiScreen(new QuickPlayScreen());
    if (pressed(1, warpKey.code(), free)) queue("/p warp", 0);
    if (pressed(2, listKey.code(), free)) queue("/p list", 0);
  }

  private boolean pressed(int slot, int code, boolean free) {
    boolean down = false;
    if (free && code != 0) {
      try { down = code < 0 ? Mouse.isButtonDown(code + 100) : Keyboard.isKeyDown(code); } catch (Throwable ignored) { }
    }
    boolean edge = down && !keyDown[slot];
    keyDown[slot] = down;
    return edge;
  }

  private void queue(String msg, long delayMs) {
    if (msg == null || msg.trim().isEmpty()) return;
    long at = System.currentTimeMillis() + delayMs;
    for (int i = 0; i < pending.length; i++) {
      if (pending[i] == null) {
        pending[i] = msg.trim();
        pendingAt[i] = at;
        return;
      }
    }
  }

  private long replyDelay() {
    return (long) (delay.get() * 1000f);
  }

  /** One stripped, trimmed server line; true hides the message. */
  boolean onLine(String line) {
    if (autoGg.get() && !ggDone && HypixelText.gameEnd(line)) {
      ggDone = true;
      queue(ggText.get(), replyDelay());
    }
    if (autoGl.get() && !glDone && HypixelText.gameStart(line)) {
      glDone = true;
      queue(glText.get(), replyDelay());
    }
    String bed = bedNotes.get() ? HypixelText.bedTeam(line) : null;
    if (bed != null) {
      if (bed.startsWith("Your")) HypixelNoticesModule.post("Your bed was destroyed!", 0xFFFF5555);
      else HypixelNoticesModule.post(bed + " destroyed", 0xFFFFFF55);
    }
    if (boosterNotes.get() && HypixelText.booster(line)) HypixelNoticesModule.post(cut(line), 0xFF55FFFF);
    if (questNotes.get() && HypixelText.questDone(line)) HypixelNoticesModule.post(cut(line), 0xFF55FF55);
    if (hideTipReplies.get() && autoTip.get() && HypixelText.tipReply(line)) return true;
    if (hideJoins.get() && HypixelText.lobbyJoin(line)) return true;
    if (hideAds.get() && HypixelText.ad(line)) return true;
    if (hideBoxes.get() && HypixelText.mysteryBox(line)) return true;
    return filter.matches(customFilter.get(), line);
  }

  private static String cut(String line) {
    return line.length() > 60 ? line.substring(0, 57) + "..." : line;
  }

  /** The whole message, for the parts that need its click actions (friend requests). */
  void onMessage(IChatComponent message, String plain) {
    if (!autoFriend.get() || !plain.contains("Friend request from ")) return;
    long now = System.currentTimeMillis();
    if (now - lastFriend < 1500L) return;
    String command = acceptCommand(message, 0);
    if (command == null) {
      String name = null;
      for (String line : plain.split("\n")) if ((name = HypixelText.friendRequester(line.trim())) != null) break;
      if (name != null) command = "/friend accept " + name;
    }
    if (command == null) return;
    lastFriend = now;
    queue(command, 1000L);
  }

  private static String acceptCommand(IChatComponent c, int depth) {
    if (c == null || depth > 8) return null;
    ClickEvent click = c.getChatStyle() == null ? null : c.getChatStyle().getChatClickEvent();
    if (click != null && click.getAction() == net.minecraft.event.ClickEvent$Action.RUN_COMMAND && click.getValue() != null) {
      String v = click.getValue().trim();
      String lower = v.toLowerCase(java.util.Locale.ROOT);
      if (lower.startsWith("/friend accept ") || lower.startsWith("/f accept ")) return v;
    }
    List<?> siblings = c.getSiblings();
    for (int i = 0; i < siblings.size(); i++) {
      String found = acceptCommand((IChatComponent) siblings.get(i), depth + 1);
      if (found != null) return found;
    }
    return null;
  }

  /** Sends a command picked in the menu (on Hypixel only). */
  void run(String command) {
    if (HypixelState.onHypixel && mc.thePlayer != null) mc.thePlayer.sendChatMessage(command);
  }
}
