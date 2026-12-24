package dev.cbui.feature.teambase;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import java.lang.reflect.Method;

/** The time until the server's next chat game, as the Team Sync mod tells it. */
public final class ChatGamesModule extends AbstractHudModule {
  private static final float LEAST = 96;
  private static Method says;

  static {
    try {
      says = Class.forName("dev.teamsync.TeamSync").getMethod("games", boolean.class);
    } catch (Throwable leftOut) {
      says = null;
    }
  }

  private final Setting.Toggle sound = add(new Setting.Toggle("Sound", true, "A short sound 10 seconds before the next one"));
  private Object[] now;

  public ChatGamesModule() {
    super("Chat Games", true, Anchor.TOP_LEFT, 5, 90, LEAST, 26);
  }

  @Override public void tick() {
    if (says == null) return;
    try {
      now = (Object[]) says.invoke(null, sound.get());
    } catch (Throwable error) {
      Cbui.reportOnce("chat games box", error);
      now = null;
    }
    if (now != null) fit(now);
  }

  private void fit(Object[] s) {
    size(Math.max(LEAST, Math.max(textWidth((String) s[0]), textWidth((String) s[1]))), lineHeight() * 2 + 7);
  }

  @Override protected boolean nothingToShow() { return now == null; }

  @Override protected void draw(float partialTicks, boolean editor) {
    Object[] s = now;
    if (s == null) {
      s = new Object[] {"12:34", "Next chat game", 0.18f, false};
      fit(s);
    }
    float w = contentWidth(), h = contentHeight();
    text((String) s[1], 0, 0, 0xFFB4BAC6);
    text((String) s[0], 0, lineHeight() + 2, (Boolean) s[3] ? 0xFFFFD24D : textColor.get());
    Draw.rect(0, h - 2, w, h, 0x50FFFFFF);
    Draw.rect(0, h - 2, w * Math.max(0, Math.min(1, (Float) s[2])), h, (Boolean) s[3] ? 0xFFFFD24D : 0xFF5AB8FF);
  }
}
