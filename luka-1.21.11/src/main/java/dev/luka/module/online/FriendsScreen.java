package dev.luka.module.online;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

/**
 * The friends screen (port of 1.8.9's FriendsScreen, in the luka menu's style): your friends (online first, with the
 * server they are on, JOIN and MSG buttons), friend requests, and a box to add someone by name. Drawn and hit-tested
 * in one pass: every frame records where each button is, and a click runs the one under the mouse.
 */
public final class FriendsScreen extends Screen {
    static final int PANEL = 0xE0141218, HEADER = 0xFF1E1A24, ACCENT = 0xFF8C6BFF, TEXT = 0xFFFFFFFF, DIM = 0xFFA8A3B3;
    static final int GREEN = 0xFF4DDB6A, ROW_BG = 0x90140F1C, ROW_HOVER = 0xB02F2540, FIELD = 0xFF221E29;
    private static final int ROW = 24;

    private record Hit(int x, int y, int w, int h, Runnable action) { }

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private int tab;
    private int firstRow;
    private int px, py, pw, ph;
    private String name = "";
    private boolean typing;

    public FriendsScreen(Screen parent) {
        super(Component.literal("Friends"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        dev.luka.Luka.textInput(this, true); // typed characters reach the name box only while text input is on
        LukaNet.fastFriends(true);
        pw = Math.min(width - 16, 300);
        ph = Math.min(230, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
    }

    @Override
    public void removed() {
        dev.luka.Luka.textInput(this, false);
        LukaNet.fastFriends(false);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private static boolean moduleOn() {
        LukaOnlineModule m = LukaOnlineModule.get();
        return m != null && m.enabled();
    }

    static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        try {
            hits.clear();
            g.fill(px, py, px + pw, py + ph, PANEL);
            g.fill(px, py, px + pw, py + 24, HEADER);
            RankIcon.blit(g, px + 7, py + 5, 14, 0xD9C2FF, 1f);
            g.drawString(font, dev.luka.gui.Txt.seq("Friends"), px + 26, py + 8, ACCENT, true);
            boolean ok = moduleOn() && LukaNet.connected();
            String status = !moduleOn() ? "Luka Online is off" : LukaNet.status();
            // UI review 2026-12-03: texts kept inside the panel (a long status ran over the title)
            status = cut(status, pw - 18 - 26 - font.width(dev.luka.gui.Txt.seq("Friends")) - 10);
            g.drawString(font, dev.luka.gui.Txt.seq(status), px + pw - 18 - font.width(dev.luka.gui.Txt.seq(status)), py + 8, ok ? GREEN : DIM, false);
            g.fill(px + pw - 13, py + 9, px + pw - 7, py + 15, ok ? GREEN : 0xFF5C6370);

            LukaNet.FriendsData data = LukaNet.friends();
            int requests = data.incoming.size(), unreadAll = LukaNet.totalUnread();
            String[] names = {"Friends " + data.friends.size() + (unreadAll > 0 ? " (" + unreadAll + " new)" : ""),
                    "Requests" + (requests > 0 ? " " + requests : ""), "Add"};
            int tx = px + 8;
            for (int i = 0; i < 3; i++) {
                int index = i, w = font.width(dev.luka.gui.Txt.seq(names[i])) + 12;
                button(g, names[i], tx, py + 28, w, 15, mx, my, tab == i, () -> setTab(index));
                tx += w + 3;
            }
            int capesW = font.width(dev.luka.gui.Txt.seq("Capes")) + 12;
            button(g, "Capes", px + pw - 8 - capesW, py + 28, capesW, 15, mx, my, false, () -> minecraft.setScreen(new CosmeticsScreen(this)));

            int top = py + 49, bottom = py + ph - 26;
            if (!moduleOn()) {
                g.drawCenteredString(font, dev.luka.gui.Txt.seq(cut("Switch Luka Online on in the luka menu to use friends.", pw - 16)), px + pw / 2, top + 20, DIM);
            } else if (tab == 0) {
                drawFriends(g, data, top, bottom, mx, my);
            } else if (tab == 1) {
                drawRequests(g, data, top, bottom, mx, my);
            } else {
                drawAdd(g, top, mx, my);
            }

            g.fill(px, py + ph - 24, px + pw, py + ph, HEADER);
            String note = LukaNet.lastAction();
            if (!note.isEmpty() && !note.equals("...")) g.drawString(font, dev.luka.gui.Txt.seq(cut(note, pw - 80)), px + 8, py + ph - 16, 0xFFD9C2FF, false);
            button(g, "Done", px + pw - 56, py + ph - 20, 48, 15, mx, my, false, this::onClose);
        } catch (Throwable t) {
            Luka.report("friends screen", t);
            onClose();
        }
    }

    private String cut(String s, int width) {
        while (font.width(dev.luka.gui.Txt.seq(s)) > width && s.length() > 3) s = s.substring(0, s.length() - 4) + "...";
        return s;
    }

    private void setTab(int index) {
        tab = index;
        firstRow = 0;
        typing = index == 2;
    }

    private static List<LukaNet.Person> sorted(List<LukaNet.Person> in) {
        List<LukaNet.Person> out = new ArrayList<>(in);
        out.sort(Comparator.<LukaNet.Person, Boolean>comparing(p -> !p.online)
                .thenComparing(p -> -Ranks.get(p.rank).priority)
                .thenComparing(p -> p.name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static int rowsFit(int top, int bottom) { return Math.max(1, (bottom - top) / ROW); }

    private void drawFriends(GuiGraphics g, LukaNet.FriendsData data, int top, int bottom, int mx, int my) {
        List<LukaNet.Person> list = sorted(data.friends);
        if (list.isEmpty()) {
            String why = LukaNet.friendsLoaded() ? "No friends yet. Use Add to send a request."
                    : LukaNet.connected() ? "Loading..."
                    : LukaNet.needsMicrosoftAccount() ? "Friends need a Microsoft account." : "Can't reach luka online right now.";
            g.drawCenteredString(font, dev.luka.gui.Txt.seq(cut(why, pw - 16)), px + pw / 2, top + 20, DIM);
            if (!LukaNet.friendsLoaded() && LukaNet.needsMicrosoftAccount()) {
                g.drawCenteredString(font, dev.luka.gui.Txt.seq(cut("Offline accounts can't sign in to Luka Online.", pw - 16)), px + pw / 2, top + 34, DIM);
            }
            return;
        }
        int fit = rowsFit(top, bottom);
        firstRow = Math.max(0, Math.min(firstRow, list.size() - fit));
        for (int i = 0; i < fit && firstRow + i < list.size(); i++) {
            LukaNet.Person p = list.get(firstRow + i);
            int y = top + i * ROW;
            row(g, p, y, mx, my, p.online ? (p.server.isEmpty() ? "Online" : "Online - " + p.server) : "Offline", p.online);
            int right = px + pw - 12;
            right = rowButton(g, "X", right, y, 14, mx, my, () -> LukaNet.remove(p));
            if (p.online && !p.server.isEmpty()) right = rowButton(g, "Join", right, y, 0, mx, my, () -> join(p.server));
            int unread = LukaNet.unread(p.uuid);
            rowButton(g, unread > 0 ? "Msg " + unread : "Msg", right, y, 0, mx, my,
                    () -> minecraft.setScreen(new MessageScreen(this, p)));
        }
        scrollHint(g, list.size(), fit, top, bottom);
    }

    private void drawRequests(GuiGraphics g, LukaNet.FriendsData data, int top, int bottom, int mx, int my) {
        List<LukaNet.Person> in = sorted(data.incoming), out = sorted(data.outgoing);
        int total = in.size() + out.size();
        if (total == 0) {
            g.drawCenteredString(font, dev.luka.gui.Txt.seq("No pending requests."), px + pw / 2, top + 20, DIM);
            return;
        }
        int fit = rowsFit(top, bottom);
        firstRow = Math.max(0, Math.min(firstRow, total - fit));
        for (int i = 0; i < fit && firstRow + i < total; i++) {
            int index = firstRow + i;
            boolean incoming = index < in.size();
            LukaNet.Person p = incoming ? in.get(index) : out.get(index - in.size());
            int y = top + i * ROW;
            row(g, p, y, mx, my, incoming ? "Wants to be your friend" : "Request sent", false);
            int right = px + pw - 12;
            if (incoming) {
                right = rowButton(g, "Decline", right, y, 0, mx, my, () -> LukaNet.decline(p));
                rowButton(g, "Accept", right, y, 0, mx, my, () -> LukaNet.accept(p));
            } else {
                rowButton(g, "Cancel", right, y, 0, mx, my, () -> LukaNet.decline(p));
            }
        }
        scrollHint(g, total, fit, top, bottom);
    }

    private void drawAdd(GuiGraphics g, int top, int mx, int my) {
        g.drawString(font, dev.luka.gui.Txt.seq(cut("Add a friend by their Minecraft name. They need to use luka.", pw - 20)), px + 10, top + 2, DIM, false);
        int fy = top + 18;
        g.fill(px + 10, fy, px + pw - 80, fy + 16, typing ? 0xFF2E2838 : FIELD);
        hits.add(new Hit(px + 10, fy, pw - 90, 16, () -> typing = true));
        if (name.isEmpty() && !typing) g.drawString(font, dev.luka.gui.Txt.seq("Player name"), px + 14, fy + 4, 0xFF6C7380, false);
        else {
            String shown = name + (typing && System.currentTimeMillis() / 500 % 2 == 0 ? "_" : "");
            while (shown.length() > 1 && font.width(dev.luka.gui.Txt.seq(shown)) > pw - 98) shown = shown.substring(1); // the end stays in view
            g.drawString(font, dev.luka.gui.Txt.seq(shown), px + 14, fy + 4, TEXT, false);
        }
        button(g, "Send", px + pw - 74, fy, 62, 16, mx, my, false, this::sendRequest);
        if (!LukaNet.connected()) {
            g.drawString(font, dev.luka.gui.Txt.seq(cut(LukaNet.needsMicrosoftAccount() ? "Friends need a Microsoft account." : "Not connected to luka online right now.", pw - 20)),
                    px + 10, fy + 26, 0xFFFF8A8A, false);
        }
    }

    private void sendRequest() {
        String n = name.trim();
        if (n.isEmpty()) return;
        LukaNet.sendRequest(n);
        name = "";
    }

    /** One list row: the mark on the rank's colour, the name, the rank in its colour, a second line, hover highlight. */
    private void row(GuiGraphics g, LukaNet.Person p, int y, int mx, int my, String second, boolean online) {
        g.fill(px + 6, y, px + pw - 6, y + ROW - 2, in(mx, my, px + 6, y, pw - 12, ROW - 2) ? ROW_HOVER : ROW_BG);
        Ranks.Rank rank = Ranks.get(p.rank);
        g.fill(px + 10, y + 4, px + 24, y + 18, (online ? 0xFF000000 : 0x90000000) | rank.color);
        RankIcon.blit(g, px + 11, y + 5, 12, 0x14101C, online ? 0.95f : 0.5f);
        // the row's buttons (up to Msg + Join + X, or Accept + Decline) take about 110 units at the right
        int free = pw - 30 - 116;
        String shownName = cut(p.name, free);
        g.drawString(font, dev.luka.gui.Txt.seq(shownName), px + 30, y + 3, TEXT, true);
        int left = free - font.width(dev.luka.gui.Txt.seq(shownName)) - 5;
        if (left > 12) g.drawString(font, dev.luka.gui.Txt.seq(cut(rank.label, left)), px + 30 + font.width(dev.luka.gui.Txt.seq(shownName)) + 5, y + 3, 0xFF000000 | rank.color, true);
        g.drawString(font, dev.luka.gui.Txt.seq(cut(second, free)), px + 30, y + 13, online ? GREEN : DIM, false);
    }

    /** A small button at the right end of a row; returns where the next one (left of it) ends. */
    private int rowButton(GuiGraphics g, String label, int right, int rowY, int fixedWidth, int mx, int my, Runnable action) {
        int w = fixedWidth > 0 ? fixedWidth : font.width(dev.luka.gui.Txt.seq(label)) + 10;
        int x = right - w;
        button(g, label, x, rowY + 4, w, 14, mx, my, false, action);
        return x - 3;
    }

    private void button(GuiGraphics g, String label, int x, int y, int w, int h, int mx, int my, boolean active, Runnable action) {
        boolean over = in(mx, my, x, y, w, h);
        g.fill(x, y, x + w, y + h, over ? 0xFF6A50D0 : active ? 0xFF54409F : 0xFF2E2838);
        g.drawCenteredString(font, dev.luka.gui.Txt.seq(label), x + w / 2, y + (h - 8) / 2, TEXT);
        hits.add(new Hit(x, y, w, h, action));
    }

    private void scrollHint(GuiGraphics g, int total, int fit, int top, int bottom) {
        if (total <= fit) return;
        int track = bottom - top;
        int thumb = Math.max(12, track * fit / total);
        int ty = top + (track - thumb) * firstRow / Math.max(1, total - fit);
        g.fill(px + pw - 4, ty, px + pw - 2, ty + thumb, ACCENT);
    }

    /** Leaves the world (if in one) and connects to the friend's server. */
    private void join(String server) {
        try {
            if (minecraft.level != null) minecraft.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), minecraft, ServerAddress.parseString(server),
                    new ServerData("Friend", server, ServerData.Type.OTHER), false, null);
        } catch (Throwable t) {
            Luka.report("friends join", t);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        try {
            if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(e, doubleClick);
            if (tab == 2) typing = false;
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (in(e.x(), e.y(), h.x, h.y, h.w, h.h)) {
                    h.action.run();
                    return true;
                }
            }
        } catch (Throwable t) {
            Luka.report("friends click", t);
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy != 0) firstRow = Math.max(0, firstRow + (sy > 0 ? -1 : 1));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.isEscape()) {
            onClose();
            return true;
        }
        if (tab == 2 && typing) {
            if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
                sendRequest();
            } else if (e.key() == InputConstants.KEY_BACKSPACE && !name.isEmpty()) {
                name = name.substring(0, name.length() - 1);
            }
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (tab == 2 && typing) {
            String c = e.codepointAsString();
            if (c.matches("[A-Za-z0-9_]") && name.length() < 16) name += c;
            return true;
        }
        return super.charTyped(e);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
