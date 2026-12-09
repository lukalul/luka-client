package dev.cbui.feature.serverfeatures;

import dev.cbui.feature.FeatureModule;

/**
 * One card for the things a server can send (2026-12-09): holograms, beams, borders, notifications, titles, coloured fire
 * and cooldown timers used to be seven cards that did nothing on most servers. Each is now a switch on this card
 * ({@link dev.cbui.feature.bridge.BridgeFeatures#merge}); the card's own switch turns all of them off at once.
 */
public final class ServerFeaturesModule extends FeatureModule {
  public ServerFeaturesModule() {
    super("Server features", true);
  }

  @Override public String category() { return "MODS"; }

  @Override public String searchWords() {
    return "holograms beams world border claims notifications titles coloured colored fire cooldowns timers apollo server";
  }
}
