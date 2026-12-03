package dev.luka.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.serialization.JsonOps;
import dev.luka.Luka;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The font of luka's menus and HUD (luka V2, as on 1.8.9, 2026-12-03): luka's own (Roboto) or Minecraft's. Asked once on the
 * title screen ({@link FontChoiceScreen}), changed later in the menu's Settings > Style > Font. {@link Txt} builds all of
 * luka's text with {@link #style()}, so this is the one place that decides; vanilla screens never see it.
 *
 * <p>The font is {@code assets/luka/font/ui*.json} (a {@code ttf} provider, then {@code minecraft:default} for anything
 * Roboto lacks). Without Fabric API a mod's assets are not game resources, so {@link #install} (FontManagerMixin, after
 * every font reload) builds those definitions from luka's jar itself; with Fabric API the game has already loaded them.
 * There is one definition per oversample (2, 3, 4) so the glyphs match the GUI scale's pixels (the font texture is sampled
 * nearest). If the TTF cannot be loaded the font is simply not there and luka's text stays in Minecraft's font.
 */
public final class UiFont {
    private UiFont() { }

    /** 0 luka's own (Roboto), 1 Minecraft's; -1 = not chosen yet (Minecraft's is used, the title screen asks once). Saved in luka.json. */
    public static volatile int choice = -1;

    private static final Identifier UI = Identifier.fromNamespaceAndPath("luka", "ui");
    private static final Identifier UI_2 = Identifier.fromNamespaceAndPath("luka", "ui_2");
    private static final Identifier UI_3 = Identifier.fromNamespaceAndPath("luka", "ui_3");
    // Roboto Bold for luka's bold text (2026-12-03, owner: the font picker's headings looked jagged): Minecraft fakes bold by
    // drawing each glyph twice one pixel apart, which suits its pixel font but doubles a smooth TTF; Txt.seq swaps it
    private static final Identifier UI_B = Identifier.fromNamespaceAndPath("luka", "ui_b");
    private static final Identifier UI_B_2 = Identifier.fromNamespaceAndPath("luka", "ui_b_2");
    private static final Identifier UI_B_3 = Identifier.fromNamespaceAndPath("luka", "ui_b_3");
    private static final Identifier[] ALL = {UI_2, UI_3, UI, UI_B_2, UI_B_3, UI_B};
    private static final Style STYLE_UI = Style.EMPTY.withFont(new FontDescription.Resource(UI));
    private static final Style STYLE_UI_2 = Style.EMPTY.withFont(new FontDescription.Resource(UI_2));
    private static final Style STYLE_UI_3 = Style.EMPTY.withFont(new FontDescription.Resource(UI_3));

    /** The luka font definitions the game has right now (set after every font reload; empty until the first one). */
    private static volatile Set<Identifier> loaded = Set.of();

    /** The base style of luka's text: luka's font when it is chosen and loaded, otherwise {@link Style#EMPTY} (Minecraft's). */
    public static Style style() { return choice == 0 ? lukaStyle() : Style.EMPTY; }

    /** luka's font whatever is chosen (the font picker's sample), or {@link Style#EMPTY} when it did not load. */
    public static Style lukaStyle() {
        Set<Identifier> have = loaded;
        if (have.isEmpty()) return Style.EMPTY;
        int scale;
        try {
            scale = Minecraft.getInstance().getWindow().getGuiScale();
        } catch (Throwable early) {
            scale = 2;
        }
        // the definition whose oversample matches the GUI scale, else the nearest one that loaded
        if (scale <= 2 && have.contains(UI_2)) return STYLE_UI_2;
        if (scale == 3 && have.contains(UI_3)) return STYLE_UI_3;
        if (have.contains(UI)) return STYLE_UI;
        if (have.contains(UI_3)) return STYLE_UI_3;
        return STYLE_UI_2;
    }

    private static final FontDescription.Resource F_UI = new FontDescription.Resource(UI), F_UI_2 = new FontDescription.Resource(UI_2),
            F_UI_3 = new FontDescription.Resource(UI_3);
    private static final Style STYLE_B = Style.EMPTY.withFont(new FontDescription.Resource(UI_B));
    private static final Style STYLE_B_2 = Style.EMPTY.withFont(new FontDescription.Resource(UI_B_2));
    private static final Style STYLE_B_3 = Style.EMPTY.withFont(new FontDescription.Resource(UI_B_3));

    /**
     * A character's style as luka draws it: bold text in luka's font gets the matching Roboto Bold face (not bold any more,
     * so Minecraft does not draw it twice); everything else, and bold when the bold face did not load, stays as it is.
     */
    static Style realBold(Style s) {
        if (!s.isBold()) return s;
        FontDescription f = s.getFont();
        Identifier bold = F_UI_2.equals(f) ? UI_B_2 : F_UI_3.equals(f) ? UI_B_3 : F_UI.equals(f) ? UI_B : null;
        if (bold == null || !loaded.contains(bold)) return s;
        Style face = bold == UI_B_2 ? STYLE_B_2 : bold == UI_B_3 ? STYLE_B_3 : STYLE_B;
        return s.withBold(false).withFont(face.getFont());
    }

    /** Saves a choice (the picker, the menu's Font row) and makes luka's text use it from the next frame. */
    public static void choose(int which) {
        choice = which == 0 ? 0 : 1;
        Txt.styleChanged();
    }

    // ---- loading (FontManagerMixin, render thread, inside FontManager.apply) ----

    /** Files of luka's jar as a resource manager: all a {@code ttf} provider asks for is {@code open(luka:font/<file>)}. */
    private static final ResourceManager JAR = new ResourceManager() {
        @Override
        public Optional<Resource> getResource(Identifier id) {
            if (Luka.class.getResource(path(id)) == null) return Optional.empty();
            return Optional.of(new Resource((PackResources) null, () -> open(id)));
        }

        @Override
        public InputStream open(Identifier id) throws IOException {
            InputStream in = Luka.class.getResourceAsStream(path(id));
            if (in == null) throw new FileNotFoundException(id.toString());
            return in;
        }

        @Override public Set<String> getNamespaces() { return Set.of("luka"); }
        @Override public List<Resource> getResourceStack(Identifier id) { return getResource(id).map(List::of).orElse(List.of()); }
        @Override public Map<Identifier, Resource> listResources(String dir, java.util.function.Predicate<Identifier> filter) { return Map.of(); }
        @Override public Map<Identifier, List<Resource>> listResourceStacks(String dir, java.util.function.Predicate<Identifier> filter) { return Map.of(); }
        @Override public java.util.stream.Stream<PackResources> listPacks() { return java.util.stream.Stream.empty(); }

        private String path(Identifier id) { return "/assets/" + id.getNamespace() + "/" + id.getPath(); }
    };

    /**
     * Adds luka's font definitions to the game's freshly loaded fonts. {@code create} is FontManager's own createFontSet (with
     * the current font options), {@code providersOf} gives a loaded font's providers (a {@code reference}), and every provider
     * opened here goes into {@code toClose} so the next reload closes it with the game's own.
     */
    public static void install(Map<Identifier, FontSet> fontSets, List<GlyphProvider> toClose,
                               BiFunction<Identifier, List<GlyphProvider.Conditional>, FontSet> create,
                               Function<FontSet, List<GlyphProvider.Conditional>> providersOf) {
        Set<Identifier> ok = new HashSet<>();
        for (Identifier id : ALL) {
            if (fontSets.containsKey(id)) { // Fabric API (or a resource pack) put luka's assets in the game's resources
                ok.add(id);
                continue;
            }
            List<GlyphProvider> opened = new ArrayList<>();
            try {
                List<GlyphProvider.Conditional> providers = new ArrayList<>();
                boolean ttf = false;
                for (GlyphProviderDefinition.Conditional c : read(id)) {
                    var unpacked = c.definition().unpack();
                    Optional<GlyphProviderDefinition.Loader> loader = unpacked.left();
                    if (loader.isPresent()) {
                        GlyphProvider p = loader.get().load(JAR);
                        opened.add(p);
                        providers.add(new GlyphProvider.Conditional(p, c.filter()));
                        ttf = true;
                    } else {
                        GlyphProviderDefinition.Reference ref = unpacked.right().orElseThrow();
                        FontSet set = fontSets.get(ref.id());
                        if (set == null) continue; // as vanilla would reject it; the TTF alone still works
                        for (GlyphProvider.Conditional p : providersOf.apply(set)) providers.add(new GlyphProvider.Conditional(p.provider(), c.filter().merge(p.filter())));
                    }
                }
                if (!ttf) throw new IOException("no glyph provider loaded");
                fontSets.put(id, create.apply(id, providers));
                toClose.addAll(opened);
                ok.add(id);
            } catch (Throwable t) {
                for (GlyphProvider p : opened) {
                    try {
                        p.close();
                    } catch (Throwable ignored) {
                        // already broken
                    }
                }
                Luka.LOG.warn("luka: font " + id + " could not be loaded, luka's text stays in Minecraft's font: " + t);
            }
        }
        loaded = Set.copyOf(ok);
    }

    private static List<GlyphProviderDefinition.Conditional> read(Identifier id) throws IOException {
        String path = "/assets/" + id.getNamespace() + "/font/" + id.getPath() + ".json";
        try (InputStream in = Luka.class.getResourceAsStream(path)) {
            if (in == null) throw new FileNotFoundException(path);
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray array = root.getAsJsonArray("providers");
            List<GlyphProviderDefinition.Conditional> out = new ArrayList<>();
            for (JsonElement e : array) {
                out.add(GlyphProviderDefinition.Conditional.CODEC.parse(JsonOps.INSTANCE, e).getOrThrow(IOException::new));
            }
            return out;
        }
    }
}
