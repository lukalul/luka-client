package dev.fastpacks.gui;

import dev.cbui.gui.onyx.Onyx;
import dev.fastpacks.FastPacks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Boxes with round corners and thin edges for the pack screen, in the colours of luka's menus and in the game's own
 * coordinates. Without luka's menus every box is a plain rectangle.
 */
final class Finish {
    /** Corners of large boxes, and of buttons, rows and other small parts. */
    static final int LARGE = 0, SMALL = 1;
    private static Boolean there;

    static void segment(final FastPacksLayout.Rect r, final boolean active, final boolean over, final boolean pressed) {
        final int fill=pressed?0xff583197:active?0xff8551d6:over?0xff393544:0xe617161d;
        if(!draw((th,u)->box(th,u,r.left,r.top,r.right,r.bottom,th.rs,active?(pressed?Onyx.mix(th.primary,0xff000000,.25f):over?Onyx.mix(th.primary,0xffffffff,.14f):th.primary):fill,Onyx.alpha(ink(th),over?0x88:0x30))))
            Gui.drawRect(r.left,r.top,r.right,r.bottom,fill);
    }

    private Finish() { }

    static boolean there() {
        if (there == null) try {
            Class<?> look = Class.forName("dev.cbui.gui.onyx.Onyx", false, Finish.class.getClassLoader());
            look.getMethod("unitsPerGui");
            look.getMethod("imageRound", ResourceLocation.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class);
            there = Boolean.TRUE.equals(look.getMethod("on").invoke(null));
        } catch (Throwable without) {
            there = false;
        }
        return there;
    }

    /** What runs between the look's begin and end; a failure ends the finish, not the screen. */
    private interface Part {
        void draw(Onyx.Theme th, float unit);
    }

    private static boolean draw(Part part) {
        if (!there()) return false;
        try {
            Onyx.begin();
            part.draw(Onyx.theme(), Onyx.unitsPerGui());
            Onyx.end();
            return true;
        } catch (Throwable error) {
            Onyx.recover();
            there = false;
            FastPacks.reportOnce("finish of the pack screen", error);
            return false;
        }
    }

    /** What the names stand on: dark in every theme, as they are white. */
    private static int ground(Onyx.Theme th) {
        return th.light ? 0xFF0D0D10 : th.panel | 0xFF000000;
    }

    private static int ink(Onyx.Theme th) {
        return th.light ? 0xFFEFEEF4 : th.text;
    }

    /** A list's ground, nearly solid. */
    static void list(final FastPacksLayout.Rect r, int plain) {
        if (!draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                box(th, u, r.left, r.top, r.right, r.bottom, th.r, Onyx.alpha(ground(th), 0xE6), Onyx.alpha(ink(th), 0x24));
            }
        })) Gui.drawRect(r.left, r.top, r.right, r.bottom, plain);
    }

    /** A row of a list. */
    static void row(final int x0, final int y0, final int x1, final int y1, final boolean chosen, final boolean hover) {
        if (!draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                box(th, u, x0, y0, x1, y1, th.rs, chosen ? Onyx.alpha(th.accent, 0x38) : Onyx.alpha(ink(th), hover ? 0x20 : 0x12), chosen ? Onyx.alpha(th.accent, 0x90) : 0);
            }
        })) Gui.drawRect(x0, y0, x1, y1, chosen ? 0x88557799 : 0x33222222);
    }

    /** A small button with a drawn sign; false: not drawn, the caller draws its plain one. */
    static boolean plate(final int x0, final int y0, final int x1, final int y1, final boolean over, final int accent) {
        return draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                int lit = accent == 0 ? th.accent : accent;
                box(th, u, x0, y0, x1, y1, th.rs * 0.8f, over ? Onyx.mix(ground(th), lit, 0.28f) : Onyx.mix(ground(th), ink(th), 0.1f), over ? lit : Onyx.alpha(ink(th), 0x1C));
            }
        });
    }

    /** The box of the search text. */
    static boolean field(final FastPacksLayout.Rect r, final boolean focused) {
        return draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                box(th, u, r.left, r.top, r.right, r.bottom, th.rs, ground(th), focused ? th.accent : Onyx.alpha(ink(th), 0x24));
            }
        });
    }

    /** The box of a line to type in, drawn under a text made with the places of {@link #inside}. */
    static void field(FastPacksLayout.Rect r, net.minecraft.client.gui.GuiTextField text) {
        text.setEnableBackgroundDrawing(!there());
        field(r, text.isFocused());
        text.drawTextBox();
    }

    /** Where the letters of a line to type in go within its box. */
    static FastPacksLayout.Rect inside(FastPacksLayout.Rect r) {
        return there() ? new FastPacksLayout.Rect(r.left + 7, r.top + (r.height() - 8) / 2, r.right - 7, r.top + (r.height() - 8) / 2 + 10) : r;
    }

    /** A text cut with "..." where it would be wider than {@code width}. */
    static String fit(net.minecraft.client.gui.FontRenderer font, String text, int width) {
        return font.getStringWidth(text) <= width ? text : font.trimStringToWidth(text, width - font.getStringWidth("...")) + "...";
    }

    /** A small floating label. */
    static boolean label(final int x0, final int y0, final int x1, final int y1) {
        return draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                box(th, u, x0, y0, x1, y1, th.rs * 0.8f, Onyx.mix(ground(th), ink(th), 0.05f), Onyx.alpha(ink(th), 0x30));
            }
        });
    }

    /** A scroll bar's handle; its track stays empty. */
    static boolean handle(final int x0, final int y0, final int x1, final int y1, final boolean live) {
        return draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                Onyx.round(x0 * u, y0 * u, (x1 - x0) * u, (y1 - y0) * u, (x1 - x0) * u / 2, live ? th.accent : th.off);
            }
        });
    }

    /** A pack's picture. */
    static boolean picture(final ResourceLocation picture, final int x, final int y, final int size) {
        return draw(new Part() {
            @Override public void draw(Onyx.Theme th, float u) {
                Onyx.imageRound(picture, x * u, y * u, size * u, size * u, 0, 0, 1, 1, Math.min(th.rs, size * u / 5));
            }
        });
    }

    private static void box(Onyx.Theme th, float u, int x0, int y0, int x1, int y1, float r, int fill, int edge) {
        float x = x0 * u, y = y0 * u, w = (x1 - x0) * u, h = (y1 - y0) * u;
        if (w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        Onyx.round(x, y, w, h, r, fill);
        if (edge != 0) Onyx.outline(x, y, w, h, r, 1, edge);
    }

    /** Large pictures drawn small are made smooth. */
    static void smooth(Minecraft mc, ResourceLocation picture) {
        mc.getTextureManager().bindTexture(picture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
    }

    /** One of the buttons below the lists. */
    static final class Button extends GuiButton {
        private final boolean main;

        Button(int id, FastPacksLayout.Rect r, String text, boolean main) {
            super(id, r.left, r.top, r.width(), r.height(), text);
            this.main = main;
        }

        @Override public void drawButton(Minecraft mc, int mx, int my) {
            if (!visible) return;
            final int x0 = xPosition, y0 = yPosition, x1 = x0 + width, y1 = y0 + height;
            final boolean over = enabled && mx >= x0 && my >= y0 && mx < x1 && my < y1;
            final int[] colour = {0xFFFFFF};
            if (!Finish.draw(new Part() {
                @Override public void draw(Onyx.Theme th, float u) {
                    colour[0] = main ? th.primaryText : th.text;
                    if (main) box(th, u, x0, y0, x1, y1, th.rs, over ? Onyx.mix(th.primary, 0xFFFFFFFF, 0.14f) : th.primary, 0);
                    else box(th, u, x0, y0, x1, y1, th.rs, Onyx.mix(th.panel | 0xFF000000, th.text, over ? 0.16f : 0.08f), Onyx.alpha(th.text, 0x24));
                }
            })) {
                super.drawButton(mc, mx, my);
                return;
            }
            String text = mc.fontRendererObj.trimStringToWidth(displayString, width - 4);
            // dark letters on a light button would be blurred by a shadow
            mc.fontRendererObj.drawString(text, x0 + (width - mc.fontRendererObj.getStringWidth(text)) / 2, y0 + (height - 8) / 2, colour[0] & 0xFFFFFF);
        }
    }
}
