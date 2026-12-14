package dev.cbui.feature.hypixel;

import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.util.ResourceLocation;

/**
 * "Hypixel Notifications": short on-screen notes from the Hypixel mods (a bed destroyed, near the build limit, a booster,
 * a quest done). Each fades after a few seconds; with this box off they go to the action bar instead.
 */
public final class HypixelNoticesModule extends AbstractHudModule {
  private static final int MAX = 6;
  private static final String[] TEXT = new String[MAX];
  private static final int[] COLOUR = new int[MAX];
  private static final long[] AT = new long[MAX];
  private static int head;

  private final Setting.Slider seconds = grouped("Notifications", add(new Setting.Slider("Show for (s)", 5, 2, 15, 1, "")));
  private final Setting.Slider lines = grouped("Notifications", add(new Setting.Slider("Most at once", 3, 1, MAX, 1, "")));
  private final Setting.Toggle sound = grouped("Notifications", add(new Setting.Toggle("Sound", true, "A short note when one appears")));
  private final Setting.Toggle useColours = grouped("Notifications", adv(new Setting.Toggle("Coloured notes", true, "Off: every note in the text colour")));

  private final String[] shown = new String[MAX];
  private final int[] shownColour = new int[MAX];
  private int count;
  private int seen = -1;

  public HypixelNoticesModule() {
    super("Hypixel Notifications", true, Anchor.TOP_CENTER, 0, 60, 120, 11);
    background.setDefault(false);
  }

  /** Shows a note (main thread). */
  static void post(String text, int colour) {
    HypixelNoticesModule m = Features.get(HypixelNoticesModule.class);
    Minecraft mc = Minecraft.getMinecraft();
    if (m == null || !m.enabled()) {
      try { if (mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying(text, false); } catch (Throwable ignored) { }
      return;
    }
    head = (head + 1) % MAX;
    TEXT[head] = text;
    COLOUR[head] = colour;
    AT[head] = System.currentTimeMillis();
    stamp++;
    if (m.sound.get()) {
      try { mc.getSoundHandler().playSound(PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("note.pling"), 1.4f)); } catch (Throwable ignored) { }
    }
  }

  private static int stamp;
  private long nextExpiry;

  @Override public void tick() {
    long now = System.currentTimeMillis();
    if (seen == stamp && (nextExpiry == 0L || now < nextExpiry)) return;
    seen = stamp;
    long life = (long) (seconds.get() * 1000f);
    int max = Math.round(lines.get());
    count = 0;
    nextExpiry = 0L;
    float widest = 0;
    for (int k = 0; k < MAX && count < max; k++) {
      int i = ((head - k) % MAX + MAX) % MAX;
      if (TEXT[i] == null || now - AT[i] >= life) continue;
      shown[count] = TEXT[i];
      shownColour[count] = COLOUR[i];
      long ends = AT[i] + life;
      if (nextExpiry == 0L || ends < nextExpiry) nextExpiry = ends;
      widest = Math.max(widest, textWidth(TEXT[i]));
      count++;
    }
    size(Math.max(widest, count == 0 ? textWidth("Red Bed destroyed!") : 40), linesHeight(Math.max(count, 1)));
  }

  @Override protected boolean nothingToShow() {
    return count == 0;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (editor && count == 0) {
      text("Red Bed destroyed!", 0, 0, useColours.get() ? 0xFFFF5555 : textColor.get());
      return;
    }
    float y = 0;
    for (int i = 0; i < count; i++) {
      text(shown[i], 0, y, useColours.get() ? shownColour[i] : textColor.get());
      y += lineStep();
    }
  }
}
