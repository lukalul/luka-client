package dev.cbui.gui.onyx;

import dev.cbui.hud.Setting;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What stands where on a mod's settings page: the few rows on top, then named sections that open. The plan of each card is
 * in {@code assets/cbui/pages.txt}; a row the plan does not name goes to the end, so nothing gets lost. Rows that only matter
 * while a switch is on are put under that switch.
 */
final class PageLayout {
  /** A row (its number in the page's list) and the rows that belong to it. */
  static final class Node {
    final int row;
    final List<Node> kids = new ArrayList<>();
    Node(int row) { this.row = row; }
  }

  static final class Section {
    /** "" for the rows on top. */
    final String title;
    final boolean open;
    final List<Node> nodes = new ArrayList<>();
    /** Where the chips that pick a group are drawn (above this section). */
    boolean tabs;
    Section(String title, boolean open) { this.title = title; this.open = open; }
  }

  /** A card's plan. */
  static final class Plan {
    String about = "";
    final List<String> tabs = new ArrayList<>();
    final Map<String, String> labels = new HashMap<>();
    final List<String> say = new ArrayList<>();
    /** The game's own keys shown on the page: label to key description. */
    final Map<String, String> keys = new LinkedHashMap<>();
    private final Map<String, List<String>> sections = new LinkedHashMap<>(), inTab = new LinkedHashMap<>();
    private final Set<String> opened = new HashSet<>();
    private boolean planned() { return !sections.isEmpty() || !inTab.isEmpty(); }
  }

  /** More rows than this under one switch are not tucked under it. */
  /** Rows of a text box that stand with the box's own. */
  private static final Set<String> TEXT_ROWS = new HashSet<>(java.util.Arrays.asList("Brackets", "Format", "Own number colour", "Text position", "Smallest width"));
  private static final int MOST_KIDS = 9;
  private static final Plan NONE = new Plan();
  private static Map<String, Plan> plans;

  private PageLayout() {}

  static Plan plan(String card) {
    if (plans == null) plans = read();
    Plan p = plans.get(card);
    return p == null ? NONE : p;
  }

  /** A card's or group's name as the menu shows it. */
  static String title(String card) {
    String t = plan(card).labels.get(card.toLowerCase(Locale.ROOT));
    return t == null ? card : t;
  }

  private static Map<String, Plan> read() {
    Map<String, Plan> out = new HashMap<>();
    try (InputStream in = PageLayout.class.getResourceAsStream("/assets/cbui/pages.txt")) {
      if (in == null) return out;
      BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      Plan p = null;
      for (String l; (l = r.readLine()) != null; ) {
        l = l.trim();
        if (l.isEmpty() || l.startsWith("#")) continue;
        if (l.startsWith("[") && l.endsWith("]")) {
          out.put(l.substring(1, l.length() - 1), p = new Plan());
          continue;
        }
        if (p == null) continue;
        if (p.about.isEmpty()) { p.about = l; continue; }
        if (l.startsWith("say: ")) { p.say.addAll(Arrays.asList(l.substring(5).split("\\|"))); continue; }
        if (l.startsWith("key: ")) {
          int at = l.lastIndexOf(" = ");
          if (at > 0) p.keys.put(l.substring(at + 3), l.substring(5, at));
          continue;
        }
        int equals = l.indexOf(" = "), colon = l.indexOf(": ");
        if (equals > 0 && (colon < 0 || equals < colon)) {
          p.labels.put(l.substring(0, equals).toLowerCase(Locale.ROOT), l.substring(equals + 3));
          continue;
        }
        if (colon < 0) continue;
        String key = l.substring(0, colon);
        List<String> names = new ArrayList<>();
        for (String n : l.substring(colon + 2).split(";")) names.add(n.trim());
        if (key.equals("tabs")) { p.tabs.addAll(names); continue; }
        boolean tab = key.startsWith("@");
        if (tab) key = key.substring(1);
        boolean open = key.endsWith("+");
        if (open) key = key.substring(0, key.length() - 1);
        if (open) p.opened.add(key);
        (tab ? p.inTab : p.sections).put(key.equals("front") ? "" : key, names);
      }
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("settings pages", error);
    }
    return out;
  }

  /** One page being put together. */
  static final class Builder {
    final Plan plan;
    final List<Setting<?>> rows;
    final List<String> labels, groups;
    final boolean[] folded, common, could;
    final int[] parent;
    private final Set<String> named = new HashSet<>();
    private final boolean[] used;

    Builder(Plan plan, List<Setting<?>> rows, List<String> labels, List<String> groups, boolean[] folded, boolean[] common) {
      this.plan = plan;
      this.rows = rows;
      this.labels = labels;
      this.groups = groups;
      this.folded = folded;
      this.common = common;
      used = new boolean[rows.size()];
      parent = new int[rows.size()];
      could = new boolean[rows.size()];
      Setting.relations(rows, parent, could);
      for (List<String> names : plan.sections.values()) for (String n : names) named.add(n.toLowerCase(Locale.ROOT));
      for (List<String> names : plan.inTab.values()) for (String n : names) named.add(n.toLowerCase(Locale.ROOT));
      // rows that only make sense with a switch, where the mods keep them listed all the time
      for (int i = 0; i < parent.length; i++) {
        String name = rows.get(i).name(), on = null;
        if (common[i] && (name.equals("Background color") || name.equals("Corner radius") || name.equals("Padding"))) on = "Background";
        else if (common[i] && (name.equals("Border color") || name.equals("Border width") || name.equals("Chroma border"))) on = "Border";
        else if (groups.get(i).equals("Color by value") && !name.equals("Color by value")) on = "Color by value";
        if (on != null) for (int j = 0; j < parent.length; j++) if (j != i && rows.get(j).name().equals(on) && common[j] == common[i]) parent[i] = j;
      }
      int[] count = new int[rows.size()];
      for (int i = 0; i < parent.length; i++) if (parent[i] >= 0) count[parent[i]]++;
      for (int i = 0; i < parent.length; i++) if (parent[i] >= 0 && count[parent[i]] > MOST_KIDS) parent[i] = -1;
    }

    private boolean isNamed(int i) {
      return named.contains(rows.get(i).name().toLowerCase(Locale.ROOT)) || !plan.tabs.isEmpty() && named.contains(labels.get(i).toLowerCase(Locale.ROOT));
    }

    private Node node(int i, int depth) {
      Node n = new Node(i);
      used[i] = true;
      if (depth > 2 || !(rows.get(i) instanceof Setting.Toggle)) return n;
      for (int j = 0; j < rows.size(); j++) if (parent[j] == i && j != i && !used[j] && !isNamed(j)) n.kids.add(node(j, depth + 1));
      // a chroma switch brings its style and speed, also where several switches share them
      if (labels.get(i).toLowerCase(Locale.ROOT).startsWith("chroma")) {
        for (int j = 0; j < rows.size(); j++) {
          String name = rows.get(j).name();
          if (!name.equals("Chroma style") && !name.equals("Chroma speed")) continue;
          boolean there = false;
          for (Node k : n.kids) if (k.row == j) there = true;
          used[j] = true;
          if (!there) n.kids.add(new Node(j));
        }
      }
      return n;
    }

    /** The row with this name (or, in a chosen group, this name after the group's), or -1. */
    private int find(String name, String tab) {
      for (int i = 0; i < rows.size(); i++) {
        if (used[i] || tab != null && !groups.get(i).equals(tab)) continue;
        if (rows.get(i).name().equalsIgnoreCase(name) || tab != null && labels.get(i).equalsIgnoreCase(name)) return i;
      }
      return -1;
    }

    private void fill(Section s, List<String> names, String tab) {
      for (String n : names) {
        int i = find(n, tab);
        if (i >= 0) s.nodes.add(node(i, 0));
      }
    }

    private Section section(List<Section> out, String title, boolean open) {
      for (Section s : out) if (s.title.equals(title) && !s.tabs) return s;
      Section s = new Section(title, open);
      if (title.isEmpty()) out.add(0, s); else out.add(s);
      return s;
    }

    List<Section> build(String tab, Setting<?> size) {
      List<Section> out = new ArrayList<>();
      Section front = section(out, "", true);
      // rows of the groups that are not chosen now
      if (!plan.tabs.isEmpty()) for (int i = 0; i < used.length; i++) if (plan.tabs.contains(groups.get(i)) && !groups.get(i).equals(tab)) used[i] = true;
      // a row shared by several switches waits until they are placed
      for (Map.Entry<String, List<String>> e : plan.sections.entrySet()) fill(section(out, e.getKey(), e.getKey().isEmpty() || plan.opened.contains(e.getKey())), e.getValue(), null);
      if (!plan.tabs.isEmpty()) {
        Section top = new Section("", true);
        top.tabs = true;
        out.add(top);
        for (Map.Entry<String, List<String>> e : plan.inTab.entrySet()) {
          Section s = e.getKey().isEmpty() ? top : new Section(e.getKey(), false);
          if (s != top) out.add(s);
          fill(s, e.getValue(), tab);
        }
        for (int i = 0; i < used.length; i++) if (!used[i] && groups.get(i).equals(tab) && !waits(i)) section(out, "More", false).nodes.add(node(i, 0));
      }
      // own rows the plan does not name: the plain ones on top (under their headings when there are many), the fine ones closed
      int plain = 0;
      for (int i = 0; i < used.length; i++) if (!used[i] && !common[i] && !folded[i] && could[i]) plain++;
      for (int i = 0; i < used.length; i++) {
        if (used[i] || common[i] || waits(i)) continue;
        Section to;
        String group = groups.get(i);
        if (!could[i] && !rows.get(i).shown()) to = section(out, "More", false);
        else if (group.equals("Hide")) to = section(out, "Hide at a value", false);
        else if (group.equals("Text") && TEXT_ROWS.contains(rows.get(i).name())) to = section(out, "Box and text", false);
        else if (folded[i]) to = section(out, plan.planned() || group.isEmpty() ? "More" : group, false);
        else if (plan.planned()) to = section(out, "More", false);
        else to = plain <= 12 || group.isEmpty() ? front : section(out, group, true);
        to.nodes.add(node(i, 0));
      }
      // the rows every HUD box has: size, colours and background on top, the rest in one section
      boolean hud = size != null;
      if (hud) {
        int at = rows.indexOf(size);
        front.nodes.add(node(at, 0));
        for (String n : new String[] {"Text color", "Chroma text", "Background"}) for (int i = 0; i < used.length; i++) if (common[i] && !used[i] && rows.get(i).name().equals(n)) front.nodes.add(node(i, 0));
        Section box = null;
        for (int i = 0; i < used.length; i++) {
          if (!common[i] || used[i] || waits(i)) continue;
          if (box == null) box = section(out, "Box and text", false);
          box.nodes.add(node(i, 0));
        }
      }
      for (int i = 0; i < used.length; i++) if (!used[i] && (!common[i] || hud)) section(out, "More", false).nodes.add(node(i, 0));
      // "More" stands last
      for (Section s : new ArrayList<>(out)) if (s.title.equals("More")) { out.remove(s); out.add(s); }
      return out;
    }

    /** Whether this row will be put under a switch that is not placed yet. */
    private boolean waits(int i) {
      return parent[i] >= 0 && !used[parent[i]];
    }
  }

  /** Groups with headings and open rows, as the client's own settings and the lists are shown. */
  static List<Section> plain(List<String> groups) {
    List<Section> out = new ArrayList<>();
    Map<String, Section> by = new LinkedHashMap<>();
    for (int i = 0; i < groups.size(); i++) by.computeIfAbsent(groups.get(i), g -> new Section(g, true)).nodes.add(new Node(i));
    out.addAll(by.values());
    return out;
  }

  static List<Section> none() {
    return Collections.emptyList();
  }
}
