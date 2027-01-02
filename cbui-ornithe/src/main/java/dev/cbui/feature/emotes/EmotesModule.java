package dev.cbui.feature.emotes;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import org.lwjgl.input.Keyboard;

/**
 * Card "Emotes": the wheel's key, what is on the wheel and the camera while one plays. The card, the key and the wheel are
 * there only for accounts the service lets play emotes; everybody sees the emotes of others (Luka Online > Show luka emotes).
 */
public final class EmotesModule extends FeatureModule implements Features.Synced {
  static final int SLOTS = 8;
  private static final String FRONT = "In front", BEHIND = "Behind", SAME = "Unchanged";

  private final GameKey key = new GameKey("Emotes", Keyboard.KEY_B);
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Emote wheel key", Keyboard.KEY_B,
      "Hold it, point at an emote and let go. Sneaking or hitting ends it. Some go on while you walk, the others end")));
  private final Setting.Choice camera = grouped("View", add(Setting.tip(new Setting.Choice("Camera", FRONT, FRONT, BEHIND, SAME),
      "Where the camera goes while your emote plays")));
  private final Setting.Toggle share = grouped("Luka players", add(new Setting.Toggle("Show mine to others", true,
      "Other luka players near you see your emotes")));
  private final Setting.Choice[] slots = new Setting.Choice[SLOTS];
  private boolean watching;
  private int viewBefore, viewSet;

  public EmotesModule() {
    super("Emotes", true);
    List<Emote> all = Emotes.all();
    String[] names = new String[all.size()];
    for (int i = 0; i < names.length; i++) names[i] = all.get(i).name;
    for (int i = 0; i < SLOTS && names.length > 0; i++)
      slots[i] = grouped("Wheel", add(new Setting.Choice("Place " + (i + 1), names[i % names.length], names)));
    keyRow.bind(key);
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "emote dance wave animation gesture"; }

  private static EmotesModule instance() {
    return Features.get(EmotesModule.class);
  }

  /** Test aid: emotes can be played without the service's word. */
  public static boolean open;

  /** Whether this account may play emotes. */
  static boolean allowed() {
    return open || dev.cbui.social.LukaNet.emotesAllowed();
  }

  @Override public boolean visible() {
    return super.visible() && allowed();
  }

  /** Whether this player's emote is shown. */
  static boolean shows(Entity entity) {
    EmotesModule m = instance();
    return m == null || (entity == Minecraft.getMinecraft().thePlayer ? m.enabled() : wantsOthers()) || dev.cbui.input.InputTrack.replaying();
  }

  /** Whether other players' emotes are wanted from the service. */
  public static boolean wantsOthers() {
    dev.cbui.feature.online.LukaOnlineModule online = Features.get(dev.cbui.feature.online.LukaOnlineModule.class);
    return online != null && online.enabled() && online.emotes.get();
  }

  Emote slot(int i) {
    for (Emote e : Emotes.all()) if (slots[i] != null && e.name.equals(slots[i].get())) return e;
    return null;
  }

  int keyCode() {
    return key.get();
  }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    if (!value) end();
  }

  /** Plays one yourself. */
  void play(Emote e) {
    EntityPlayerSP me = mc.thePlayer;
    if (me == null || e == null || !enabled() || !allowed()) return;
    Emotes.start(me.getUniqueID(), e.id, 0);
    if (!watching && !SAME.equals(camera.get()) && mc.gameSettings.thirdPersonView == 0) {
      viewBefore = mc.gameSettings.thirdPersonView;
      viewSet = FRONT.equals(camera.get()) ? 2 : 1;
      mc.gameSettings.thirdPersonView = viewSet;
      watching = true;
    }
  }

  private void end() {
    if (mc.thePlayer == null) return;
    if (!Emotes.playing(mc.thePlayer.getUniqueID()).isEmpty()) Emotes.stop(mc.thePlayer.getUniqueID());
    camBack();
  }

  private void camBack() {
    if (!watching) return;
    watching = false;
    // a view the player chose meanwhile stays
    if (mc.gameSettings.thirdPersonView == viewSet) mc.gameSettings.thirdPersonView = viewBefore;
  }

  /** Test aid: {@code setfield ... tried wave}, then {@code callstatic ... test}; {@code test} with "" stops. */
  public static String tried = "wave";

  public static String test() {
    EmotesModule m = instance();
    if (tried.isEmpty()) m.end();
    else m.play(Emotes.byId(tried));
    return Emotes.playing(Minecraft.getMinecraft().thePlayer.getUniqueID());
  }

  @Override public void sync() {
    try {
      if (allowed()) key.list(); // no key taken for accounts without emotes
      Emotes.clean();
      EntityPlayerSP me = mc.thePlayer;
      if (me == null || mc.theWorld == null || dev.cbui.input.InputTrack.replaying()) {
        key.pressed(); // dropped
        if (me == null) {
          Emotes.clear();
          watching = false;
          dev.cbui.social.LukaNet.ownEmote("", 0);
        }
        return;
      }
      Emote now = Emotes.byId(Emotes.playing(me.getUniqueID()));
      if (watching && now == null) camBack();
      else if (now != null && (busy(me) || !now.walk && walks(me))) end();
      else if (watching && viewSet == 2 && walks(me) && mc.gameSettings.thirdPersonView == viewSet)
        mc.gameSettings.thirdPersonView = viewSet = 1; // from the front nobody sees where they walk
      dev.cbui.social.LukaNet.ownEmote(share.get() && allowed() ? Emotes.playing(me.getUniqueID()) : "", Emotes.age(me.getUniqueID()));
      if (key.pressed() && enabled() && allowed() && mc.currentScreen == null && !Emotes.all().isEmpty()) mc.displayGuiScreen(new EmoteWheel(this));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("emotes", error);
    }
  }

  private static boolean walks(EntityPlayerSP me) {
    return me.movementInput != null && (me.movementInput.moveForward != 0 || me.movementInput.moveStrafe != 0 || me.movementInput.jump);
  }

  /** Doing something that ends every emote. */
  private static boolean busy(EntityPlayerSP me) {
    return me.movementInput != null && me.movementInput.sneak || me.hurtTime > 0 || me.isSwingInProgress || me.isUsingItem() || me.isRiding() || !me.isEntityAlive();
  }
}
