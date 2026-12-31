package dev.cbui.feature.ambiance;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.feature.customweather.CustomWeatherModule;
import dev.cbui.feature.fogcontrol.FogControlModule;
import dev.cbui.feature.skyclock.SkyClockModule;
import dev.cbui.hud.Setting;

/**
 * Ambiance: the world as the player wants to see it, on this screen only: time of day and moon, weather, sky colour and fog.
 * The three cards it replaces (Time Changer, Custom Weather, Fog Control) go on doing the work, each under its switch here;
 * their rows are this card's rows, and switching one of them by name moves its switch.
 */
public final class AmbianceModule extends FeatureModule {
  public static final String NAME = "Ambiance", TIME = "Change the time", WEATHER = "Change the weather", SKY = "Change sky and fog";

  private final Setting.Toggle time = new Setting.Toggle(TIME, false, "Time of day and moon, only on your screen.");
  private final Setting.Toggle weather = new Setting.Toggle(WEATHER, false, "Clear, rain or snow, only on your screen.");
  private final Setting.Toggle sky = new Setting.Toggle(SKY, false, "Colour of the sky, colour and distance of the fog.");

  public AmbianceModule() { super(NAME, true); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() {
    return "ambience atmosphere time changer day night clock custom weather rain snow storm thunder clear sky colour color fog control";
  }

  /** Takes the rows of the cards it replaces, each under its switch. */
  public void host(SkyClockModule clock, CustomWeatherModule falling, FogControlModule fog) {
    take(time, clock);
    take(weather, falling);
    take(sky, fog);
  }

  private void take(Setting.Toggle toggle, Part part) {
    adopt(toggle);
    if (part == null) return;
    for (Setting<?> row : part.settings()) if (!part.isCommon(row)) adopt(Setting.alsoWhen(row, toggle::get));
    part.join(this, toggle);
  }

  /** One of the cards behind this one: it has no card, and its switch is a row here. */
  public abstract static class Part extends FeatureModule {
    private AmbianceModule host;
    private Setting.Toggle toggle;

    protected Part(String name) { super(name, false); }

    private void join(AmbianceModule host, Setting.Toggle toggle) {
      this.host = host;
      this.toggle = toggle;
    }

    @Override public final boolean visible() { return host == null; }

    @Override public final boolean userEnabled() {
      return host == null ? super.userEnabled() : host.userEnabled() && toggle.get();
    }

    @Override public final boolean enabled() {
      return host == null ? super.enabled() : host.enabled() && toggle.get() && !serverBlocked();
    }

    @Override public final void enabled(boolean value) {
      super.enabled(value);
      if (host == null) return;
      toggle.set(value);
      if (value && !host.userEnabled()) host.enabled(true);
    }
  }
}
