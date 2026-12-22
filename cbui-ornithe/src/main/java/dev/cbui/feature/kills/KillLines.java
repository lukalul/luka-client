package dev.cbui.feature.kills;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads kills and deaths out of a server's chat lines: "Victim was slain by You", "Victim[3] was shot by You[7] using
 * [Bow]", "You killed Victim". The replay viewer and the replay editor use the same rules.
 */
public final class KillLines {
  private static final String COUNT = "(?:\\s?[\\[(]\\d+[\\])])?", NAME = "(\\w{3,16})" + COUNT;
  private static final String START = "^\\W*(?:\\[[^\\]]*\\]\\s*)*";
  /** "was ... by" that is not a death. */
  private static final String NO_DEATH = "(?!(?:invited|kicked|banned|muted|promoted|demoted|added|removed|healed|revived|accepted|warned|given|"
      + "summoned|teleported|tagged|selected|challenged|saved|reported|unmuted|unbanned|granted|awarded|joined|left)\\b)";
  private static final String KILLED = "(?:slain|shot|killed|blown up|fireballed|pummeled|squashed|impaled|speared|stung|doomed|"
      + "finished off|finished|knocked|burned|burnt|struck|obliterated|cooked|slaughtered|eliminated|murdered|destroyed|executed|"
      + "slew|slayed|took down|ended)";
  private static final String NO_NAME = "(?!(?:the|your|all|and|you)\\b)";

  private final Pattern passive, active, you, death;
  private final String me;

  public KillLines(String player) {
    me = player;
    String name = Pattern.quote(player);
    passive = rule(NAME + " (?:was|were|got) " + NO_DEATH + "[^:]{2,60}? by (?:" + name + "|you)\\b.*");
    active = rule(name + COUNT + " " + KILLED + " " + NO_NAME + NAME + "\\b.*");
    you = rule("you (?:have )?(?:killed|slain|slew|eliminated|murdered|slaughtered|finished) " + NO_NAME + NAME + "\\b.*");
    death = rule("(?:" + name + COUNT + "|you) (?:(?:was|were|got) " + NO_DEATH + "[^:]{2,60}? by \\w|(?:died|drowned|starved|"
        + "suffocated|withered|blew up|fell (?:from|off|out|into|to)|hit the ground|went up in flames|burned to death|tried to swim|walked into)\\b).*");
  }

  private static Pattern rule(String text) {
    return Pattern.compile(START + text, Pattern.CASE_INSENSITIVE);
  }

  /** The player who was killed in this line (colours taken out), or null when it is not a kill of ours. */
  public String victim(String line) {
    for (Pattern p : new Pattern[] {passive, active, you}) {
      Matcher m = p.matcher(line);
      if (m.matches()) return m.group(1).equalsIgnoreCase(me) || m.group(1).equalsIgnoreCase("you") ? null : m.group(1);
    }
    return null;
  }

  /** Whether this line says that we died. */
  public boolean death(String line) {
    return death.matcher(line).matches();
  }
}
