package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.ResourceLocation;

public final class PotionModule extends AbstractHudModule {
  private static final String SAMPLE_NAME = "Speed II", SAMPLE_TIME = "1:24";
  static final String ORDER_RECEIVED = "As received", ORDER_SHORTEST = "Shortest first", ORDER_LONGEST = "Longest first", ORDER_NAME = "By name";
  private static final ResourceLocation INVENTORY = new ResourceLocation("textures/gui/container/inventory.png");
  private final Setting.Toggle icons = grouped("Display", add(new Setting.Toggle("Show icons", true, "Draw the icon of each effect next to its name and time")));
  private final Setting.Toggle showNames = grouped("Display", add(new Setting.Toggle("Show names", true, "Show each effect's name above its time (off: icon and time only)")));
  private final Setting.Choice order = grouped("Display", add(Setting.tip(new Setting.Choice("Order", ORDER_RECEIVED, ORDER_RECEIVED, ORDER_SHORTEST, ORDER_LONGEST, ORDER_NAME),
      "The order of the effects: as the server sent them, by time left, or by name")));
  private final Setting.Toggle blink = grouped("Ending soon", add(new Setting.Toggle("Blink when ending", false, "Blink an effect that is about to run out")));
  private final Setting.Slider blinkBelow = Setting.showWhen(grouped("Ending soon", add(new Setting.Slider("Blink below", 5, 1, 30, 1,
      "Seconds left at which an effect starts to blink"))), () -> blink.get());
  private final Setting.Color timeColor = grouped("Text", add(new Setting.Color("Time color", 0xFFAAAAAA, "Colour of the time under each effect's name")));

  /** One active effect as drawn; the objects are reused from tick to tick. */
  private static final class Entry {
    String name, time;
    int icon, ticks, order;
  }

  private static final Comparator<Entry> SHORTEST = new Comparator<Entry>() {
    @Override public int compare(Entry a, Entry b) { return a.ticks != b.ticks ? Integer.compare(a.ticks, b.ticks) : Integer.compare(a.order, b.order); }
  };
  private static final Comparator<Entry> LONGEST = new Comparator<Entry>() {
    @Override public int compare(Entry a, Entry b) { return a.ticks != b.ticks ? Integer.compare(b.ticks, a.ticks) : Integer.compare(a.order, b.order); }
  };
  private static final Comparator<Entry> BY_NAME = new Comparator<Entry>() {
    @Override public int compare(Entry a, Entry b) { int c = a.name.compareToIgnoreCase(b.name); return c != 0 ? c : Integer.compare(a.order, b.order); }
  };

  private final List<Entry> entries = new ArrayList<>();
  private final List<Entry> pool = new ArrayList<>();

  public PotionModule() { super("Potion status", false, Anchor.BOTTOM_RIGHT, -5, -84, 80, 11); }

  /** Each effect is two lines (name, then time under it); its icon is as tall as both. */
  private int iconSize() { return icons.get() ? Math.round(linesHeight(2)) : 0; }

  /** Space the icon takes in front of the text. */
  private int iconSpace() { return icons.get() ? iconSize() + 4 : 0; }

  /** Text lines per effect: name and time, or the time alone. */
  private int textLines() { return showNames.get() ? 2 : 1; }

  /** Height of one effect, plus a small gap to the next. */
  private float entryStep() { return Math.max(iconSize(), linesHeight(textLines())) + 2; }

  @Override public void tick() {
    entries.clear();
    if (mc.thePlayer != null)
      for (PotionEffect effect : mc.thePlayer.getActivePotionEffects()) {
        Potion potion = Potion.potionTypes[effect.getPotionID()];
        if (potion == null) continue;
        String name = I18n.format(potion.getName());
        if (effect.getAmplifier() > 0) name += " " + level(effect.getAmplifier() + 1);
        int n = entries.size();
        if (pool.size() <= n) pool.add(new Entry());
        Entry e = pool.get(n);
        e.name = name;
        e.time = Potion.getDurationString(effect);
        e.icon = potion.hasStatusIcon() ? potion.getStatusIconIndex() : -1;
        e.ticks = effect.getDuration();
        e.order = n;
        entries.add(e);
      }
    String o = order.get();
    if (entries.size() > 1 && !ORDER_RECEIVED.equals(o))
      entries.sort(ORDER_SHORTEST.equals(o) ? SHORTEST : ORDER_LONGEST.equals(o) ? LONGEST : BY_NAME);
    boolean names = showNames.get();
    int widest = Math.max(names ? textWidth(SAMPLE_NAME) : 0, textWidth(SAMPLE_TIME));
    for (Entry e : entries) widest = Math.max(widest, Math.max(names ? textWidth(e.name) : 0, textWidth(e.time)));
    size(widest + iconSpace(), entryStep() * Math.max(1, entries.size()) - 2);
  }

  /** "II", "III"... like the inventory; past what the language file has, the plain number. */
  private static String level(int level) {
    String key = "enchantment.level." + level, text = I18n.format(key);
    return text.equals(key) ? Integer.toString(level) : text;
  }

  @Override protected boolean nothingToShow() { return entries.isEmpty(); }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (entries.isEmpty()) {
      if (editor) drawEntry(1, SAMPLE_NAME, SAMPLE_TIME, 0, false); // speed
      return;
    }
    // ends soon: half of every 500 ms the effect is drawn faded
    int limit = blink.get() ? Math.round(blinkBelow.get() * 20) : -1;
    boolean dim = (dev.cbui.render.ReplayClock.hudMillis() / 250L) % 2L == 1L;
    float y = 0;
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      drawEntry(e.icon, e.name, e.time, y, dim && e.ticks < limit);
      y += entryStep();
    }
  }

  /** Icon on the left, the name, and the time under the name (or the time alone, centred on the icon). */
  private void drawEntry(int icon, String name, String time, float y, boolean faded) {
    int space = iconSpace();
    boolean names = showNames.get();
    // the lines sit in the middle of the icon's height
    float textTop = y + Math.max(0f, (iconSize() - linesHeight(names ? 2 : 1)) / 2f);
    drawIcon(icon, 0, y, faded ? .3f : 1f);
    int nameColor = faded ? fade(textColor.get()) : textColor.get();
    int timeColor = faded ? fade(this.timeColor.get()) : this.timeColor.get();
    if (names) {
      text(name, space, textTop, nameColor);
      text(time, space, textTop + lineStep(), timeColor);
    } else {
      text(time, space, textTop, timeColor);
    }
  }

  /** The colour at about a third of its opacity (kept above the font's cut-off for nearly invisible text). */
  private static int fade(int argb) {
    int alpha = argb >>> 24 == 0 ? 0xFF : argb >>> 24;
    return Math.max(0x30, alpha * 3 / 10) << 24 | (argb & 0xFFFFFF);
  }

  private void drawIcon(int index, float x, float y, float alpha) {
    if (!icons.get() || index < 0) return;
    int size = iconSize();
    GlStateManager.color(1, 1, 1, alpha);
    GlStateManager.enableBlend();
    mc.getTextureManager().bindTexture(INVENTORY);
    // status icons are an 8-per-row sheet of 18 px cells starting at v = 198 in the inventory texture
    Gui.drawScaledCustomSizeModalRect(Math.round(x), Math.round(y), (index % 8) * 18, 198 + (index / 8) * 18, 18, 18, size, size, 256, 256);
    GlStateManager.color(1, 1, 1, 1);
  }
}
