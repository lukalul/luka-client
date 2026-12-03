package dev.luka.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.config.Config;
import dev.luka.config.Profiles;
import dev.luka.config.StylePresets;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The luka menu (Right Shift), laid out like the 1.8.9 one (dev.cbui.gui.ModuleMenu): it opens on the hub (the live HUD
 * boxes with their settings / hide / switch-off buttons, the luka logo, MODS), and MODS shows the brand, the toolbar
 * (profiles, MODS, settings cog, HUD editor) and a see-through glass panel with a search box, category chips and a card
 * per module: green while on, red while off, its icon or a live preview, ENABLE / DISABLE, "+ HUD" and OPTIONS. A card's
 * OPTIONS page has the switch, the scale, the module's settings (rows like 1.8.9: switches, sliders, arrows, colour
 * swatches with a palette), MORE OPTIONS and RESET MODULE. Settings are saved when the menu closes.
 *
 * <p>Clicks go to the areas registered while the last frame was drawn ({@link #hits}), so what is drawn is what is
 * clicked. 26.x mouse buttons (SDL): 1 left, 2 middle, 3 right.
 */
public final class LukaMenu extends Screen {
    enum View { HUB, CARDS, SETTINGS, GLOBAL, PROFILES }

    // 1.8.9's colours
    static final int ACCENT = 0xFF8942DA, MUTED = 0xFF8E98A8, LABEL = 0xFFDCE1E9, FIELD = 0xFF201B27, BRAND = 0xFFD9C2FF;
    static final int CARD_ON = 0x8C3B5A34, CARD_ON_HOVER = 0xA6486C40;
    static final int CARD_OFF = 0x8C642A29, CARD_OFF_HOVER = 0xA6773634;
    static final int GROUP_BOX = 0xFF130F19, GROUP_TITLE = 0xFFB57BFF;
    private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT, RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final String[] CATEGORIES = {"ALL", "ENABLED", "HUD", "UTILITY", "VISUALS"};
    private static final int[] PALETTE = {
        0xFFFFFFFF, 0xFFD0D0D0, 0xFF909090, 0xFF505050, 0xFF202020, 0xFF000000, 0xFFFF5555, 0xFFFF8A3D,
        0xFFFFD23F, 0xFFB6E34A, 0xFF55D65A, 0xFF2FBF9B, 0xFF3DD5F3, 0xFF4F9DFF, 0xFF4F5BFF, 0xFF9D4EDD,
        0xFFB57BFF, 0xFFE05CFF, 0xFFFF6FB5, 0xFFFF4D6D, 0xFF8B5A2B, 0xFFE0B04A, 0xFF9AF2C8, 0xFFFFA8A0
    };
    /** As in 1.8.9: these switch on and off on the settings cog's GENERAL tab (with their options) and get no card. */
    private static final String[][] SETTINGS_HOME = {
        {"Numerical Enchantments", "Numerical Enchantments"}, {"Raw Input", "Raw Input"}, {"Scroll Tweaks", "Scroll Tweaks"},
        {"SoundTweaks", "Sound Tweaks"}, {"Auto Reconnect", "Auto Reconnect"}, {"Confirm Disconnect", "Confirm Disconnect"},
        {"Borderless fullscreen", "Window"},
        {"Screenshot Message Enhancer", "Screenshots"}, {"Discord Status", "Discord Status"}, {"Luka Online", "Luka Online"},
    };
    /** Most useful first for HCF (1.8.9's order): timers and status, then movement, then readouts, then looks. */
    private static final String[] USEFULNESS = {
        "Cooldowns", "Potion status", "Armour status", "Alerts", "Team HUD", "Potion counter", "Scoreboard", "Coordinates",
        "Toggle sprint", "Keystrokes", "CPS", "Combo", "Reach", "FPS", "Ping", "Direction",
        "Server address", "Clock", "Memory", "Resource packs", "Menu Blur"
    };
    /** Card pictures whose file name is not the module's name (the rest: icons/mods/&lt;name as a slug&gt;.png). */
    private static final String[][] ICON_FILE = {
        {"Keystrokes", "wasd"}, {"Armour status", "diamond_chestplate"}, {"Potion status", "speed_icon"},
        {"Boss bar", "boss_bars"}, {"Menu Blur", "gui_blur"}, {"Toggle sprint", "always_sprint"},
    };

    /**
     * luka V2 (as on 1.8.9's GlobalOptions.menuAnimations): the menu's fades, opening and slide-in; off shows everything at
     * once. The settings cog's STYLE tab switches it; saved in luka.json's options (Config).
     */
    public static volatile boolean animations = true;

    private final Screen parent;
    private View view = View.HUB, back = View.CARDS;
    /** The category chip (the bot's menustate reads it as the tab). */
    private String tab = "ALL";
    private String search = "";
    private Module open;
    private int globalTab; // 0 STYLE, 1 GENERAL
    /**
     * UI review 2026-12-03 (as on 1.8.9): the hub's help plate shows by itself until the player has left the hub once, then
     * only while the mouse is on a small "?" in the corner. Saved in luka.json's options (Config).
     */
    public static volatile boolean hubHelpSeen;
    private final long openedAt = System.currentTimeMillis();
    /** When the panel views were last entered from the hub (or the menu opened): their slide-in starts here. */
    private long shownAt = openedAt;

    private Layout layout;
    private float scroll, scrollTarget;
    private int scrollMax;
    private Setting.Slider dragging;
    private Row draggingRow;
    private int dragX, dragW;
    private Setting.Key binding;
    private Setting.Text typing;
    private Row paletteRow;
    private int paletteX, paletteY;
    private boolean paletteAlphaDrag;
    private String hint;
    /**
     * Hover delay (UI review 2026-12-03, as 1.8.9's HINT_DELAY_MS): a hint shows once the mouse has rested on the same
     * row for this long, like Video Settings; moving down a list no longer pops a box on every row.
     */
    private static final long HINT_DELAY_MS = 450;
    private String hintKey, hintShown = "";
    private long hintSince;
    private HudModule boxDrag;
    private double boxOffX, boxOffY;

    public LukaMenu(Screen parent) {
        super(Component.literal("luka"));
        this.parent = parent;
    }

    /** Opens straight on a module's settings page (the HUD editor's right click); Back returns to the parent screen. */
    public LukaMenu(Screen parent, Module open) {
        this(parent);
        openSettingsFrom(open, null);
        started = true;
    }

    private boolean started;

    @Override
    protected void init() {
        Luka.textInput(this, true); // 26.x sends typed characters only while text input is on (the search box, renames, text settings)
        layout = Layout.fit(width, height);
        // outside a world (the title screen's MODULES button) there are no HUD boxes to edit: straight to the cards
        if (!started && view == View.HUB && minecraft.level == null) view = View.CARDS;
        started = true;
    }

    // ---- what is shown ----

    private static boolean livesInSettings(Module m) {
        for (String[] home : SETTINGS_HOME) if (home[0].equals(m.name())) return true;
        return false;
    }

    private static int usefulness(String name) {
        for (int i = 0; i < USEFULNESS.length; i++) if (USEFULNESS[i].equalsIgnoreCase(name)) return i;
        return USEFULNESS.length;
    }

    /**
     * The cards in order: the chosen category, matching the search (UI review 2026-12-03, as 1.8.9): a card matches by its
     * name or by the names of its own rows (not hints, and not the box rows every HUD module shares, which the STYLE tab
     * has: "shadow" used to list every HUD card). Name matches first.
     */
    private List<Module> shown() {
        List<Module> out = new ArrayList<>(), byRow = new ArrayList<>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (Module m : Modules.all()) {
            if (livesInSettings(m)) continue;
            if (tab.equals("ENABLED") ? !m.switchedOn() : !tab.equals("ALL") && !m.category().equals(tab)) continue;
            if (q.isEmpty() || m.name().toLowerCase(Locale.ROOT).contains(q)) out.add(m);
            else {
                for (Setting<?> s : m.settings()) {
                    if (!sharedBoxRow(m, s) && s.name().toLowerCase(Locale.ROOT).contains(q)) {
                        byRow.add(m);
                        break;
                    }
                }
            }
        }
        out.sort((a, b) -> Integer.compare(usefulness(a.name()), usefulness(b.name())));
        byRow.sort((a, b) -> Integer.compare(usefulness(a.name()), usefulness(b.name())));
        out.addAll(byRow);
        return out;
    }

    /** A HUD box row every HUD module has and the STYLE tab sets for all of them (Background, Border, Text shadow...). */
    private static boolean sharedBoxRow(Module m, Setting<?> s) {
        return m instanceof HudModule h && (s == h.background || s == h.backgroundColour || s == h.border || s == h.borderColour
                || s == h.shadow || s == h.textColor);
    }

    // ---- search results: rows of the cards and of the settings tabs (UI review 2026-12-03, as 1.8.9) ----

    /** A setting the search found: on a card (module) or on a settings tab (module null; tab 0 STYLE, 1 GENERAL). */
    private record Found(String label, String where, String tip, Module module, String group, boolean advanced, int tab) { }

    private static final int RESULT_ROW = 16, RESULT_HEAD = 16, MAX_RESULTS = 30;
    private List<Found> results = List.of();
    /** The search text matches a row's own name (not only a hint): the IN SETTINGS rows come above the cards. */
    private boolean resultsFirst;
    private Object resultsKey;

    private void findResults(List<Module> cards) {
        Object key = List.of(search, tab, cards.size());
        if (key.equals(resultsKey)) return;
        resultsKey = key;
        String q = search.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            results = List.of();
            resultsFirst = false;
            return;
        }
        List<Found> all = new ArrayList<>();
        for (Row r : globalRows(0)) all.add(new Found(r.label, "SETTINGS > STYLE", r.s.tip(), null, r.group, false, 0));
        for (String[] home : SETTINGS_HOME) {
            Module m = Modules.get(home[0]);
            if (m == null) continue;
            all.add(new Found(home[1], "SETTINGS > GENERAL", m.description(), null, home[1], false, 1));
            for (Setting<?> s : m.settings()) all.add(new Found(s.name(), "SETTINGS > GENERAL", s.tip(), null, home[1], false, 1));
        }
        // a card's rows are listed only while its card is (the category chips and ENABLED filter cards)
        for (Module m : cards) {
            for (Setting<?> s : m.settings()) {
                if (sharedBoxRow(m, s)) continue;
                all.add(new Found(s.name(), m.name().toUpperCase(Locale.ROOT), s.tip(), m, s.group(), s.advanced(), -1));
            }
        }
        List<Found> named = new ArrayList<>(), other = new ArrayList<>();
        for (Found f : all) {
            if (f.label.toLowerCase(Locale.ROOT).contains(q)) named.add(f);
            else if (f.tip.toLowerCase(Locale.ROOT).contains(q)) other.add(f);
        }
        named.sort((a, b) -> Integer.compare(a.module == null ? 0 : 1, b.module == null ? 0 : 1)); // settings tabs first
        resultsFirst = !named.isEmpty();
        named.addAll(other);
        results = named;
    }

    private int resultsHeight() {
        if (results.isEmpty()) return 0;
        return 4 + RESULT_HEAD + Math.min(MAX_RESULTS, results.size()) * RESULT_ROW + (results.size() > MAX_RESULTS ? 14 : 0);
    }

    private void drawResults(GuiGraphics g, int top, int mx, int my) {
        if (results.isEmpty()) return;
        Layout l = layout;
        int x = l.px + 8, w = l.pw - 16, y = top;
        g.drawString(font, Txt.seq(resultsFirst ? "§lIN SETTINGS" : "§lALSO IN SETTINGS"), x, y + 4, GROUP_TITLE, false);
        y += RESULT_HEAD;
        boolean inView = my >= clipY1 && my < clipY2;
        for (int i = 0; i < Math.min(MAX_RESULTS, results.size()); i++) {
            Found f = results.get(i);
            boolean hover = inView && in(mx, my, x - 2, y, w + 4, RESULT_ROW - 2);
            glass(g, x - 2, y, x + w + 2, y + RESULT_ROW - 2, 2, hover ? 0x40FFFFFF : 0x14FFFFFF);
            int whereW = Math.min(w / 2, font.width(Txt.seq(f.where)));
            String where = ellipsize(f.where, whereW);
            textIn(g, where, x + w - 3 - font.width(Txt.seq(where)), y, RESULT_ROW - 2, MUTED, false, false);
            textIn(g, ellipsize(f.label, w - whereW - 16), x + 3, y, RESULT_ROW - 2, 0xFFF4F4F4, false, false);
            if (hover && !f.tip.isEmpty()) hint = f.tip;
            hit("result:" + f.where + ":" + f.label, x - 2, y, w + 4, RESULT_ROW - 2, b -> { if (b == LEFT) jumpTo(f); });
            y += RESULT_ROW;
        }
        if (results.size() > MAX_RESULTS)
            g.drawString(font, Txt.seq("+" + (results.size() - MAX_RESULTS) + " MORE - TYPE MORE TO NARROW IT DOWN"), x, y + 3, MUTED, false);
    }

    /** Opens the page a found row is on, unfolds its group and outlines it there. */
    private void jumpTo(Found f) {
        if (f.module == null) {
            show(View.GLOBAL);
            globalTab = f.tab;
            rowsKey = null;
            // a GENERAL module found by its name: its "Enabled" row
            highlight(f.tab == 1 && f.label.equals(f.group) ? "Enabled" : f.label, f.group);
            return;
        }
        openSettingsFrom(f.module, View.CARDS);
        if (f.advanced) openGroups.add(f.group);
        highlight(f.label, f.group);
    }

    // ---- clickable areas, registered while drawing ----

    private record Hit(String label, int x, int y, int w, int h, int cx1, int cy1, int cx2, int cy2, IntConsumer action) { }

    private final List<Hit> hits = new ArrayList<>(), drawing = new ArrayList<>();
    private int clipX1 = Integer.MIN_VALUE, clipY1 = Integer.MIN_VALUE, clipX2 = Integer.MAX_VALUE, clipY2 = Integer.MAX_VALUE;

    private void hit(String label, int x, int y, int w, int h, IntConsumer action) {
        if (x + w <= clipX1 || x >= clipX2 || y + h <= clipY1 || y >= clipY2) return; // scrolled out of view
        drawing.add(new Hit(label, x, y, w, h, clipX1, clipY1, clipX2, clipY2, action));
    }

    private void clip(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.enableScissor(x1, y1, x2, y2);
        clipX1 = x1; clipY1 = y1; clipX2 = x2; clipY2 = y2;
    }

    private void unclip(GuiGraphics g) {
        g.disableScissor();
        clipX1 = clipY1 = Integer.MIN_VALUE;
        clipX2 = clipY2 = Integer.MAX_VALUE;
    }

    /** The clickable areas of the last frame: "label@x,y,w,h | ..." (the test bot clicks by label). */
    public String hitList() {
        StringBuilder sb = new StringBuilder();
        for (Hit h : hits) sb.append(h.label).append('@').append(h.x).append(',').append(h.y).append(',').append(h.w).append(',').append(h.h).append(" | ");
        return sb.toString();
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    // ---- drawing primitives (1.8.9's UiWidgets) ----

    /**
     * A filled rectangle with rounded corners. Rows are filled once each (see-through colours do not double up), and
     * neighbouring rows with the same inset are one fill: at radius 3 that is 3 fills, not 7 (the menu draws hundreds of
     * these a frame; each fill costs about a microsecond).
     */
    static void round(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int c) {
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (r <= 0) {
            g.fill(x1, y1, x2, y2, c);
            return;
        }
        int[] inset = INSETS.computeIfAbsent(r, LukaMenu::insets);
        int straight = 0; // corner rows that come out full width join the middle
        while (straight < r && inset[r - 1 - straight] == 0) straight++;
        int top = r - straight;
        g.fill(x1, y1 + top, x2, y2 - top, c);
        for (int i = 0; i < top; ) {
            int j = i;
            while (j + 1 < top && inset[j + 1] == inset[i]) j++;
            g.fill(x1 + inset[i], y1 + i, x2 - inset[i], y1 + j + 1, c);
            g.fill(x1 + inset[i], y2 - 1 - j, x2 - inset[i], y2 - i, c);
            i = j + 1;
        }
    }

    private static final java.util.HashMap<Integer, int[]> INSETS = new java.util.HashMap<>();

    private static int[] insets(int r) {
        int[] out = new int[r];
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            out[i] = (int) Math.round(r - Math.sqrt(r * r - d * d));
        }
        return out;
    }

    static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int c) {
        g.fill(x1, y1, x2, y1 + 1, c);
        g.fill(x1, y2 - 1, x2, y2, c);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, c);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, c);
    }

    /** Frosted glass: a see-through fill, a faint outline and a brighter line along the top. */
    static void glass(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int fill) {
        round(g, x1, y1, x2, y2, r, fill);
        // the outline (14 % white) with its top row brighter (light on glass: 14 % and 25 % over each other, about 36 %)
        g.fill(x1, y1, x2, y1 + 1, 0x5CFFFFFF);
        g.fill(x1, y2 - 1, x2, y2, 0x24FFFFFF);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, 0x24FFFFFF);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, 0x24FFFFFF);
    }

    /** A rounded outline, 1 unit wide, along the edge of {@link #round}'s shape with the same corners. */
    static void roundOutline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int c) {
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (r <= 0) {
            outline(g, x1, y1, x2, y2, c);
            return;
        }
        int[] inset = INSETS.computeIfAbsent(r, LukaMenu::insets);
        g.fill(x1 + inset[0], y1, x2 - inset[0], y1 + 1, c);
        g.fill(x1 + inset[0], y2 - 1, x2 - inset[0], y2, c);
        for (int i = 1; i < r; i++) {
            // each corner row runs from its own inset to where the row above started (at least one unit)
            int a = inset[i], b = Math.max(a + 1, inset[i - 1]);
            g.fill(x1 + a, y1 + i, x1 + b, y1 + i + 1, c);
            g.fill(x2 - b, y1 + i, x2 - a, y1 + i + 1, c);
            g.fill(x1 + a, y2 - 1 - i, x1 + b, y2 - i, c);
            g.fill(x2 - b, y2 - 1 - i, x2 - a, y2 - i, c);
        }
        g.fill(x1, y1 + r, x1 + 1, y2 - r, c);
        g.fill(x2 - 1, y1 + r, x2, y2 - r, c);
    }

    /**
     * The panel's glass (luka V2, players: "make the client-wide background and border options affect the ClickGUI"): one
     * see-through level in every view (the card list and an opened module used to differ), luka's dark glass tinted a third
     * of the way to the STYLE tab's Background colour (1.8.9's panelFill).
     */
    static int panelFill() {
        int rgb = 0x08070A;
        Object bg = styleValue("Background colour");
        if (bg instanceof Integer c) rgb = lerp(0xFF08070A, 0xFF000000 | c, 0.35f) & 0xFFFFFF;
        return 0x99000000 | rgb;
    }

    /** The STYLE tab's Border around the panel, when it is switched on there. */
    static void panelBorder(GuiGraphics g, int x1, int y1, int x2, int y2) {
        if (Boolean.TRUE.equals(styleValue("Border")) && styleValue("Border colour") instanceof Integer c) roundOutline(g, x1, y1, x2, y2, 8, c);
    }

    /**
     * The value most HUD boxes have for a STYLE setting (a tie: the one the earliest box reached first), as 1.8.9's
     * GlobalStyle.value. UI review 2026-12-03: the panel and the STYLE rows used the first box's own value, so changing only
     * Keystrokes' background recoloured the whole menu. Null when no HUD box has the setting.
     */
    static Object styleValue(String name) {
        java.util.HashMap<Object, int[]> counts = new java.util.HashMap<>();
        Object best = null;
        int bestN = 0;
        for (Module m : Modules.all()) {
            if (!(m instanceof HudModule h)) continue;
            Setting<?> s = h.setting(name);
            if (s == null) continue;
            int n = ++counts.computeIfAbsent(s.get(), k -> new int[1])[0];
            if (n > bestN) {
                bestN = n;
                best = s.get();
            }
        }
        return best;
    }

    /** 0..1 over {@code ms} from {@code since}; at once when the player switched menu animations off. */
    static float intro(long since, float ms) {
        if (!animations) return 1f;
        return Math.min(1f, (System.currentTimeMillis() - since) / ms);
    }

    /**
     * Text centred up and down in a box from y, h units tall (luka V2: measured, not guessed). Both fonts draw capitals from
     * y to y + 7: Minecraft's bitmap glyphs have ascent 7 (rows y..y+6), and luka's Roboto (size 10) has its baseline at
     * y + 7 (glyph top = y + 7 - bearing, as for every font in 1.21.11) with capitals 7.1 tall (cap height 1456 of 2048).
     * So the text's top goes at y + (h - 7) / 2; a half unit is moved in whole screen pixels so glyphs stay sharp.
     */
    static void textIn(GuiGraphics g, net.minecraft.client.gui.Font font, net.minecraft.util.FormattedCharSequence s,
                       int x, int y, int h, int color, boolean centred, boolean shadow) {
        float top = y + (h - 7) / 2f;
        int iy = (int) Math.floor(top);
        float rest = top - iy, shift = 0;
        if (rest > 0) {
            float ppu = Math.abs(g.pose().m11()) * net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
            if (ppu > 0) shift = Math.round(rest * ppu) / ppu;
        }
        if (shift != 0) {
            g.pose().pushMatrix();
            g.pose().translate(0, shift);
        }
        g.drawString(font, s, centred ? x - font.width(s) / 2 : x, iy, color, shadow);
        if (shift != 0) g.pose().popMatrix();
    }

    private void textIn(GuiGraphics g, String s, int x, int y, int h, int color, boolean centred, boolean shadow) {
        textIn(g, font, Txt.seq(s), x, y, h, color, centred, shadow);
    }

    private void glassButton(GuiGraphics g, String label, int x, int y, int w, int h, boolean hover, boolean active, boolean bold) {
        round(g, x, y, x + w, y + h, 2, active ? (hover ? 0x8C7A45B8 : 0x736C36A9) : hover ? 0x33FFFFFF : 0x14FFFFFF);
        outline(g, x, y, x + w, y + h, hover ? 0x80FFFFFF : 0x4DFFFFFF);
        if (label == null || label.isEmpty()) return;
        String s = bold ? "§l" + label : label;
        textIn(g, s, x + w / 2, y, h, hover || active ? 0xFFFFFFFF : 0xE6F2F2F2, true, true);
    }

    private void button(GuiGraphics g, String label, int x, int y, int w, int h, int mx, int my, boolean active) {
        glassButton(g, label, x, y, w, h, in(mx, my, x, y, w, h), active, true);
    }

    private void iconButton(GuiGraphics g, String icon, int x, int y, int size, int mx, int my, boolean active) {
        boolean hover = in(mx, my, x, y, size, size);
        glassButton(g, "", x, y, size, size, hover, active, false);
        Tex.draw(g, icon, x + 7, y + 7, size - 14, size - 14, hover ? 0xFFFFFFFF : 0xA6FFFFFF);
    }

    private void pill(GuiGraphics g, String label, int x, int y, int w, int h, boolean active, boolean hover) {
        round(g, x, y, x + w, y + h, h / 2, active ? 0xB36C36A9 : hover ? 0x33FFFFFF : 0x1AFFFFFF);
        textIn(g, label, x + w / 2, y, h, active || hover ? 0xFFFFFFFF : MUTED, true, true);
    }

    private void toggleSwitch(GuiGraphics g, int x, int y, int w, int h, boolean on, boolean hover) {
        round(g, x, y, x + w, y + h, h / 2, on ? ACCENT : hover ? 0xFF596170 : 0xFF322D39);
        int d = Math.max(6, h - 6);
        int kx = on ? x + w - d - 3 : x + 3;
        g.fill(kx, y + 3, kx + d, y + 3 + d, 0xFFFFFFFF);
        String label = on ? "§lON" : "§lOFF";
        int lw = font.width(Txt.seq(label)), zone = w - d - 6;
        int lx = on ? x + 3 + (zone - lw) / 2 : x + d + 3 + (zone - lw) / 2;
        textIn(g, label, lx, y, h, 0xFFFFFFFF, false, false);
    }

    private static void slider(GuiGraphics g, int x, int y, int w, float p, boolean hover) {
        p = Math.max(0, Math.min(1, p));
        int k = x + Math.round(w * p);
        g.fill(x, y, x + w, y + 2, hover ? 0xFF687180 : 0xFF312A39);
        g.fill(x, y, k, y + 2, ACCENT);
        round(g, k - 3, y - 2, k + 3, y + 4, 2, 0xFF77A7FF);
        g.fill(k - 1, y, k + 1, y + 2, 0xFFFFFFFF);
    }

    private void choice(GuiGraphics g, String value, int x, int y, int w, int h, boolean hover) {
        round(g, x, y, x + w, y + h, 2, hover ? 0xFF2C2533 : FIELD);
        textIn(g, "§l<", x + 5, y, h, MUTED, false, false);
        textIn(g, ellipsize(value, w - 24), x + w / 2, y, h, 0xFFFFFFFF, true, true);
        textIn(g, "§l>", x + w - 10, y, h, MUTED, false, false);
    }

    private void field(GuiGraphics g, String value, int x, int y, int w, int h, boolean focused) {
        round(g, x, y, x + w, y + h, 2, focused ? 0xFF2C2533 : FIELD);
        if (focused) {
            g.fill(x, y, x + w, y + 1, ACCENT);
            g.fill(x, y + h - 1, x + w, y + h, ACCENT);
        }
        textIn(g, value, x + 4, y, h, 0xFFFFFFFF, false, false);
    }

    private String ellipsize(String s, int w) {
        if (font.width(Txt.seq(s)) <= w) return s;
        while (s.length() > 1 && font.width(Txt.seq(s + "...")) > w) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    // ---- drawing ----

    /** In a world the hub shows the game as it is (no blur), as in 1.8.9: the HUD boxes are edited over it. */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        if (view == View.HUB && minecraft.level != null) return;
        super.renderBackground(g, mx, my, delta);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        if (layout == null || layout.w != width || layout.h != height) layout = Layout.fit(width, height);
        super.render(g, mx, my, delta);
        drawing.clear();
        hint = null;
        scroll += (scrollTarget - scroll) * 0.32f;
        if (Math.abs(scrollTarget - scroll) < 0.5f) scroll = scrollTarget;
        long now = System.currentTimeMillis();
        fadeStep = Math.min(1f, (now - fadeFrame) / 175f);
        fadeFrame = now;
        if (view == View.HUB) {
            drawHub(g, mx, my);
            hintKey = null;
            hintShown = "";
        } else {
            Layout l = layout;
            g.fillGradient(0, 0, width, height, 0x59100C13, 0x9917121C);
            // as 1.8.9: the brand, toolbar and panel slide up 8 units over the first 240 ms (not with menu animations off)
            float intro = intro(shownAt, 240f);
            g.pose().pushMatrix();
            g.pose().translate(0, (1 - intro) * 8);
            drawBrand(g);
            drawToolbar(g, mx, my);
            // luka V2: the same see-through level in every view, tinted by the STYLE background colour, with the STYLE border
            glass(g, l.px, l.py, l.px + l.pw, l.py + l.ph, 8, panelFill());
            panelBorder(g, l.px, l.py, l.px + l.pw, l.py + l.ph);
            switch (view) {
                case CARDS -> drawCards(g, mx, my);
                case SETTINGS -> drawModulePage(g, mx, my);
                case GLOBAL -> drawGlobal(g, mx, my);
                case PROFILES -> drawProfiles(g, mx, my);
                default -> { }
            }
            g.pose().popMatrix();
            if (!java.util.Objects.equals(hint, hintKey)) {
                hintKey = hint;
                hintSince = now;
            }
            hintShown = hint != null && paletteRow == null && now - hintSince >= HINT_DELAY_MS ? hint : "";
            if (paletteRow != null) {
                g.nextStratum();
                drawPalette(g, mx, my);
            } else if (!hintShown.isEmpty()) {
                g.nextStratum();
                drawHint(g, hintShown, mx, my);
            }
        }
        hits.clear();
        hits.addAll(drawing);
    }

    private void drawBrand(GuiGraphics g) {
        Layout l = layout;
        boolean hero = l.toolbarY >= 70;
        int logo = hero ? 36 : 20, size = hero ? 3 : 2, gap = hero ? 9 : 5;
        int textW = font.width(Txt.seq("§lluka")) * size;
        int lockup = logo + gap + textW;
        int lx = width / 2 - lockup / 2;
        int ly = hero ? Math.max(14, l.toolbarY - logo - 18) : l.toolbarY - 31;
        Tex.draw(g, "logo_mark.png", lx, ly, logo, logo, 0xFFFFFFFF);
        g.pose().pushMatrix();
        g.pose().translate(lx + logo + gap, ly + (logo - 7 * size) / 2f);
        g.pose().scale(size, size);
        g.drawString(font, Txt.seq("§lluka"), 0, 0, BRAND, true);
        g.pose().popMatrix();
    }

    private void drawToolbar(GuiGraphics g, int mx, int my) {
        int c = width / 2, y = layout.toolbarY;
        iconButton(g, "icons/profiles-64.png", c - 82, y, 28, mx, my, view == View.PROFILES);
        hit("toolbar:PROFILES", c - 82, y, 28, 28, b -> show(View.PROFILES));
        button(g, "MODS", c - 50, y, 100, 28, mx, my, view == View.CARDS);
        hit("toolbar:MODS", c - 50, y, 100, 28, b -> show(View.CARDS));
        iconButton(g, "icons/cog-64.png", c + 54, y, 28, mx, my, view == View.GLOBAL || view == View.SETTINGS);
        hit("toolbar:SETTINGS", c + 54, y, 28, 28, b -> show(View.GLOBAL));
        button(g, "HUD", c + 90, y, 42, 28, mx, my, false);
        hit("toolbar:HUD", c + 90, y, 42, 28, b -> {
            Config.save();
            minecraft.setScreen(new HudEditor(this));
        });
    }

    private void show(View v) {
        if (view == View.HUB && v != View.HUB) {
            shownAt = System.currentTimeMillis();
            hubHelpSeen = true; // left the hub once: its help plate waits behind "?" from now on
        }
        highlightName = null;
        if (v == View.PROFILES) profileNames = null; // read again when the page opens
        view = v;
        open = null;
        paletteRow = null;
        binding = null;
        typing = null;
        scroll = scrollTarget = 0;
        rowsKey = null;
    }

    // ---- hub: the HUD boxes, live and editable, with the logo and MODS ----

    private float hubY;

    private void drawHub(GuiGraphics g, int mx, int my) {
        g.fillGradient(0, 0, width, height, 0x38000000, 0x58000000);
        drawHudBoxes(g, mx, my);
        float intro = intro(openedAt, 240f);
        int cx = width / 2;
        hubY = height / 2f - 84;
        int top = Math.round(hubY + (1 - intro) * 6);
        g.nextStratum(); // the logo and buttons over the boxes' text
        Tex.draw(g, "logo_mark.png", cx - 36, top, 72, 72, ((int) (intro * 255) << 24) | 0xFFFFFF);
        g.pose().pushMatrix();
        g.pose().translate(cx - font.width(Txt.seq("§lluka")) * 0.75f, top + 75);
        g.pose().scale(1.5f, 1.5f);
        g.drawString(font, Txt.seq("§lluka"), 0, 0, ((int) (intro * 255) << 24) | 0xD9C2FF, false);
        g.pose().popMatrix();
        int by = top + 94;
        if (FRIENDS != null) {
            iconButton(g, "icons/hub_friends.png", cx - 50 - 4 - 28, by, 28, mx, my, false);
            hit("hub:FRIENDS", cx - 50 - 4 - 28, by, 28, 28, b -> openFriends());
            smallLabel(g, "FRIENDS", cx - 50 - 4 - 14, by + 31); // UI review 2026-12-03: icon buttons carry a label
        }
        button(g, "MODS", cx - 50, by, 100, 28, mx, my, false);
        hit("hub:MODS", cx - 50, by, 100, 28, b -> show(View.CARDS));
        if (CAPES != null) { // luka V2: capes, right of MODS as on 1.8.9
            iconButton(g, "icons/hub_cosmetics.png", cx + 50 + 4, by, 28, mx, my, false);
            hit("hub:CAPES", cx + 50 + 4, by, 28, 28, b -> openCapes());
            smallLabel(g, "CAPES", cx + 50 + 4 + 14, by + 31);
        }
        // UI review 2026-12-03 (as on 1.8.9): by itself only until the player has left the hub once, then behind a small
        // "?" in the corner (shown while the mouse is on it)
        boolean onHelp = in(mx, my, 6, height - 20, 14, 14);
        if (hubHelpSeen && !onHelp) {
            round(g, 6, height - 20, 20, height - 6, 3, 0xC00E0C10);
            textIn(g, "§l?", 13, height - 20, 14, 0xD0FFFFFF, true, false);
            return;
        }
        String text = "DRAG A HUD BOX TO MOVE IT  -  SCROLL OVER IT TO RESIZE  -  EYE HIDES  -  RED X TURNS OFF  -  ESC CLOSES";
        List<String> rows = hintLines(text, Math.min(width - 24, 240));
        int rowW = 0;
        for (String r : rows) rowW = Math.max(rowW, font.width(Txt.seq(r)));
        // luka V2 (players: "as other clients do it"): in the bottom left corner, left-aligned, out of the way of the
        // top-centre HUD boxes (boss bar, direction). Rows 11 apart, the plate 4 units above the first capitals and below the last.
        int plateTop = height - 6 - (4 + 11 * rows.size());
        round(g, 6, plateTop, 6 + rowW + 16, height - 6, 3, 0xC00E0C10);
        int hy = plateTop + 4;
        for (String r : rows) {
            g.drawString(font, Txt.seq(r), 14, hy, 0xD0FFFFFF, true);
            hy += 11;
        }
    }

    /** A small grey label centred under a hub icon button (three quarters of the text size). */
    private void smallLabel(GuiGraphics g, String s, float cx, float y) {
        g.pose().pushMatrix();
        g.pose().translate(cx, y);
        g.pose().scale(0.75f, 0.75f);
        g.drawCenteredString(font, Txt.seq(s), 0, 0, MUTED);
        g.pose().popMatrix();
    }

    /** A hint made of "  -  " separated parts, in lines no wider than maxWidth (at least one part per line). */
    private List<String> hintLines(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String part : text.split(" {2}- {2}")) {
            String next = line.length() == 0 ? part : line + "  -  " + part;
            if (line.length() > 0 && font.width(Txt.seq(next)) > maxWidth) {
                lines.add(line.toString());
                line = new StringBuilder(part);
            } else {
                line = new StringBuilder(next);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    private static List<HudModule> hudBoxes() {
        List<HudModule> out = new ArrayList<>();
        for (Module m : Modules.all()) if (m instanceof HudModule h && h.switchedOn()) out.add(h);
        return out;
    }

    private HudModule boxAt(double mx, double my) {
        List<HudModule> boxes = hudBoxes();
        for (int i = boxes.size() - 1; i >= 0; i--) {
            HudModule h = boxes.get(i);
            if (in(mx, my, h.left(width), h.top(height), h.width(), h.height())) return h;
        }
        return null;
    }

    private boolean overHubControls(double mx, double my) {
        int cx = width / 2, by = Math.round(hubY) + 94;
        return in(mx, my, cx - 82, by, 164, 38); // the buttons and the labels under the icon buttons
    }

    /**
     * The HUD boxes with sample content and a thin outline; the one under the mouse lights up. Each has three small buttons
     * above its top right corner (settings, hide, switch off), drawn in screen pixels like 1.8.9's, whatever the GUI scale.
     */
    private void drawHudBoxes(GuiGraphics g, int mx, int my) {
        List<HudModule> boxes = hudBoxes();
        for (HudModule h : boxes) {
            try {
                h.render(g, width, height, true);
            } catch (Throwable t) {
                Luka.report("hub " + h.name(), t);
            }
        }
        HudModule hover = boxDrag != null ? boxDrag : overHubControls(mx, my) ? null : boxAt(mx, my);
        float gs = (float) minecraft.getWindow().getGuiScale();
        float u = Math.max(1f, Math.min(2f, minecraft.getWindow().getHeight() / 600f));
        int line = gs >= 3 ? 2 : 1;
        String tag = null;
        int tagX = 0, tagY = 0;
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().scale(1f / gs, 1f / gs);
        int pmx = Math.round(mx * gs), pmy = Math.round(my * gs);
        for (HudModule h : boxes) {
            int x = Math.round(h.left(width) * gs), y = Math.round(h.top(height) * gs);
            int w = Math.round(h.width() * gs), bh = Math.round(h.height() * gs);
            boolean hot = h == hover;
            if (h.hidden) g.fill(x, y, x + w, y + bh, 0x90080709);
            if (hot) g.fill(x, y, x + w, y + bh, 0x308942DA);
            int c = hot ? ACCENT : 0x55FFFFFF;
            g.fill(x, y, x + w, y + line, c);
            g.fill(x, y + bh - line, x + w, y + bh, c);
            g.fill(x, y, x + line, y + bh, c);
            g.fill(x + w - line, y, x + w, y + bh, c);
            String action = null;
            for (int i = 0; i < 3; i++) {
                // the three stay on screen for a box at the left or right edge
                float rowX = Math.max(0, Math.min(width * gs - 43 * u, x + w - 43 * u));
                int bx = Math.round(rowX + i * 15 * u), by = Math.round(buttonRowY(h, boxes, rowX, y, bh, u, gs, width, height));
                int bw = Math.round(13 * u), bht = Math.round(12 * u);
                boolean over = in(pmx, pmy, bx, by, bw, bht) && boxDrag == null;
                int fill = over ? (i == 2 ? 0xFFC42B2B : ACCENT) : 0xF00E0C10;
                round(g, bx, by, bx + bw, by + bht, 2, fill);
                if (i == 0) Tex.draw(g, "icons/cog-64.png", Math.round(bx + 2 * u), Math.round(by + u), Math.round(9 * u), Math.round(9 * u), 0xFFFFFFFF);
                else if (i == 1) Tex.draw(g, h.hidden ? "icons/eye-off-64.png" : "icons/eye-64.png", Math.round(bx + 2 * u), Math.round(by + 1.5f * u), Math.round(9 * u), Math.round(9 * u), h.hidden ? 0xB3FFFFFF : 0xFFFFFFFF);
                else {
                    g.pose().pushMatrix();
                    g.pose().translate(bx + bw / 2f, by);
                    g.pose().scale(u, u);
                    textIn(g, "§lX", 0, 0, 12, over ? 0xFFFFFFFF : 0xFFFF4A4A, true, true);
                    g.pose().popMatrix();
                }
                if (over) action = i == 0 ? "  -  SETTINGS" : i == 1 ? (h.hidden ? "  -  SHOW ON HUD" : "  -  HIDE FROM HUD") : "  -  TURN OFF";
                // clicks: the bot and mouseClicked work in GUI units
                final int which = i;
                hitBox("box:" + h.name() + ":" + (i == 0 ? "settings" : i == 1 ? "eye" : "off"), bx / gs, by / gs, bw / gs, bht / gs, b -> {
                    if (b != LEFT) return;
                    if (which == 0) openSettingsFrom(h, View.HUB);
                    else if (which == 1) h.hidden = !h.hidden;
                    else h.setEnabled(false);
                    Config.save();
                });
            }
            if (hot || action != null) {
                tag = action != null ? h.name() + action
                        : h.name() + (h.hidden ? "  (HIDDEN)" : "") + String.format(Locale.ROOT, "  %.2fx", h.scale.get())
                        + (h == boxDrag ? "" : "  -  drag to move, wheel to resize");
                tagX = x;
                tagY = y;
            }
        }
        if (tag != null) {
            g.pose().pushMatrix();
            g.pose().scale(u, u);
            int tw = font.width(Txt.seq(tag));
            int tx = Math.round(tagX / u), ty = tagY >= 20 * u ? Math.round(tagY / u) - 14 : Math.round((tagY + (hover == null ? 0 : hover.height() * gs)) / u) + 3;
            round(g, tx, ty, tx + tw + 8, ty + 12, 2, 0xE00E0C10);
            textIn(g, tag, tx + 4, ty, 12, 0xFFFFFFFF, false, false);
            g.pose().popMatrix();
        }
        g.pose().popMatrix();
    }

    /**
     * Where a box's cog / eye / X row goes (screen pixels): above the box as on 1.8.9, below it when there is no room
     * above or the row would sit on another box there and the space below is free.
     */
    static float buttonRowY(HudModule box, List<HudModule> all, float rowX, float y, float bh, float u, float gs, int screenW, int screenH) {
        float above = y - 15 * u, below = y + bh + 3 * u, rowW = 43 * u, rowH = 12 * u;
        if (above < 0) return below;
        if (!rowHits(box, all, rowX, above, rowW, rowH, gs, screenW, screenH)) return above;
        boolean belowFits = below + rowH <= screenH * gs && !rowHits(box, all, rowX, below, rowW, rowH, gs, screenW, screenH);
        return belowFits ? below : above;
    }

    private static boolean rowHits(HudModule box, List<HudModule> all, float x, float y, float w, float h, float gs, int screenW, int screenH) {
        for (HudModule o : all) {
            if (o == box) continue;
            float ox = o.left(screenW) * gs, oy = o.top(screenH) * gs, ow = o.width() * gs, oh = o.height() * gs;
            if (x < ox + ow && x + w > ox && y < oy + oh && y + h > oy) return true;
        }
        return false;
    }

    private void hitBox(String label, float x, float y, float w, float h, IntConsumer action) {
        hit(label, (int) Math.floor(x), (int) Math.floor(y), Math.max(1, Math.round(w)), Math.max(1, Math.round(h)), action);
    }

    // ---- the card grid ----

    private int cardsTop() { return layout.py + layout.strip + 4; }

    private void drawCards(GuiGraphics g, int mx, int my) {
        Layout l = layout;
        List<Module> list = shown();
        findResults(list);
        int strip = l.strip, resultsH = resultsHeight();
        int cardsH = list.isEmpty() ? 0 : l.contentHeight(list.size());
        scrollMax = Math.max(0, cardsH + resultsH - (l.ph - strip));
        g.fill(l.px + 6, l.py + strip - 1, l.px + l.pw - 6, l.py + strip, 0x1FFFFFFF);
        glass(g, l.px + 6, l.py + 5, l.px + l.pw - 6, l.py + 23, 3, search.isEmpty() ? 0x1AFFFFFF : 0x33FFFFFF);
        if (search.isEmpty()) textIn(g, "Search modules and settings...", l.px + 11, l.py + 5, 18, 0xFF737D8D, false, false);
        else textIn(g, ellipsize(search, l.pw - 30) + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : ""), l.px + 11, l.py + 5, 18, 0xFFFFFFFF, false, false);
        hit("search", l.px + 6, l.py + 5, l.pw - 12, 18, b -> {
            if (b == RIGHT) setSearch("");
        });
        if (!l.compact) {
            int x = l.px + 7, y = l.py + 28;
            for (String item : CATEGORIES) {
                int w = Math.max(37, font.width(Txt.seq(item)) + 10);
                if (x + w > l.px + l.pw - 5) break;
                pill(g, item, x, y, w, 15, item.equals(tab), in(mx, my, x, y, w, 15));
                hit("tab:" + item, x, y, w, 15, b -> {
                    tab = item;
                    scroll = scrollTarget = 0;
                });
                x += w + 3;
            }
        }
        clip(g, l.px, l.py + strip, l.px + l.pw, l.py + l.ph);
        if (list.isEmpty() && results.isEmpty()) g.drawCenteredString(font, Txt.seq("NO MODULES MATCH"), width / 2, l.py + 66, MUTED);
        int cardsY = cardsTop() + (resultsFirst ? resultsH : 0) - Math.round(scroll);
        for (int i = 0; i < list.size(); i++) {
            int x = l.cardX(i), y = cardsY + (i / l.columns) * l.pitchY;
            if (y + l.cardH < l.py + strip || y > l.py + l.ph) continue;
            drawCard(g, list.get(i), x, y, mx, my);
        }
        // the search's rows: above the cards when a row's own name matched, under them otherwise
        drawResults(g, resultsFirst ? cardsTop() - Math.round(scroll) : cardsTop() - 4 + cardsH - Math.round(scroll), mx, my);
        unclip(g);
        drawScrollbar(g, scrollMax, scroll, l.py + strip, l.ph - strip);
    }

    private void drawCard(GuiGraphics g, Module m, int x, int y, int mx, int my) {
        Layout l = layout;
        int w = l.cardW, h = l.cardH;
        boolean hover = in(mx, my, x, y, w, h) && my >= l.py + l.strip;
        boolean on = m.switchedOn();
        float fade = fade(m.name(), hover);
        glass(g, x, y, x + w, y + h, 3, on ? lerp(CARD_ON, CARD_ON_HOVER, fade) : lerp(CARD_OFF, CARD_OFF_HOVER, fade));
        // UI review 2026-12-03 (as 1.8.9): 70 units high, four columns: the picture (y+4..y+32), the name, one button row;
        // the card itself (and the small cog in its corner) opens the options
        if (!drawPreview(g, m, x, y, w)) drawIcon(g, m, x, y, w, on);
        Tex.draw(g, "icons/cog-64.png", x + w - 11, y + 3, 8, 8, hover ? 0xE6FFFFFF : 0x59FFFFFF);
        g.drawCenteredString(font, Txt.seq(ellipsize(m.name(), w - 8)), x + w / 2, y + 36, 0xFFF4F4F4);
        int row = y + h - 18;
        // the whole card opens the options; its buttons are registered after, so they win
        hit("card:" + m.name(), x, y, w, h, b -> openSettingsFrom(m, View.CARDS));
        hit("card:" + m.name() + ":options", x + w - 14, y, 14, 14, b -> openSettingsFrom(m, View.CARDS));
        if (m instanceof HudModule) {
            int half = (w - 8 - 3) / 2;
            String add = "PLACE";
            glassButton(g, add, x + 4, row, half, 14, in(mx, my, x + 4, row, half, 14), false, false);
            if (in(mx, my, x + 4, row, half, 14) && my >= clipY1 && my < clipY2) hint = "Opens the HUD editor to put it on screen";
            hit("card:" + m.name() + ":hud", x + 4, row, half, 14, b -> {
                if (b != LEFT) return;
                if (!m.switchedOn()) m.setEnabled(true);
                if (m instanceof HudModule hm) hm.hidden = false;
                Config.save();
                minecraft.setScreen(new HudEditor(this));
            });
            int sx = x + 4 + half + 3, sw = w - 8 - half - 3;
            glassButton(g, on ? "DISABLE" : "ENABLE", sx, row, sw, 14, in(mx, my, sx, row, sw, 14), false, false);
            hit("card:" + m.name() + ":switch", sx, row, sw, 14, b -> { if (b == LEFT) m.setEnabled(!m.switchedOn()); });
        } else {
            glassButton(g, on ? "DISABLE" : "ENABLE", x + 4, row, w - 8, 14, in(mx, my, x + 4, row, w - 8, 14), false, false);
            hit("card:" + m.name() + ":switch", x + 4, row, w - 8, 14, b -> { if (b == LEFT) m.setEnabled(!m.switchedOn()); });
        }
    }

    /** Each card eases to its hover colour over 175 ms, as 1.8.9's UiFade. */
    private final java.util.HashMap<String, float[]> fades = new java.util.HashMap<>();
    private long fadeFrame = System.currentTimeMillis();
    private float fadeStep;

    private float fade(String key, boolean hover) {
        float[] f = fades.computeIfAbsent(key, k -> new float[1]);
        // menu animations off: straight to the hover colour and back
        f[0] = !animations ? (hover ? 1 : 0) : Math.max(0, Math.min(1, f[0] + (hover ? fadeStep : -fadeStep)));
        return f[0];
    }

    static int lerp(int a, int b, float t) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= (Math.round(ca + (cb - ca) * t) & 0xFF) << shift;
        }
        return out;
    }

    private static String iconPath(Module m) {
        for (String[] f : ICON_FILE) if (f[0].equals(m.name())) return "icons/mods/" + f[1] + ".png";
        return "icons/mods/" + m.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "") + ".png";
    }

    /** Whether luka's jar has each card picture (looked up once). */
    private static final java.util.HashMap<String, Boolean> HAS_ICON = new java.util.HashMap<>();

    private void drawIcon(GuiGraphics g, Module m, int x, int y, int w, boolean on) {
        String path = iconPath(m);
        boolean has = HAS_ICON.computeIfAbsent(path, p -> Luka.class.getResource("/assets/luka/" + p) != null);
        int[] size = has ? Tex.size(path) : null;
        if (size == null) {
            // no picture: a tile with the initials, as 1.8.9 makes for mods without an icon
            int tx = x + w / 2 - 14, ty = y + 3;
            round(g, tx, ty, tx + 28, ty + 28, 5, on ? 0xFF6C36A9 : 0xB36C36A9);
            StringBuilder ini = new StringBuilder();
            for (String word : m.name().split(" ")) if (!word.isEmpty() && ini.length() < 2) ini.append(Character.toUpperCase(word.charAt(0)));
            textIn(g, "§l" + ini, tx + 14, ty, 28, 0xFFFFFFFF, true, true);
            return;
        }
        float scale = Math.min(44f / size[0], 26f / size[1]);
        int iw = Math.round(size[0] * scale), ih = Math.round(size[1] * scale);
        Tex.draw(g, path, x + (w - iw) / 2, y + 4 + (28 - ih) / 2, iw, ih, on ? 0xFFFFFFFF : 0xB3FFFFFF);
    }

    private final java.util.Set<String> previewFailed = new java.util.HashSet<>();

    /** A compact HUD module (one or two lines) drawn live, scaled to the top of its card. False to show the icon instead. */
    private boolean drawPreview(GuiGraphics g, Module m, int x, int y, int w) {
        if (!(m instanceof HudModule h) || previewFailed.contains(m.name()) || m.name().equals("Armour status")
                || m.name().equals("Potion status")) return false; // as in 1.8.9: these two show their icon
        try {
            float bw = h.baseWidth(), bh = h.baseHeight();
            if (bw <= 0 || bh <= 0) return false;
            float scale = Math.min(Math.min((w - 14) / bw, 28f / bh), 1.25f);
            if (scale < .7f || bh > 24) return false;
            float px = x + (w - bw * scale) / 2f, py = y + 4 + (28 - bh * scale) / 2f;
            int top = Math.max(y + 2, clipY1), bottom = Math.min(y + 34, clipY2);
            if (bottom <= top) return true;
            g.enableScissor(x + 2, top, x + w - 2, bottom);
            try {
                return h.renderAt(g, px, py, scale);
            } finally {
                g.disableScissor();
            }
        } catch (Throwable t) {
            previewFailed.add(m.name());
            Luka.report("module preview " + m.name(), t);
            return false;
        }
    }

    private void drawScrollbar(GuiGraphics g, int max, float value, int y, int h) {
        if (max <= 0) return;
        Layout l = layout;
        int thumb = Math.max(18, Math.round(h * h / (float) (h + max)));
        int top = y + Math.round((h - thumb) * (value / max));
        round(g, l.px + l.pw - 5, y + 3, l.px + l.pw - 3, y + h - 3, 1, 0x40342D3B);
        round(g, l.px + l.pw - 6, top, l.px + l.pw - 2, top + thumb, 2, ACCENT);
    }

    // ---- settings rows (a module's page and the cog's tabs) ----

    /** One row: a setting with its label and group; {@code after} applies a change (a copy to every HUD box, a module switch). */
    static final class Row {
        final String group, label;
        final Setting<?> s;
        Runnable after, refresh;

        Row(String group, String label, Setting<?> s) {
            this.group = group == null ? "" : group;
            this.label = label;
            this.s = s;
        }

        void changed() {
            if (after != null) after.run();
        }
    }

    private static final int GROUP_HEAD = 17, GROUP_GAP = 7;
    private Object rowsKey;
    private List<Row> rows = new ArrayList<>();

    private static int rowHeight(Row r) { return r.s instanceof Setting.Slider ? 22 : 23; }

    private static int groupBefore(List<Row> list, int i) {
        String g = list.get(i).group;
        return !g.isEmpty() && (i == 0 || !list.get(i - 1).group.equals(g)) ? GROUP_HEAD : 0;
    }

    private static int groupAfter(List<Row> list, int i) {
        String g = list.get(i).group;
        return !g.isEmpty() && (i == list.size() - 1 || !list.get(i + 1).group.equals(g)) ? GROUP_GAP : 0;
    }

    private static int rowsHeight(List<Row> list) {
        int h = 0;
        for (int i = 0; i < list.size(); i++) h += groupBefore(list, i) + rowHeight(list.get(i)) + groupAfter(list, i);
        return h;
    }

    /** The cog's rows: STYLE (copied to every HUD box) or GENERAL (the modules that live there, each in its own box). */
    private List<Row> globalRows(int tab) {
        List<Row> out = new ArrayList<>();
        if (tab == 0) {
            List<HudModule> all = new ArrayList<>();
            for (Module m : Modules.all()) if (m instanceof HudModule h) all.add(h);
            if (all.isEmpty()) return out;
            HudModule first = all.get(0);
            out.add(styleRow("Background", new Setting.Toggle("Background", true, ""), all, first.background));
            // luka V2, as on 1.8.9: these also tint and outline this menu's panel
            out.add(styleRow("Background", new Setting.Color("Background colour", 0x70000000,
                    "Also tints the panel of this menu"), all, first.backgroundColour));
            out.add(styleRow("Border", new Setting.Toggle("Border", false, "A thin outline around every HUD box and around the panel of this menu"), all, first.border));
            out.add(styleRow("Border", new Setting.Color("Border colour", 0x9F8641D5, ""), all, first.borderColour));
            out.add(styleRow("Text", new Setting.Toggle("Text shadow", true, ""), all, first.shadow));
            out.add(styleRow("Text", new Setting.Color("Text colour", 0xFFFFFFFF, ""), all, first.textColor));
            // luka V2, as on 1.8.9: the font of luka's menus and HUD (also asked once on the title screen); saved in luka.json
            Setting.Choice font = new Setting.Choice("Font", "Minecraft",
                    "luka's own or Minecraft's; Minecraft's own screens keep theirs", "luka", "Minecraft");
            Row fontRow = new Row("Text", "Font", font);
            fontRow.refresh = () -> font.set(UiFont.choice == 0 ? "luka" : "Minecraft");
            fontRow.after = () -> UiFont.choose("luka".equals(font.get()) ? 0 : 1);
            out.add(fontRow);
            // luka V2, as on 1.8.9: the menu's fades, opening and slide-in; saved in luka.json
            Setting.Toggle anim = new Setting.Toggle("Menu animations", true, "Fades and the opening slide of this menu");
            Row animRow = new Row("Menu", "Menu animations", anim);
            animRow.refresh = () -> anim.set(animations);
            animRow.after = () -> animations = anim.on();
            out.add(animRow);
            return out;
        }
        for (String[] home : SETTINGS_HOME) {
            Module m = Modules.get(home[0]);
            if (m == null) continue;
            Setting.Toggle on = new Setting.Toggle("Enabled", m.enabledByDefault(), "");
            Row r = new Row(home[1], "Enabled", on);
            r.refresh = () -> on.set(m.switchedOn());
            r.after = () -> m.setEnabled(on.on());
            out.add(r);
            for (Setting<?> s : m.settings()) out.add(new Row(home[1], s.name(), s));
        }
        return out;
    }

    /** A STYLE row: shows the first HUD box's value; a change is copied to the same setting of every HUD box. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Row styleRow(String group, Setting copy, List<HudModule> all, Setting from) {
        Row r = new Row(group, copy.name(), copy);
        // shows what most boxes have (UI review 2026-12-03), not the first box's own value
        r.refresh = () -> {
            Object v = styleValue(copy.name());
            copy.set(v != null ? v : from.get());
        };
        r.after = () -> {
            for (HudModule h : all) {
                Setting target = h.setting(copy.name());
                if (target != null) target.set(copy.get());
            }
        };
        return r;
    }

    private static boolean changed(Row r) {
        return r.after == null && !java.util.Objects.equals(r.s.get(), r.s.defaultValue());
    }

    /** Draws rows from y; returns the y below them. */
    private int drawRows(GuiGraphics g, List<Row> list, int x, int y, int w, int mx, int my) {
        for (int i = 0; i < list.size(); i++) {
            Row r = list.get(i);
            if (r.refresh != null) r.refresh.run();
            if (groupBefore(list, i) > 0) {
                int j = i, run = 0;
                while (j < list.size() && list.get(j).group.equals(r.group)) run += rowHeight(list.get(j++));
                round(g, x - 6, y + GROUP_HEAD - 3, x + w + 6, y + GROUP_HEAD + run + 1, 4, GROUP_BOX);
                g.drawString(font, Txt.seq("§l" + r.group.toUpperCase(Locale.ROOT)), x, y + 4, GROUP_TITLE, false);
                y += GROUP_HEAD;
            }
            drawOneRow(g, r, x, y, w, mx, my);
            y += rowHeight(r);
            y += groupAfter(list, i);
        }
        return y;
    }

    /** One row with its reset icon, hover hint and (after a search jump) its outline; refreshes it first. */
    private void drawOneRow(GuiGraphics g, Row r, int x, int rowY, int w, int mx, int my) {
        if (r.refresh != null) r.refresh.run();
        drawRow(g, r, x, rowY, w, mx, my);
        if (changed(r)) {
            boolean over = in(mx, my, x + 111, rowY, 12, 18);
            textIn(g, "§lR", x + 113, rowY + labelTop(r), labelHeight(r), over ? 0xFF7A55A5 : 0xFF6F7886, false, false);
            hit("reset:" + r.label, x + 111, rowY, 12, 18, b -> {
                r.s.reset();
                r.changed();
            });
        }
        if (in(mx, my, x - 4, rowY, w + 8, rowHeight(r)) && my >= clipY1 && my < clipY2 && !r.s.tip().isEmpty()) hint = r.s.tip();
        if (highlightName != null && r.label.equalsIgnoreCase(highlightName) && (highlightGroup == null || r.group.equals(highlightGroup))) {
            long left = highlightUntil - System.currentTimeMillis();
            if (left <= 0) {
                highlightName = null;
                return;
            }
            if (highlightScroll) { // bring it into view once, a third of the way down
                highlightScroll = false;
                scrollTarget = Math.max(0, Math.min(scrollMax, scroll + rowY - clipY1 - (clipY2 - clipY1) / 3f));
            }
            int a = (int) (255 * Math.min(1f, left / 600f));
            roundOutline(g, x - 5, rowY - 1, x + w + 5, rowY + rowHeight(r) + 1, 3, (a << 24) | (ACCENT & 0xFFFFFF));
        }
    }

    /** A row found by the search: outlined for a while on the page it opened, and scrolled into view once. */
    private String highlightName, highlightGroup;
    private long highlightUntil;
    private boolean highlightScroll;

    private void highlight(String name, String group) {
        highlightName = name;
        highlightGroup = group;
        highlightUntil = System.currentTimeMillis() + 2200;
        highlightScroll = true;
    }

    private String label(Row r) { return ellipsize(r.label, 108); }

    /**
     * Where a row's label is centred up and down: on its control (luka V2: text centred in rows). A switch is 16 high
     * from y+2, a slider's knob is centred on y+9, the other controls are 19 high from the row's top.
     */
    private static int labelTop(Row r) { return r.s instanceof Setting.Toggle || r.s instanceof Setting.Slider ? 2 : 0; }

    private static int labelHeight(Row r) { return r.s instanceof Setting.Toggle ? 16 : r.s instanceof Setting.Slider ? 14 : 19; }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void drawRow(GuiGraphics g, Row r, int x, int y, int w, int mx, int my) {
        Setting<?> s = r.s;
        // a right click anywhere on a row puts it back to its default
        hit("row:" + r.label, x - 4, y, w + 8, rowHeight(r), b -> {
            if (b == RIGHT) {
                s.reset();
                r.changed();
            } else if (s instanceof Setting.Toggle t) {
                t.set(!t.on());
                r.changed();
            }
        });
        if (!(s instanceof Setting.Slider)) textIn(g, label(r), x + 2, y + labelTop(r), labelHeight(r), LABEL, false, false);
        if (s instanceof Setting.Toggle t) {
            toggleSwitch(g, x + w - 58, y + 2, 54, 16, t.on(), in(mx, my, x + w - 58, y + 2, 54, 16));
        } else if (s instanceof Setting.Slider sl) {
            String text = fmt(sl.get());
            textIn(g, ellipsize(r.label, 100 - font.width(Txt.seq(text))), x + 2, y + 2, 14, LABEL, false, false);
            textIn(g, text, x + 107 - font.width(Txt.seq(text)), y + 2, 14, MUTED, false, false);
            int sx = x + 124, sw = w - 128;
            float p = sl.max() == sl.min() ? 0 : (sl.get() - sl.min()) / (sl.max() - sl.min());
            slider(g, sx, y + 8, sw, p, in(mx, my, sx, y, sw, 16));
            hit("row:" + r.label + ":slider", sx - 4, y, sw + 8, 18, b -> {
                if (b != LEFT) {
                    sl.reset();
                    r.changed();
                    return;
                }
                dragging = sl;
                draggingRow = r;
                dragX = sx;
                dragW = sw;
                slide(lastMouseX);
            });
        } else if (s instanceof Setting.Color col) {
            round(g, x + w - 100, y + 2, x + w - 68, y + 18, 3, 0xFF000000);
            round(g, x + w - 99, y + 3, x + w - 69, y + 17, 3, col.get());
            field(g, String.format(Locale.ROOT, "#%08X", col.get()), x + w - 64, y, 62, 19, paletteRow == r);
            int fx = x + w - 100;
            hit("row:" + r.label + ":colour", fx, y, 100, 19, b -> {
                if (b != LEFT) {
                    col.reset();
                    r.changed();
                    return;
                }
                openPalette(r, fx, y);
            });
        } else if (s instanceof Setting.Choice c) {
            int cx = x + w - 110;
            choice(g, c.get(), cx, y, 106, 19, in(mx, my, cx, y, 106, 19));
            hit("row:" + r.label + ":prev", cx, y, 53, 19, b -> {
                if (b != LEFT) { c.reset(); r.changed(); return; }
                List<String> all = c.choices();
                int at = all.indexOf(c.get());
                c.set(all.get((at - 1 + all.size()) % all.size()));
                r.changed();
            });
            hit("row:" + r.label + ":next", cx + 53, y, 53, 19, b -> {
                if (b != LEFT) { c.reset(); r.changed(); return; }
                c.next();
                r.changed();
            });
        } else if (s instanceof Setting.Key k) {
            int cx = x + w - 110;
            choice(g, binding == k ? "PRESS A KEY" : k.label().toUpperCase(Locale.ROOT), cx, y, 106, 19, in(mx, my, cx, y, 106, 19) || binding == k);
            hit("row:" + r.label + ":key", cx, y, 106, 19, b -> {
                if (b != LEFT) { k.reset(); return; }
                binding = k;
            });
        } else if (s instanceof Setting.Text t) {
            int cx = x + w - 110;
            String v = t.get();
            boolean ed = typing == t;
            String shown = ed ? v + "_" : v;
            while (font.width(Txt.seq(shown)) > 98 && shown.length() > 1) shown = shown.substring(1);
            field(g, shown, cx, y, 106, 19, ed);
            hit("row:" + r.label + ":text", cx, y, 106, 19, b -> {
                if (b != LEFT) { t.reset(); return; }
                typing = t;
            });
        }
    }

    private static String fmt(float v) {
        return Math.abs(v - Math.round(v)) < 1e-3 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.2f", v);
    }

    // ---- a module's OPTIONS page ----

    // UI review 2026-12-03 (as 1.8.9's fix 6): one list per group. A group's basic and fine-tuning rows sit under one
    // heading; the fine-tuning ones fold behind a small "+ N MORE  names..." line at the bottom of that group (no page-wide
    // MORE OPTIONS button, no heading twice). pageLines lays the page out once per change; drawing, clicks (registered while
    // drawing) and the scroll height all use the same lines.

    /** Groups whose folded rows are shown on the open page (cleared for each page; a search jump opens the row's group). */
    private final java.util.Set<String> openGroups = new java.util.HashSet<>();
    private static final int L_HEAD = 0, L_ROW = 1, L_FOLD = 2, L_RESET = 3, FOLD_H = 16;

    /** One laid-out line of a module page, y from the top of the page. */
    private static final class Line {
        final int kind, y, h;
        final Row row;
        final String group;
        /** L_HEAD: bottom of the group's box. L_FOLD: how many rows it folds, their names, whether they are shown. */
        int boxBottom, folded;
        String names = "";
        boolean open;

        Line(int kind, int y, int h, Row row, String group) {
            this.kind = kind;
            this.y = y;
            this.h = h;
            this.row = row;
            this.group = group;
        }
    }

    private List<Line> page = new ArrayList<>();

    /** Lays out a module page: ENABLED, SCALE, the groups (ungrouped first, then in the order of their first basic row), RESET MODULE. */
    private List<Line> pageLines(Module m) {
        List<Line> out = new ArrayList<>();
        int y = 0;
        Setting.Toggle on = new Setting.Toggle("Enabled", m.enabledByDefault(), "");
        Row enabled = new Row("", "ENABLED", on);
        enabled.refresh = () -> on.set(m.switchedOn());
        enabled.after = () -> m.setEnabled(on.on());
        out.add(new Line(L_ROW, y, rowHeight(enabled), enabled, ""));
        y += rowHeight(enabled);
        HudModule h = m instanceof HudModule hm ? hm : null;
        if (h != null) {
            Row scale = new Row("", "SCALE", h.scale);
            out.add(new Line(L_ROW, y, rowHeight(scale), scale, ""));
            y += rowHeight(scale);
        }
        java.util.LinkedHashMap<String, List<Setting<?>>[]> groups = new java.util.LinkedHashMap<>();
        groups.put("", newGroup());
        for (Setting<?> s : m.settings()) if (!s.advanced() && s != (h == null ? null : h.scale)) groups.computeIfAbsent(s.group(), k -> newGroup())[0].add(s);
        for (Setting<?> s : m.settings()) if (s.advanced() && s != (h == null ? null : h.scale)) groups.computeIfAbsent(s.group(), k -> newGroup())[1].add(s);
        for (java.util.Map.Entry<String, List<Setting<?>>[]> e : groups.entrySet()) {
            String name = e.getKey();
            List<Setting<?>> basic = e.getValue()[0], more = e.getValue()[1];
            if (basic.isEmpty() && more.isEmpty()) continue;
            boolean shown = openGroups.contains(name);
            Line head = null;
            if (!name.isEmpty()) {
                out.add(head = new Line(L_HEAD, y, GROUP_HEAD, null, name));
                y += GROUP_HEAD;
            }
            for (Setting<?> s : basic) {
                Row r = new Row(name, s.name(), s);
                out.add(new Line(L_ROW, y, rowHeight(r), r, name));
                y += rowHeight(r);
            }
            if (shown) {
                for (Setting<?> s : more) {
                    Row r = new Row(name, s.name(), s);
                    out.add(new Line(L_ROW, y, rowHeight(r), r, name));
                    y += rowHeight(r);
                }
            }
            if (!more.isEmpty()) {
                Line fold = new Line(L_FOLD, y, FOLD_H, null, name);
                fold.folded = more.size();
                fold.open = shown;
                StringBuilder names = new StringBuilder();
                for (Setting<?> s : more) names.append(names.length() == 0 ? "" : ", ").append(s.name());
                fold.names = names.toString();
                out.add(fold);
                y += FOLD_H;
            }
            if (head != null) {
                head.boxBottom = y + 1;
                y += GROUP_GAP;
            } else y += 4;
        }
        out.add(new Line(L_RESET, y, 24, null, ""));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Setting<?>>[] newGroup() {
        return new List[]{new ArrayList<Setting<?>>(), new ArrayList<Setting<?>>()};
    }

    /** A group's fold: "+ 3 MORE" and the names it hides, or "- LESS" while they are shown. */
    private void drawFold(GuiGraphics g, Line line, int x, int y, int w, int mx, int my) {
        boolean hover = in(mx, my, x - 4, y, w + 8, line.h) && my >= clipY1 && my < clipY2;
        if (hover) round(g, x - 3, y + 1, x + w + 3, y + line.h - 1, 2, 0x26FFFFFF);
        String label = "§l" + (line.open ? "- LESS" : "+ " + line.folded + " MORE");
        textIn(g, label, x + 2, y, line.h, hover ? 0xFFFFFFFF : GROUP_TITLE, false, false);
        if (!line.open) {
            int lw = font.width(Txt.seq(label)) + 8;
            textIn(g, ellipsize(line.names, w - lw - 4), x + 2 + lw, y, line.h, MUTED, false, false);
        }
        String group = line.group;
        hit("fold:" + group, x - 4, y, w + 8, line.h, b -> {
            if (b == LEFT && !openGroups.remove(group)) openGroups.add(group);
        });
    }

    private void drawModulePage(GuiGraphics g, int mx, int my) {
        Layout l = layout;
        Object key = java.util.List.of(open, java.util.Set.copyOf(openGroups));
        if (!key.equals(rowsKey)) {
            rowsKey = key;
            page = pageLines(open);
        }
        int x = l.px + 42, w = l.pw - 54;
        Line last = page.get(page.size() - 1);
        int content = last.y + last.h + 8;
        scrollMax = Math.max(0, content - (l.ph - 27));
        g.fill(l.px + 32, l.py + 4, l.px + 33, l.py + l.ph - 4, 0x2F9A9A9A);
        button(g, "<", l.px + 3, l.py + 4, 27, 27, mx, my, false);
        hit("back", l.px + 3, l.py + 4, 27, 27, b -> goBack());
        g.drawString(font, Txt.seq("§l" + ellipsize((open.name() + " settings").toUpperCase(Locale.ROOT), l.pw - 50)), l.px + 39, l.py + 9, 0xFFFFFFFF, false);
        g.fill(l.px + 39, l.py + 20, l.px + l.pw - 8, l.py + 21, 0x2F9A9A9A);
        clip(g, l.px + 34, l.py + 22, l.px + l.pw - 2, l.py + l.ph - 2);
        int top = l.py + 27 - Math.round(scroll);
        // group boxes and headings first, so the rows draw over them
        for (Line line : page) {
            if (line.kind != L_HEAD) continue;
            round(g, x - 6, top + line.y + GROUP_HEAD - 3, x + w + 6, top + line.boxBottom, 4, GROUP_BOX);
            g.drawString(font, Txt.seq("§l" + line.group.toUpperCase(Locale.ROOT)), x, top + line.y + 4, GROUP_TITLE, false);
        }
        for (Line line : page) {
            int ly = top + line.y;
            if (line.kind == L_ROW) drawOneRow(g, line.row, x, ly, w, mx, my);
            else if (line.kind == L_FOLD) drawFold(g, line, x, ly, w, mx, my);
        }
        int y = top + last.y;
        button(g, "RESET MODULE", x, y, w, 19, mx, my, false);
        final Module m = open;
        hit("resetmodule", x, y, w, 19, b -> {
            if (b != LEFT) return;
            m.setEnabled(m.enabledByDefault());
            for (Setting<?> s : m.settings()) s.reset();
            if (m instanceof HudModule hm) {
                hm.hidden = false;
                hm.anchored = false;
            }
            Config.save();
        });
        if (in(mx, my, x, y, w, 19)) hint = "Put this module's switch and every setting back to the defaults";
        unclip(g);
        drawScrollbar(g, scrollMax, scroll, l.py + 24, l.ph - 28);
    }

    // ---- the settings cog ----

    private static final String[] GLOBAL_TABS = {"STYLE", "GENERAL"};
    private static final int TAB_Y = 38, ROWS_Y = 62;

    private int tabW(int i) {
        int total = layout.pw - 24, sum = 0;
        for (String t : GLOBAL_TABS) sum += font.width(Txt.seq("§l" + t)) + 22;
        int extra = (total - sum - 3 * (GLOBAL_TABS.length - 1)) / GLOBAL_TABS.length;
        return font.width(Txt.seq("§l" + GLOBAL_TABS[i])) + 22 + Math.max(0, extra);
    }

    private void drawGlobal(GuiGraphics g, int mx, int my) {
        Layout l = layout;
        Object key = "global" + globalTab;
        if (!key.equals(rowsKey)) {
            rowsKey = key;
            rows = globalRows(globalTab);
        }
        g.drawString(font, Txt.seq("§lSETTINGS"), l.px + 12, l.py + 10, 0xFFFFFFFF, false);
        g.drawString(font, Txt.seq(globalTab == 0 ? "STYLE CHANGES APPLY TO EVERY HUD MODULE" : "CLIENT-WIDE"), l.px + 12, l.py + 23, MUTED, false);
        int tx = l.px + 12;
        for (int i = 0; i < GLOBAL_TABS.length; i++) {
            int w = tabW(i), which = i;
            button(g, GLOBAL_TABS[i], tx, l.py + TAB_Y, w, 16, mx, my, i == globalTab);
            hit("gtab:" + GLOBAL_TABS[i], tx, l.py + TAB_Y, w, 16, b -> {
                globalTab = which;
                scroll = scrollTarget = 0;
            });
            tx += w + 3;
        }
        int viewport = l.ph - ROWS_Y - 4;
        List<String> presets = globalTab == 0 ? StylePresets.list() : List.of();
        int presetsH = globalTab == 0 ? GROUP_HEAD + presets.size() * 23 + 24 + GROUP_GAP : 0;
        scrollMax = Math.max(0, presetsH + rowsHeight(rows) + 12 - viewport);
        clip(g, l.px + 4, l.py + ROWS_Y - 2, l.px + l.pw - 4, l.py + ROWS_Y + viewport);
        int top = l.py + ROWS_Y - Math.round(scroll);
        if (globalTab == 0) top = drawPresets(g, presets, l.px + 12, top, l.pw - 24, mx, my);
        drawRows(g, rows, l.px + 12, top, l.pw - 24, mx, my);
        unclip(g);
        drawScrollbar(g, scrollMax, scroll, l.py + ROWS_Y, viewport);
    }

    /** The preset being renamed (typing goes to {@link #presetText}; Enter keeps it, Escape drops it), or null. */
    private String renaming;
    private String presetText = "";
    /** True while {@link #renaming} names a profile (false: a style preset). */
    private boolean renamingProfile;

    /** 1.8.9's PRESETS box: a row per saved look (click uses it, RENAME, X), then SAVE CURRENT LOOK AS PRESET. */
    private int drawPresets(GuiGraphics g, List<String> names, int x, int y, int w, int mx, int my) {
        int inner = names.size() * 23 + 22;
        round(g, x - 6, y + GROUP_HEAD - 3, x + w + 6, y + GROUP_HEAD + inner + 1, 4, GROUP_BOX);
        g.drawString(font, Txt.seq("§lPRESETS"), x, y + 4, GROUP_TITLE, false);
        y += GROUP_HEAD;
        String active = StylePresets.active();
        for (String name : names) {
            boolean on = name.equals(active), hover = in(mx, my, x - 2, y, w + 4, 20);
            round(g, x - 2, y, x + w + 2, y + 20, 2, on ? 0xFF49286E : hover ? 0xFF221D28 : 0xCC1A151F);
            if (name.equals(renaming) && !renamingProfile) {
                field(g, presetText + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : ""), x + 1, y + 1, w - 70, 18, true);
            } else {
                textIn(g, ellipsize(name, w - 130), x + 4, y, 20, 0xFFFFFFFF, false, false);
            }
            if (on) textIn(g, "§lACTIVE", x + w - 106, y, 20, BRAND, false, false);
            textIn(g, "RENAME", x + w - 56, y, 20, in(mx, my, x + w - 60, y, 40, 20) ? 0xFFFFFFFF : MUTED, false, false);
            textIn(g, "§lX", x + w - 10, y, 20, in(mx, my, x + w - 16, y, 18, 20) ? 0xFFFF6F8A : 0xFFA271DA, false, false);
            hit("preset:" + name, x - 2, y, w + 4, 20, b -> {
                if (b == LEFT) StylePresets.apply(name);
            });
            hit("preset:" + name + ":rename", x + w - 60, y, 40, 20, b -> {
                if (b != LEFT) return;
                renaming = name;
                renamingProfile = false;
                presetText = name;
            });
            hit("preset:" + name + ":delete", x + w - 16, y, 18, 20, b -> {
                if (b == LEFT) StylePresets.delete(name);
            });
            y += 23;
        }
        button(g, "SAVE CURRENT LOOK AS PRESET", x, y, w, 19, mx, my, false);
        hit("preset:save", x, y, w, 19, b -> {
            if (b != LEFT) return;
            renaming = StylePresets.saveCurrent();
            renamingProfile = false;
            presetText = renaming;
        });
        return y + 24 + GROUP_GAP;
    }

    private void endRename(boolean keep) {
        if (renaming != null && keep) {
            if (renamingProfile) {
                Profiles.rename(renaming, presetText.trim());
                profileNames = null;
            } else StylePresets.rename(renaming, presetText);
        }
        renaming = null;
        renamingProfile = false;
    }

    // ---- local profiles ----

    /** The profiles page's list, read when the page opens and after each change (not every frame: it lists a folder). */
    private List<String> profileNames;
    private String profileActive;

    private void refreshProfiles() {
        profileNames = Profiles.list();
        profileActive = Profiles.active();
    }

    private void drawProfiles(GuiGraphics g, int mx, int my) {
        if (profileNames == null) refreshProfiles();
        Layout l = layout;
        g.drawString(font, Txt.seq("§lLOCAL PROFILES"), l.px + 10, l.py + 12, 0xFFFFFFFF, false);
        button(g, "+ NEW", l.px + l.pw - 57, l.py + 6, 48, 19, mx, my, false);
        hit("profile:new", l.px + l.pw - 57, l.py + 6, 48, 19, b -> { if (b == LEFT) { Profiles.create(); refreshProfiles(); } });
        String active = profileActive;
        int y = l.py + 34;
        List<String> names = profileNames;
        for (String name : names) {
            if (y > l.py + l.ph - 24) break;
            boolean on = name.equals(active), hover = in(mx, my, l.px + 6, y, l.pw - 12, 21);
            round(g, l.px + 6, y, l.px + l.pw - 6, y + 21, 2, on ? 0xFF49286E : hover ? 0xFF221D28 : 0xCC1A151F);
            boolean editing = renamingProfile && name.equals(renaming);
            if (editing) {
                boolean ok = Profiles.validName(presetText.trim()) || presetText.trim().equals(name);
                field(g, presetText + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : ""), l.px + 8, y + 2, l.pw - 120, 17, true);
                if (!ok) textIn(g, "A-Z 0-9 - _", l.px + l.pw - 190, y, 21, 0xFFFF6F8A, false, false);
            } else {
                textIn(g, ellipsize(name, l.pw - 100), l.px + 13, y, 21, 0xFFFFFFFF, false, false);
            }
            hit("profile:" + name, l.px + 6, y, l.pw - 12, 21, b -> { if (b == LEFT) { Profiles.switchTo(name); refreshProfiles(); } });
            if (!name.equals(Profiles.DEFAULT)) {
                boolean over = in(mx, my, l.px + l.pw - 70, y, 44, 21);
                textIn(g, "RENAME", l.px + l.pw - 66, y, 21, over ? 0xFFFFFFFF : MUTED, false, false);
                hit("profile:" + name + ":rename", l.px + l.pw - 70, y, 44, 21, b -> {
                    if (b != LEFT) return;
                    renaming = name;
                    renamingProfile = true;
                    presetText = name;
                });
            }
            if (on) textIn(g, "§lACTIVE", l.px + l.pw - 112 - (name.equals(Profiles.DEFAULT) ? -12 : 0), y, 21, ACCENT, false, false);
            else if (!name.equals(Profiles.DEFAULT)) {
                boolean over = in(mx, my, l.px + l.pw - 22, y, 14, 21);
                textIn(g, "§lX", l.px + l.pw - 18, y, 21, over ? 0xFFFF4A4A : 0xFFA271DA, false, false);
                hit("profile:" + name + ":delete", l.px + l.pw - 22, y, 14, 21, b -> { if (b == LEFT) { Profiles.delete(name); refreshProfiles(); } });
            }
            y += 25;
        }
        if (names.size() == 1) g.drawCenteredString(font, Txt.seq("CREATE A LOCAL PROFILE TO SAVE THIS LAYOUT"), width / 2, l.py + 68, MUTED);
    }

    // ---- the colour palette and the hover hint ----

    private static final int PAL_W = 160, PAL_H = 100;

    private void openPalette(Row r, int px, int rowY) {
        Layout l = layout;
        paletteRow = r;
        paletteX = Math.max(l.px + 6, Math.min(px, l.px + l.pw - PAL_W - 6));
        int below = rowY + 22;
        paletteY = below + PAL_H > l.py + l.ph - 2 ? rowY - PAL_H - 2 : below;
    }

    private void drawPalette(GuiGraphics g, int mx, int my) {
        Setting.Color target = (Setting.Color) paletteRow.s;
        round(g, paletteX - 1, paletteY - 1, paletteX + PAL_W + 1, paletteY + PAL_H + 1, 6, 0xFF6C36A9);
        round(g, paletteX, paletteY, paletteX + PAL_W, paletteY + PAL_H, 6, 0xFF0E0B13);
        g.drawString(font, Txt.seq("§lCOLOURS"), paletteX + 6, paletteY + 6, GROUP_TITLE, false);
        int cur = target.get();
        int alpha = (cur >>> 24) == 0 ? 255 : cur >>> 24;
        for (int i = 0; i < PALETTE.length; i++) {
            int cx = paletteX + 6 + (i % 8) * 19, cy = paletteY + 17 + (i / 8) * 19;
            if (in(mx, my, cx, cy, 16, 16)) round(g, cx - 1, cy - 1, cx + 17, cy + 17, 3, 0xFFFFFFFF);
            round(g, cx, cy, cx + 16, cy + 16, 3, PALETTE[i]);
            int c = PALETTE[i];
            hit("palette:" + i, cx, cy, 16, 16, b -> {
                target.set((alpha << 24) | (c & 0xFFFFFF));
                paletteRow.changed();
            });
        }
        int ay = paletteY + 17 + 3 * 19 + 4;
        textIn(g, "OPACITY", paletteX + 6, ay, 14, LABEL, false, false);
        int sx = paletteX + 56, sw = PAL_W - 64;
        slider(g, sx, ay + 6, sw, (cur >>> 24) / 255f, in(mx, my, sx, ay, sw, 16));
        hit("palette:opacity", sx - 4, ay, sw + 8, 18, b -> {
            paletteAlphaDrag = true;
            paletteAlpha(lastMouseX);
        });
    }

    private void paletteAlpha(double mx) {
        Setting.Color target = (Setting.Color) paletteRow.s;
        int sx = paletteX + 56, sw = PAL_W - 64;
        int a = (int) Math.max(0, Math.min(255, Math.round((mx - sx) / sw * 255)));
        target.set((a << 24) | (target.get() & 0xFFFFFF));
        paletteRow.changed();
    }

    private void drawHint(GuiGraphics g, String text, int mx, int my) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = cur.length() == 0 ? word : cur + " " + word;
            if (font.width(Txt.seq(next)) > 190 && cur.length() > 0) {
                lines.add(cur.toString());
                cur = new StringBuilder(word);
            } else cur = new StringBuilder(next);
        }
        if (cur.length() > 0) lines.add(cur.toString());
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(Txt.seq(l)));
        int h = lines.size() * 11 + 8;
        int x = Math.min(mx + 12, width - w - 14), y = Math.min(my + 14, height - h - 4);
        round(g, x - 1, y - 1, x + w + 11, y + h + 1, 4, 0xFF6C36A9);
        round(g, x, y, x + w + 10, y + h, 4, 0xFF0E0B13);
        // rows 11 apart: the capitals of the first and last row sit 6 units from the top and bottom of the h = 11n + 8 box
        for (int i = 0; i < lines.size(); i++) g.drawString(font, Txt.seq(lines.get(i)), x + 5, y + 6 + i * 11, 0xFFE9E3F2, false);
    }

    // ---- input ----

    private double lastMouseX;

    /** Luka Online's friends screen, when that part of luka is in this build (found by name: the core does not need it). */
    private static final java.lang.reflect.Constructor<?> FRIENDS = friendsScreen();

    private static java.lang.reflect.Constructor<?> friendsScreen() {
        try {
            return Class.forName("dev.luka.module.online.FriendsScreen").getConstructor(Screen.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Luka Online's cape screen (V2), found by name like the friends screen. */
    private static final java.lang.reflect.Constructor<?> CAPES = capesScreen();

    private static java.lang.reflect.Constructor<?> capesScreen() {
        try {
            return Class.forName("dev.luka.module.online.CosmeticsScreen").getConstructor(Screen.class);
        } catch (Throwable t) {
            return null;
        }
    }

    private void openCapes() {
        try {
            Config.save();
            minecraft.setScreen((Screen) CAPES.newInstance(this));
        } catch (Throwable t) {
            Luka.report("capes screen", t);
        }
    }

    private void openFriends() {
        try {
            Config.save();
            minecraft.setScreen((Screen) FRIENDS.newInstance(this));
        } catch (Throwable t) {
            Luka.report("friends screen", t);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        double mx = e.x(), my = e.y();
        lastMouseX = mx;
        int b = e.button();
        if (binding != null) {
            binding.set(-b);
            binding = null;
            return true;
        }
        typing = null;
        endRename(true);
        if (paletteRow != null && !in(mx, my, paletteX, paletteY, PAL_W, PAL_H)) {
            paletteRow = null;
            return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!in(mx, my, h.x, h.y, h.w, h.h) || mx < h.cx1 || mx >= h.cx2 || my < h.cy1 || my >= h.cy2) continue;
            if (paletteRow != null && !h.label.startsWith("palette:")) continue;
            h.action.accept(b);
            return true;
        }
        if (view == View.HUB && b == LEFT) {
            HudModule box = boxAt(mx, my);
            if (box != null && !overHubControls(mx, my)) {
                boxDrag = box;
                boxOffX = mx - box.left(width);
                boxOffY = my - box.top(height);
                return true;
            }
        }
        return super.mouseClicked(e, doubleClick);
    }

    private void slide(double mx) {
        float f = (float) Math.max(0, Math.min(1, (mx - dragX) / Math.max(1, dragW)));
        dragging.set(dragging.min() + f * (dragging.max() - dragging.min()));
        if (draggingRow != null) draggingRow.changed();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        lastMouseX = e.x();
        if (dragging != null) {
            slide(e.x());
            return true;
        }
        if (paletteAlphaDrag && paletteRow != null) {
            paletteAlpha(e.x());
            return true;
        }
        if (boxDrag != null) {
            double nx = Math.max(0, Math.min(width - boxDrag.width(), e.x() - boxOffX));
            double ny = Math.max(0, Math.min(height - boxDrag.height(), e.y() - boxOffY));
            boxDrag.placeAt(nx, ny, width, height);
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragging = null;
        draggingRow = null;
        paletteAlphaDrag = false;
        if (boxDrag != null) {
            boxDrag = null;
            Config.save();
        }
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (view == View.HUB) {
            HudModule box = overHubControls(mx, my) ? null : boxAt(mx, my);
            if (box != null && sy != 0) {
                box.scale.set(Math.max(0.5f, Math.min(3f, box.scale.get() + (sy > 0 ? 0.05f : -0.05f))));
                return true;
            }
            return false;
        }
        if (paletteRow != null) return true;
        scrollTarget = (float) Math.max(0, Math.min(scrollMax, scrollTarget - sy * 20));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (binding != null) {
            binding.set(e.isEscape() ? 0 : e.key());
            binding = null;
            return true;
        }
        if (renaming != null) {
            if (e.isEscape() || e.key() == InputConstants.KEY_RETURN) endRename(!e.isEscape());
            else if (e.key() == InputConstants.KEY_BACKSPACE && !presetText.isEmpty()) presetText = presetText.substring(0, presetText.length() - 1);
            return true;
        }
        if (typing != null) {
            if (e.isEscape() || e.key() == InputConstants.KEY_RETURN) typing = null;
            else if (e.key() == InputConstants.KEY_BACKSPACE && !typing.get().isEmpty()) typing.set(typing.get().substring(0, typing.get().length() - 1));
            return true;
        }
        if (e.key() == Luka.MENU_KEY) {
            close();
            return true;
        }
        if (view == View.CARDS && e.key() == InputConstants.KEY_BACKSPACE && !search.isEmpty()) {
            setSearch(search.substring(0, search.length() - 1));
            return true;
        }
        return super.keyPressed(e);
    }

    private void setSearch(String s) {
        search = s;
        scroll = scrollTarget = 0;
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        String c = e.codepointAsString();
        if (renaming != null) {
            if (e.isAllowedChatCharacter() && presetText.length() < 32) presetText += c;
            return true;
        }
        if (typing != null) {
            if (e.isAllowedChatCharacter()) typing.set(typing.get() + c);
            return true;
        }
        // a space counts once something is typed ("toggle sprint"); a first space does not open the cards
        if (binding == null && e.isAllowedChatCharacter() && (!c.isBlank() || (view == View.CARDS && !search.isEmpty()))
                && (view == View.CARDS || view == View.HUB)) {
            // typing anywhere searches the cards (from the hub too)
            if (view == View.HUB) show(View.CARDS);
            setSearch(search + c);
            return true;
        }
        return super.charTyped(e);
    }

    private void goBack() {
        View to = back;
        if (to == null) { // opened for this page alone (the HUD editor's right click)
            close();
            return;
        }
        open = null;
        paletteRow = null;
        binding = null;
        typing = null;
        view = to;
        scroll = scrollTarget = 0;
        rowsKey = null;
    }

    /**
     * Escape, as in 1.8.9: a palette closes, a module page goes back to where it was opened from, profiles go back to the
     * cards, the cards go back to the hub (in a world); otherwise (the hub, the settings cog) the menu closes.
     */
    @Override
    public void onClose() {
        if (paletteRow != null) {
            paletteRow = null;
            return;
        }
        if (view == View.SETTINGS) {
            goBack();
            return;
        }
        if (view == View.PROFILES) {
            show(View.CARDS);
            return;
        }
        if (view == View.CARDS && minecraft.level != null) {
            setSearch("");
            show(View.HUB);
            return;
        }
        close();
    }

    private void close() {
        Config.save();
        minecraft.setScreen(parent);
    }

    /** Any other way out (a server kick replacing this screen, the game shutting down with it open) saves too. */
    @Override
    public void removed() {
        if (view == View.HUB && minecraft.level != null) hubHelpSeen = true;
        Luka.textInput(this, false);
        Config.save();
        super.removed();
    }

    public Module openModule() { return open; }

    public String view() { return view.name(); }

    /** The hover hint on screen right now ("" while none, or while it still waits out {@link #HINT_DELAY_MS}). */
    public String hintNow() { return hintShown; }

    /** Shows a module's OPTIONS page; Back returns to the cards. */
    public void openSettings(Module m) { openSettingsFrom(m, View.CARDS); }

    private void openSettingsFrom(Module m, View from) {
        if (m == null) return;
        Config.save();
        back = from;
        open = m;
        if (view == View.HUB && started) hubHelpSeen = true; // left the hub once: its help plate waits behind "?" from now on
        view = View.SETTINGS;
        openGroups.clear();
        highlightName = null;
        paletteRow = null;
        scroll = scrollTarget = 0;
        rowsKey = null;
    }

    // ---- layout: 1.8.9's ModulesLayout ----

    static final class Layout {
        final int w, h, px, py, pw, ph, toolbarY, columns, cardW, cardH, pitchX, pitchY, strip;
        final boolean compact;
        private static final int INSET = 4, GAP = 4;
        /** A card: preview (28), name, one row of buttons; three rows of four fit at GUI scale Large on 1080p. */
        static final int CARD_HEIGHT = 70;

        private Layout(int w, int h, int px, int py, int pw, int ph, int toolbarY, int columns, int cardW, int cardH, boolean compact) {
            this.w = w; this.h = h; this.px = px; this.py = py; this.pw = pw; this.ph = ph; this.toolbarY = toolbarY;
            this.columns = columns; this.cardW = cardW; this.cardH = cardH; this.pitchX = cardW + GAP; this.pitchY = cardH + GAP;
            this.compact = compact;
            this.strip = compact ? 27 : 49;
        }

        static Layout fit(int width, int height) {
            int outside = width < 240 ? 4 : 6;
            // 400 wide holds four card columns (UI review 2026-12-03, as 1.8.9: only 6 cards fitted at GUI scale Large)
            int panelWidth = Math.min(400, Math.max(180, width - outside * 2));
            boolean compact = height < 300;
            int top = height < 150 ? 5 : compact ? 34 : 42;
            int panelH = Math.max(64, Math.min(400, height - outside - top - 33));
            int toolbar = height < 150 ? 5 : Math.max(top, (height - 33 - panelH) / 2);
            int panelY = height < 150 ? 31 : toolbar + 33;
            int bottom = Math.max(panelY + 70, height < 150 ? height - outside : panelY + panelH);
            if (bottom > height - outside) bottom = height - outside;
            int panelHeight = Math.max(64, bottom - panelY);
            if (panelY + panelHeight > height - outside) panelY = Math.max(31, height - outside - panelHeight);
            int columns = panelWidth >= 364 ? 4 : panelWidth >= 276 ? 3 : panelWidth >= 184 ? 2 : 1;
            int cardWidth = (panelWidth - INSET * 2 - GAP * (columns - 1)) / columns;
            int cardHeight = CARD_HEIGHT;
            return new Layout(width, height, (width - panelWidth) / 2, panelY, panelWidth, panelHeight, toolbar, columns, cardWidth, cardHeight, compact);
        }

        int cardX(int i) { return px + INSET + (i % columns) * pitchX; }

        int contentHeight(int count) { return INSET + ((count + columns - 1) / columns) * pitchY; }
    }
}
