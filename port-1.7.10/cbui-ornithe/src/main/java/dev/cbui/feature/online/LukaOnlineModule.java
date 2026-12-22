package dev.cbui.feature.online;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.gui.FriendsScreen;
import dev.cbui.hud.Setting;
import dev.cbui.social.LukaNet;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.settings.KeyBinding;

/**
 * Luka Online: the client's link to luka's service. Other luka players show a luka icon (coloured by rank) beside their nametag and wear
 * their rank's cape, and you get a friends list. Switching the card off stops all contact with the service.
 */
public final class LukaOnlineModule extends FeatureModule implements dev.cbui.feature.Features.Synced {
  public final Setting.Toggle icons = add(new Setting.Toggle("Show luka icon on nametags", true, "A small luka mark by other luka players' names, in their rank colour."));
  public final Setting.Toggle wings = addIf(dev.cbui.Release.COSMETICS, new Setting.Toggle("Show luka wings", true, "Show equipped wings."));
  public final Setting.Toggle hats = addIf(dev.cbui.Release.COSMETICS, new Setting.Toggle("Show luka hats", true, "Show equipped hats."));
  public final Setting.Toggle emotes = add(new Setting.Toggle("Show luka emotes", true, "Show emotes other luka players play near you."));
  public final Setting.Toggle capes = addIf(dev.cbui.Release.COSMETICS, new Setting.Toggle("Show luka capes", true, "Rank and gift capes of luka players, in place of their Minecraft or OptiFine cape"));
  private final Setting.Choice capeMovement = addIf(dev.cbui.Release.COSMETICS, Setting.tip(new Setting.Choice("Cape movement", "Classic", "Classic", "Flowing"),
      "Flowing: soft cloth, Minecraft capes too. Classic: the stiff cape."));
  public final Setting.Toggle alerts = add(new Setting.Toggle("Friend alerts in chat", true, "A chat line when a friend comes online or sends you a friend request. Messages have their own row below."));
  private final Setting.Choice messages = addIf(dev.cbui.Release.MESSAGES, Setting.tip(new Setting.Choice("Friend messages", "Pop-up", "Pop-up", "Chat line", "Off"),
      "How a new message from a friend shows while you play."));
  private final Setting.Toggle messageSound = addIf(dev.cbui.Release.MESSAGES, new Setting.Toggle("Message sound", true, "A soft pop, at most every 10 seconds."));
  private final Setting.Slider messagesPerMinute = addIf(dev.cbui.Release.MESSAGES, new Setting.Slider("Most message alerts a minute", 5, 1, 20, 1,
      "At most 3 of them from one friend. The rest are counted and shown as one number."));
  public final Setting.Toggle share = add(new Setting.Toggle("Show friends my server", true, "Off: friends only see that you are online."));

  public final Setting.Toggle pings = addIf(dev.cbui.Release.PINGS, new Setting.Toggle("Show friend pings", true, "Places friends mark with the Ping key show as a waypoint for a few minutes."));
  public final Setting.Toggle streamer = add(new Setting.Toggle("Streamer mode", false, "Hides your server from friends, friend alerts, friend messages and the server address box."));

  private KeyBinding friendsKey, pingKey;
  private boolean keyInstalled;

  public LukaOnlineModule() { super("Luka Online", true); }

  /** A setting for a part of Luka Online the service does not offer yet is kept (with its default) but not listed. */
  private <T extends Setting<?>> T addIf(boolean shown, T setting) { return shown ? add(setting) : setting; }

  @Override public String category() { return "UTILITY"; }

  public boolean showIcons() { return icons.get(); }
  public boolean showCapes() { return capes.get(); }
  public boolean flowingCapes() { return "Flowing".equals(capeMovement.get()); }
  public boolean friendAlerts() { return alerts.get() && !streamer.get(); }
  public boolean messagesShown() { return !"Off".equals(messages.get()) && !streamer.get(); }
  public boolean messagesInChat() { return "Chat line".equals(messages.get()); }
  public boolean messageSound() { return messageSound.get(); }
  public int messagesPerMinute() { return Math.round(messagesPerMinute.get()); }
  public boolean shareServer() { return share.get() && !streamer.get(); }
  public boolean streaming() { return streamer.get(); }
  public boolean showPings() { return pings.get(); }

  /** True while Streamer mode is on (the server address box and similar readouts hide what they would show). */
  public static boolean streamerMode() {
    LukaOnlineModule m = dev.cbui.feature.Features.get(LukaOnlineModule.class);
    return m != null && m.streaming();
  }

  /** Runs every tick, even while the card is off, so the Friends key is always registered (and kept in options.txt). */
  @Override public void sync() {
    try {
      installKey();
      dev.cbui.gui.onyx.OnyxFriends.tick(); // Shift+Tab
      if (friendsKey != null && friendsKey.getKeyCode() != 0 && friendsKey.isPressed() && mc.currentScreen == null && mc.theWorld != null)
        mc.displayGuiScreen(new FriendsScreen(null));
      if (pingKey != null && pingKey.getKeyCode() != 0 && pingKey.isPressed() && mc.currentScreen == null && mc.theWorld != null && enabled()) ping();
      if (dev.cbui.Release.SOCIAL && enabled()) LukaNet.tick(this);
      dev.cbui.gui.onyx.MessagePopups.tick();
    } catch (Throwable error) { Cbui.reportOnce("luka online sync", error); }
  }

  /** Marks what the crosshair points at (or where you stand when nothing is in reach) for friends on this server. */
  private void ping() {
    net.minecraft.util.MovingObjectPosition hit = mc.thePlayer.rayTrace(300.0, 1.0f);
    if (hit != null && hit.typeOfHit == net.minecraft.util.MovingObjectPosition$MovingObjectType.BLOCK) LukaNet.sendPing(hit.blockX, hit.blockY + 1, hit.blockZ);
    else LukaNet.sendPing((int) Math.floor(mc.thePlayer.posX), (int) Math.floor(mc.thePlayer.posY), (int) Math.floor(mc.thePlayer.posZ));
  }

  private KeyBinding makeKey(String description) {
    KeyBinding key = new KeyBinding(description, 0, "luka");
    File options = new File(mc.mcDataDir, "options.txt");
    if (options.isFile()) {
      try {
        String marker = "key_" + key.getKeyDescription() + ":";
        for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
          if (!line.startsWith(marker)) continue;
          try { key.setKeyCode(Integer.parseInt(line.substring(marker.length()).trim())); } catch (NumberFormatException ignored) { }
          break;
        }
      } catch (java.io.IOException ignored) { }
    }
    return key;
  }

  private void installKey() {
    if (keyInstalled || mc.gameSettings == null) return;
    keyInstalled = true;
    try {
      KeyBinding friends = makeKey("Open friends");
      KeyBinding ping = dev.cbui.Release.PINGS ? makeKey("Ping location") : null;
      List<KeyBinding> all = new ArrayList<KeyBinding>();
      for (KeyBinding existing : mc.gameSettings.keyBindings) all.add(existing);
      all.add(friends);
      if (ping != null) all.add(ping);
      mc.gameSettings.keyBindings = all.toArray(new KeyBinding[all.size()]);
      KeyBinding.resetKeyBindingArrayAndHash();
      friendsKey = friends;
      pingKey = ping;
    } catch (Throwable error) { Cbui.reportOnce("friends key", error); }
  }
}
