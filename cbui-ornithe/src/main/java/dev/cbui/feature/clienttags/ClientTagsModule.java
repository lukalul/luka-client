package dev.cbui.feature.clienttags;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;

/**
 * Client Tags: a small badge behind the names of players on another client. Off by default: while on, the player's name and
 * "luka" go to the tag server ({@link TagServer}).
 */
public final class ClientTagsModule extends FeatureModule implements Features.Synced {
  public final Setting.Toggle nametags = add(new Setting.Toggle("On nametags", true, "Badges beside the names over players."));
  public final Setting.Toggle tabList = add(new Setting.Toggle("In the tab list", true, "Badges beside the names in the player list."));
  private final Setting.Toggle[] clients = new Setting.Toggle[ClientTags.Client.values().length];

  public ClientTagsModule() {
    super("Client Tags", false);
    for (ClientTags.Client c : ClientTags.Client.values())
      clients[c.ordinal()] = add(new Setting.Toggle(c.label, true, "Show players on " + c.label + "."));
  }

  @Override public String category() { return "UTILITY"; }

  int mask() {
    int mask = 0;
    for (int i = 0; i < clients.length; i++) if (clients[i].get()) mask |= 1 << i;
    return mask;
  }

  @Override public void sync() {
    ClientTags.tick(enabled());
  }
}
