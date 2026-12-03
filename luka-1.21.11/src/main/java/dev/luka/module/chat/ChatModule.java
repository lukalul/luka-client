package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;

/**
 * How chat looks and behaves. The card's on/off switch shows or hides chat: off, no chat lines are drawn at all (messages
 * still arrive and are kept). Each option below can be turned off for vanilla behaviour. The chat mixin
 * ({@code dev.luka.mixin.chat.ChatComponentMixin}) asks this module; nothing here touches the chat lists itself.
 */
public final class ChatModule extends Module {
    static volatile ChatModule instance;

    /** Vanilla's box colour behind a fully shown chat line at the default Text Background Opacity (50 %). */
    public static final int VANILLA_BOX = 0x7F000000;

    // luka V2 (as on 1.8.9, 2026-12-03): saved as "Text shadow" (was "Chat text shadow"; migrate() reads the old name)
    public final Setting.Toggle textShadow = add(new Setting.Toggle("Text shadow", true, ""));
    public final Setting.Toggle smooth = add(new Setting.Toggle("Smooth chat", true, "New messages slide in instead of jumping into place"));
    // the box rows of the HUD boxes (luka V2; "No chat background" before, migrate() reads it). The defaults are vanilla's box.
    public final Setting.Toggle box = add(Setting.grouped("Background", new Setting.Toggle("Background", true, "")));
    public final Setting.Color boxColour = add(Setting.grouped("Background", new Setting.Color("Background colour", VANILLA_BOX,
            "Minecraft's Text Background Opacity and the chat fade still apply")));
    public final Setting.Slider boxRadius = add(Setting.grouped("Background", new Setting.Slider("Corner radius", 0, 0, 8, 1, "")));
    public final Setting.Slider boxPadding = add(Setting.grouped("Background", new Setting.Slider("Padding", 0, 0, 10, 1, "")));
    public final Setting.Toggle boxBorder = add(Setting.grouped("Border", new Setting.Toggle("Border", false, "")));
    public final Setting.Color boxBorderColour = add(Setting.grouped("Border", new Setting.Color("Border colour", 0x9F8641D5, "")));
    public final Setting.Toggle boxChroma = add(Setting.grouped("Border", new Setting.Toggle("Chroma border", false, "")));
    public final Setting.Toggle highlight = add(new Setting.Toggle("Highlight your name", true, "Your name turns yellow when someone writes it in chat"));
    public final Setting.Toggle mentionSound = add(new Setting.Toggle("Mention sound", true, "Play a sound when someone writes your name in chat"));
    public final Setting.Toggle stack = add(new Setting.Toggle("Stack repeated messages", true, "Identical messages in a row become one line with a count"));
    public final Setting.Toggle timestamps = add(new Setting.Toggle("Timestamps", false, "A grey [HH:mm] in front of every new message"));
    public final Setting.Toggle longHistory = add(new Setting.Toggle("Long chat history", true, "Remember 1000 lines instead of 100"));
    public final Setting.Toggle copy = add(new Setting.Toggle("Ctrl+click copies", true, "Hold Ctrl and click a message to copy it"));

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private String patternName;
    private Pattern pattern;

    private final Setting.Key hideKey = add(new Setting.Key("Hide chat key", 0, "Hides chat and shows it again"));

    public ChatModule() {
        super("Chat", "UTILITY", "Chat look and behaviour; switched off, chat is hidden", true);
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
            dev.luka.Luka.report("Chat key save", t);
        }
        mc.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal("Chat: " + (enabled() ? "shown" : "hidden")), false);
        return false;
    }

    /** The module while it is on (its options apply), else null. */
    public static ChatModule active() {
        ChatModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** True when the player switched Chat off: no chat line is drawn. */
    // ---- smooth chat (as in 1.8.9: new lines start below their place and rise into it over 160 ms, easing out) ----

    private static final float SLIDE_MS = 160f;
    private static float slideFrom;
    private static long slideAt;

    /** How far the lines still have to travel, in chat pixels (0 when not sliding or switched off). */
    public static float slideLeft() {
        ChatModule m = instance;
        if (m == null || !m.enabled() || !m.smooth.on()) return 0f;
        float t = (System.currentTimeMillis() - slideAt) / SLIDE_MS;
        if (t >= 1f || slideFrom <= 0f) return 0f;
        float rest = 1f - t;
        return slideFrom * rest * rest * rest;
    }

    /** New chat lines arrived while the chat is scrolled to the bottom. */
    public static void linesAdded(int lines, int lineHeight) {
        ChatModule m = instance;
        if (m == null || !m.enabled() || !m.smooth.on() || lines <= 0) return;
        slideFrom = Math.min(slideLeft() + lines * lineHeight, 200f);
        slideAt = System.currentTimeMillis();
    }

    /** True while the chat lines are being drawn (render thread), so the shared text drawing can leave out their shadow. */
    public static boolean drawing;

    /** The chat is being drawn and its text shadow is switched off. */
    public static boolean noShadow() {
        ChatModule m = instance;
        return drawing && m != null && m.enabled() && !m.textShadow.on();
    }

    public static boolean hidden() {
        ChatModule m = instance;
        return m != null && !m.enabled();
    }

    /**
     * Settings saved before luka V2 (2026-12-03): "Chat text shadow" is now "Text shadow", "No chat background" is now
     * Background (the other way round). Read only when the new name is not in the save.
     */
    @Override
    public void migrate(com.google.gson.JsonObject saved) {
        try {
            if (!saved.has("Text shadow") && saved.has("Chat text shadow")) textShadow.set(saved.get("Chat text shadow").getAsBoolean());
            if (!saved.has("Background") && saved.has("No chat background")) box.set(!saved.get("No chat background").getAsBoolean());
        } catch (Exception e) {
            Luka.LOG.warn("luka: old chat settings could not be read, defaults kept: " + e);
        }
    }

    // ---- the chat box (ChatComponentMixin; render thread). 1.21.11 fills every line's box first, then draws the text ----

    private static boolean boxPending;
    private static int boxLeft, boxTop, boxRight, boxBottom, boxAlpha;

    /** The background pass is about to start. */
    public static void boxBegin() { boxPending = false; }

    /** No rounding, padding or border: each line keeps its own box, as in vanilla. */
    private boolean plainBox() {
        return Math.round(boxRadius.get()) <= 0 && Math.round(boxPadding.get()) <= 0 && !boxBorder.on();
    }

    /**
     * One line's box: the colour to fill it with (0: none). {@code vanilla} is the game's colour for it, whose alpha carries
     * the line's fade and Text Background Opacity. With rounding, padding or a border, lines get no box of their own: one
     * box around all of them is drawn after this pass ({@link #boxEnd}).
     */
    public static int lineBox(int x1, int y1, int x2, int y2, int vanilla) {
        ChatModule m = active();
        if (m == null) return vanilla;
        if (m.plainBox()) {
            if (!m.box.on()) return 0;
            return m.boxColour.get() == VANILLA_BOX ? vanilla : faded(m.boxColour.get(), fade(vanilla));
        }
        int alpha = vanilla >>> 24;
        if (!boxPending) {
            boxPending = true;
            boxLeft = x1; boxTop = y1; boxRight = x2; boxBottom = y2; boxAlpha = alpha;
        } else {
            boxLeft = Math.min(boxLeft, x1); boxTop = Math.min(boxTop, y1);
            boxRight = Math.max(boxRight, x2); boxBottom = Math.max(boxBottom, y2); boxAlpha = Math.max(boxAlpha, alpha);
        }
        return 0;
    }

    /** After the line boxes, before the text: the one box (and border) around the shown lines, in chat units. */
    public static void boxEnd(net.minecraft.client.gui.components.ChatComponent.ChatGraphicsAccess out) {
        if (!boxPending) return;
        boxPending = false;
        ChatModule m = active();
        if (m == null) return;
        float fade = fade(boxAlpha << 24);
        int p = Math.round(m.boxPadding.get()), r = Math.round(m.boxRadius.get());
        // the left edge (-4) is the screen's: padding grows up, down and to the right only there
        int x1 = Math.max(-4, boxLeft - p), y1 = boxTop - p, x2 = boxRight + p, y2 = boxBottom + p;
        if (m.box.on()) {
            int c = faded(m.boxColour.get(), fade);
            if ((c >>> 24) != 0) roundFill(out, x1, y1, x2, y2, r, c);
        }
        if (m.boxBorder.on()) {
            int c = faded(m.boxChroma.on() ? chroma(m.boxBorderColour.get()) : m.boxBorderColour.get(), fade);
            if ((c >>> 24) != 0) roundOutline(out, x1, y1, x2, y2, r, c);
        }
    }

    /** How visible a line is (0..1): the alpha of vanilla's colour for it against a fully shown line at default opacity. */
    private static float fade(int vanilla) {
        return Math.min(1f, (vanilla >>> 24) / (float) (VANILLA_BOX >>> 24));
    }

    private static int faded(int colour, float fade) {
        return Math.round((colour >>> 24) * fade) << 24 | (colour & 0xFFFFFF);
    }

    /** The colour's alpha with its hue going round the colour wheel every 4 seconds. */
    private static int chroma(int colour) {
        float h = (System.currentTimeMillis() % 4000L) / 4000f * 6f;
        int i = (int) h;
        float f = h - i, q = 1 - f;
        float r, g, b;
        switch (i) {
            case 0 -> { r = 1; g = f; b = 0; }
            case 1 -> { r = q; g = 1; b = 0; }
            case 2 -> { r = 0; g = 1; b = f; }
            case 3 -> { r = 0; g = q; b = 1; }
            case 4 -> { r = f; g = 0; b = 1; }
            default -> { r = 1; g = 0; b = q; }
        }
        return (colour & 0xFF000000) | Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
    }

    /** How far a corner row of radius r is pulled in (as the menu's rounded boxes). */
    private static int inset(int r, int row) {
        double d = r - row - 0.5;
        return (int) Math.round(r - Math.sqrt(r * r - d * d));
    }

    /** A rounded box, each row filled once (see-through colours do not double up). */
    private static void roundFill(net.minecraft.client.gui.components.ChatComponent.ChatGraphicsAccess out, int x1, int y1, int x2, int y2, int r, int c) {
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (r <= 0) {
            out.fill(x1, y1, x2, y2, c);
            return;
        }
        out.fill(x1, y1 + r, x2, y2 - r, c);
        for (int i = 0; i < r; i++) {
            int in = inset(r, i);
            out.fill(x1 + in, y1 + i, x2 - in, y1 + i + 1, c);
            out.fill(x1 + in, y2 - 1 - i, x2 - in, y2 - i, c);
        }
    }

    /** A 1-unit outline along {@link #roundFill}'s edge. */
    private static void roundOutline(net.minecraft.client.gui.components.ChatComponent.ChatGraphicsAccess out, int x1, int y1, int x2, int y2, int r, int c) {
        r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (x2 - x1 < 2 || y2 - y1 < 2) return;
        int top = r <= 0 ? 0 : inset(r, 0);
        out.fill(x1 + top, y1, x2 - top, y1 + 1, c);
        out.fill(x1 + top, y2 - 1, x2 - top, y2, c);
        for (int i = 1; i < r; i++) {
            int a = inset(r, i), b = Math.max(a + 1, inset(r, i - 1));
            out.fill(x1 + a, y1 + i, x1 + b, y1 + i + 1, c);
            out.fill(x2 - b, y1 + i, x2 - a, y1 + i + 1, c);
            out.fill(x1 + a, y2 - 1 - i, x1 + b, y2 - i, c);
            out.fill(x2 - b, y2 - 1 - i, x2 - a, y2 - i, c);
        }
        int side = Math.max(1, r);
        out.fill(x1, y1 + side, x1 + 1, y2 - side, c);
        out.fill(x2 - 1, y1 + side, x2, y2 - side, c);
    }

    /** History length for vanilla's 100. */
    public static int history(int vanilla) {
        ChatModule m = active();
        return m != null && m.longHistory.on() ? Math.max(vanilla, 1000) : vanilla;
    }

    public static boolean stackOn() {
        ChatModule m = active();
        return m != null && m.stack.on();
    }

    public static boolean copyOn() {
        ChatModule m = active();
        return m != null && m.copy.on();
    }

    /** The stacked form of a repeated message: the message and a grey [xN]. */
    public static Component stacked(Component message, int count) {
        return message.copy().append(Component.literal(" [x" + count + "]").withStyle(ChatFormatting.GRAY));
    }

    /** Mentions and timestamps for a new line (after stacking). */
    public Component decorate(Component message) {
        try {
            if (highlight.on() || mentionSound.on()) message = mentions(message);
        } catch (Throwable t) {
            Luka.report("chat mentions", t);
        }
        if (timestamps.on()) {
            message = Component.literal("[" + LocalTime.now().format(CLOCK) + "] ").withStyle(ChatFormatting.GRAY).append(message);
        }
        return message;
    }

    private Component mentions(Component message) {
        Pattern name = namePattern();
        if (name == null || !mentioned(message.getString(), name)) return message;
        if (mentionSound.on()) {
            try {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
            } catch (Throwable t) {
                Luka.report("chat mention sound", t);
            }
        }
        return highlight.on() ? mark(message, name) : message;
    }

    private Pattern namePattern() {
        String me;
        try {
            me = mc.getUser().getName();
        } catch (Throwable notReady) {
            return null;
        }
        if (me == null || me.length() < 3) return null;
        if (!me.equals(patternName)) {
            patternName = me;
            pattern = Pattern.compile("(?:(?<=§.)|(?<![A-Za-z0-9_]))" + Pattern.quote(me) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);
        }
        return pattern;
    }

    /** True when someone else wrote the name. A name that is only there as the sender ("name: hi", "<name> hi") does not count. */
    static boolean mentioned(String plain, Pattern name) {
        Matcher m = name.matcher(plain);
        if (!m.find()) return false;
        return !sender(plain, m.start(), m.end()) || m.find();
    }

    private static boolean sender(String text, int start, int end) {
        if (end >= text.length()) return false;
        char next = text.charAt(end);
        if (next == ':' || next == '>') return true;
        if (next == ']') return start <= 1;
        return text.startsWith(" »", end);
    }

    /** The message rebuilt as plain pieces (styles, clicks and hovers kept) with every match of the name in yellow. */
    private static Component mark(Component message, Pattern name) {
        MutableComponent out = Component.empty();
        NickHiderModule.bypass(true);
        try {
            message.visit((FormattedText.StyledContentConsumer<Object>) (style, text) -> {
                Matcher m = name.matcher(text);
                int at = 0;
                while (m.find()) {
                    if (m.start() > at) out.append(Component.literal(text.substring(at, m.start())).setStyle(style));
                    out.append(Component.literal(m.group()).setStyle(style.withColor(ChatFormatting.YELLOW)));
                    // legacy colour codes earlier in this piece would not reach the rest: carry them over
                    String codes = activeCodes(text, m.start());
                    at = m.end();
                    if (at < text.length() && !codes.isEmpty()) {
                        out.append(Component.literal(codes + text.substring(at)).setStyle(style));
                        at = text.length();
                    }
                }
                if (at < text.length()) out.append(Component.literal(text.substring(at)).setStyle(style));
                return Optional.empty();
            }, Style.EMPTY);
        } finally {
            NickHiderModule.bypass(false);
        }
        return out;
    }

    /** The legacy formatting codes still in effect at a position: the last colour, and any styles after it. */
    private static String activeCodes(String text, int end) {
        StringBuilder codes = new StringBuilder();
        for (int i = 0; i + 1 < end; i++) {
            if (text.charAt(i) != '§') continue;
            char code = Character.toLowerCase(text.charAt(++i));
            if (code == 'r') codes.setLength(0);
            else if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) {
                codes.setLength(0);
                codes.append('§').append(code);
            } else codes.append('§').append(code);
        }
        return codes.toString();
    }
}
