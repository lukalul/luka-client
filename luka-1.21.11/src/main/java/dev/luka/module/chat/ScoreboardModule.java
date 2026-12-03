package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Replaces the server's sidebar scoreboard. The module box is the scoreboard rectangle, so dragging it in the HUD editor
 * moves the real scoreboard; with default settings it looks like vanilla's. {@code ChatHudMixin} stops vanilla's sidebar
 * and hands its objective here while this module is on, and also while it is off: then no sidebar is shown at all. A
 * drawing error gives vanilla's sidebar back until the next start.
 *
 * <p>Base settings: Background is the scoreboard's own backdrop (in Background colour, vanilla's by default), Text colour is the colour of text the
 * server left uncoloured, Text shadow is off by default as in vanilla.
 */
public final class ScoreboardModule extends HudModule {
    /** Default place: right edge, vertically where vanilla puts it (see {@link #top}). Dragging moves it off these values. */
    private static final float DEFAULT_X = 1f, DEFAULT_Y = 0.5f;
    private static final Comparator<PlayerScoreEntry> ORDER =
            Comparator.comparing(PlayerScoreEntry::value).reversed().thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);
    static volatile ScoreboardModule instance;

    public final Setting.Toggle hideNumbers = add(new Setting.Toggle("Hide red score numbers", false, ""));

    /** The objective vanilla was about to draw this frame, or null. */
    private Objective objective;
    private volatile boolean broken;
    private int rowsShown;
    private final List<Component> names = new ArrayList<>();
    private final List<Component> scores = new ArrayList<>();

    private final Setting.Key hideKey = add(new Setting.Key("Hide scoreboard key", 0, "Hides the server's sidebar and shows it again"));

    public ScoreboardModule() {
        super("Scoreboard", "Server sidebar scoreboard; switched off, it is hidden", true, DEFAULT_X, DEFAULT_Y);
        anchor(1f, 0.5f); // right edge, middle: grows left and both ways vertically once moved
        shadow.setDefault(false);
        backgroundColour.setDefault(0x4C000000); // vanilla's sidebar (HudModule's shared Background colour, same saved name as before)
        instance = this;
    }

    /** The hide key (2026-12-03, owner: "a bind that disables chat, the same for scoreboard"): switches the card, also while it is off. */
    @Override
    public boolean onKey(int code) {
        if (code == 0 || code != hideKey.code() || mc.player == null) return false;
        setEnabled(!enabled());
        try {
            dev.luka.config.Config.save();
        } catch (Throwable t) {
            dev.luka.Luka.report("Scoreboard key save", t);
        }
        mc.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal("Scoreboard: " + (enabled() ? "shown" : "hidden")), false);
        return false;
    }

    /** Start of a HUD frame: forget last frame's objective. */
    public static void frame() {
        ScoreboardModule m = instance;
        if (m != null) m.objective = null;
    }

    /** Vanilla is about to draw the sidebar: true when it must not (this module draws it, or it is switched off). */
    public static boolean takeOver(Objective objective) {
        ScoreboardModule m = instance;
        if (m == null || m.broken) return false;
        m.objective = objective;
        return true;
    }

    @Override
    protected boolean visible(boolean editor) {
        return !broken && (editor || objective != null);
    }

    @Override
    public int left(int screenW) {
        if (x == DEFAULT_X) return Math.max(0, screenW - width() - 1);
        return super.left(screenW);
    }

    @Override
    public int top(int screenH) {
        if (y == DEFAULT_Y) {
            // vanilla: the bottom of the box sits at screenHeight / 2 + rows * 9 / 3
            int bottom = screenH / 2 + Math.round(rowsShown * 9 * scale.get()) / 3;
            return Math.max(0, Math.min(screenH - height(), bottom - height()));
        }
        return super.top(screenH);
    }

    @Override
    public void render(GuiGraphics g, int screenW, int screenH, boolean editor) {
        if (!visible(editor)) return;
        try {
            build(editor);
            int px = left(screenW), py = top(screenH);
            g.pose().pushMatrix();
            g.pose().translate(px, py);
            g.pose().scale(scale.get(), scale.get());
            try {
                draw(g, editor);
            } finally {
                g.pose().popMatrix();
            }
        } catch (Throwable t) {
            broken = true; // vanilla's sidebar comes back
            Luka.report("scoreboard", t);
        }
    }

    private Component title = Component.empty();

    private void build(boolean editor) {
        names.clear();
        scores.clear();
        Objective o = objective;
        if (o == null) {
            title = Component.literal("Scoreboard");
            for (int i = 0; i < 3; i++) {
                names.add(Component.literal("Player " + (i + 1)));
                scores.add(Component.literal(Integer.toString(3 - i)).withStyle(ChatFormatting.RED));
            }
        } else {
            Scoreboard board = o.getScoreboard();
            NumberFormat format = o.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
            List<PlayerScoreEntry> entries = new ArrayList<>();
            for (PlayerScoreEntry e : board.listPlayerScores(o)) if (!e.isHidden()) entries.add(e);
            entries.sort(ORDER);
            int n = Math.min(15, entries.size());
            for (int i = 0; i < n; i++) {
                PlayerScoreEntry e = entries.get(i);
                PlayerTeam team = board.getPlayersTeam(e.owner());
                names.add(PlayerTeam.formatNameForTeam(team, e.ownerName()));
                scores.add(e.formatValue(format));
            }
            title = o.getDisplayName();
        }
        rowsShown = names.size();
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        boolean numbers = !hideNumbers.on();
        int spacer = textWidth(": ");
        // luka's font (when chosen) under the server's styles; a line that picks its own font keeps it
        Component title = dev.luka.gui.Txt.styled(this.title);
        int titleW = mc.font.width(title);
        int widest = titleW;
        int n = names.size();
        int[] scoreW = new int[n];
        for (int i = 0; i < n; i++) {
            scoreW[i] = numbers ? mc.font.width(dev.luka.gui.Txt.styled(scores.get(i))) : 0;
            widest = Math.max(widest, mc.font.width(dev.luka.gui.Txt.styled(names.get(i))) + (scoreW[i] > 0 ? spacer + scoreW[i] : 0));
        }
        int w = widest + 4, rowH = 9, head = 10;
        size(w, head + n * rowH);
        if (background.on()) {
            int body = backgroundColour.get();
            int headColor = (Math.min(255, (body >>> 24) * 4 / 3) << 24) | (body & 0xFFFFFF);
            g.fill(0, 0, w, head, headColor);
            g.fill(0, head, w, head + n * rowH, body);
        }
        borderOutline(g, 0, 0, w, head + n * rowH);
        boolean sh = shadow.on();
        int base = color();
        g.drawString(mc.font, title, w / 2 - titleW / 2, 1, base, sh);
        for (int i = 0; i < n; i++) {
            int y = head + i * rowH;
            g.drawString(mc.font, dev.luka.gui.Txt.styled(names.get(i)), 2, y, base, sh);
            if (numbers && scoreW[i] > 0) g.drawString(mc.font, dev.luka.gui.Txt.styled(scores.get(i)), w - 2 - scoreW[i], y, base, sh);
        }
    }
}
