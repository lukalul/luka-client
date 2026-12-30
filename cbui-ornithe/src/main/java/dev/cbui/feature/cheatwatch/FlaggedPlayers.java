package dev.cbui.feature.cheatwatch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.cbui.Cbui;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/** Players who had an alert, kept in a file on this computer only: who, for what, and since when. */
final class FlaggedPlayers {
  static final class Entry {
    String name;
    long since;
    List<String> reasons = new ArrayList<>();
    /** Never looked at, by the wish of the one playing. */
    boolean ignored;
  }

  private static final int MOST = 2000;
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
  private static Map<String, Entry> known;

  private FlaggedPlayers() {}

  private static File file() { return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/flagged-players.json"); }

  private static Map<String, Entry> known() {
    if (known != null) return known;
    known = new LinkedHashMap<>();
    try {
      if (file().isFile()) {
        Map<String, Entry> read = GSON.fromJson(new String(Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8),
            new TypeToken<LinkedHashMap<String, Entry>>() {}.getType());
        if (read != null) for (Map.Entry<String, Entry> e : read.entrySet())
          if (e.getKey() != null && e.getValue() != null && e.getValue().reasons != null) known.put(e.getKey(), e.getValue());
      }
    } catch (Throwable error) { Cbui.reportOnce("flagged players", error); }
    return known;
  }

  static Entry get(UUID id) {
    Entry e = known().get(id.toString());
    return e == null || e.reasons.isEmpty() ? null : e;
  }

  static void ignore(UUID id, String name, boolean on) {
    Entry e = known().get(id.toString());
    if (e == null) {
      if (!on) return;
      e = new Entry();
      e.since = System.currentTimeMillis();
      known().put(id.toString(), e);
    }
    e.name = name;
    e.ignored = on;
    if (!on && e.reasons.isEmpty()) known().remove(id.toString());
    save();
  }

  static Map<UUID, String> ignored() {
    Map<UUID, String> all = new LinkedHashMap<>();
    for (Map.Entry<String, Entry> e : known().entrySet()) if (e.getValue().ignored)
      try { all.put(UUID.fromString(e.getKey()), e.getValue().name); } catch (IllegalArgumentException broken) { /* a file changed by hand */ }
    return all;
  }

  static void add(UUID id, String name, String reason) {
    Entry e = known().get(id.toString());
    if (e != null && e.reasons.contains(reason) && name.equals(e.name)) return;
    if (e == null) {
      e = new Entry();
      e.since = System.currentTimeMillis();
      known().put(id.toString(), e);
      Iterator<Entry> oldest = known().values().iterator();
      for (int over = known().size() - MOST; over > 0 && oldest.hasNext(); ) if (!oldest.next().ignored) {
        oldest.remove();
        over--;
      }
    }
    e.name = name;
    if (!e.reasons.contains(reason)) e.reasons.add(reason);
    save();
  }

  /** The name of the one forgotten, or null. */
  static String forget(String id) {
    Entry gone = known().get(id);
    if (gone != null) {
      if (gone.ignored) gone.reasons.clear(); else known().remove(id);
      save();
    }
    return gone == null ? null : gone.name;
  }

  static int forgetAll() {
    int n = 0;
    for (Entry e : known().values()) if (!e.reasons.isEmpty()) {
      n++;
      e.reasons.clear();
    }
    known().values().removeIf(e -> !e.ignored);
    save();
    return n;
  }

  private static void save() {
    try {
      File to = file(), part = new File(to.getPath() + ".part");
      to.getParentFile().mkdirs();
      Files.write(part.toPath(), GSON.toJson(known()).getBytes(StandardCharsets.UTF_8));
      Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    } catch (Throwable error) { Cbui.reportOnce("flagged players", error); }
  }
}
