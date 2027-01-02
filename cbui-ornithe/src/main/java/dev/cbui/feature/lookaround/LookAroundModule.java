package dev.cbui.feature.lookaround;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.server.ServerRulesBridge;
import io.netty.buffer.Unpooled;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

/**
 * Card "Freelook": while active, the mouse turns a separate camera and the player keeps facing (and walking) where it
 * did. Everything that runs every tick, also while the card is off (key registration, connection watch, the server
 * announcement), lives in {@link #sync()}.
 */
public final class LookAroundModule extends FeatureModule implements Features.Synced {
  private static final String[] VIEWS = {"Own eyes", "Behind you", "Facing you"};
  private static final String HELD = "Hold", TAP_OR_HOLD = "Tap or hold", TOGGLE = "Toggle";
  private static final String F5_KEEP_LOOKING = "Switch view, keep looking", F5_END_KEEP = "End and keep new view",
      F5_IGNORE = "Ignore the view key", F5_END_RESTORE = "End and restore old view";
  private static final String QUIT_CHANNEL = "freelook:disable";
  private static final String HELLO_CHANNEL = "freelook:handshake";
  /** Seconds the camera takes to glide out to its normal distance at the start. */
  private static final double GLIDE_SECONDS = 0.66;

  private final Setting.Choice keyStyle = grouped("Starting", add(Setting.tip(
      new Setting.Choice("Key behaviour", HELD, HELD, TOGGLE, TAP_OR_HOLD).was("While held", HELD).was("Press on / press off", TOGGLE),
      "Hold: looks around while the key is down. Toggle: press once to start, again to stop. Tap or hold: both")));
  private final Setting.Choice view = grouped("Starting", add(Setting.tip(
      new Setting.Choice("Camera view while looking", VIEWS[1], VIEWS), "")));
  private final Setting.Slider longPress = grouped("Starting", add(new Setting.Slider("Long-press time (ms)", 300, 50, 1000, 50,
      "Tap or hold: a press longer than this ends on release")));
  private final Setting.Choice viewKey = grouped("Starting", add(Setting.tip(
      new Setting.Choice("When F5 is pressed", F5_END_KEEP, F5_KEEP_LOOKING, F5_END_KEEP, F5_IGNORE, F5_END_RESTORE),
      "")));

  private final Setting.Toggle glide = grouped("Camera feel", add(new Setting.Toggle("Glide out at start", true,
      "The camera eases out instead of jumping back")));
  private final Setting.Slider speed = grouped("Camera feel", add(new Setting.Slider("Mouse speed (%)", 100, 10, 200, 5,
      "100 matches the normal mouse speed")));
  private final Setting.Slider smoothing = grouped("Camera feel", add(new Setting.Slider("Cinematic smoothing (%)", 0, 0, 100, 5,
      "0 is off; 100 is vanilla's cinematic camera")));

  private final Setting.Toggle sideways = grouped("Turning", add(new Setting.Toggle("Turn sideways", true,
      "")));
  private final Setting.Toggle flipSideways = grouped("Turning", add(new Setting.Toggle("Reverse sideways", false, "")));
  private final Setting.Toggle upDown = grouped("Turning", add(new Setting.Toggle("Turn up and down", true, "")));
  private final Setting.Toggle flipUpDown = grouped("Turning", add(new Setting.Toggle("Reverse up and down", false, "")));
  private final Setting.Toggle stopAtVertical = grouped("Turning", add(new Setting.Toggle("Stop at straight up/down", true,
      "")));

  /** Deliberately without the card's name in it: the key row below already shows it on the card. */
  private final KeyBinding key = new KeyBinding("Look around without turning", 0, "luka");
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Look-around key", 0,
      "")));
  private boolean keyListed;

  private boolean looking;
  private int viewBefore, viewNow;
  private float yaw, pitch;
  private long glideFrom;
  private long pressedAt;
  private boolean mayEndOnRelease;
  private boolean turned;
  private int lastSeenView = -1;
  private Object connection;
  private boolean serverSaidNo;

  public LookAroundModule() {
    super("Freelook", true);
    keyRow.bind(new Setting.Key.Binding() {
      @Override public Object control() { return key; }

      @Override public int get() {
        return key.getKeyCode();
      }

      @Override public void set(int code) {
        key.setKeyCode(code);
        KeyBinding.resetKeyBindingArrayAndHash();
        if (keyListed && mc.gameSettings != null) mc.gameSettings.saveOptions();
      }
    });
  }

  @Override
  public String category() {
    return "UTILITY";
  }

  @Override
  public String searchWords() {
    return "free look perspective 360 toggle hold key camera";
  }

  /** The module whether or not it is switched on, or null when not registered. */
  public static LookAroundModule instance() {
    return Features.get(LookAroundModule.class);
  }

  @Override
  public void enabled(boolean value) {
    super.enabled(value);
    if (!value && looking) finish(true);
  }

  // ---- tick ----

  @Override
  public void sync() {
    try {
      // ticks run outside rendering: angles still lent here mean a camera method threw before giving them back
      if (lentTo != null || lendDepth != 0) giveBack();
      listKey();
      watchConnection();
      if (!usable()) {
        if (looking) finish(true);
        while (key.isPressed()) { /* presses made while unusable are dropped */ }
        return;
      }
      readKey();
      if (looking) {
        GameSettings settings = mc.gameSettings;
        if (settings.thirdPersonView != viewNow) viewChanged(settings.thirdPersonView, true);
      }
      int shown = mc.gameSettings.thirdPersonView;
      if (turned || replayLook != null && steering() || (looking && shown != lastSeenView)) refreshEntities();
      lastSeenView = shown;
      turned = false;
    } catch (Throwable error) {
      Cbui.reportOnce("freelook tick", error);
    }
  }

  private void listKey() throws Exception {
    if (keyListed || mc.gameSettings == null) return;
    keyListed = true;
    File options = new File(mc.mcDataDir, "options.txt");
    String prefix = "key_" + key.getKeyDescription() + ":";
    if (options.isFile()) {
      for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
        if (!line.startsWith(prefix)) continue;
        try {
          key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim()));
        } catch (NumberFormatException ignored) {
          // keep the key unbound
        }
      }
    }
    KeyBinding[] old = mc.gameSettings.keyBindings;
    KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
    all[old.length] = key;
    mc.gameSettings.keyBindings = all;
    KeyBinding.resetKeyBindingArrayAndHash();
  }

  private boolean usable() {
    return enabled() && mc.thePlayer != null && mc.theWorld != null && mc.gameSettings != null && !serverForbids();
  }

  private boolean serverForbids() {
    if (serverSaidNo) return true;
    String host = host();
    if (host.equals("hypixel.net") || host.endsWith(".hypixel.net")) return true;
    return ServerRulesBridge.modDisabled("freelook");
  }

  private void readKey() {
    boolean down = key.isKeyDown();
    int presses = 0;
    while (key.isPressed()) presses++;
    String style = keyStyle.get();
    if (HELD.equals(style)) {
      if (down && !looking) begin();
      else if (!down && looking) finish(true);
    } else if (TOGGLE.equals(style)) {
      for (int i = 0; i < presses; i++) {
        if (looking) finish(true);
        else begin();
      }
    } else {
      if (presses > 0) {
        if (looking) {
          finish(true);
          mayEndOnRelease = false;
        } else {
          begin();
          pressedAt = System.currentTimeMillis();
          mayEndOnRelease = looking;
        }
      }
      if (looking && mayEndOnRelease && !down) {
        mayEndOnRelease = false;
        if (System.currentTimeMillis() - pressedAt > longPress.get()) finish(true);
      }
    }
  }

  private void begin() {
    if (mc.thePlayer == null || mc.getRenderViewEntity() != mc.thePlayer) return;
    GameSettings settings = mc.gameSettings;
    viewBefore = settings.thirdPersonView;
    viewNow = chosenView();
    settings.thirdPersonView = viewNow;
    yaw = mc.thePlayer.rotationYaw;
    pitch = mc.thePlayer.rotationPitch;
    glideFrom = System.nanoTime();
    looking = true;
    refreshEntities();
  }

  private void finish(boolean restoreView) {
    looking = false;
    mayEndOnRelease = false;
    if (restoreView && mc.gameSettings != null) mc.gameSettings.thirdPersonView = viewBefore;
    refreshEntities();
  }

  private int chosenView() {
    int index = Arrays.asList(VIEWS).indexOf(view.get());
    return index < 0 ? 1 : index;
  }

  /** Applies the card's F5 choice to a view change; returns false when the change must not happen. */
  private boolean viewChanged(int wanted, boolean alreadyWritten) {
    String choice = viewKey.get();
    if (F5_KEEP_LOOKING.equals(choice)) {
      if (viewNow == 0 && wanted != 0) glideFrom = System.nanoTime();
      viewNow = wanted;
      return true;
    }
    if (F5_END_KEEP.equals(choice)) {
      finish(false);
      return true;
    }
    if (F5_IGNORE.equals(choice)) {
      if (alreadyWritten) mc.gameSettings.thirdPersonView = viewNow;
      return false;
    }
    finish(true);
    return false;
  }

  private void refreshEntities() {
    if (mc.renderGlobal != null && mc.theWorld != null) mc.renderGlobal.setDisplayListEntitiesDirty();
  }

  // ---- connection and server rules ----

  private void watchConnection() {
    NetHandlerPlayClient now = mc.getNetHandler();
    if (now == connection) return;
    connection = now;
    serverSaidNo = false;
    announced = false;
    if (looking) finish(true);
  }

  private boolean announced;

  /**
   * Tells the server this client understands the community freelook switch (Shotbow is left alone). Only once the server
   * has registered a "freelook:" channel itself (a 1.8 client sending namespaced plugin messages to any server
   * got kicked from shield.wayback.gg as "playing through a protocol translator"; a server with a freelook
   * plugin lists its channel in the REGISTER it sends on join).
   */
  private void announce(NetHandlerPlayClient net) {
    if (announced) return;
    announced = true;
    String host = host();
    if (host.equals("shotbow.com") || host.endsWith(".shotbow.com") || host.equals("shotbow.net") || host.endsWith(".shotbow.net")) return;
    PacketBuffer register = new PacketBuffer(Unpooled.buffer());
    register.writeBytes(QUIT_CHANNEL.getBytes(StandardCharsets.UTF_8));
    net.addToSendQueue(new C17PacketCustomPayload("REGISTER", register));
    net.addToSendQueue(new C17PacketCustomPayload(HELLO_CHANNEL, new PacketBuffer(Unpooled.buffer())));
  }

  /** Lower-case host of the current server without port, or "" in single player. */
  private String host() {
    ServerData server = mc.getCurrentServerData();
    if (server == null || server.serverIP == null) return "";
    String host = server.serverIP.trim().toLowerCase(Locale.ROOT);
    int colon = host.lastIndexOf(':');
    if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
    while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    return host;
  }

  /** A plugin message arrived on the main thread ({@code payload}: its bytes, read only for REGISTER). */
  public void serverMessage(String channel, byte[] payload) {
    if (("REGISTER".equals(channel) || "minecraft:register".equals(channel)) && payload != null) {
      for (String name : new String(payload, StandardCharsets.UTF_8).split("\0")) {
        if (name.startsWith("freelook:")) {
          watchConnection();
          NetHandlerPlayClient net = mc.getNetHandler();
          if (net != null) announce(net);
          return;
        }
      }
      return;
    }
    if (!QUIT_CHANNEL.equals(channel)) return;
    boolean first = !serverSaidNo;
    serverSaidNo = true;
    if (looking) finish(true);
    if (first && mc.thePlayer != null) {
      mc.thePlayer.addChatMessage(new ChatComponentText(EnumChatFormatting.RED + "This server has switched Freelook off until you reconnect."));
    }
  }

  // ---- render-time questions (pure reads) ----

  /**
   * Replays: the recording player's freelook camera for this tick, {previous yaw, previous pitch, yaw, pitch, orbit
   * scale}, or null when they were not looking around. Set by the replay each tick; the camera then turns as it did.
   */
  public static volatile float[] replayLook;

  /** Recording: the freelook camera now, {yaw, pitch, orbit scale}, or null while not looking around. */
  public static float[] replayCapture() {
    LookAroundModule m = instance();
    if (m == null || !m.looking || m.mc.thePlayer == null || m.mc.getRenderViewEntity() != m.mc.thePlayer) return null;
    return new float[] {m.yaw, m.pitch, m.orbitScale()};
  }

  /** True while the camera, not the player, follows the mouse (or a replay's recorded freelook). */
  public boolean steering() {
    return (looking || replayLook != null) && mc.thePlayer != null && mc.getRenderViewEntity() == mc.thePlayer;
  }

  /** Mouse movement for {@code entity}; true when the camera took it and the entity must not turn. */
  public boolean turn(Entity entity, float dx, float dy) {
    if (!looking || !steering() || entity != mc.thePlayer) return false;
    float scale = 0.15f * speed.get() / 100f;
    if (sideways.get()) yaw += dx * scale * (flipSideways.get() ? -1f : 1f);
    if (upDown.get()) pitch -= dy * scale * (flipUpDown.get() ? -1f : 1f);
    if (stopAtVertical.get()) pitch = Math.max(-90f, Math.min(90f, pitch));
    else if (pitch > 180f) pitch -= 360f;
    else if (pitch < -180f) pitch += 360f;
    turned = true;
    return true;
  }

  public float cameraYaw(float vanilla) {
    float[] r = replayLook;
    return !steering() ? vanilla : r != null ? r[2] : yaw;
  }

  public float cameraPitch(float vanilla) {
    float[] r = replayLook;
    return !steering() ? vanilla : r != null ? r[3] : pitch;
  }

  // ---- lending the camera angles to the player during camera maths ----
  // Hooking single field reads is not enough: the mapping step limits a field target to its first read in a method,
  // so the camera setup, billboards and chunk culling would keep most of the player's real angles. Instead the
  // player carries the camera angles for the length of those methods and gets its own back right after.

  private int lendDepth;
  private Entity lentTo;
  private float ownYaw, ownPrevYaw, ownPitch, ownPrevPitch;

  /** Called at the start of a camera-maths method; pair every call with {@link #returnAngles()}. */
  public void lendAngles() {
    if (lendDepth++ > 0) return;
    if (!steering()) return;
    Entity player = mc.thePlayer;
    lentTo = player;
    ownYaw = player.rotationYaw;
    ownPrevYaw = player.prevRotationYaw;
    ownPitch = player.rotationPitch;
    ownPrevPitch = player.prevRotationPitch;
    float[] r = replayLook;
    if (r != null) {
      // the recorded previous and current tick: the camera maths blends them by the frame's partial tick
      player.prevRotationYaw = r[0];
      player.prevRotationPitch = r[1];
      player.rotationYaw = r[2];
      player.rotationPitch = r[3];
      return;
    }
    player.rotationYaw = player.prevRotationYaw = yaw;
    player.rotationPitch = player.prevRotationPitch = pitch;
  }

  /** Called at every return of a camera-maths method. */
  public void returnAngles() {
    if (lendDepth > 0 && --lendDepth > 0) return;
    giveBack();
  }

  private void giveBack() {
    lendDepth = 0;
    Entity player = lentTo;
    if (player == null) return;
    lentTo = null;
    player.rotationYaw = ownYaw;
    player.prevRotationYaw = ownPrevYaw;
    player.rotationPitch = ownPitch;
    player.prevRotationPitch = ownPrevPitch;
  }

  /** Multiplier for the third-person orbit distance (the glide at the start). */
  public float orbitScale() {
    float[] r = replayLook;
    if (r != null) return steering() ? r[4] : 1f;
    if (!steering() || !glide.get() || viewNow == 0) return 1f;
    double t = (System.nanoTime() - glideFrom) / (GLIDE_SECONDS * 1.0E9);
    if (t >= 1) return 1f;
    if (t <= 0) return 0f;
    double rest = 1 - t;
    return (float) (1 - rest * rest * rest);
  }

  public boolean forcesSmoothCamera() {
    return replayLook == null && steering() && smoothing.get() > 0f;
  }

  /** Mouse-filter step: 100 % keeps vanilla's, lower values follow the mouse faster. */
  public float smoothingStep(float vanilla) {
    if (!forcesSmoothCamera() || !(vanilla > 0f) || vanilla >= 1f) return vanilla;
    return (float) Math.pow(vanilla, smoothing.get() / 100f);
  }

  /** The vanilla view key wants to write {@code value}; returns what to write, or -1 to leave the view alone. */
  public int viewKeyWrite(int value) {
    if (!looking) return value;
    int wanted = value > 2 ? 0 : value;
    if (viewChanged(wanted, false)) return value;
    return -1;
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    foldRows("Camera view while looking", "Long-press time (ms)", "When F5 is pressed");
    fold("Camera feel", "Turning");
  }
}
