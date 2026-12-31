package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;

/**
 * The big words a server puts in the middle of the screen: move them, size them or leave them out. The game still draws them
 * ({@code TitlesGuiIngameMixin} changes where and how big), so colours, fades and timing stay the server's. Switched off, no
 * titles are shown.
 */
public final class TitlesModule extends AbstractHudModule {
  /** From the titles' middle point: how far the title reaches up and the subtitle down at their usual size. */
  private static final float UP = 42, DOWN = 28;
  private static volatile TitlesModule instance;

  public final Setting.Toggle titles = grouped("Titles", add(new Setting.Toggle("Title", true, "")));
  public final Setting.Slider titleSize = Setting.showWhen(grouped("Titles", add(new Setting.Slider("Title size (%)", 100, 25, 200, 5, "Of the title alone"))), () -> titles.get());
  public final Setting.Toggle subtitles = grouped("Titles", add(new Setting.Toggle("Subtitle", true, "The smaller line under it")));
  public final Setting.Slider subtitleSize = Setting.showWhen(grouped("Titles", add(new Setting.Slider("Subtitle size (%)", 100, 25, 200, 5, "Of the subtitle alone"))), () -> subtitles.get());
  public final Setting.Toggle fit = grouped("Titles", add(new Setting.Toggle("Fit to the screen", true, "Long titles get smaller instead of running off the screen")));
  public final Setting.Slider opacity = grouped("Titles", add(new Setting.Slider("Opacity (%)", 100, 10, 100, 5, "")));
  public final Setting.Slider longest = grouped("Titles", add(new Setting.Slider("Longest time (s)", 0, 0, 10, .5f, "Titles go away after this long. 0: as long as the server says")));

  public TitlesModule() {
    super("Game titles", true, Anchor.CENTER, 0, (DOWN - UP) / 2, 176, UP + DOWN);
    background.setDefault(false);
    instance = this;
  }

  /** The box's colours and background have nothing to act on: the server's own colours stay. */
  @Override public List<Setting<?>> settings() {
    List<Setting<?>> all = super.settings();
    if (shown == null || known != all.size()) { // also asked while the settings are still being added
      known = all.size();
      List<Setting<?>> out = new ArrayList<>();
      for (Setting<?> s : all) if (!isCommon(s) || s instanceof Setting.Key || s == textShadow) out.add(s);
      shown = java.util.Collections.unmodifiableList(out);
    }
    return shown;
  }

  private List<Setting<?>> shown;
  private int known;

  @Override public String label() { return "Titles"; }

  /** The module, whatever its switch; null before the HUD exists. */
  public static TitlesModule get() { return instance; }

  public boolean shadowed() { return textShadow.get(); }

  private float up() { return titles.get() ? 40 * titleSize.get() / 100 + 2 : 2; }
  private float down() { return subtitles.get() ? 26 * subtitleSize.get() / 100 + 2 : 2; }

  @Override public void tick() { measure(); }

  private void measure() {
    FontRenderer font = mc.fontRendererObj;
    if (font == null) return;
    float w = 40;
    if (titles.get()) w = Math.max(w, font.getStringWidth("Title") * 4 * titleSize.get() / 100 + 8);
    if (subtitles.get()) w = Math.max(w, font.getStringWidth("Subtitle") * 2 * subtitleSize.get() / 100 + 8);
    size(w, up() + down());
  }

  /** The titles' middle point on the screen, in GUI units. */
  public float[] middle() {
    measure();
    float[] b = bounds(new ScaledResolution(mc));
    return new float[] {b[0] + b[2] / 2, b[1] + up() * scale()};
  }

  /** How much smaller a line has to be so that it stays on the screen. */
  public float fits(String text, float size, float x, int screen) {
    if (!fit.get() || text == null || text.isEmpty()) return 1;
    float half = mc.fontRendererObj.getStringWidth(text) * size / 2, room = Math.min(x, screen - x) - 4;
    return half <= room || room <= 8 ? 1 : room / half;
  }

  @Override protected boolean nothingToShow() { return true; } // the game draws them itself
  @Override protected boolean padded() { return false; }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (!editor) return;
    measure();
    int alpha = Math.round(opacity.get() * 2.55f) << 24;
    if (titles.get()) line("Title", 4 * titleSize.get() / 100, -10, alpha);
    if (subtitles.get()) line("Subtitle", 2 * subtitleSize.get() / 100, 5, alpha);
  }

  private void line(String text, float size, int y, int alpha) {
    GlStateManager.pushMatrix();
    GlStateManager.translate(contentWidth() / 2, up(), 0);
    GlStateManager.scale(size, size, 1);
    mc.fontRendererObj.drawString(text, -mc.fontRendererObj.getStringWidth(text) / 2f, y, 0xFFFFFF | alpha, textShadow.get());
    GlStateManager.popMatrix();
  }
}
