package dev.cbui;

import com.google.gson.JsonObject;
import dev.cbui.config.JsonFiles;
import dev.cbui.config.ProfileFiles;
import dev.cbui.font.AtlasPacker;
import dev.cbui.gui.ModuleSearch;
import dev.cbui.gui.ModulesLayout;
import dev.cbui.hud.*;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

public final class CheckSuite {
  public static void main(String[] args) throws Exception {
    dev.cbui.feature.techniques.TechniqueTrackerTest.main(args);
    cpsWindow();
    atlasPacking();
    layoutScalesAndOverlap();
    modulesLayout();
    configRoundTrip();
    damagedConfig();
    profileRoundTrip();
    combinedSearch();
    hudEditorSnapping();
    renamedCards();
    chatMacroText();
    mentions();
    onlineText();
    MessageLimitChecks.run();
    SoundAndSkyChecks.run();
    WheelAndLevelChecks.run();
    PingChecks.run();
    SensAndTpsChecks.run();
    dev.cbui.feature.crosshair.CrosshairChecks.run();
    dev.cbui.cosmetics.CapePixelsChecks.run();
    dev.cbui.feature.emotes.EmoteWalkChecks.run();
    dev.cbui.feature.inspect.InspectChecks.run();
    dev.cbui.feature.labels.PingLineChecks.run();
    dev.cbui.feature.particles.ParticleAmountChecks.run();
    ClickWatchChecks.run();
    WindowPlaceChecks.run();
    System.out.println(
        "CBUI plain-Java checks passed: CPS, atlas packing, GUI scales/layout, config/profile"
            + " round-trips, combined search, HUD editor snapping, renamed-card migration,"
            + " chat macro expansion/sanitising, Luka Online text cleaning");
  }

  /** What other players send through Luka Online (messages, names, servers) cannot change how the game draws it. */
  private static void onlineText() {
    String[][] cases = {
      {"\u00a7cred \u00a7kscrambled", "cred kscrambled"},
      {"line1\\nline2\\r\\n\\tline3".replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t"), "line1 line2 line3"},
      {"a\u202eevil\u200b\u2066b", "a evil b"},
      {"x\u0000\u0007\u001b[31my", "x [31my"},
      {"smile \ud83d\ude00 ok", "smile ok"},
      {"z\u0301\u0302\u0303a", "z\u0301a"},
      {"\u0301\u0301start", "start"},
      {"  lots    of   space  ", "lots of space"},
      {"priv\ue000ate", "priv ate"},
      {"caf\u00e9 \u4f60\u597d", "caf\u00e9 \u4f60\u597d"},
      {"", ""},
    };
    for (String[] c : cases) {
      String got = dev.cbui.social.SafeText.safeText(c[0], 200);
      truth(got.equals(c[1]), "safeText cleans [" + c[0] + "] to [" + c[1] + "], got [" + got + "]");
    }
    truth(dev.cbui.social.SafeText.safeText(null, 200).isEmpty(), "safeText of null is empty");
    StringBuilder longText = new StringBuilder();
    for (int i = 0; i < 5000; i++) longText.append('x');
    truth(dev.cbui.social.SafeText.safeText(longText.toString(), 200).length() == 200, "safeText caps the length");
    truth(dev.cbui.social.SafeText.playerName("Notch_99").equals("Notch_99"), "a real name stays");
    truth(dev.cbui.social.SafeText.playerName("\u00a7cAdmin").equals("?"), "a name with codes is refused");
    truth(dev.cbui.social.SafeText.playerName("x fake line").equals("?"), "a name with a space is refused");
    truth(dev.cbui.social.SafeText.serverAddress("\u00a7kmc.Hypixel.net:25565 \u00a7cfake").equals("kmc.Hypixel.net:25565cfake"),
        "server addresses keep address characters only");
    truth(dev.cbui.social.SafeText.uuidOrEmpty("069a79f4-44e9-4726-a5be-fca90e38aaf5").length() == 36, "a uuid stays");
    truth(dev.cbui.social.SafeText.uuidOrEmpty("../../x").isEmpty(), "a non-uuid is dropped");
  }

  private static void mentions() {
    java.util.regex.Pattern name = dev.cbui.chat.Mentions.pattern("luka");
    truth(dev.cbui.chat.Mentions.mentioned("hey luka, come here", name), "name in a message is a mention");
    truth(dev.cbui.chat.Mentions.mentioned("hey LUKA", name), "mentions ignore case");
    truth(!dev.cbui.chat.Mentions.mentioned("lukas is here", name), "a longer name is not a mention");
    truth(!dev.cbui.chat.Mentions.mentioned("luka: hello", name), "the sender of a line is not a mention");
    truth(!dev.cbui.chat.Mentions.mentioned("<luka> hello", name), "the sender of a line is not a mention");
    truth(!dev.cbui.chat.Mentions.mentioned("[Owner] luka: hello", name), "a ranked sender is not a mention");
    // your own line never pings, even when it names you again
    truth(!dev.cbui.chat.Mentions.mentioned("luka: hello luka", name), "your own line never pings");
    truth(!dev.cbui.chat.Mentions.mentioned("Guild > [MVP+] luka [Officer]: hi", name), "a guild line you sent is not a mention");
    truth(!dev.cbui.chat.Mentions.mentioned("Party > [MVP+] luka: hi", name), "a party line you sent is not a mention");
    truth(dev.cbui.chat.Mentions.mentioned("Guild > Other [Member]: luka come", name), "someone else naming you is a mention");
    truth("\u00a7aHi \u00a7eluka\u00a7r\u00a7a!".equals(dev.cbui.chat.Mentions.highlight("\u00a7aHi luka!", name, "")), "name highlight keeps the formatting around it");
    truth("\u00a7eLuka\u00a7r\u00a7b there".equals(dev.cbui.chat.Mentions.highlight("Luka there", name, "\u00a7b")), "name highlight keeps the formatting around it");
    truth("nobody here".equals(dev.cbui.chat.Mentions.highlight("nobody here", name, "")), "name highlight keeps the formatting around it");
  }

  private static void chatMacroText() {
    String expanded = dev.cbui.feature.chatmacros.MacroText.expand(
        "/msg {name} {x},{y},{z} {health}\n", -2, 64, 7, "Alex", 19.5f);
    truth("/msg Alex -2,64,7 19.5".equals(expanded), "macro placeholders and controls");
    char[] longText = new char[120];
    Arrays.fill(longText, 'a');
    equal(100, dev.cbui.feature.chatmacros.MacroText.expand(
        new String(longText), 0, 0, 0, "", 20).length(), "macro vanilla length");
    truth(dev.cbui.feature.chatmacros.MacroText.expand(" \t\n", 0, 0, 0, null, 20).isEmpty(),
        "macro sanitised empty");
    truth(dev.cbui.feature.chatmacros.MacroText.expand("/", 0, 0, 0, null, 20).isEmpty(),
        "macro bare slash");
    truth("red".equals(dev.cbui.feature.chatmacros.MacroText.expand("\u00a7cred", 0, 0, 0, null, 20)),
        "macro formatting code sanitised");
    truth("{missing} {{x}}".equals(dev.cbui.feature.chatmacros.MacroText.expand(
        "{missing} {{x}}", 1, 0, 0, null, 20)), "macro nested braces literal");
    truth(dev.cbui.feature.chatmacros.MacroText.expand(
        new String(longText, 0, 99) + "\ud83d\ude00", 0, 0, 0, null, 20).length() == 99,
        "macro cap does not split unicode");
  }

  private static void cpsWindow() {
    CpsCounter c = new CpsCounter(4);
    c.click(100);
    c.click(500);
    equal(2, c.count(999), "CPS active");
    equal(1, c.count(1200), "CPS expiry");
    equal(0, c.count(1600), "CPS empty");
  }

  private static void atlasPacking() {
    AtlasPacker p = new AtlasPacker(16, 16, 1);
    array(new int[] {1, 1}, p.place(5, 5), "first glyph");
    notNull(p.place(5, 5), "second glyph");
    notNull(p.place(5, 5), "third glyph");
    notNull(p.place(5, 5), "fourth glyph");
    isNull(p.place(5, 5), "full atlas");
    isNull(new AtlasPacker(8, 8, 1).place(8, 1), "oversize glyph");
  }

  private static void layoutScalesAndOverlap() {
    for (int guiScale = 1; guiScale <= 4; guiScale++) {
      int w = 854 / guiScale, h = 480 / guiScale;
      for (Anchor a : Anchor.values()) {
        float[] b = LayoutMath.bounds(a, 0, 0, 60, 18, 1.5f, w, h);
        truth(
            b[0] >= 0 && b[1] >= 0 && b[0] + b[2] <= w + .01f && b[1] + b[3] <= h + .01f,
            "anchor bounds scale " + guiScale);
      }
      float[][] boxes = {
        LayoutMath.bounds(Anchor.TOP_LEFT, 5, 5, 56, 17, 1, w, h),
        LayoutMath.bounds(Anchor.TOP_LEFT, 5, 27, 100, 17, 1, w, h),
        LayoutMath.bounds(Anchor.TOP_CENTER, 0, 5, 72, 17, 1, w, h),
        LayoutMath.bounds(Anchor.TOP_RIGHT, -5, 5, 56, 17, 1, w, h),
        LayoutMath.bounds(Anchor.BOTTOM_LEFT, 5, -5, 82, 20, 1, w, h),
        LayoutMath.bounds(Anchor.BOTTOM_CENTER, 0, -50, 126, 17, 1, w, h),
        LayoutMath.bounds(Anchor.BOTTOM_RIGHT, -5, -5, 64, 42, 1, w, h)
      };
      for (int i = 0; i < boxes.length; i++)
        for (int j = i + 1; j < boxes.length; j++)
          truth(
              !overlap(boxes[i], boxes[j]), "overlap scale " + guiScale + " boxes " + i + "/" + j);
    }
  }

  private static void configRoundTrip() throws Exception {
    File dir = Files.createTempDirectory("cbui-config").toFile(),
        file = new File(dir, "config/cbui.json");
    JsonObject first = new JsonObject();
    first.addProperty("version", 1);
    JsonFiles.writeAtomic(file, first);
    equal(1, JsonFiles.read(file).get("version").getAsInt(), "first config");
    JsonObject second = new JsonObject();
    second.addProperty("version", 2);
    JsonFiles.writeAtomic(file, second);
    equal(2, JsonFiles.read(file).get("version").getAsInt(), "replacement config");
    truth(!new File(file.getPath() + ".tmp").exists(), "temp removed");
  }

  private static void damagedConfig() {
    com.google.gson.JsonParser parser = new com.google.gson.JsonParser();
    JsonObject now = parser.parse("{'version':2,'options':{'fxaa':true,'menuFps':60,'resolution':'','recentColors':[1],'packFeatures':{}},"
        + "'modules':{'Zoom':{'enabled':true,'anchor':'TOP','x':1.5,'settings':{}}}}").getAsJsonObject();
    JsonObject bad = parser.parse("{'version':'x','options':{'fxaa':'yes?','menuFps':144,'resolution':[1],'recentColors':[5,'a',{}],"
        + "'packFeatures':{'a':true,'b':3}},'modules':{'Zoom':{'enabled':7,'x':1e999,'anchor':'LEFT','settings':3},'Gone':4,"
        + "'Other':{'enabled':false,'x':'a'}}}").getAsJsonObject();
    dev.cbui.config.ConfigCheck.clean(bad, now);
    equal("{'options':{'menuFps':144,'recentColors':[5],'packFeatures':{'a':true}},'modules':{'Zoom':{'anchor':'LEFT'},'Other':{'enabled':false}}}"
        .replace((char) 39, '"').length(), bad.toString().length(), "damaged config: " + bad);
  }

  private static void modulesLayout() {
    for (int scale = 1; scale <= 4; scale++) {
      int w = 854 / scale, h = 480 / scale;
      ModulesLayout l = ModulesLayout.fit(w, h);
      truth(l.valid(w, h), "modules layout scale " + scale);
      // the category chips always show (a smaller row on short screens) inside the strip above the cards
      truth(l.chipY > 23 && l.chipY + l.chipHeight <= l.strip - 2, "chip row inside the strip scale " + scale);
      for (int i = 0; i < 12; i++) {
        int x = l.cardX(i), y = l.cardY(i);
        truth(x >= l.panelX && x + l.cardWidth <= l.panelX + l.panelWidth, "card x scale " + scale);
        if (y < l.panelY + l.panelHeight)
          truth(y + l.cardHeight > l.contentTop, "card y scale " + scale);
      }
    }
  }

  private static void hudEditorSnapping() {
    float[] d = LayoutMath.snap(new float[] {-4, 10, 40, 19}, Collections.<float[]>emptyList(), 427, 240, 3, 2);
    truth(d[0] == 7 && d[1] == 0, "editor clamps to the left margin");
    d = LayoutMath.snap(new float[] {400, 230, 40, 19}, Collections.<float[]>emptyList(), 427, 240, 3, 2);
    truth(d[0] == -16 && d[1] == -12, "editor clamps to the bottom-right margin");
    d = LayoutMath.snap(new float[] {51, 81, 40, 19}, Collections.singletonList(new float[] {50, 40, 60, 19}), 427, 240, 3, 2);
    truth(d[0] == -1 && d[1] == 0, "editor snaps left edges");
    d = LayoutMath.snap(new float[] {100, 60, 40, 19}, Collections.singletonList(new float[] {10, 61.5f, 20, 19}), 427, 240, 3, 2);
    truth(d[0] == 0 && d[1] == 1.5f, "editor snaps top edges");
  }

  /** 2026-12-30: three cards became Ambiance; what was on stays on, with its values, in a config and in a profile code. */
  private static void ambianceCard() {
    for (String key : new String[] {"settings", "s"}) {
      JsonObject cards = new JsonObject(), clock = new JsonObject(), rows = new JsonObject(), fog = new JsonObject();
      rows.addProperty("Hour of day", 18);
      rows.addProperty("Background", true);
      clock.add(key, rows);
      if (key.equals("settings")) clock.addProperty("enabled", true);
      fog.addProperty("enabled", false);
      cards.add("Time Changer", clock);
      if (key.equals("settings")) cards.add("Fog Control", fog);
      for (int twice = 0; twice < 2; twice++) dev.cbui.config.CardRenames.moveCards(cards);
      JsonObject joined = cards.getAsJsonObject("Ambiance").getAsJsonObject(key);
      truth(joined.get("Change the time").getAsBoolean() && joined.get("Hour of day").getAsInt() == 18, "Time Changer stays on inside Ambiance: " + key);
      truth(!joined.has("Background"), "the shared look does not move: " + key);
      truth(!joined.has("Change sky and fog") || !joined.get("Change sky and fog").getAsBoolean(), "Fog Control stays off: " + key);
    }
    JsonObject fresh = new JsonObject();
    dev.cbui.config.CardRenames.moveCards(fresh);
    truth(!fresh.has("Ambiance"), "nothing saved, nothing made");
  }

  /** 2026-11-22 card renames: old saved entries, hold keys and bound keys move to the new names. */
  private static void renamedCards() {
    JsonObject modules = new JsonObject();
    JsonObject zoom = new JsonObject();
    zoom.addProperty("enabled", false);
    modules.add("PolyZoom", zoom);
    JsonObject both = new JsonObject();
    both.addProperty("enabled", true);
    modules.add("PolyTime", new JsonObject());
    modules.add("Time Changer", both);
    dev.cbui.config.CardRenames.moveCards(modules);
    truth(!modules.has("PolyZoom") && modules.has("Zoom"), "old card entry moves to the new name");
    truth(!modules.getAsJsonObject("Zoom").get("enabled").getAsBoolean(), "moved entry keeps its values");
    truth(modules.getAsJsonObject("Time Changer").get("enabled").getAsBoolean(), "an entry under the new name wins");
    ambianceCard();
    JsonObject shake = new JsonObject();
    shake.addProperty("enabled", false);
    modules.add("Shake Tweaks", shake);
    dev.cbui.config.CardRenames.moveCards(modules);
    truth(!modules.has("Shake Tweaks") && !modules.getAsJsonObject("Camera").get("enabled").getAsBoolean(), "Shake Tweaks moves to Camera");
    for (int i = 0; i < 2; i++) { // a look from before "Key background" loses the box behind the keys, a newer one keeps it
      JsonObject card = new JsonObject(), look = new JsonObject(), cards = new JsonObject();
      look.addProperty("Background", true);
      if (i == 1) look.addProperty("Key background", false);
      card.add("settings", look);
      cards.add("Keystrokes", card);
      dev.cbui.config.CardRenames.keysBackground(cards);
      truth(look.get("Background").getAsBoolean() == (i == 1), "the box behind the keys starts off once");
    }
    for (int i = 0; i < 2; i++) { // "Clear water" from before it hid the top was about the fog
      JsonObject card = new JsonObject(), saved = new JsonObject(), cards = new JsonObject();
      saved.addProperty("Clear water", true);
      if (i == 1) saved.addProperty("No fog underwater", false);
      card.add("settings", saved);
      cards.add("Overlay Tweaks", card);
      dev.cbui.config.CardRenames.liquidFog(cards);
      truth(saved.get("Clear water").getAsBoolean() == (i == 1) && saved.get("No fog underwater").getAsBoolean() == (i == 0), "clear water moves to the fog switch once");
    }
    // the name over a head on an armor stand: the whole name only
    for (String s : new String[] {"[Member] Kira_9", "Kira_9", "* Kira_9 [12]"}) truth(dev.cbui.social.RankIcon.holdsName(s, "Kira_9"), s);
    for (String s : new String[] {"xKira_9", "Kira_99 1. Kira_9x", "Kira", ""}) truth(!dev.cbui.social.RankIcon.holdsName(s, "Kira_9"), s);
    // No Glint and 1.7 Glint became one card: hidden stays hidden, the 1.7 one stays the 1.7 one
    JsonObject on = new JsonObject(), off = new JsonObject(), part = new JsonObject(), rows = new JsonObject();
    on.addProperty("enabled", true);
    off.addProperty("enabled", false);
    part.addProperty("enabled", true);
    rows.addProperty("Hand and inventory", false);
    rows.addProperty("Glint toggle key", 34);
    part.add("settings", rows);
    JsonObject[][] glint = {{on, off}, {off, on}, {part, on}, {off, off}, {null, null}};
    String[] joined = {"{\"Style\":\"Off\"}", "{\"Style\":\"1.7\",\"Hand and inventory\":true,\"Players, armour and dropped items\":true}",
        "{\"Style\":\"1.7\",\"Hand and inventory\":true,\"Players, armour and dropped items\":false,\"Glint toggle key\":34}",
        "{\"Hand and inventory\":true,\"Players, armour and dropped items\":true}", null};
    for (int i = 0; i < glint.length; i++) {
      JsonObject cards = new JsonObject();
      if (glint[i][0] != null) cards.add("No Glint", glint[i][0]);
      if (glint[i][1] != null) cards.add("1.7 Glint", glint[i][1]);
      dev.cbui.config.CardRenames.moveCards(cards);
      JsonObject made = cards.getAsJsonObject("Enchantment Glint");
      truth(made == null ? joined[i] == null : made.get("settings").toString().equals(joined[i]), "glint cards joined, case " + i + ": " + made);
    }
    java.util.Map<String, Integer> hold = new java.util.HashMap<String, Integer>();
    hold.put("PolyCrosshair", 42);
    dev.cbui.config.CardRenames.moveCards(hold);
    truth(Integer.valueOf(42).equals(hold.get("Crosshair")) && !hold.containsKey("PolyCrosshair"), "hold key moves");
    java.util.List<String> options = Arrays.asList("key_PolyZoom: magnify:46", "key_Flip hitboxes (PolyHitbox):35",
        "key_Flip hitboxes:36", "key_PolyTime - push clock ahead:bad");
    truth(Integer.valueOf(46).equals(dev.cbui.config.CardRenames.savedKeyCode(options, "Zoom: magnify")), "old bound key is read");
    truth(Integer.valueOf(36).equals(dev.cbui.config.CardRenames.savedKeyCode(options, "Flip hitboxes")), "new bound key wins");
    truth(dev.cbui.config.CardRenames.savedKeyCode(options, "Time Changer - push clock ahead") == null, "damaged line is ignored");
    truth("Zoom: step back".equals(dev.cbui.config.CardRenames.newKey("PolyZoom: step back")), "old key name maps to new");
  }

  private static void profileRoundTrip() throws Exception {
    File dir = Files.createTempDirectory("cbui-profiles").toFile();
    ProfileFiles profiles = new ProfileFiles(dir);
    JsonObject value = new JsonObject();
    value.addProperty("marker", 7);
    profiles.create("Alpha One", value);
    equal(7, profiles.load("Alpha One").get("marker").getAsInt(), "profile create/load");
    profiles.rename("Alpha One", "Beta Two");
    truth(!profiles.file("Alpha One").exists(), "profile old renamed");
    equal(1, profiles.list().size(), "profile list");
    profiles.delete("Beta Two");
    equal(0, profiles.list().size(), "profile delete");
  }

  private static void combinedSearch() {
    java.util.List<SearchEntry> entries =
        Arrays.asList(
            new SearchEntry("Keystrokes keyboard HUD", "HUD"),
            new SearchEntry("Motion Blur level", "VISUALS"),
            new SearchEntry("Chat opacity", "QOL"));
    equal(1, ModuleSearch.filter(entries, "level", "ALL").size(), "bridge search");
    equal(1, ModuleSearch.filter(entries, "keyboard", "HUD").size(), "native search");
    equal(0, ModuleSearch.filter(entries, "keyboard", "VISUALS").size(), "category filter");
    // a name match does not hide entries that only have the word in their options; names come first
    java.util.List<NamedEntry> named = Arrays.asList(new NamedEntry("Shadow", "blur"), new NamedEntry("Text", "text shadow"));
    java.util.List<NamedEntry> found = ModuleSearch.filter(named, "shadow", "ALL");
    equal(2, found.size(), "name and option matches together");
    truth(found.get(0).name().equals("Shadow"), "name match first");
    truth(dev.cbui.gui.KeyText.title("BetterHurtCam").equals("Better Hurt Cam"), "key category title");
    truth(dev.cbui.gui.KeyText.title("betterhurtcam").equals("Betterhurtcam"), "lower-case id title");
  }

  private static final class NamedEntry implements ModuleSearch.Entry {
    private final String name, text;

    NamedEntry(String name, String text) {
      this.name = name;
      this.text = name + " " + text;
    }

    public String searchText() {
      return text;
    }

    public String name() {
      return name;
    }

    public String category() {
      return "ALL";
    }
  }

  private static final class SearchEntry implements ModuleSearch.Entry {
    private final String text, category;

    SearchEntry(String text, String category) {
      this.text = text;
      this.category = category;
    }

    public String searchText() {
      return text;
    }

    public String category() {
      return category;
    }
  }

  private static boolean overlap(float[] a, float[] b) {
    return a[0] < b[0] + b[2] && a[0] + a[2] > b[0] && a[1] < b[1] + b[3] && a[1] + a[3] > b[1];
  }

  private static void truth(boolean v, String m) {
    if (!v) throw new AssertionError(m);
  }

  private static void equal(int e, int a, String m) {
    if (e != a) throw new AssertionError(m + ": expected " + e + " got " + a);
  }

  private static void notNull(Object v, String m) {
    truth(v != null, m);
  }

  private static void isNull(Object v, String m) {
    truth(v == null, m);
  }

  private static void array(int[] e, int[] a, String m) {
    truth(a != null && e[0] == a[0] && e[1] == a[1], m);
  }

  private CheckSuite() {}
}
