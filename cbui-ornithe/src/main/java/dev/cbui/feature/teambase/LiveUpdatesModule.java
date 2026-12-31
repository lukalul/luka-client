package dev.cbui.feature.teambase;

import dev.cbui.feature.FeatureModule;

/** New builds take effect while the game runs. Off: with the next start, as always. */
public final class LiveUpdatesModule extends FeatureModule {
  public LiveUpdatesModule() {
    super("Live Updates", true);
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "update restart hot swap reload version live"; }
}
