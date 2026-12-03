package dev.luka.module.online;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.luka.Luka;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.ProfileKeyPair;
import net.minecraft.world.entity.player.ProfilePublicKey;

/**
 * The client's link to luka's online service (port of 1.8.9's dev.cbui.social.LukaNet, same API and replies): signs in,
 * tells the service you are online (and on which server), asks which players around you use luka (and their rank), keeps
 * the friends list and the messages. Nothing here ever blocks the game: every request runs on one background thread and
 * the game only reads what has already arrived. If the service cannot be reached the client retries later.
 *
 * The service is https://api.luka.wtf unless config/luka-network.json ({"api": "http://127.0.0.1:8787"}), the system
 * property luka.api or the environment variable LUKA_API says otherwise (the last two win over the file).
 * Capes: each player's cape comes with the lookup (and mine with the sign-in); the cape screen asks for the catalogue.
 * Left out from 1.8.9 (switched off in the live client): pings.
 */
public final class LukaNet {
    public static final String DEFAULT_API = "https://api.luka.wtf";
    public static final int MESSAGE_MAX = SafeText.MESSAGE_MAX;
    private static final int MAX_CONVERSATIONS = 300;

    /** What is known about one luka user. */
    public static final class Info {
        /** {@code cape} is the id of the cape they wear ("" for none); {@code capeRef} has its picture, or is null. */
        public final String uuid, name, rank, cape;
        public final CapeRef capeRef;

        Info(String uuid, String name, String rank, CapeRef capeRef) {
            this.uuid = uuid;
            this.name = name;
            this.rank = rank;
            this.capeRef = capeRef;
            this.cape = capeRef == null ? "" : capeRef.id;
        }
    }

    /** A cape the service hands out: its id, its picture (the SHA-256 of the PNG the service serves) and its animation. */
    public static final class CapeRef {
        public final String id, name, art;
        public final int frames, frameMs;

        CapeRef(String id, String name, String art, int frames, int frameMs) {
            this.id = id;
            this.name = name;
            this.art = art;
            this.frames = frames;
            this.frameMs = frameMs;
        }

        /** Where the picture is on luka's service (built from the hash, never from an address in the reply). */
        public String path() { return "/v1/cosmetics/art/" + art + ".png"; }

        /** The service's cape object, or null (no cape, a service that sends none, or anything unusable). */
        static CapeRef parse(JsonElement e) {
            if (e == null || !e.isJsonObject()) return null;
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id"), art = str(o, "art").toLowerCase(java.util.Locale.ROOT);
            if (!id.matches("[A-Za-z0-9_]{1,32}") || !art.matches("[0-9a-f]{64}")) return null;
            int frames = num(o, "frames", 1), ms = num(o, "frameMs", 100);
            if (frames < 1 || frames > 64) return null;
            String name = SafeText.safeText(str(o, "name"), 40);
            return new CapeRef(id, name.isEmpty() ? id : name, art, frames, Math.max(20, Math.min(10_000, ms)));
        }
    }

    /** One cape of the catalogue, as this account sees it. */
    public static final class CapeEntry {
        public final String id, name;
        /** "rank", "gift", "purchase", or "" (not owned and no rank gives it). */
        public final String kind;
        public final boolean owned, animated;
        public final CapeRef ref;

        CapeEntry(CapeRef ref, boolean animated, boolean owned, String kind) {
            this.ref = ref;
            this.id = ref.id;
            this.name = ref.name;
            this.animated = animated;
            this.owned = owned;
            this.kind = kind;
        }
    }

    /** One row of the friends screen. */
    public static final class Person {
        public final String uuid, name, rank, server;
        public final boolean online;

        Person(JsonObject o) {
            uuid = SafeText.uuidOrEmpty(str(o, "uuid"));
            name = SafeText.playerName(str(o, "name"));
            rank = str(o, "rank");
            server = SafeText.serverAddress(str(o, "server"));
            online = o.has("online") && o.get("online").isJsonPrimitive() && o.get("online").getAsBoolean();
        }
    }

    /** The friends, incoming requests and requests I sent, as last received. */
    public static final class FriendsData {
        public final List<Person> friends, incoming, outgoing;

        FriendsData(List<Person> f, List<Person> i, List<Person> o) {
            friends = f;
            incoming = i;
            outgoing = o;
        }
    }

    /** One direct message between me and a friend. */
    public static final class Message {
        public final long id, ts;
        public final String from, to, text;

        Message(JsonObject o) {
            id = o.has("id") ? o.get("id").getAsLong() : 0;
            ts = o.has("ts") ? o.get("ts").getAsLong() : 0;
            from = SafeText.uuidOrEmpty(str(o, "from"));
            to = SafeText.uuidOrEmpty(str(o, "to"));
            text = SafeText.safeText(str(o, "text"), MESSAGE_MAX);
        }
    }

    /** What the render thread reads, keyed by the UUID object so a lookup per player per frame builds no strings. */
    private record Cached(Info info, long at) { } // info null: known not to be a luka user

    private static final long FOUND_TTL = 60_000L, MISSING_TTL = 180_000L;
    private static final int KNOWN_MAX = 4000;
    /** How long a player once seen as a luka user keeps the logo while the service says they are not online. */
    private static final long STICKY_MS = 30 * 60_000L;
    private static final Map<UUID, Long> missingSince = new ConcurrentHashMap<>();

    private static final Map<UUID, Cached> known = new ConcurrentHashMap<>();
    private static final Set<UUID> wanted = ConcurrentHashMap.newKeySet();
    private static final Set<String> lastOnline = new HashSet<>();
    private static final List<Component> notices = Collections.synchronizedList(new ArrayList<>());

    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "luka-net");
        t.setDaemon(true);
        return t;
    });

    private static volatile String token;
    private static volatile Info self;
    private static volatile UUID selfUuid;
    private static volatile FriendsData friends = new FriendsData(List.of(), List.of(), List.of());
    private static volatile String status = "Not connected";
    /** The service refused a sign-in and this account has no real login token (an offline account). */
    private static volatile boolean needsMicrosoft;
    private static volatile boolean loginRefused;
    private static volatile String lastAction = "";
    private static volatile boolean friendsLoaded, fastFriends;
    private static volatile String apiBase;

    /** Conversations by the friend's uuid; guarded by itself. */
    private static final Map<String, List<Message>> conversations = new HashMap<>();
    private static final Map<String, Integer> unreadCount = new HashMap<>();
    private static volatile long lastMessageId, nextMessages;
    private static volatile boolean busyMessages, messagesLoaded;
    private static volatile String openChat = "";

    private static volatile List<CapeEntry> capeCatalog = List.of();
    private static volatile String capeSelected = "";
    private static volatile boolean capesLoaded, busyCapes;
    /** The service answered 404 to the cosmetics calls: it has no capes yet (asked again only after the next sign-in). */
    private static volatile boolean capesUnavailable;
    private static volatile long nextCapes;
    private static final String NO_CAPES = "Capes are not on luka online yet";

    private static volatile long nextSession, nextHeartbeat, nextFriends, nextScan, nextLookup;
    /** How often the service wants to hear that this player is still online (it says so at sign-in). */
    private static volatile long heartbeatMs = 30_000L;
    private static volatile long backoff = 10_000L;
    private static volatile boolean signingIn, busyHeartbeat, busyFriends, busyLookup;

    private LukaNet() { }

    // ---- read side (render and UI threads)

    /** The luka user behind this player, or null when they do not use luka (or it is not known yet: a lookup is queued). */
    public static Info info(UUID id) {
        Map<String, Info> replayed = replayInfo;
        if (replayed != null) return id == null ? null : replayed.get(id.toString()); // a replay shows what was shown when it was recorded
        if (id == null || token == null) return null; // not signed in: nobody is known and nothing is queued
        if (id.equals(selfUuid)) return self;
        Cached c = known.get(id);
        if (c == null || System.currentTimeMillis() - c.at > (c.info == null ? MISSING_TTL : FOUND_TTL)) wanted.add(id);
        return c == null ? null : c.info;
    }

    // ---- replays (SubFrame, by class name): the luka users shown while recording, so a replay shows the same rank
    // icons and capes instead of asking the service at playback time (2026-12-03 report: the luka logo of the other
    // player vanished near the end of a replay; it was looked up live)

    private static volatile Map<String, Info> replayInfo;
    private static String lastCaptured;
    private static long lastCaptureAt, lastFullAt;

    /** Recording: the luka users among the players in the world now, as JSON, when it changed (and every 10 s); else null. */
    public static String replayCapture() {
        long now = System.currentTimeMillis();
        if (now - lastCaptureAt < 500L) return null;
        lastCaptureAt = now;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || replayInfo != null) return null;
        JsonObject all = new JsonObject();
        for (AbstractClientPlayer p : mc.level.players()) {
            Info i = info(p.getUUID());
            if (i == null) continue;
            JsonObject e = new JsonObject();
            e.addProperty("n", i.name);
            e.addProperty("r", i.rank);
            if (i.capeRef != null) {
                JsonObject c = new JsonObject();
                c.addProperty("id", i.capeRef.id);
                c.addProperty("name", i.capeRef.name);
                c.addProperty("art", i.capeRef.art);
                c.addProperty("frames", i.capeRef.frames);
                c.addProperty("frameMs", i.capeRef.frameMs);
                e.add("c", c);
            }
            all.add(p.getUUID().toString(), e);
        }
        String text = all.toString();
        if (text.length() > 60_000) return null;
        if (text.equals(lastCaptured) && now - lastFullAt < 10_000L) return null;
        lastCaptured = text;
        lastFullAt = now;
        return text;
    }

    /** Playback: from now on luka shows exactly these users (one recorded snapshot). */
    public static void replayApply(String json) {
        Map<String, Info> map = new HashMap<>();
        try {
            JsonObject all = JsonParser.parseString(json).getAsJsonObject();
            for (Map.Entry<String, JsonElement> en : all.entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                JsonObject e = en.getValue().getAsJsonObject();
                map.put(en.getKey(), new Info(en.getKey(), SafeText.playerName(str(e, "n")), str(e, "r"), CapeRef.parse(e.get("c"))));
            }
        } catch (RuntimeException bad) {
            return; // a damaged record changes nothing
        }
        replayInfo = map;
    }

    /** The replay closed: back to the live service. */
    public static void replayEnd() {
        replayInfo = null;
        lastCaptured = null;
    }

    public static Info self() { return self; }
    public static boolean connected() { return token != null; }
    public static boolean needsMicrosoftAccount() { return needsMicrosoft; }
    public static String status() { return status; }
    public static String lastAction() { return lastAction; }
    public static FriendsData friends() { return friends; }
    public static boolean friendsLoaded() { return friendsLoaded; }

    /** The friends screen asks for quicker refreshes while it is open. */
    public static void fastFriends(boolean on) {
        fastFriends = on;
        if (on) nextFriends = 0;
    }

    // ---- direct messages

    /** The conversation with this friend, oldest first. */
    public static List<Message> conversation(String uuid) {
        synchronized (conversations) {
            List<Message> list = conversations.get(uuid);
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        }
    }

    public static int unread(String uuid) {
        synchronized (conversations) {
            return unreadCount.getOrDefault(uuid, 0);
        }
    }

    public static int totalUnread() {
        int sum = 0;
        synchronized (conversations) {
            for (int n : unreadCount.values()) sum += n;
        }
        return sum;
    }

    /** The message screen reports which friend it shows: that conversation counts as read and refreshes faster. */
    public static void openChat(String uuid) {
        openChat = uuid == null ? "" : uuid;
        if (!openChat.isEmpty()) {
            synchronized (conversations) { unreadCount.remove(openChat); }
            nextMessages = 0;
        }
    }

    /** Sends a message to a friend (in the background; it appears in the conversation when the service has it). */
    public static void sendMessage(String toUuid, String text) {
        String clean = SafeText.safeText(text, MESSAGE_MAX);
        if (clean.isEmpty() || token == null) return;
        lastAction = "...";
        worker.execute(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("to", toUuid);
                body.addProperty("text", clean);
                call("POST", "/v1/messages", body);
                lastAction = "";
                nextMessages = 0;
            } catch (ApiException e) {
                lastAction = e.getMessage();
            } catch (Exception e) {
                lastAction = "Could not reach luka online";
            }
        });
    }

    private static void refreshMessages() {
        try {
            JsonObject reply = call("GET", "/v1/messages?after=" + lastMessageId, null);
            JsonArray array = reply.getAsJsonArray("messages");
            Info me = self;
            boolean quiet = !messagesLoaded; // the first load is history: no alerts for it
            int shown = 0, hidden = 0;
            if (array != null && me != null) {
                for (JsonElement e : array) {
                    Message m; // each message on its own: one the game cannot read is skipped
                    try {
                        if (e == null || !e.isJsonObject()) continue;
                        m = new Message(e.getAsJsonObject());
                    } catch (RuntimeException bad) {
                        continue;
                    }
                    if (m.id <= lastMessageId) continue;
                    lastMessageId = m.id;
                    if (m.text.isEmpty() || m.from.isEmpty() || m.to.isEmpty()) continue;
                    boolean incoming = m.to.equals(me.uuid);
                    if (!incoming && !m.from.equals(me.uuid)) continue; // not mine
                    String other = incoming ? m.from : m.to;
                    boolean alert = incoming && !quiet && !other.equals(openChat);
                    synchronized (conversations) {
                        List<Message> list = conversations.get(other);
                        if (list == null) {
                            if (conversations.size() >= MAX_CONVERSATIONS) continue;
                            list = new ArrayList<>();
                            conversations.put(other, list);
                        }
                        list.add(m);
                        if (list.size() > 200) list.remove(0);
                        if (alert) unreadCount.merge(other, 1, Integer::sum);
                    }
                    if (alert) {
                        // a burst of messages shows a few lines and a count, not a wall of chat
                        if (shown < 3) {
                            notices.add(prefix().append(white(nameOf(other))).append(gray(": ")).append(white(m.text)));
                            shown++;
                        } else {
                            hidden++;
                        }
                    }
                }
            }
            if (hidden > 0) notices.add(prefix().append(gray(hidden + " more message" + (hidden == 1 ? "" : "s") + " in Friends")));
            messagesLoaded = true;
        } catch (Exception ignored) {
            // tried again on the next round
        } finally {
            nextMessages = System.currentTimeMillis() + (openChat.isEmpty() ? 9_000L : 2_000L);
            busyMessages = false;
        }
    }

    private static String nameOf(String uuid) {
        for (Person p : friends.friends) if (p.uuid.equals(uuid)) return p.name;
        return "a friend";
    }

    // ---- capes

    public static List<CapeEntry> capes() { return capeCatalog; }
    /** The id of the cape I wear ("" = none). */
    public static String selectedCape() { return capeSelected; }
    public static boolean capesLoaded() { return capesLoaded; }
    /** True when luka online answered that it has no capes: the cape screen says so. */
    public static boolean capesUnavailable() { return capesUnavailable; }

    /**
     * Asks for the catalogue, the capes this account owns and the one it wears (the cape screen calls this). A 404 is
     * remembered until the next sign-in; other failures wait 15 seconds before the next try.
     */
    public static void refreshCapes() {
        if (token == null || busyCapes || capesUnavailable || System.currentTimeMillis() < nextCapes) return;
        busyCapes = true;
        nextCapes = System.currentTimeMillis() + 15_000L;
        worker.execute(() -> {
            try {
                JsonObject catalogue = call("GET", "/v1/cosmetics/catalogue", null);
                JsonObject mine = call("GET", "/v1/me/cosmetics", null);
                Map<String, String> owned = new HashMap<>();
                JsonElement ownedEl = mine.get("owned");
                if (ownedEl != null && ownedEl.isJsonArray()) {
                    for (JsonElement e : ownedEl.getAsJsonArray()) {
                        if (e != null && e.isJsonObject()) owned.put(str(e.getAsJsonObject(), "id"), str(e.getAsJsonObject(), "source"));
                    }
                }
                List<CapeEntry> list = new ArrayList<>();
                JsonElement all = catalogue.get("cosmetics");
                if (all != null && all.isJsonArray()) {
                    for (JsonElement e : all.getAsJsonArray()) {
                        if (e == null || !e.isJsonObject()) continue;
                        JsonObject o = e.getAsJsonObject();
                        if (o.has("kind") && !"cape".equals(str(o, "kind"))) continue;
                        CapeRef ref = CapeRef.parse(o);
                        if (ref == null) continue;
                        boolean forRanks = o.has("ranks") && o.get("ranks").isJsonArray() && o.getAsJsonArray("ranks").size() > 0;
                        String source = owned.get(ref.id);
                        boolean animated = "true".equals(str(o, "animated")) || ref.frames > 1;
                        list.add(new CapeEntry(ref, animated, source != null, source != null ? source : forRanks ? "rank" : ""));
                    }
                }
                CapeRef worn = CapeRef.parse(equippedCape(mine));
                capeSelected = worn == null ? "" : worn.id;
                Info me = self;
                if (me != null) self = new Info(me.uuid, me.name, me.rank, worn);
                capeCatalog = list;
                capesLoaded = true;
            } catch (ApiException e) {
                if (e.code == 404) {
                    capesUnavailable = true;
                    capesLoaded = true;
                }
            } catch (Exception ignored) {
                // the screen keeps what it had
            } finally {
                busyCapes = false;
            }
        });
    }

    private static JsonElement equippedCape(JsonObject reply) {
        JsonElement equipped = reply.get("equipped");
        return equipped != null && equipped.isJsonObject() ? equipped.getAsJsonObject().get("cape") : null;
    }

    /** Wears this cape on my account (null = no cape). Others see it after their next lookup, I see it at once. */
    public static void equipCape(String id) {
        if (token == null) return;
        String previous = capeSelected;
        capeSelected = id == null ? "" : id; // shown at once; put back if the service says no
        lastAction = "...";
        worker.execute(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("slot", "cape");
                if (id == null) body.add("id", com.google.gson.JsonNull.INSTANCE);
                else body.addProperty("id", id);
                JsonObject reply = call("POST", "/v1/me/equip", body);
                CapeRef worn = CapeRef.parse(equippedCape(reply));
                capeSelected = worn == null ? "" : worn.id;
                Info me = self;
                if (me != null) self = new Info(me.uuid, me.name, me.rank, worn);
                lastAction = id == null ? "Cape removed" : "Cape changed";
            } catch (ApiException e) {
                capeSelected = previous;
                if (e.code == 404) capesUnavailable = true;
                lastAction = e.code == 404 ? NO_CAPES : e.getMessage();
            } catch (Exception e) {
                capeSelected = previous;
                lastAction = "Could not reach luka online";
            }
        });
    }

    // ---- friend actions (run in the background; the list refreshes right after)

    public static void sendRequest(String name) { action("request", "name", name, "Request sent to " + name); }
    public static void accept(Person p) { action("accept", "uuid", p.uuid, "You and " + p.name + " are friends now"); }
    public static void decline(Person p) { action("decline", "uuid", p.uuid, "Request removed"); }
    public static void remove(Person p) { action("remove", "uuid", p.uuid, p.name + " removed from your friends"); }

    private static void action(String what, String key, String value, String done) {
        lastAction = "...";
        worker.execute(() -> {
            try {
                JsonObject body = new JsonObject();
                body.addProperty(key, value);
                JsonObject reply = call("POST", "/v1/friends/" + what, body);
                lastAction = "friends".equals(str(reply, "state")) ? "You are friends now" : done;
                nextFriends = 0;
            } catch (ApiException e) {
                lastAction = e.getMessage();
            } catch (Exception e) {
                lastAction = "Could not reach luka online";
            }
        });
    }

    // ---- the tick (client thread)

    /** Every client tick while Luka Online is on: schedules the background work that is due and shows pending alerts. */
    static void tick(LukaOnlineModule module) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        try {
            if (token == null) {
                User user = mc.getUser();
                if (now >= nextSession && !signingIn && user != null && user.getProfileId() != null) {
                    signingIn = true;
                    String id = user.getProfileId().toString(), name = user.getName(), access = user.getAccessToken();
                    UUID uuid = user.getProfileId();
                    worker.execute(() -> signIn(uuid, id, name, access));
                }
                return;
            }
            if (now >= nextHeartbeat && !busyHeartbeat) {
                busyHeartbeat = true;
                String server = module.shareServer() ? currentServer(mc) : null;
                worker.execute(() -> heartbeat(server));
            }
            if (now >= nextFriends && !busyFriends) {
                busyFriends = true;
                worker.execute(LukaNet::refreshFriends);
            }
            if (now >= nextMessages && !busyMessages && self != null) {
                busyMessages = true;
                worker.execute(LukaNet::refreshMessages);
            }
            if (now >= nextScan) {
                nextScan = now + 2000L;
                scanPlayers(mc);
            }
            if (now >= nextLookup && !wanted.isEmpty() && !busyLookup) {
                nextLookup = now + 1500L;
                busyLookup = true;
                List<UUID> batch = takeBatch(40);
                worker.execute(() -> lookup(batch));
            }
            if (!module.friendAlerts()) {
                notices.clear();
            } else if (!notices.isEmpty() && mc.player != null) {
                synchronized (notices) {
                    for (Component line : notices) mc.player.displayClientMessage(line, false);
                    notices.clear();
                }
            }
        } catch (Throwable error) {
            Luka.report("luka online tick", error);
        }
    }

    static String currentServer(Minecraft mc) {
        if (mc.level == null || mc.hasSingleplayerServer()) return null;
        ServerData data = mc.getCurrentServer();
        return data == null ? null : data.ip;
    }

    private static void scanPlayers(Minecraft mc) {
        if (mc.level == null) return;
        long now = System.currentTimeMillis();
        List<UUID> found = new ArrayList<>();
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            for (PlayerInfo i : connection.getOnlinePlayers()) {
                if (i.getProfile() != null && i.getProfile().id() != null) found.add(i.getProfile().id());
            }
        }
        for (AbstractClientPlayer p : mc.level.players()) if (p != mc.player) found.add(p.getUUID());
        for (UUID id : found) {
            if (id.equals(selfUuid)) continue;
            Cached c = known.get(id);
            if (c == null || now - c.at > (c.info == null ? MISSING_TTL : FOUND_TTL)) wanted.add(id);
        }
        // a long session on a big server sees many thousands of players: past KNOWN_MAX, entries for players who are not
        // around and are old enough to be looked up again anyway are dropped (the render thread only reads current ones)
        if (known.size() > KNOWN_MAX) {
            java.util.Set<UUID> here = new java.util.HashSet<>(found);
            known.entrySet().removeIf(e -> !here.contains(e.getKey()) && now - e.getValue().at() > MISSING_TTL);
        }
    }

    private static List<UUID> takeBatch(int max) {
        List<UUID> batch = new ArrayList<>();
        for (Iterator<UUID> it = wanted.iterator(); it.hasNext() && batch.size() < max; ) {
            batch.add(it.next());
            it.remove();
        }
        return batch;
    }

    // ---- background work

    /**
     * Verified sign-in, as on 1.8.9: the service hands out a one-time server id; the game proves the account with its
     * Mojang player certificate (signs the server id) and its Mojang-signed textures property, or, when that is not
     * available, joins the server id at Mojang's session service the way it does for an online-mode server. The access
     * token only ever goes to Mojang (through the game's own session service), never to luka.
     */
    private static void signIn(UUID profileId, String uuid, String name, String accessToken) {
        try {
            String serverId = null;
            JsonObject start = new JsonObject();
            start.addProperty("uuid", uuid);
            start.addProperty("name", name);
            try {
                JsonObject s = call("POST", "/v1/session/start", start);
                if (s.has("serverId")) serverId = s.get("serverId").getAsString();
            } catch (IOException noVerification) {
                serverId = null; // a service without this step (the local stand-in) answers 404
            }
            JsonObject proof = serverId == null ? null : mojangProof(profileId, accessToken, serverId);
            if (serverId != null && proof == null && !loginRefused) {
                try {
                    Minecraft.getInstance().services().sessionService().joinServer(profileId, accessToken, serverId);
                } catch (Exception notJoined) {
                    // an offline account cannot join; the service then refuses the sign-in
                }
            }
            JsonObject body = new JsonObject();
            body.addProperty("uuid", uuid);
            body.addProperty("name", name);
            body.addProperty("version", Luka.VERSION);
            if (serverId != null) body.addProperty("serverId", serverId);
            if (proof != null) body.add("proof", proof);
            JsonObject reply = call("POST", "/v1/session", body);
            if (reply.has("heartbeatSeconds")) heartbeatMs = Math.max(15, Math.min(300, reply.get("heartbeatSeconds").getAsInt())) * 1000L;
            JsonObject user = reply.getAsJsonObject("user");
            Info me = new Info(str(user, "uuid"), SafeText.playerName(str(user, "name")), str(user, "rank"), CapeRef.parse(user.get("cape")));
            self = me;
            try {
                selfUuid = UUID.fromString(me.uuid);
            } catch (IllegalArgumentException e) {
                selfUuid = null;
            }
            // a new sign-in may be to a newer service: the cape screen asks again
            capesUnavailable = false;
            capesLoaded = false;
            capeCatalog = List.of();
            capeSelected = me.cape;
            nextCapes = 0;
            token = reply.get("token").getAsString();
            status = "Connected";
            needsMicrosoft = false;
            backoff = 10_000L;
            nextHeartbeat = 0;
            nextFriends = 0;
            try {
                Ranks.update(call("GET", "/v1/ranks", null).getAsJsonArray("ranks"));
            } catch (Exception ignored) {
                // the built-in table is fine
            }
        } catch (Exception e) {
            if (loginRefused && e instanceof ApiException api && (api.code == 401 || api.code == 400)) {
                // an offline account: the service only takes accounts Mojang vouches for, asking again soon cannot help
                needsMicrosoft = true;
                status = "Needs a Microsoft account";
                nextSession = System.currentTimeMillis() + 30 * 60_000L;
            } else {
                status = "Offline";
                nextSession = System.currentTimeMillis() + backoff;
                backoff = Math.min(backoff * 2, 300_000L);
            }
        } finally {
            signingIn = false;
        }
    }

    /**
     * The proof luka's service checks with Mojang's published keys (Mojang refuses requests from the service itself):
     * this account's player certificate (the key pair Mojang makes for signed chat; 26.3 keeps it in its
     * ProfileKeyPairManager), a SHA256withRSA signature over the server id made with it, and the account's textures
     * property as Mojang's session server hands it out (signed by Mojang, holds the name; at most 15 minutes old).
     * Null when any part is missing (offline accounts, Mojang down): the joinServer sign-in is used then.
     */
    private static JsonObject mojangProof(UUID profileId, String accessToken, String serverId) {
        loginRefused = false;
        if (accessToken == null || accessToken.length() < 20) {
            loginRefused = true; // offline launchers pass no real token
            return null;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            Optional<ProfileKeyPair> pair = mc.getProfileKeyPairManager().prepareKeyPair().get(15, TimeUnit.SECONDS);
            if (pair.isEmpty()) return null;
            ProfilePublicKey.Data data = pair.get().publicKey().data();
            if (data.hasExpired()) return null;
            java.security.Signature signer = java.security.Signature.getInstance("SHA256withRSA");
            signer.initSign(pair.get().privateKey());
            signer.update(serverId.getBytes(StandardCharsets.UTF_8));
            String[] textures = freshTextures(profileId);
            if (textures == null) return null;
            Base64.Encoder b64 = Base64.getEncoder();
            JsonObject proof = new JsonObject();
            proof.addProperty("publicKey", b64.encodeToString(data.key().getEncoded()));
            proof.addProperty("expiresAt", data.expiresAt().toEpochMilli());
            proof.addProperty("keySignature", b64.encodeToString(data.keySignature()));
            proof.addProperty("challengeSignature", b64.encodeToString(signer.sign()));
            JsonObject t = new JsonObject();
            t.addProperty("value", textures[0]);
            t.addProperty("signature", textures[1]);
            proof.add("textures", t);
            return proof;
        } catch (Throwable notAvailable) {
            return null;
        }
    }

    /** {value, signature} of this account's signed textures property, fetched now (no token needed), or null. */
    private static String[] freshTextures(UUID profileId) {
        try {
            String undashed = profileId.toString().replace("-", "");
            JsonObject profile = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + undashed + "?unsigned=false");
            for (JsonElement e : profile.getAsJsonArray("properties")) {
                JsonObject prop = e.getAsJsonObject();
                if ("textures".equals(str(prop, "name")) && prop.has("signature")) {
                    return new String[]{prop.get("value").getAsString(), prop.get("signature").getAsString()};
                }
            }
        } catch (Throwable fallBack) {
            // try the game's own session service below
        }
        try {
            var result = Minecraft.getInstance().services().sessionService().fetchProfile(profileId, true); // uncached when secure
            if (result == null) return null;
            for (com.mojang.authlib.properties.Property p : result.profile().properties().get("textures")) {
                if (p.hasSignature()) return new String[]{p.value(), p.signature()};
            }
        } catch (Throwable notAvailable) {
            // no proof
        }
        return null;
    }

    private static JsonObject getJson(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/json");
        if (c.getResponseCode() != 200) throw new IOException("answered " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
            return JsonParser.parseString(new String(readAll(in), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void heartbeat(String server) {
        try {
            JsonObject body = new JsonObject();
            if (server != null) body.addProperty("server", server);
            call("POST", "/v1/presence", body);
            nextHeartbeat = System.currentTimeMillis() + heartbeatMs;
            status = "Connected";
        } catch (Exception e) {
            nextHeartbeat = System.currentTimeMillis() + 15_000L;
        } finally {
            busyHeartbeat = false;
        }
    }

    private static void refreshFriends() {
        try {
            JsonObject reply = call("GET", "/v1/friends", null);
            FriendsData data = new FriendsData(people(reply, "friends"), people(reply, "incoming"), people(reply, "outgoing"));
            noticeChanges(data);
            friends = data;
            friendsLoaded = true;
        } catch (Exception ignored) {
            // shown again on the next refresh
        } finally {
            nextFriends = System.currentTimeMillis() + (fastFriends ? 5_000L : 60_000L);
            busyFriends = false;
        }
    }

    private static void noticeChanges(FriendsData data) {
        Set<String> online = new HashSet<>();
        for (Person p : data.friends) if (p.online) online.add(p.uuid);
        if (friendsLoaded) {
            for (Person p : data.friends) {
                if (p.online && !lastOnline.contains(p.uuid)) {
                    notices.add(prefix().append(white(p.name)).append(gray(" is online" + (p.server.isEmpty() ? "" : " on " + p.server))));
                }
            }
            for (Person p : data.incoming) {
                boolean seen = false;
                for (Person old : friends.incoming) if (old.uuid.equals(p.uuid)) seen = true;
                if (!seen) notices.add(prefix().append(white(p.name)).append(gray(" sent you a friend request")));
            }
        }
        lastOnline.clear();
        lastOnline.addAll(online);
    }

    private static void lookup(List<UUID> batch) {
        try {
            StringBuilder ids = new StringBuilder();
            for (UUID id : batch) ids.append(ids.length() == 0 ? "" : ",").append(id);
            JsonObject reply = call("GET", "/v1/users?uuids=" + URLEncoder.encode(ids.toString(), StandardCharsets.UTF_8), null);
            JsonObject users = reply.getAsJsonObject("users");
            long now = System.currentTimeMillis();
            for (UUID id : batch) {
                JsonElement e = users == null ? null : users.get(id.toString());
                Info info = null;
                if (e != null && e.isJsonObject()) {
                    JsonObject o = e.getAsJsonObject();
                    info = new Info(id.toString(), SafeText.playerName(str(o, "name")), str(o, "rank"), CapeRef.parse(o.get("cape")));
                    missingSince.remove(id);
                } else {
                    // seen as a luka user before: a short gap in their connection to the service (it only counts players
                    // heard from in the last 150 s) does not take the logo away mid-fight
                    Cached before = known.get(id);
                    if (before != null && before.info != null && now - missingSince.computeIfAbsent(id, k -> now) < STICKY_MS) info = before.info;
                    else missingSince.remove(id);
                }
                known.put(id, new Cached(info, now));
            }
        } catch (Exception e) {
            wanted.addAll(batch);
            nextLookup = System.currentTimeMillis() + 10_000L;
        } finally {
            busyLookup = false;
        }
    }

    private static List<Person> people(JsonObject reply, String key) {
        List<Person> out = new ArrayList<>();
        JsonArray array = reply.getAsJsonArray(key);
        if (array != null) {
            for (JsonElement e : array) {
                if (e != null && e.isJsonObject()) out.add(new Person(e.getAsJsonObject()));
            }
        }
        return out;
    }

    // ---- chat lines

    private static MutableComponent prefix() { return Component.literal("[luka] ").withStyle(ChatFormatting.DARK_PURPLE); }
    private static MutableComponent white(String s) { return Component.literal(s).withStyle(ChatFormatting.WHITE); }
    private static MutableComponent gray(String s) { return Component.literal(s).withStyle(ChatFormatting.GRAY); }

    // ---- HTTP

    /** An error the service answered with (its message is meant to be shown). */
    static final class ApiException extends IOException {
        final int code;

        ApiException(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    static String api() {
        String base = apiBase;
        if (base == null) {
            base = System.getProperty("luka.api");
            if (base == null || base.isEmpty()) base = System.getenv("LUKA_API");
            if (base == null || base.isEmpty()) base = fromFile();
            if (base == null || base.isEmpty()) base = DEFAULT_API;
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            apiBase = base;
        }
        return base;
    }

    private static String fromFile() {
        try {
            File f = new File(Minecraft.getInstance().gameDirectory, "config/luka-network.json");
            if (!f.isFile()) return null;
            try (Reader in = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
                JsonObject o = JsonParser.parseReader(in).getAsJsonObject();
                return o.has("api") ? o.get("api").getAsString().trim() : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** GET or POST JSON to the service; returns the parsed reply object. */
    static JsonObject call(String method, String path, JsonObject body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(api() + path).toURL().openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(6000);
        c.setRequestMethod(method);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "luka/" + Luka.VERSION);
        String t = token;
        if (t != null && !path.equals("/v1/session")) c.setRequestProperty("Authorization", "Bearer " + t);
        if (body != null) {
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = c.getOutputStream()) { out.write(data); }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8);
        JsonObject o;
        try {
            o = text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("bad reply from luka online");
        }
        if (code == 401 && !path.equals("/v1/session")) {
            token = null; // sign in again
            status = "Signing in";
            nextSession = 0;
        }
        if (code >= 400) {
            String error = SafeText.safeText(str(o, "error"), 80);
            throw new ApiException(code, error.isEmpty() ? "Error " + code : error);
        }
        return o;
    }

    /** GET raw bytes from the service (cape pictures). */
    static byte[] fetch(String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(api() + path).toURL().openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "luka/" + Luka.VERSION);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) { return readAll(in); }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        long total = 0;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > 4_000_000L) throw new IOException("reply too large");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** A whole-number field, or {@code fallback} when it is missing or not a number. */
    static int num(JsonObject o, String key, int fallback) {
        JsonElement e = o == null ? null : o.get(key);
        try {
            return e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() ? fallback : e.getAsInt();
        } catch (RuntimeException notInt) {
            return fallback;
        }
    }

    /** A text or number field, or "" (also when the field is an object or array: a bad reply never throws here). */
    static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }
}
