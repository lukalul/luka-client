package dev.cbui.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shared allocation-at-rebuild-time search for native and bridge cards. */
public final class ModuleSearch {
  public interface Entry {
    String searchText();

    /** The module's own name; entries whose name matches come first, then the ones matched only by their option text. */
    default String name() {
      return searchText();
    }

    String category();
  }

  public static <T extends Entry> List<T> filter(List<T> entries, String query, String category) {
    String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    String wanted = category == null ? "ALL" : category;
    List<T> result = new ArrayList<>();
    for (T entry : entries)
      if (("ALL".equals(wanted) || wanted.equalsIgnoreCase(entry.category()))
          && (needle.isEmpty() || entry.name().toLowerCase(Locale.ROOT).contains(needle)))
        result.add(entry);
    if (needle.isEmpty()) return result;
    // then everything that has it in its options (names, tooltips), even when some names matched: "shadow" finds the
    // Text shadow option as well as a module called Shadow
    java.util.Set<T> named = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<T, Boolean>());
    named.addAll(result);
    for (T entry : entries)
      if (("ALL".equals(wanted) || wanted.equalsIgnoreCase(entry.category()))
          && !named.contains(entry)
          && entry.searchText().toLowerCase(Locale.ROOT).contains(needle))
        result.add(entry);
    return result;
  }

  private ModuleSearch() {}
}
