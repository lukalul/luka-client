package dev.luka.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.config.Config;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/**
 * luka V2, as on 1.8.9 (2026-12-03, players: "this should be like you choose when you first launch"): asked once, on the
 * first title screen, which font luka's menus and HUD use. Both cards show the same lines in their font; a click saves the
 * choice, Esc keeps Minecraft's (the font shown so far) and stops asking. It can be changed later in the menu's
 * Settings > Style > Font.
 */
public final class FontChoiceScreen extends Screen {
    private static final String[] SAMPLE = {"luka", "Keystrokes   CPS 12 | 9", "FPS 1,240   Ping 23 ms"};
    private static final int CARD_H = 100;
    private final Screen parent;

    public FontChoiceScreen(Screen parent) {
        super(Component.literal("Pick your font"));
        this.parent = parent;
    }

    private int cardW() { return Math.min(200, (width - 60) / 2); }

    private int cardTop() { return height / 2 - 50; }

    private int cardX(int which) { return width / 2 + (which == 0 ? -cardW() - 8 : 8); }

    private boolean over(int mx, int my, int which) {
        int x = cardX(which), y = cardTop();
        return mx >= x && mx < x + cardW() && my >= y && my < y + CARD_H;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        g.fillGradient(0, 0, width, height, 0xFF0B0910, 0xFF17121F);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        // the heading and the card labels in luka's font, as on 1.8.9; each card's sample in its own font
        Style luka = UiFont.lukaStyle();
        centered(g, "§lPick your font", luka, width / 2, cardTop() - 44, 1.5f, 0xFFFFFFFF);
        centered(g, "You can change it later in Mods > Settings > Style.", luka, width / 2, cardTop() - 22, 1f, 0xFFB2BAC7);
        for (int which = 0; which < 2; which++) {
            int x = cardX(which), y = cardTop(), w = cardW(), cx = x + w / 2;
            boolean hover = over(mx, my, which);
            LukaMenu.round(g, x, y, x + w, y + CARD_H, 4, hover ? 0xE02A1F3D : 0xD0161320);
            if (hover) LukaMenu.round(g, x, y + CARD_H - 2, x + w, y + CARD_H, 1, 0xFF9E59FF);
            Style sample = which == 0 ? luka : Style.EMPTY;
            centered(g, "§l" + SAMPLE[0], sample, cx, y + 12, 2f, 0xFFC9A6FF);
            centered(g, SAMPLE[1], sample, cx, y + 42, 1f, 0xFFFFFFFF);
            centered(g, SAMPLE[2], sample, cx, y + 56, 1f, 0xFFFFFFFF);
            centered(g, "§l" + (which == 0 ? "LUKA FONT" : "MINECRAFT FONT"), luka, cx, y + 80, 1f, hover ? 0xFFFFFFFF : 0xFFB2BAC7);
        }
    }

    private void centered(GuiGraphics g, String text, Style style, int cx, int y, float scale, int color) {
        FormattedCharSequence seq = Txt.seq(text, style);
        g.pose().pushMatrix();
        g.pose().translate(cx, y);
        g.pose().scale(scale, scale);
        g.drawString(font, seq, -font.width(seq) / 2, 0, color, false);
        g.pose().popMatrix();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        for (int which = 0; which < 2; which++) {
            if (over((int) e.x(), (int) e.y(), which)) {
                choose(which);
                return true;
            }
        }
        return false;
    }

    /** Esc: keeps the font shown so far (Minecraft's) and stops asking. */
    @Override
    public void onClose() {
        choose(UiFont.choice == 0 ? 0 : 1);
    }

    private void choose(int which) {
        UiFont.choose(which);
        try {
            Config.save();
        } catch (Throwable t) {
            dev.luka.Luka.report("font choice save", t);
        }
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
