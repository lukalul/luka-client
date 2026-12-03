package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Eight chat and command hotkeys with a shared cooldown, so a held or mashed key cannot spam the server. Each macro is a
 * line of text (a leading / makes it a command) and a key; placeholders {x} {y} {z} {name} {health} are filled in when
 * it is sent. Outside menus the keys arrive through {@link #onKey}; in menus (when allowed) through the chat batch's
 * keyboard and mouse mixins.
 */
public final class ChatMacrosModule extends Module {
    /** Longest chat line the server takes. */
    private static final int MAX_LENGTH = 256;
    static volatile ChatMacrosModule instance;

    public final Setting.Text[] macros = new Setting.Text[8];
    public final Setting.Key[] keys = new Setting.Key[8];
    public final Setting.Slider cooldown;
    public final Setting.Toggle sendInMenus;
    public final Setting.Toggle showBlocked;

    private long lastSent;

    public ChatMacrosModule() {
        super("Chat Macros", "UTILITY", "Send preset chat messages or /commands with a key", true);
        for (int i = 0; i < macros.length; i++) {
            String tip = i == 0
                    ? "Send preset chat messages or /commands with a key; placeholders: {x} {y} {z} {name} {health}"
                    : "Text sent by Macro " + (i + 1) + "; leave empty to disable this slot";
            macros[i] = add(new Setting.Text("Macro " + (i + 1), "", MAX_LENGTH, tip));
            keys[i] = add(new Setting.Key("Macro " + (i + 1) + " key", 0, "The key that sends this macro"));
        }
        cooldown = add(new Setting.Slider("Cooldown (ms)", 1000f, 200f, 5000f, 100f, "Shared delay between two macro sends"));
        sendInMenus = add(new Setting.Toggle("Send in menus", false, "Allow macro keys while a menu or chat screen is open"));
        showBlocked = add(new Setting.Toggle("Show a message when a macro is blocked by the cooldown", false,
                ""));
        instance = this;
    }

    @Override
    public boolean onKey(int code) {
        return enabled() && press(code);
    }

    /** A key or mouse button went down while a screen is open. */
    public static void inMenu(int code) {
        ChatMacrosModule m = instance;
        if (m == null || !m.enabled() || !m.sendInMenus.on() || code == 0) return;
        try {
            m.press(code);
        } catch (Throwable t) {
            Luka.report("chat macros menu key", t);
        }
    }

    /** Sends the first non-empty macro bound to this code; true when one was bound (sent or blocked). */
    private boolean press(int code) {
        if (code == 0 || mc.player == null || mc.level == null) return false;
        for (int i = 0; i < macros.length; i++) {
            if (keys[i].code() != code) continue;
            String source = macros[i].get();
            if (source == null || source.isEmpty()) continue;
            long now = System.currentTimeMillis();
            if (lastSent != 0L && now >= lastSent && now - lastSent < (long) cooldown.get().floatValue()) {
                if (showBlocked.on()) mc.gui.setOverlayMessage(Component.literal("Chat macro blocked by cooldown"), false);
                return true;
            }
            String message = expand(source, Mth.floor(mc.player.getX()), Mth.floor(mc.player.getY()), Mth.floor(mc.player.getZ()),
                    mc.getUser().getName(), mc.player.getHealth());
            if (message.isEmpty()) continue;
            if (message.startsWith("/")) mc.player.connection.sendCommand(message.substring(1));
            else mc.player.connection.sendChat(message);
            lastSent = now;
            return true;
        }
        return false;
    }

    /** Fills in the placeholders and strips colour codes and control characters; "" when nothing is left to send. */
    static String expand(String text, int x, int y, int z, String name, float health) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder filled = new StringBuilder(text.length());
        for (int i = 0; i < text.length();) {
            int end = text.charAt(i) == '{' ? text.indexOf('}', i + 1) : -1;
            String value = null;
            if (end > i && (i == 0 || text.charAt(i - 1) != '{')) {
                switch (text.substring(i + 1, end)) {
                    case "x" -> value = Integer.toString(x);
                    case "y" -> value = Integer.toString(y);
                    case "z" -> value = Integer.toString(z);
                    case "name" -> value = name == null ? "" : name;
                    case "health" -> value = health == (long) health ? Long.toString((long) health) : Float.toString(health);
                    default -> { }
                }
            }
            if (value == null) filled.append(text.charAt(i++));
            else {
                filled.append(value);
                i = end + 1;
            }
        }
        String result = filled.toString();
        StringBuilder clean = new StringBuilder(Math.min(MAX_LENGTH, result.length()));
        for (int i = 0; i < result.length() && clean.length() < MAX_LENGTH; i++) {
            char c = result.charAt(i);
            if (c == '§') {
                if (i + 1 < result.length()) i++;
                continue;
            }
            if (Character.isISOControl(c)) continue;
            if (Character.isHighSurrogate(c) && i + 1 < result.length() && Character.isLowSurrogate(result.charAt(i + 1))) {
                if (clean.length() + 2 > MAX_LENGTH) break;
                clean.append(c).append(result.charAt(++i));
            } else if (!Character.isSurrogate(c)) clean.append(c);
        }
        String value = clean.toString();
        return value.trim().isEmpty() || value.trim().equals("/") ? "" : value;
    }
}
