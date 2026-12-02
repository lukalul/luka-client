package dev.cbui;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Readable names for the FPS profile (2026-12-02, owner: "add auto remapping to the luka profiles"). A shipped game runs
 * on Ornithe's intermediary names, so reports showed net.minecraft.unmapped.C_23014920.m_46007260; this turns that into
 * net.minecraft.client.render.TextRenderer.drawGlyph. The table (assets/cbui/profiler-names.txt.gz) is made from
 * Ornithe's Feather mappings (CC0-1.0) by tools/luka/profiler_names.py and read once, when the first report is written.
 * Names that are not in it (luka's own classes, the JDK, a dev game's names) stay as they are.
 */
final class ProfilerNames {
  private static final String UNMAPPED = "net.minecraft.unmapped.";
  private static Map<String, String> classes, methods;

  private ProfilerNames() {}

  private static synchronized void load() {
    if (classes != null) return;
    Map<String, String> c = new HashMap<>(), m = new HashMap<>();
    try (InputStream in = ProfilerNames.class.getResourceAsStream("/assets/cbui/profiler-names.txt.gz")) {
      if (in != null) {
        BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8));
        for (String line; (line = r.readLine()) != null; ) {
          int a = line.indexOf('\t'), b = line.indexOf('\t', a + 1);
          if (a != 1 || b < 0) continue;
          (line.charAt(0) == 'c' ? c : m).put(line.substring(a + 1, b), line.substring(b + 1));
        }
      }
    } catch (Exception unreadable) {
      // the report keeps the raw names
    }
    classes = c;
    methods = m;
  }

  /** "class.method" with Feather's names where known. */
  static String describe(String className, String method) {
    load();
    String cls = className;
    if (className.startsWith(UNMAPPED)) {
      String named = classes.get(className.substring(UNMAPPED.length()));
      if (named != null) cls = named;
    }
    String name = method;
    if (method.startsWith("m_")) {
      String named = methods.get(method);
      if (named != null) name = named;
    } else if (method.indexOf('$') > 0) {
      // mixin handlers keep the target's intermediary name at the end: handler$zdc000$astatine$renderEntities is fine,
      // redirect$...$m_12345 is not
      int at = method.lastIndexOf("m_");
      if (at > 0) {
        int end = at + 2;
        while (end < method.length() && Character.isDigit(method.charAt(end))) end++;
        String named = methods.get(method.substring(at, end));
        if (named != null) name = method.substring(0, at) + named + method.substring(end);
      }
    }
    return cls + "." + name;
  }

  /** A class name alone (packages, owners), remapped the same way. */
  static String className(String className) {
    load();
    if (!className.startsWith(UNMAPPED)) return className;
    String named = classes.get(className.substring(UNMAPPED.length()));
    return named != null ? named : className;
  }
}
