package dev.luka.gui;

import dev.luka.Luka;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * luka's title screen, as on 1.8.9: luka's own panorama drifting slowly behind a blur, the luka logo with its ring swinging
 * back and forth, SINGLEPLAYER / MULTIPLAYER under it, a bar of text buttons along the top, a quit icon at the top right and
 * the footer. A {@link TitleScreen}, so code that looks for the title screen still finds it; nothing of the vanilla one runs.
 */
public final class LukaTitleScreen extends TitleScreen {
    private static final int PURPLE = 0xFF8942DA, LIGHT = 0xFFD9C2FF;
    private static final int RADIUS = 27;

    private final List<Button> main = new ArrayList<>();
    private final List<Button> top = new ArrayList<>();
    private final long opened = System.currentTimeMillis();

    @Override
    protected void init() {
        main.clear();
        top.clear();
        main.add(new Button("SINGLEPLAYER", () -> minecraft.setScreen(new SelectWorldScreen(this))));
        main.add(new Button("MULTIPLAYER", () -> minecraft.setScreen(new JoinMultiplayerScreen(this))));
        top.add(new Button("OPTIONS", () -> minecraft.setScreen(new OptionsScreen(this, minecraft.options))));
        top.add(new Button("MODULES", () -> minecraft.setScreen(new LukaMenu(this))));
        // as on 1.8.9: FRIENDS when Luka Online is in this build (found by name: the core does not need it)
        try {
            java.lang.reflect.Constructor<?> friends = Class.forName("dev.luka.module.online.FriendsScreen").getConstructor(net.minecraft.client.gui.screens.Screen.class);
            top.add(new Button("FRIENDS", () -> {
                try {
                    minecraft.setScreen((net.minecraft.client.gui.screens.Screen) friends.newInstance(this));
                } catch (Throwable t) {
                    dev.luka.Luka.report("friends screen", t);
                }
            }));
        } catch (Throwable notInThisBuild) {
            // no Luka Online
        }
        // as on 1.8.9: REPLAYS when SubFrame (luka's replay mod) is installed (found by name)
        try {
            java.lang.reflect.Constructor<?> replays = Class.forName("dev.subframe.ReplayManagerScreen").getConstructor(net.minecraft.client.gui.screens.Screen.class);
            top.add(new Button("REPLAYS", () -> {
                try {
                    minecraft.setScreen((net.minecraft.client.gui.screens.Screen) replays.newInstance(this));
                } catch (Throwable t) {
                    dev.luka.Luka.report("replays screen", t);
                }
            }));
        } catch (Throwable notInstalled) {
            // no SubFrame
        }
        int bx = width / 2 - 55;
        main.get(0).set(bx, height / 2 + 5, 110, 14);
        main.get(1).set(bx, height / 2 + 24, 110, 14);
        int x = 78;
        for (Button b : top) {
            int w = font.width(Txt.seq(b.label)) + 12;
            b.set(x, 6, w, 20);
            x += w + 2;
        }
    }

    // vanilla parts this screen never sets up
    @Override public void tick() { }
    @Override public void added() { }
    @Override public void removed() { }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) { }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        // luka V2, as on 1.8.9: the font is asked for once, before the first title screen is shown
        if (UiFont.choice < 0) {
            minecraft.setScreen(new FontChoiceScreen(this));
            return;
        }
        long now = System.currentTimeMillis();
        drawPanorama(g, now);
        g.nextStratum();
        g.blurBeforeThisStratum();
        g.fillGradient(0, 0, width, height, 0x2FFFFFFF, 0x1FFFFFFF);
        g.fillGradient(0, 0, width, Math.min(160, height / 2), 0xCF000000, 0x00000000);
        // top bar
        Tex.draw(g, "logo_mark.png", 8, 6, 20, 20);
        g.pose().pushMatrix();
        g.pose().translate(34, 9);
        g.pose().scale(1.5f, 1.5f);
        g.drawString(font, Txt.seq("luka"), 0, 0, LIGHT, true);
        g.pose().popMatrix();
        for (Button b : top) b.drawText(g, mx, my, now);
        boolean overQuit = mx >= width - 30 && mx < width - 7 && my >= 7 && my < 24;
        Tex.draw(g, "icons/delete-64.png", width - 26, 9, 14, 14);
        if (overQuit) g.fill(width - 30, 25, width - 7, 26, PURPLE);
        // logo and the two main buttons
        Button single = main.get(0), multi = main.get(1);
        g.fill(single.x - 20, height / 2 - 80, single.x + single.w + 20, multi.y + multi.h + 14, 0x2F000000);
        drawLogo(g, now);
        for (Button b : main) b.drawGradient(g, mx, my, now);
        // footer
        g.drawString(font, Txt.seq("luka " + Luka.VERSION + " for 1.21.11"), 5, height - 12, 0xB0FFFFFF, true);
        // 1.8.9's line; a narrow window gets the short one so it does not run into the version on the left
        String version = "luka " + Luka.VERSION + " for 1.21.11";
        String legal = "luka is an independent client and is not affiliated with Mojang or Microsoft. Minecraft is a trademark of Mojang AB.";
        if (font.width(Txt.seq(legal)) + font.width(Txt.seq(version)) + 20 > width) legal = "Not affiliated with Mojang or Microsoft.";
        g.drawString(font, Txt.seq(legal), width - font.width(Txt.seq(legal)) - 5, height - 12, 0xB0FFFFFF, true);
        long since = now - opened;
        if (since < 400) g.fill(0, 0, width, height, ((int) (255 * (1f - since / 400f))) << 24);
    }

    /** luka's four side pictures drifting sideways; under the blur this reads like the turning 1.8.9 panorama. */
    private void drawPanorama(GuiGraphics g, long now) {
        int face = Math.max(height, width / 2);
        int total = face * 4;
        int offset = (int) ((now / 60L) % total);
        for (int x = -offset, i = 0; x < width; x += face, i++) {
            Tex.draw(g, "panorama/" + (Math.floorMod(i, 4)) + ".png", x, (height - face) / 2, face, face);
        }
    }

    private void drawLogo(GuiGraphics g, long now) {
        int x0 = width / 2 - RADIUS, y0 = height / 2 - RADIUS - 35;
        // luka V2 (players: "stick with 1 or 2 logos"): the same circle "L" as everywhere else, breathing slowly
        float pulse = (float) (0.5 - 0.5 * Math.cos((now % 4000L) / 4000.0 * 2 * Math.PI));
        float grow = 1f + 0.03f * pulse;
        g.pose().pushMatrix();
        g.pose().translate(x0 + RADIUS, y0 + RADIUS);
        g.pose().scale(grow, grow);
        g.pose().translate(-RADIUS, -RADIUS);
        Tex.draw(g, "logo_mark.png", 0, 0, RADIUS * 2, RADIUS * 2);
        g.pose().popMatrix();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;
        int mx = (int) e.x(), my = (int) e.y();
        for (Button b : main) if (b.inside(mx, my)) { b.action.run(); return true; }
        for (Button b : top) if (b.inside(mx, my)) { b.action.run(); return true; }
        if (mx >= width - 30 && mx < width - 7 && my >= 7 && my < 24) {
            minecraft.stop();
            return true;
        }
        return false;
    }

    /** One clickable label: a dark gradient bar (main) or a plain text entry (top bar), fading to purple on hover. */
    private final class Button {
        final String label;
        final Runnable action;
        int x, y, w, h;
        private float hover;
        private long last;

        Button(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }

        void set(int x, int y, int w, int h) { this.x = x; this.y = y; this.w = w; this.h = h; }

        boolean inside(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }

        private void fade(boolean over, long now) {
            float dt = last == 0 ? 0 : Math.min(100, now - last) / 150f;
            last = now;
            hover = over ? Math.min(1f, hover + dt) : Math.max(0f, hover - dt);
        }

        void drawGradient(GuiGraphics g, int mx, int my, long now) {
            fade(inside(mx, my), now);
            g.fill(x, y, x + w, y + h, lerp(0xFF2A2A2A, 0xFF7A55A5, hover));
            g.fillGradient(x, y, x + w, y + h, lerp(0xFF262626, 0xFF7550A0, hover), lerp(0xFF323232, 0xFF8C64B9, hover));
            g.drawCenteredString(font, Txt.seq(label), x + w / 2, y + (h - 8) / 2, 0xFFFFFFFF);
        }

        void drawText(GuiGraphics g, int mx, int my, long now) {
            fade(inside(mx, my), now);
            g.drawCenteredString(font, Txt.seq(label), x + w / 2, y + 6, lerp(0xFFFFFFFF, PURPLE, hover));
            if (hover > 0.01f) g.fill(x + 4, y + 17, x + w - 4, y + 18, (((int) (255 * hover)) << 24) | (PURPLE & 0xFFFFFF));
        }
    }

    private static int lerp(int a, int b, float t) {
        int r = 0;
        for (int s = 0; s < 32; s += 8) {
            int ca = (a >>> s) & 0xFF, cb = (b >>> s) & 0xFF;
            r |= (Math.round(ca + (cb - ca) * t) & 0xFF) << s;
        }
        return r;
    }
}
