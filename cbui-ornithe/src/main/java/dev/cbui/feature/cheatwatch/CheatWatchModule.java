package dev.cbui.feature.cheatwatch;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockIce;
import net.minecraft.block.BlockLadder;
import net.minecraft.block.BlockPackedIce;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.BlockSlime;
import net.minecraft.block.BlockVine;
import net.minecraft.block.BlockWeb;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemEnderPearl;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

/** Cheater Alerts: a private chat line when another player looks like they cheat. Sends nothing and reports nobody. */
public final class CheatWatchModule extends FeatureModule implements Features.Synced {
  private final Setting.Choice mode = add(Setting.tip(new Setting.Choice("Warn me", "Normal", "Careful", "Normal", "Sensitive", "Instant"),
      "Careful: only with a lot of proof. Sensitive: earlier, but wrong more often. Instant: at the first sign, often wrong."));
  private final Setting.Choice show = add(Setting.tip(new Setting.Choice("Show as", "Chat", "Chat", "Pop-up", "Both"), "Where alerts appear."));
  private final Setting.Toggle report = add(new Setting.Toggle("Report button", true, "A button behind the chat line that runs /wdr with the name. Nothing is sent until you click it."));
  private final Setting.Toggle sound = add(new Setting.Toggle("Alert sound", true, "A short note with every alert."));
  private final Setting.Toggle mark = add(new Setting.Toggle("Mark in player list", true, "A red sign behind the name until you change worlds."));
  private final Setting.Toggle skipTeam = add(new Setting.Toggle("Skip my team", true, "No alerts about teammates."));
  private final Setting.Toggle skipFriends = add(new Setting.Toggle("Skip friends", true, "No alerts about your luka friends."));
  private final Setting.Toggle remember = add(new Setting.Toggle("Remember players", false, "Keeps who was flagged in a file on this computer and tells you when you meet them again."));
  private final Setting.Toggle forgetAll = add(new Setting.Toggle("Forget everyone", false, "Empties the list of remembered players.").button("Forget"));
  private final Setting.Toggle party = add(new Setting.Toggle("Tell my party", false, "Hypixel only: also writes alerts into party chat, where everybody in it reads them. Alerts can be wrong."));
  private final Setting.Toggle[] checks = new Setting.Toggle[CheatWatch.Check.values().length];

  private static final String[] ABOUT = {
      "Hits without looking, through walls or players, while eating, or many players at once.", "Swings while blocking, or blocks right before every hit.",
      "Hits from too far away.", "Takes no knockback, or stops halfway.", "Does not slow down when hitting or using an item.",
      "Runs while blocking, eating or drawing a bow.", "Bridges or climbs faster than anyone can, or without looking.",
      "Sneaks for an instant, or at the same spot, at every edge. Very good players can look like this.",
      "The view jumps to a player and back, or does not match the way they run.", "The view follows a player without ever being off.",
      "Blocks break too early.", "Mines blocks behind other players. Some servers allow this.", "Moves faster than anyone can.", "Stays in the air.",
      "Hops faster, lands earlier or turns harder in the air than the game allows.", "Stops at every edge without sneaking, where anyone else falls.",
      "Breaks beds and blocks through other blocks, or without looking at them.", "Throws potions nobody ever sees in their hand, each in the same time.",
      "Freezes or lags in fights only. A bad connection can look like this."};

  /** The last angles and ground state the server sent, by entity id. */
  private final Map<Integer, Object[]> looks = new HashMap<>();
  /** How many alerts each player has had in this world. */
  private final Map<java.util.UUID, Integer> alerted = new HashMap<>();
  private final CheatWatch watch = new CheatWatch(new CheatWatch.Blocks() {
    @Override public boolean full(int x, int y, int z) { Block b = block(x, y, z); return b != null && b.isFullCube() && b.isOpaqueCube(); }
    @Override public boolean bed(int x, int y, int z) { return block(x, y, z) instanceof net.minecraft.block.BlockBed; }
    @Override public boolean solid(int x, int y, int z) { Block b = block(x, y, z); return b != null && b.getMaterial().blocksMovement(); }
    @Override public boolean special(int x, int y, int z) {
      Block b = block(x, y, z);
      return b == null || b.getMaterial().isLiquid() || b instanceof BlockWeb || b instanceof BlockLadder || b instanceof BlockVine
          || b instanceof BlockIce || b instanceof BlockPackedIce || b instanceof BlockSlime || b instanceof BlockPistonBase;
    }
  }, this::alert);
  /** Remembered players already mentioned in this world; who is not looked at; lines for the party. */
  private final java.util.Set<java.util.UUID> met = new java.util.HashSet<>();
  private java.util.Set<java.util.UUID> skipped = new java.util.HashSet<>();
  private final java.util.ArrayDeque<String> partyLines = new java.util.ArrayDeque<>();
  private int ticks;
  private World world;
  private long lastTick;
  private int sinceTime;

  public CheatWatchModule() {
    super("Cheater Alerts", true);
    for (CheatWatch.Check c : CheatWatch.Check.values())
      checks[c.ordinal()] = add(new Setting.Toggle(c.label, c != CheatWatch.Check.MINE_THROUGH && c != CheatWatch.Check.FAKE_LAG, ABOUT[c.ordinal()]));
  }

  @Override public String category() { return "UTILITY"; }

  /** The card while it is on, else null. */
  public static CheatWatchModule active() {
    CheatWatchModule card = Features.get(CheatWatchModule.class);
    return card != null && card.enabled() ? card : null;
  }

  private Block block(int x, int y, int z) {
    if (world == null) return null;
    BlockPos at = new BlockPos(x, y, z);
    if (!world.isBlockLoaded(at)) return null;
    IBlockState state = world.getBlockState(at);
    return state.getBlock();
  }

  // ---- from the packets, on the game's own thread ----

  public void other() { watch.other(); }
  public void mining(int id, BlockPos at, int stage) { watch.mining(id, at.getX(), at.getY(), at.getZ(), stage); }

  public void changed(BlockPos at, IBlockState now) {
    if (now == null || at == null) return;
    Block block = now.getBlock();
    if (block.getMaterial() == net.minecraft.block.material.Material.air) watch.gone(at.getX(), at.getY(), at.getZ());
    else if (block.getMaterial().blocksMovement()) watch.placed(at.getX(), at.getY(), at.getZ());
  }

  /** The sign behind a name in the player list, or nothing. */
  public static String sign(java.util.UUID id) {
    CheatWatchModule card = active();
    return card != null && card.mark.get() && card.alerted.containsKey(id) ? " \u00a7c\u26a0" : "";
  }

  public void look(int id, float yaw, float pitch, boolean ground) { looks.put(id, new Object[] {yaw, pitch, ground}); }

  public void ground(int id, boolean ground) {
    Object[] look = looks.get(id);
    if (look != null) look[2] = ground;
  }

  public void swing(int id) { watch.swing(id); }
  public void hurt(int id) { watch.hurt(id); }
  public void explosion() { watch.explosion(); }
  public void potion(double x, double y, double z) { watch.potion(x, y, z); }

  /** The server sends the time once a second: more or fewer ticks in between mean lag. */
  public void time() {
    if (Math.abs(sinceTime - 20) > 5) watch.lag(40);
    sinceTime = 0;
  }

  @Override public void sync() {
    Minecraft mc = Minecraft.getMinecraft();
    if (forgetAll.get()) {
      forgetAll.set(false);
      int n = FlaggedPlayers.forgetAll();
      if (mc.thePlayer != null) say(new ChatComponentText("\u00a75[luka] \u00a7f" + n + (n == 1 ? " player" : " players") + " forgotten."));
    }
    if (!enabled() || mc.theWorld == null || mc.thePlayer == null || mc.getNetHandler() == null) {
      if (world != null) forget(null);
      return;
    }
    try {
      if (world != mc.theWorld) forget(mc.theWorld);
      long now = System.nanoTime();
      if (now - lastTick > 250_000_000L) watch.lag(20);
      lastTick = now;
      sinceTime++;
      watch.instant = "Instant".equals(mode.get());
      watch.care = "Careful".equals(mode.get()) ? 1.6 : watch.instant || "Sensitive".equals(mode.get()) ? 0.7 : 1;
      if (ticks++ % 20 == 0) {
        skipped = skipped(mc);
        String line = partyLines.poll();
        if (line != null && party.get() && dev.cbui.feature.hypixel.HypixelState.onHypixel()) mc.thePlayer.sendChatMessage(line);
      }
      for (EntityPlayer p : mc.theWorld.playerEntities) {
        boolean self = p == mc.thePlayer;
        if (!self && (!(p instanceof EntityOtherPlayerMP) || p.isInvisible() || p.isDead || p.getHealth() <= 0
            || p.getUniqueID().version() == 2 || mc.getNetHandler().getPlayerInfo(p.getUniqueID()) == null)) continue; // NPCs have id version 2
        Object[] look = self ? null : looks.get(p.getEntityId());
        if (!self && look == null) continue;
        if (!self && remember.get() && !skipped.contains(p.getUniqueID())) meet(p);
        boolean odd = p.isRiding() || p.isBurning() || p.isPlayerSleeping() || p.getDataWatcher().getWatchableObjectInt(7) != 0;
        watch.sample(p.getEntityId(), p.getUniqueID(), p.getName(), self,
            self ? p.posX : p.serverPosX / 32.0, self ? p.posY : p.serverPosY / 32.0, self ? p.posZ : p.serverPosZ / 32.0,
            self ? p.rotationYaw : (Float) look[0], self ? p.rotationPitch : (Float) look[1], self ? p.onGround : (Boolean) look[2],
            p.isSprinting(), p.isSneaking(), self ? p.isUsingItem() : p.isEating(), item(p.getHeldItem()), odd);
      }
      watch.endTick();
    } catch (Throwable error) { Cbui.reportOnce("cheater alerts", error); }
  }

  /** For tests: what has been judged so far, without names. */
  public static String stats() { return active() == null ? "off" : active().watch.stats(); }

  private void forget(World next) {
    world = next;
    looks.clear();
    alerted.clear();
    met.clear();
    skipped.clear();
    partyLines.clear();
    ticks = 0;
    watch.clear();
    sinceTime = 0;
  }

  private static CheatWatch.Item item(ItemStack stack) {
    if (stack == null) return CheatWatch.Item.NONE;
    Item item = stack.getItem();
    if (item instanceof ItemSword) return CheatWatch.Item.SWORD;
    if (item instanceof ItemBlock) return CheatWatch.Item.BLOCK;
    if (item instanceof ItemBow || item instanceof ItemFishingRod || item instanceof ItemSnowball || item instanceof ItemEgg
        || item instanceof ItemEnderPearl) return CheatWatch.Item.THROWN;
    if (item instanceof ItemPotion && ItemPotion.isSplash(stack.getMetadata())) return CheatWatch.Item.POTION;
    return item instanceof ItemFood || item instanceof ItemPotion || item instanceof net.minecraft.item.ItemBucketMilk ? CheatWatch.Item.USABLE : CheatWatch.Item.OTHER;
  }

  private java.util.Set<java.util.UUID> skipped(Minecraft mc) {
    java.util.Set<java.util.UUID> ids = new java.util.HashSet<>();
    try {
      if (skipTeam.get()) ids.addAll(dev.cbui.feature.pings.PingGame.mateIds(mc));
      dev.cbui.social.LukaNet.FriendsData friends = skipFriends.get() ? dev.cbui.social.LukaNet.friends() : null;
      if (friends != null) for (dev.cbui.social.LukaNet.Person f : friends.friends) if (!f.uuid.isEmpty()) ids.add(java.util.UUID.fromString(f.uuid));
    } catch (Throwable error) { Cbui.reportOnce("cheater alerts, teammates", error); }
    return ids;
  }

  /** The first sight of a remembered player in this world. */
  private void meet(EntityPlayer p) {
    if (met.size() >= 200 || !met.add(p.getUniqueID())) return;
    FlaggedPlayers.Entry known = FlaggedPlayers.get(p.getUniqueID());
    if (known == null) return;
    ChatComponentText line = new ChatComponentText("\u00a75[luka] \u00a7c" + p.getName() + " \u00a77was flagged before: " + String.join(", ", known.reasons) + " ");
    line.appendSibling(button("Forget", FORGET + p.getUniqueID(), "Take this player off your list"));
    say(line);
  }

  private static final String FORGET = "/lukaforget ";

  /** A click on "Forget". True when the text was meant for this card. */
  public static boolean command(String text) {
    if (text == null || !text.startsWith(FORGET)) return false;
    String name = FlaggedPlayers.forget(text.substring(FORGET.length()).trim());
    if (Minecraft.getMinecraft().thePlayer != null) say(new ChatComponentText("\u00a75[luka] \u00a7f" + (name == null ? "Not on your list." : name + " forgotten.")));
    return true;
  }

  private static ChatComponentText button(String word, String command, String hint) {
    ChatComponentText b = new ChatComponentText("\u00a77[\u00a7b" + word + "\u00a77]");
    b.getChatStyle().setChatClickEvent(new net.minecraft.event.ClickEvent(net.minecraft.event.ClickEvent.Action.RUN_COMMAND, command))
        .setChatHoverEvent(new net.minecraft.event.HoverEvent(net.minecraft.event.HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hint)));
    return b;
  }

  private static void say(ChatComponentText line) { Minecraft.getMinecraft().thePlayer.addChatMessage(line); }

  private void alert(CheatWatch.Player who, CheatWatch.Check check, String why) {
    if (!checks[check.ordinal()].get() || mc.thePlayer == null || skipped.contains(who.uuid)) return;
    int times = alerted.merge(who.uuid, 1, Integer::sum);
    boolean plain = who.name.matches("[A-Za-z0-9_]{1,16}"), replay = dev.cbui.input.InputTrack.replaying();
    if (!"Pop-up".equals(show.get())) {
      ChatComponentText line = new ChatComponentText("\u00a75[luka] \u00a7c" + who.name + " \u00a7fmay be cheating: \u00a7c" + check.label
          + " \u00a77(" + why + (times > 1 ? ", alert " + times : "") + ") ");
      if (report.get() && plain && !replay) line.appendSibling(button("Report", "/wdr " + who.name, "Runs /wdr " + who.name));
      say(line);
    }
    if (!"Chat".equals(show.get())) dev.cbui.gui.onyx.MessagePopups.notice(who.name + " may be cheating", check.label + ": " + why);
    if (sound.get()) mc.thePlayer.playSound("note.pling", 0.6f, 0.8f);
    if (replay || !plain) return;
    if (remember.get()) FlaggedPlayers.add(who.uuid, who.name, check.label);
    if (party.get() && dev.cbui.feature.hypixel.HypixelState.onHypixel() && partyLines.size() < 10) partyLines.add("/pc " + who.name + " may be cheating: " + check.label);
  }
}
