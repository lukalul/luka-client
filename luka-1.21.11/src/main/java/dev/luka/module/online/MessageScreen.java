package dev.luka.module.online;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A conversation with one friend (port of 1.8.9's MessageScreen): the messages so far, newest at the bottom, and a box. */
public final class MessageScreen extends Screen {
    private final Screen parent;
    private final LukaNet.Person friend;
    private int px, py, pw, ph;
    private int scroll; // lines scrolled up from the bottom
    private int lastCount = -1;
    private final List<String> lines = new ArrayList<>();
    private final List<Boolean> mine = new ArrayList<>();
    private String text = "";

    public MessageScreen(Screen parent, LukaNet.Person friend) {
        super(Component.literal("Messages"));
        this.parent = parent;
        this.friend = friend;
    }

    @Override
    protected void init() {
        dev.luka.Luka.textInput(this, true); // typed characters reach the message box only while text input is on
        LukaNet.openChat(friend.uuid);
        pw = Math.min(width - 16, 300);
        ph = Math.min(230, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        lastCount = -1;
    }

    @Override
    public void removed() {
        dev.luka.Luka.textInput(this, false);
        LukaNet.openChat("");
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Wraps the messages to the panel width whenever the conversation changes. */
    private void rebuild() {
        List<LukaNet.Message> all = LukaNet.conversation(friend.uuid);
        if (all.size() == lastCount) return;
        lastCount = all.size();
        lines.clear();
        mine.clear();
        int width = pw - 36;
        for (LukaNet.Message m : all) {
            boolean fromMe = !m.from.equals(friend.uuid);
            String prefix = fromMe ? "You: " : friend.name + ": ";
            StringBuilder line = new StringBuilder(prefix);
            for (String word : breakLongWords(m.text, width - font.width(dev.luka.gui.Txt.seq(prefix)))) {
                String trial = line.length() == prefix.length() ? line + word : line + " " + word;
                if (font.width(dev.luka.gui.Txt.seq(trial)) > width && !line.toString().equals(prefix)) {
                    lines.add(line.toString());
                    mine.add(fromMe);
                    line = new StringBuilder("   " + word);
                } else {
                    line = new StringBuilder(trial);
                }
            }
            lines.add(line.toString());
            mine.add(fromMe);
        }
        scroll = 0;
    }

    /** The message's words; a word wider than the space is cut into pieces that fit. */
    private List<String> breakLongWords(String s, int width) {
        List<String> out = new ArrayList<>();
        for (String word : s.split(" ")) {
            while (word.length() > 1 && font.width(dev.luka.gui.Txt.seq(word)) > width) {
                int cut = word.length() - 1;
                while (cut > 1 && font.width(dev.luka.gui.Txt.seq(word.substring(0, cut))) > width) cut--;
                out.add(word.substring(0, cut));
                word = word.substring(cut);
            }
            out.add(word);
        }
        return out;
    }

    private int sendX() { return px + pw - 68; }
    private int fieldY() { return py + ph - 31; }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        try {
            g.fill(px, py, px + pw, py + ph, FriendsScreen.PANEL);
            g.fill(px, py, px + pw, py + 24, FriendsScreen.HEADER);
            int rgb = Ranks.get(friend.rank).color;
            RankIcon.blit(g, px + 7, py + 5, 14, rgb, 1f);
            g.drawString(font, dev.luka.gui.Txt.seq(friend.name), px + 26, py + 8, 0xFF000000 | rgb, true);
            String state = friend.online ? (friend.server.isEmpty() ? "Online" : "Online - " + friend.server) : "Offline";
            g.drawString(font, dev.luka.gui.Txt.seq(state), px + pw - 8 - font.width(dev.luka.gui.Txt.seq(state)), py + 8, friend.online ? FriendsScreen.GREEN : FriendsScreen.DIM, false);

            rebuild();
            int top = py + 28, bottom = py + ph - 36;
            g.fill(px + 6, top, px + pw - 6, bottom, FriendsScreen.ROW_BG);
            int step = font.lineHeight + 2;
            int fit = Math.max(1, (bottom - top - 8) / step);
            int maxScroll = Math.max(0, lines.size() - fit);
            scroll = Math.max(0, Math.min(scroll, maxScroll));
            if (lines.isEmpty()) {
                g.drawCenteredString(font, dev.luka.gui.Txt.seq("No messages yet. Say hi."), px + pw / 2, top + 20, FriendsScreen.DIM);
            } else {
                int end = lines.size() - scroll, start = Math.max(0, end - fit);
                int y = top + 5;
                for (int i = start; i < end; i++) {
                    g.drawString(font, dev.luka.gui.Txt.seq(lines.get(i)), px + 12, y, mine.get(i) ? 0xFFD9C2FF : FriendsScreen.TEXT, true);
                    y += step;
                }
                if (maxScroll > 0) {
                    int track = bottom - top - 8;
                    int thumb = Math.max(10, track * fit / lines.size());
                    int ty = top + 4 + (track - thumb) * (maxScroll - scroll) / maxScroll;
                    g.fill(px + pw - 9, ty, px + pw - 7, ty + thumb, FriendsScreen.ACCENT);
                }
            }

            int fy = fieldY();
            g.fill(px + 10, fy, px + pw - 74, fy + 18, 0xFF2E2838);
            if (text.isEmpty()) {
                g.drawString(font, dev.luka.gui.Txt.seq("Write a message"), px + 14, fy + 5, 0xFF6C7380, false);
            } else {
                String shown = text + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : "");
                while (font.width(dev.luka.gui.Txt.seq(shown)) > pw - 92 && shown.length() > 1) shown = shown.substring(1);
                g.drawString(font, dev.luka.gui.Txt.seq(shown), px + 14, fy + 5, FriendsScreen.TEXT, false);
            }
            boolean overSend = FriendsScreen.in(mx, my, sendX(), fy, 58, 18);
            g.fill(sendX(), fy, sendX() + 58, fy + 18, overSend ? 0xFF6A50D0 : 0xFF54409F);
            g.drawCenteredString(font, dev.luka.gui.Txt.seq("Send"), sendX() + 29, fy + 5, FriendsScreen.TEXT);
            String note = LukaNet.lastAction();
            if (!note.isEmpty() && !note.equals("...")) g.drawString(font, dev.luka.gui.Txt.seq(note), px + 12, py + ph - 11, 0xFFFF9A9A, false);
            g.drawString(font, dev.luka.gui.Txt.seq("Esc: back"), px + pw - 10 - font.width(dev.luka.gui.Txt.seq("Esc: back")), py + ph - 11, 0xFF6C7380, false);
        } catch (Throwable t) {
            Luka.report("message screen", t);
            onClose();
        }
    }

    private void send() {
        String t = text.trim();
        if (t.isEmpty()) return;
        LukaNet.sendMessage(friend.uuid, t);
        text = "";
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && FriendsScreen.in(e.x(), e.y(), sendX(), fieldY(), 58, 18)) {
            send();
            return true;
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy != 0) scroll += sy > 0 ? 2 : -2;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.isEscape()) {
            onClose();
            return true;
        }
        if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
            send();
            return true;
        }
        if (e.key() == InputConstants.KEY_BACKSPACE) {
            if (!text.isEmpty()) text = text.substring(0, text.length() - 1);
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (e.isAllowedChatCharacter() && text.length() < LukaNet.MESSAGE_MAX) text += e.codepointAsString();
        return true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
