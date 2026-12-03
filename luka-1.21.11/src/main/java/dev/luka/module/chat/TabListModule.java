package dev.luka.module.chat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;

/**
 * Tab list options: ping as a coloured number, a highlight on the player's own row, an optional tint by ping, and switches
 * for the list's dark background, the light box behind each row and the text's drop shadow.
 *
 * <p>{@code PlayerTabOverlayMixin} only passes calls through; the choices are made here. The list draws one row box per
 * slot in the order of the player list it fetched at the start, so that list is noted ({@link #begin}) and the n-th row
 * box drawn belongs to its n-th player. Render thread only, nothing allocated per frame.
 */
public final class TabListModule extends Module {
    private static final int GOOD = 0xFF55FF55, OK = 0xFFFFFF55, BAD = 0xFFFF5555, UNKNOWN = 0xFFAAAAAA;
    private static final String[] PING_TEXT = new String[1000];
    static volatile TabListModule instance;

    public final Setting.Toggle pingNumber = add(new Setting.Toggle("Ping as number", true, "Show each player's ping in ms instead of the signal bars"));
    public final Setting.Slider goodPing = add(new Setting.Slider("Good ping", 80, 10, 300, 10, "Ping up to this is green"));
    public final Setting.Slider badPing = add(new Setting.Slider("Bad ping", 200, 50, 1000, 10, "Ping above this is red; between good and bad it is yellow"));
    public final Setting.Toggle tintRows = add(new Setting.Toggle("Tint rows by ping", false, "Colour each row lightly green, yellow or red by its ping"));
    public final Setting.Toggle highlightMe = add(new Setting.Toggle("Highlight my row", true, ""));
    public final Setting.Color highlightColor = add(new Setting.Color("Highlight colour", 0x708942DA, ""));
    public final Setting.Toggle background = add(new Setting.Toggle("List background", true, "The dark box around the whole list"));
    public final Setting.Toggle borders = add(new Setting.Toggle("Row borders", true, "The light box behind each row that draws the grid"));
    // luka V2 (as on 1.8.9): the drop shadow under the list's text (names, header, footer, scores, ping numbers)
    public final Setting.Toggle textShadow = add(new Setting.Toggle("Text shadow", true, ""));

    private static List<PlayerInfo> rows;
    private static int row = -1;

    public TabListModule() {
        super("Tab List", "UTILITY", "Tab list: ping numbers, your row highlighted, background", false);
        instance = this;
    }

    private static TabListModule active() {
        TabListModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** The list is about to be drawn with these players, in slot order. */
    public static void begin(List<PlayerInfo> players) {
        rows = players;
        row = -1;
    }

    /** Width the list keeps for the ping column: room for a number instead of the bars. */
    public static int pingColumn(int vanilla) {
        TabListModule m = active();
        return m != null && m.pingNumber.on() ? vanilla + 12 : vanilla;
    }

    /** Whether the list's text gets its drop shadow (vanilla's: yes). */
    public static boolean textShadow() {
        TabListModule m = active();
        return m == null || m.textShadow.on();
    }

    /** Colour of the header, list and footer backdrops; 0 draws nothing. */
    public static int backdrop(int color) {
        TabListModule m = active();
        return m == null || m.background.on() ? color : 0;
    }

    /** Colour of the next row box. */
    public static int rowBox(int color) {
        TabListModule m = active();
        if (m == null) return color;
        row++;
        List<PlayerInfo> list = rows;
        PlayerInfo info = list != null && row >= 0 && row < list.size() ? list.get(row) : null;
        if (info != null) {
            if (m.highlightMe.on() && m.isMe(info)) return m.highlightColor.get();
            if (m.tintRows.on()) return (m.pingColor(info.getLatency()) & 0xFFFFFF) | 0x38000000;
        }
        return m.borders.on() ? color : 0;
    }

    /** Draws the ping of a row as a number in the bars' place; false to let vanilla draw the bars. */
    public static boolean ping(GuiGraphics g, int width, int x, int y, PlayerInfo info) {
        TabListModule m = active();
        if (m == null || !m.pingNumber.on() || info == null) return false;
        int ms = info.getLatency();
        String text = ms < 0 ? "?" : pingText(ms);
        int w = m.mc.font.width(text);
        g.drawString(m.mc.font, text, x + width - 1 - w, y, ms < 0 ? UNKNOWN : m.pingColor(ms), m.textShadow.on());
        return true;
    }

    private int pingColor(int ms) {
        if (ms < 0) return UNKNOWN;
        if (ms <= goodPing.get()) return GOOD;
        return ms > badPing.get() ? BAD : OK;
    }

    private boolean isMe(PlayerInfo info) {
        if (mc.player == null || info.getProfile() == null) return false;
        UUID id = info.getProfile().id();
        return id != null && id.equals(mc.player.getUUID());
    }

    private static String pingText(int ms) {
        if (ms >= PING_TEXT.length) return ms > 9999 ? "9999" : Integer.toString(ms);
        String text = PING_TEXT[ms];
        if (text == null) PING_TEXT[ms] = text = Integer.toString(ms);
        return text;
    }
}
