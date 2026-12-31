package dev.cbui.font;

import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

public final class Fonts {
    private static final ResourceLocation REGULAR_FILE = new ResourceLocation("cbui", "font/Roboto-Regular.ttf");
    private static final LukaFontRenderer REGULAR = new LukaFontRenderer(REGULAR_FILE, 9);
    private static final LukaFontRenderer BOLD = new LukaFontRenderer(new ResourceLocation("cbui", "font/Roboto-Bold.ttf"), 10);
    private static final Map<Float, LukaFontRenderer> SIZED = new HashMap<>();
    private static final ResourceLocation BOLD_FILE = new ResourceLocation("cbui", "font/Roboto-Bold.ttf");
    private static final Map<Float, LukaFontRenderer> SIZED_BOLD = new HashMap<>();

    public static LukaFontRenderer regular() { return REGULAR; }
    public static LukaFontRenderer bold() { return BOLD; }

    /** The regular face at another size (cached: each size builds its own glyph atlas once). */
    public static synchronized LukaFontRenderer regular(float size) {
        LukaFontRenderer font = SIZED.get(size);
        if (font == null) {
            font = new LukaFontRenderer(REGULAR_FILE, size);
            SIZED.put(size, font);
        }
        return font;
    }

    /** The bold face at another size (cached: each size builds its own glyph atlas once). */
    public static synchronized LukaFontRenderer bold(float size) {
        LukaFontRenderer font = SIZED_BOLD.get(size);
        if (font == null) {
            font = new LukaFontRenderer(BOLD_FILE, size);
            SIZED_BOLD.put(size, font);
        }
        return font;
    }

    private static final String[] MENU_FILES = {"BeVietnamPro-Regular", "BeVietnamPro-Medium", "BeVietnamPro-SemiBold"};
    private static final LukaFontRenderer SCREEN = new LukaFontRenderer(new ResourceLocation("cbui", "font/BeVietnamPro-Medium.ttf"), 8.5f);
    private static final LukaFontRenderer SCREEN_BOLD = new LukaFontRenderer(new ResourceLocation("cbui", "font/BeVietnamPro-SemiBold.ttf"), 9.5f);

    /** The small text of every screen in the menus' typeface, on the line where {@link #regular()} stands. HUD boxes keep that one. */
    public static LukaFontRenderer screen() { return SCREEN; }
    public static LukaFontRenderer screenBold() { return SCREEN_BOLD; }

    private static final Map<Float, LukaFontRenderer> MENU = new java.util.LinkedHashMap<>(32, .75f, true);
    private static final int MENU_KEPT = 40;

    /** The menus' typeface: weight 0 regular, 1 medium, 2 semibold. The sizes used last are kept. */
    public static synchronized LukaFontRenderer menu(int weight, float size) {
        Float key = size + weight * 1000;
        LukaFontRenderer font = MENU.get(key);
        if (font == null) {
            if (MENU.size() >= MENU_KEPT) {
                java.util.Iterator<LukaFontRenderer> oldest = MENU.values().iterator();
                oldest.next().close();
                oldest.remove();
            }
            font = new LukaFontRenderer(new ResourceLocation("cbui", "font/" + MENU_FILES[weight] + ".ttf"), size);
            MENU.put(key, font);
        }
        return font;
    }

    private Fonts() { }
}
