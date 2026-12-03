package dev.cbui;

/** What this build ships with. Luka Online talks to the luka.wtf service (api.luka.wtf). */
public final class Release {
  /** Luka Online: sign-in (verified with Mojang), friends, and the luka icon beside other luka players' nametags. */
  public static final boolean SOCIAL = true;
  /**
   * Capes (luka capes on luka players, the Cosmetics screen). Safe before the service has them: a service without the cosmetics
   * endpoints answers 404, which means no capes and one line in the Cosmetics screen, nothing else.
   */
  public static final boolean COSMETICS = true;
  /** Direct messages between friends: not on the service yet. */
  public static final boolean MESSAGES = true;
  /** The Discord application Rich Presence shows under ("Playing luka"); empty = no Discord status. */
  public static final String DISCORD_APP_ID = "1575546703149535485";
  /** Friend pings (waypoints): not on the service yet. */
  public static final boolean PINGS = false;

  private Release() { }
}
