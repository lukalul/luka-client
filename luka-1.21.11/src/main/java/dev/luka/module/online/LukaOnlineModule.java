package dev.luka.module.online;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * Luka Online: the client's link to luka's service. Other luka players show the luka mark beside their nametag, you get
 * a friends list with friend requests and messages, and friends see that you are online (and where). Switching the card
 * off stops all contact with the service. Luka players also wear their luka cape (chosen in the cape screen). Port of
 * 1.8.9's LukaOnlineModule without pings (off in the live client).
 */
public final class LukaOnlineModule extends Module {
    private static LukaOnlineModule instance;

    private final Setting.Toggle icons = add(new Setting.Toggle("Show luka icon on nametags", true,
            "A small luka mark beside the nametag of every other luka player"));
    private final Setting.Toggle alerts = add(new Setting.Toggle("Friend alerts in chat", true,
            "A chat line when a friend comes online, sends a request or a message"));
    private final Setting.Toggle share = add(new Setting.Toggle("Show friends my server", true,
            "Friends see which server you are on (and can join it); off: only that you are online"));
    private final Setting.Toggle streamer = add(new Setting.Toggle("Streamer mode", false,
            "Friends cannot see your server and friend alerts stay out of the chat"));
    private final Setting.Toggle capes = add(new Setting.Toggle("Show luka capes", true,
            "Show the capes luka players wear (their rank's cape, or one given to them), yours included; you choose yours in Capes. A Minecraft cape always shows instead of a luka cape."));
    private final Setting.Key friendsKey = add(new Setting.Key("Friends key", 0, ""));
    private final Setting.Key capesKey = add(new Setting.Key("Capes key", 0, "Opens the cape screen (also a button in Friends)"));

    public LukaOnlineModule() {
        super("Luka Online", "UTILITY", "Friends, messages and the luka mark over luka players", true);
        instance = this;
    }

    static LukaOnlineModule get() { return instance; }

    public boolean showIcons() { return icons.on(); }
    public boolean friendAlerts() { return alerts.on() && !streamer.on(); }
    public boolean shareServer() { return share.on() && !streamer.on(); }
    public boolean showCapes() { return capes.on(); }

    /** True while Streamer mode is on (for other mods that show the server address). */
    public static boolean streamerMode() {
        LukaOnlineModule m = instance;
        return m != null && m.enabled() && m.streamer.on();
    }

    /** The Friends key works while the card is off too (the screen then says so), as on 1.8.9. */
    @Override
    public boolean onKey(int code) {
        if (code == 0 || mc.level == null || mc.screen != null) return false;
        if (code == friendsKey.code()) {
            mc.setScreen(new FriendsScreen(null));
            return true;
        }
        if (code == capesKey.code()) {
            mc.setScreen(new CosmeticsScreen(null));
            return true;
        }
        return false;
    }

    @Override
    public void tick() {
        if (!enabled()) return;
        try {
            LukaNet.tick(this);
        } catch (Throwable t) {
            Luka.report("luka online", t);
        }
    }
}
