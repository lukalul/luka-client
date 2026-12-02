package dev.cbui.gui;

import java.util.regex.Pattern;

/** Turns untranslated language keys ("shake-tweaks.disable-hand-shake") into words ("Disable hand shake"). */
public final class KeyText {
  private static final Pattern KEY = Pattern.compile("[a-z0-9_\\-]+(\\.[a-z0-9_\\-]+)+");

  private KeyText() {}

  public static boolean looksLikeKey(String text) {
    return text != null && KEY.matcher(text).matches();
  }

  /** The words of a key's last meaningful part; the text unchanged when it is not a key. */
  public static String words(String text) {
    if (!looksLikeKey(text)) return text;
    String[] parts = text.split("\\.");
    int i = parts.length - 1;
    while (i > 0 && (parts[i].equals("name") || parts[i].equals("title") || parts[i].equals("label"))) i--;
    String last = parts[i].replace('-', ' ').replace('_', ' ').trim();
    if (last.isEmpty()) return text;
    return Character.toUpperCase(last.charAt(0)) + last.substring(1);
  }

  /**
   * A heading from an id: "BetterHurtCam" or "better_hurt_cam" becomes "Better Hurt Cam"; a language key becomes its
   * words; text that already has spaces is left alone.
   */
  public static String title(String id) {
    if (id == null || id.trim().isEmpty()) return id;
    if (looksLikeKey(id)) return words(id);
    if (id.indexOf(' ') >= 0) return id;
    String spaced = id.replace('_', ' ').replace('-', ' ').replace('.', ' ')
        // a capital after a small letter or digit starts a word; so does the last capital of a run before a small one
        .replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ")
        .replaceAll("(?<=[A-Z])(?=[A-Z][a-z])", " ")
        .trim();
    StringBuilder out = new StringBuilder();
    for (String word : spaced.split("\\s+")) {
      if (word.isEmpty()) continue;
      if (out.length() > 0) out.append(' ');
      out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
    }
    return out.toString();
  }

  /** A hover hint that is still a raw key is worse than none. */
  public static String hint(String text) {
    return looksLikeKey(text) ? "" : text;
  }
}
