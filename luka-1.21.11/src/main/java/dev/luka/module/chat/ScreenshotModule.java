package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.io.File;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Screenshot message: replaces vanilla's "Saved screenshot as ..." chat line with luka's own line and buttons (open the
 * picture, open the folder, copy the file path, delete the file). The open buttons are plain open-file clicks; copy is a
 * copy-to-clipboard click; delete runs a hidden client command, {@code /lukashot remove <id>}, that the Screen mixin answers
 * here and never sends to the server. Ids carry a random per-session tag, so a button on a message from an earlier session
 * cannot delete a different file.
 */
public final class ScreenshotModule extends Module {
    public static final String COMMAND = "lukashot";
    private static final int REMEMBERED = 100;
    private static final long CONFIRM_MS = 10_000L;
    private static final String SESSION = Long.toString(ThreadLocalRandom.current().nextLong(36L * 36 * 36 * 36, 36L * 36 * 36 * 36 * 36), 36);
    static volatile ScreenshotModule instance;

    public final Setting.Toggle fileName = add(new Setting.Toggle("Include file name", false, "Adds the file name to the message; click it to open the picture"));
    public final Setting.Toggle viewButton = add(new Setting.Toggle("View button", true, "A button that opens the picture"));
    public final Setting.Toggle browseButton = add(new Setting.Toggle("Browse button", true, "A button that opens the screenshots folder"));
    public final Setting.Toggle copyButton = add(new Setting.Toggle("Copy button", true, "A button that copies the picture's file path"));
    public final Setting.Toggle removeButton = add(new Setting.Toggle("Remove button", true, "A button that deletes the picture from disk"));
    public final Setting.Toggle askBeforeRemoving = add(new Setting.Toggle("Ask before removing", true, "Removing needs a second click within 10 seconds"));
    public final Setting.Toggle shrink = add(new Setting.Toggle("Shrink PNG files", true, "Re-packs each screenshot smaller without touching a pixel"));

    /** One background thread re-packs new screenshots (a 1080p picture takes about a second of CPU). */
    private static final java.util.concurrent.ExecutorService REPACK = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "luka screenshot repack");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private final Map<String, File> tracked = new LinkedHashMap<>();
    private int counter;
    private String confirmId;
    private long confirmUntil;

    public ScreenshotModule() {
        super("Screenshot Message Enhancer", "UTILITY", "Buttons after the screenshot message: view, folder, copy, remove", true);
        instance = this;
    }

    /** Swaps vanilla's screenshot-saved message for luka's line while the module is on; anything else is returned unchanged. */
    public static Component replace(Component message) {
        ScreenshotModule m = instance;
        if (m == null || !m.enabled() || message == null) return message;
        try {
            File file = savedFile(message);
            if (file == null) return message;
            if (m.shrink.on()) repack(file);
            return m.line(file);
        } catch (Throwable t) {
            Luka.report("screenshot message", t);
            return message;
        }
    }

    /** Re-packs the saved picture in the background (vanilla reports the screenshot after the file is written). */
    private static void repack(File file) {
        REPACK.execute(() -> {
            try {
                long before = file.length();
                if (PngRepack.shrink(file)) Luka.LOG.info("luka: screenshot " + file.getName() + " re-packed " + before + " -> " + file.length() + " bytes");
            } catch (Throwable t) {
                Luka.report("screenshot repack", t);
            }
        });
    }

    private static File savedFile(Component message) {
        if (!(message.getContents() instanceof TranslatableContents tr) || !"screenshot.success".equals(tr.getKey())) return null;
        for (Object arg : tr.getArgs()) {
            if (arg instanceof Component c && c.getStyle().getClickEvent() instanceof ClickEvent.OpenFile open) return open.file();
        }
        return null;
    }

    private synchronized Component line(File file) {
        String id = SESSION + "-" + (++counter);
        tracked.put(id, file);
        if (tracked.size() > REMEMBERED) {
            Iterator<String> oldest = tracked.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        File absolute = file.getAbsoluteFile();
        MutableComponent out = Component.literal("Screenshot taken").withStyle(ChatFormatting.GRAY);
        if (fileName.on()) {
            out.append(" ").append(Component.literal(file.getName()).withStyle(Style.EMPTY.withUnderlined(true)
                    .withClickEvent(new ClickEvent.OpenFile(absolute))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("Open this picture")))));
        }
        if (viewButton.on()) button(out, "View", ChatFormatting.GREEN, "Open " + file.getName(), new ClickEvent.OpenFile(absolute));
        File folder = absolute.getParentFile();
        if (browseButton.on() && folder != null) button(out, "Browse", ChatFormatting.YELLOW, folder.getPath(), new ClickEvent.OpenFile(folder));
        if (copyButton.on()) button(out, "Copy", ChatFormatting.AQUA, "Copy the file path", new ClickEvent.CopyToClipboard(absolute.getPath()));
        if (removeButton.on()) button(out, "Remove", ChatFormatting.RED, "Delete this picture from disk",
                new ClickEvent.RunCommand("/" + COMMAND + " remove " + id));
        return out;
    }

    private static void button(MutableComponent line, String label, ChatFormatting colour, String hover, ClickEvent click) {
        line.append(" ");
        line.append(Component.literal("[" + label + "]").withStyle(Style.EMPTY.withColor(colour).withBold(true)
                .withClickEvent(click).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))));
    }

    /** A chat click ran a command: true when it was luka's hidden screenshot command (then it is not sent to the server). */
    public static boolean command(String command) {
        if (command == null) return false;
        String c = command.startsWith("/") ? command.substring(1) : command;
        if (!c.startsWith(COMMAND + " ")) return false;
        ScreenshotModule m = instance;
        if (m == null) return true;
        try {
            String[] parts = c.split(" ");
            if (parts.length == 3 && parts[1].equals("remove")) m.remove(parts[2]);
        } catch (Throwable t) {
            Luka.report("screenshot button", t);
        }
        return true;
    }

    private synchronized void remove(String id) {
        File file = tracked.get(id);
        if (file == null) {
            say(Component.literal("That screenshot is no longer tracked").withStyle(ChatFormatting.GRAY));
            return;
        }
        long now = System.currentTimeMillis();
        if (askBeforeRemoving.on() && !(id.equals(confirmId) && now < confirmUntil)) {
            confirmId = id;
            confirmUntil = now + CONFIRM_MS;
            say(Component.literal("Click Remove again within 10 seconds to delete " + file.getName()).withStyle(ChatFormatting.GRAY));
            return;
        }
        confirmId = null;
        tracked.remove(id);
        boolean gone = file.delete() || !file.exists();
        say(Component.literal(gone ? "Deleted " + file.getName() : "Could not delete " + file.getName())
                .withStyle(gone ? ChatFormatting.GRAY : ChatFormatting.RED));
    }

    private void say(Component c) {
        try {
            mc.gui.getChat().addMessage(c);
        } catch (Throwable t) {
            Luka.report("screenshot message", t);
        }
    }
}
