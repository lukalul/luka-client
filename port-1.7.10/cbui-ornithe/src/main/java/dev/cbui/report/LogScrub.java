package dev.cbui.report;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Takes sign-in secrets out of log text: Minecraft's "(Session ID is token:...:...)" start-up line, --accessToken on
 * command lines (Java crash files list the whole command line), "accessToken"/"refresh_token"/... values in any
 * key=value or JSON form, "Bearer ..." headers and JWTs (Microsoft/Xbox/Minecraft tokens). Used on everything SEND LOGS
 * sends, and (launcher) on the game's own log files before each start, so the player never has their session ID
 * sitting in a log either. The same file exists in the launcher and in cbui (both versions); keep them identical.
 */
public final class LogScrub {
  private static final String HIDDEN = "<hidden by luka>";
  private static final Pattern SESSION_LINE = Pattern.compile("\\(Session ID is [^)\\r\\n]*\\)");
  private static final Pattern TOKEN_TRIPLE = Pattern.compile("token:[^:\\s)]{2,}:[0-9a-fA-F-]{32,36}");
  private static final Pattern ARG = Pattern.compile(
      "(--(?:accessToken|session|clientId|xuid)[ =])(?!<hidden)(\\S+)");
  private static final Pattern KEY_VALUE = Pattern.compile(
      "(?i)(\"?(?:access_?token|refresh_?token|id_?token|session_?id|client_?token|auth_?token|xbl_?token|xsts_?token"
          + "|minecraft_?token|authorization|password|passwd|secret|api_?key)\"?\\s*[:=]\\s*\"?)(?!<hidden)(?:Bearer\\s+)?"
          + "(?!<hidden)([^\\s\"',;}&]{6,})");
  private static final Pattern BEARER = Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]{12,}");
  private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}");
  private static final Pattern XBL = Pattern.compile("XBL3\\.0 x=[^;\\s]+;(?!<hidden)[^\\s\"']+");

  private LogScrub() {
  }

  /** text with every secret replaced; unchanged when there is none. */
  public static String clean(String text) {
    if (text == null || text.isEmpty()) return text;
    String s = SESSION_LINE.matcher(text).replaceAll("(Session ID " + Matcher.quoteReplacement(HIDDEN) + ")");
    s = TOKEN_TRIPLE.matcher(s).replaceAll(Matcher.quoteReplacement(HIDDEN));
    s = ARG.matcher(s).replaceAll("$1" + Matcher.quoteReplacement(HIDDEN));
    s = KEY_VALUE.matcher(s).replaceAll("$1" + Matcher.quoteReplacement(HIDDEN));
    s = BEARER.matcher(s).replaceAll("$1" + Matcher.quoteReplacement(HIDDEN));
    s = XBL.matcher(s).replaceAll(Matcher.quoteReplacement("XBL3.0 " + HIDDEN));
    s = JWT.matcher(s).replaceAll(Matcher.quoteReplacement(HIDDEN));
    return s;
  }

  /** A gzipped log: unpacked, passed through edit, packed again. */
  public static byte[] gzipText(byte[] gz, TextEdit edit) throws IOException {
    String text;
    InputStream in = new GZIPInputStream(new ByteArrayInputStream(gz));
    try {
      text = new String(readAll(in), StandardCharsets.UTF_8);
    } finally {
      in.close();
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    OutputStream out = new GZIPOutputStream(bytes);
    try {
      out.write(edit.apply(text).getBytes(StandardCharsets.UTF_8));
    } finally {
      out.close();
    }
    return bytes.toByteArray();
  }

  private static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int n;
    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    return out.toByteArray();
  }

  /** What gzipText does to the unpacked text. */
  public interface TextEdit {
    String apply(String text);
  }

  // ---- personal details: the same as the launcher's
  // LogReport.personal, for the in-game Send Logs and the crash reports, on top of clean()'s sign-in secrets ----

  private static final String HOME_TAG = "<home>", USER_TAG = "<user>";
  private static final Pattern USER_DIR = Pattern.compile(
      "(?i)([A-Z]:(?:\\\\|/)+(?:Users|Documents and Settings)(?:\\\\|/)+|/home/|/Users/)(?!<)([^\\\\/:*?\"<>|\\r\\n]+)");
  private static final Pattern EMAIL = Pattern.compile(
      "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  private static final Pattern IPV4 = Pattern.compile(
      "(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?![\\d.])");
  private static final Pattern IPV6 = Pattern.compile(
      "(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?![0-9a-f:])");
  private static volatile Pattern[] ownNames;

  /** The account's user name and the computer's name, as whole words (made once). */
  private static Pattern[] ownNames() {
    Pattern[] names = ownNames;
    if (names == null) {
      java.util.List<Pattern> list = new java.util.ArrayList<Pattern>();
      for (String name : new String[] {System.getProperty("user.name", ""), System.getenv("USERNAME"), System.getenv("COMPUTERNAME")}) {
        if (name != null && name.length() >= 3)
          list.add(Pattern.compile("(?i)(?<![A-Za-z0-9])" + Pattern.quote(name) + "(?![A-Za-z0-9])"));
      }
      ownNames = names = list.toArray(new Pattern[0]);
    }
    return names;
  }

  /**
   * Takes personal details out of a text that is about to leave the PC: the user name in folder paths (and the
   * account's user name and computer name anywhere), e-mail addresses and IP addresses (loopback kept). The Minecraft
   * name stays: luka's team needs it to help, and it is public anyway.
   */
  public static String personal(String text) {
    if (text == null || text.isEmpty()) return text;
    String s = text;
    String home = System.getProperty("user.home", "");
    if (home.length() > 3) {
      s = s.replace(home, HOME_TAG).replace(home.replace('\\', '/'), HOME_TAG).replace(home.replace("\\", "\\\\"), HOME_TAG);
    }
    s = USER_DIR.matcher(s).replaceAll("$1" + Matcher.quoteReplacement(USER_TAG));
    for (Pattern name : ownNames()) s = name.matcher(s).replaceAll(USER_TAG);
    s = EMAIL.matcher(s).replaceAll("<email>");
    Matcher m = IPV4.matcher(s);
    StringBuffer out = new StringBuffer();
    while (m.find()) {
      String ip = m.group();
      m.appendReplacement(out, ip.startsWith("127.") || ip.equals("0.0.0.0") ? ip : "<ip>");
    }
    m.appendTail(out);
    return IPV6.matcher(out.toString()).replaceAll("<ip>");
  }
}
