package dev.luka.discord;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.multiplayer.ServerData;

/**
 * Discord status: luka on your Discord profile while you play, as the luka launcher shows it on 1.8.9 ("luka 0.1.0 · 26.3",
 * then "Playing on <server>" / "Singleplayer" / "In the menus", with Website and Discord buttons). Talks to the Discord app
 * directly over its local pipe, on its own thread, so a missing or slow Discord never holds up a frame.
 */
public final class DiscordStatusModule extends Module {
    static final String APP_ID = "1575546703149535485";
    static final String SITE = "https://client.luka.wtf", INVITE = "https://discord.gg/7gsx7KMT5E", LOGO = "luka-logo";

    private final Setting.Toggle server = add(new Setting.Toggle("Show server", true, "The server you are on; off shows only \"Multiplayer\""));
    private final Setting.Toggle version = add(new Setting.Toggle("Show version", true, "luka's and Minecraft's version"));
    private final Setting.Toggle buttons = add(new Setting.Toggle("Show buttons", true, "Website and Discord buttons on your profile"));

    private final long started = System.currentTimeMillis() / 1000L;
    private volatile String wanted;   // activity JSON the worker should show, null for none
    private Thread worker;
    private static final boolean NO_DISCORD = Boolean.getBoolean("luka.noDiscord");

    public DiscordStatusModule() {
        super("Discord Status", "UTILITY", "Shows luka and where you play on your Discord profile", true);
    }

    @Override
    public void tick() {
        // -Dluka.noDiscord=true (the test rigs pass it): never talk to the Discord app, whatever the settings say
        if (NO_DISCORD) return;
        wanted = enabled() ? activity() : null;
        if (worker == null) {
            worker = new Thread(this::run, "luka Discord status");
            worker.setDaemon(true);
            worker.start();
        }
    }

    private String where() {
        if (mc.level == null) return "In the menus";
        if (mc.hasSingleplayerServer()) return "Singleplayer";
        ServerData data = mc.getCurrentServer();
        if (!server.on() || data == null || dev.luka.Luka.streamerMode()) return "Multiplayer";
        return "Playing on " + data.ip;
    }

    private String activity() {
        StringBuilder a = new StringBuilder("{");
        if (version.on()) a.append("\"details\":").append(DiscordIpc.quote("luka " + Luka.VERSION + " · 1.21.11")).append(',');
        a.append("\"state\":").append(DiscordIpc.quote(where())).append(',');
        a.append("\"timestamps\":{\"start\":").append(started).append("},");
        a.append("\"assets\":{\"large_image\":").append(DiscordIpc.quote(LOGO)).append(",\"large_text\":\"luka client\"}");
        if (buttons.on()) {
            a.append(",\"buttons\":[{\"label\":\"Website\",\"url\":").append(DiscordIpc.quote(SITE))
                    .append("},{\"label\":\"Discord\",\"url\":").append(DiscordIpc.quote(INVITE)).append("}]");
        }
        return a.append('}').toString();
    }

    /** Worker: connect when Discord is there, send the activity when it changes, read Discord's replies, retry every 15 s. */
    private void run() {
        DiscordIpc ipc = null;
        String shown = "";
        long nextTry = 0;
        while (true) {
            try {
                String want = wanted;
                if (ipc != null && !ipc.alive()) {
                    ipc.close();
                    ipc = null;
                    shown = "";
                }
                if (ipc == null && want != null && System.currentTimeMillis() >= nextTry) {
                    ipc = DiscordIpc.connect(APP_ID);
                    if (ipc == null) nextTry = System.currentTimeMillis() + 15_000;
                }
                if (ipc != null) {
                    String key = want == null ? "" : want;
                    if (!key.equals(shown)) {
                        ipc.setActivity(want);
                        shown = key;
                    }
                    ipc.pump();
                }
                Thread.sleep(1000);
            } catch (InterruptedException stop) {
                return;
            } catch (Throwable t) {
                if (ipc != null) ipc.close();
                ipc = null;
                shown = "";
                nextTry = System.currentTimeMillis() + 15_000;
            }
        }
    }
}
