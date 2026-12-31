package dev.live;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Asks now and then whether there is a new build, and fetches it: the public list the launcher starts from, or the list of the
 * branch this build belongs to. Lists are signed with the release key and never taken when they are older than one seen before;
 * every file is checked against its hash in the list.
 */
final class Poll implements Runnable {
    private static final String KEY = "MCowBQYDK2VwAyEAHPyd06dCDCobjc1fNfbHnunJtLszznHCY+fi7PJu18o=";
    private static final String LIST = System.getProperty("luka.live.url", "https://client.luka.wtf/update.json");
    /** Test lists come from this computer and may have a key of their own. */
    private static final boolean HERE = here(LIST);
    private static final int MAX = 64 << 20;
    private static final long HOUR = 3_600_000L;
    private static volatile boolean again;

    /** The branch, or empty for the public release. */
    private final String branch;
    private final long every;
    private final Path seen;
    private final Map<String, String> hashes = new HashMap<>();
    private Class<?> net;
    private Method call;
    private Set<String> names;
    /** Files of released builds: only those are ever replaced by an older version (a release that was taken back). */
    private final Set<String> released = new HashSet<>();
    private String rev, wrong;
    private long sequence;
    private int failed;

    private Poll() throws ReflectiveOperationException {
        branch = System.getProperty("luka.live.branch", channel());
        every = Math.max(2000, Long.getLong("luka.live.every", branch.isEmpty() ? 600_000L : 60_000L));
        seen = FabricLoader.getInstance().getConfigDir().resolve(branch.isEmpty() ? "luka-live-public.txt" : "luka-live.txt");
        if (!branch.isEmpty()) {
            net = Class.forName("dev.cbui.social.LukaNet");
            call = net.getDeclaredMethod("call", String.class, String.class, JsonObject.class);
            call.setAccessible(true);
        }
        try {
            sequence = Long.parseLong(new String(Files.readAllBytes(seen), StandardCharsets.UTF_8).trim());
        } catch (IOException | NumberFormatException first) {
            sequence = 0;
        }
        if (branch.isEmpty()) launcher();
    }

    /** Which list the running build comes from. */
    private static String channel() {
        try {
            return (String) Class.forName("dev.cbui.feature.teambase.LiveUpdates").getMethod("channel").invoke(null);
        } catch (ReflectiveOperationException | LinkageError older) {
            return "experimental";
        }
    }

    private static boolean here(String address) {
        URI u = URI.create(address);
        return "http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost());
    }

    /** The list the launcher started this game from: nothing older counts, and its files are released ones. */
    private void launcher() {
        String home = System.getProperty("luka.home");
        if (home == null) return;
        try {
            Path saved = Paths.get(home, "manifest.json");
            if (!Files.isRegularFile(saved)) return;
            JsonObject list = open(new JsonParser().parse(new String(Files.readAllBytes(saved), StandardCharsets.UTF_8)).getAsJsonObject());
            sequence = Math.max(sequence, list.get("sequence").getAsLong());
            JsonObject set = set(list);
            if (set == null) return;
            names = new HashSet<>();
            for (JsonObject e : files(set)) {
                names.add(e.get("file").getAsString());
                released.add(e.get("sha512").getAsString().toLowerCase(java.util.Locale.ROOT));
            }
        } catch (Exception unreadable) {
            Live.say("the launcher's list is not used: " + unreadable);
        }
    }

    static void start() {
        if (System.getProperty("luka.live.branch", channel()).isEmpty() && !HERE && System.getProperty("luka.home") == null) return; // nothing would bring the rest with the next start
        try {
            Thread t = new Thread(new Poll(), "luka live updates");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (ReflectiveOperationException | LinkageError without) {
            Live.say("nothing to ask with: " + without);
        }
    }

    /** What was found last is looked for once more. */
    static void again() { again = true; }

    /** Not everybody at the same moment, and less often while it does not work. */
    private long pause(boolean first) {
        if (!branch.isEmpty() || every < 10_000) return every;
        long span = first ? every / 4 : Math.min(HOUR, every << Math.min(failed, 4));
        return span * 3 / 4 + ThreadLocalRandom.current().nextLong(span / 2 + 1);
    }

    @Override public void run() {
        for (boolean first = true; ; first = false) {
            try {
                Thread.sleep(pause(first));
                if (Live.on && Live.next == null) {
                    if (again) { again = false; rev = null; }
                    if (branch.isEmpty()) release(); else branch();
                }
                wrong = null;
                failed = 0;
            } catch (InterruptedException end) {
                return;
            } catch (Throwable error) {
                failed++;
                String text = String.valueOf(error);
                if (!text.equals(wrong)) Live.say("could not look for an update: " + text);
                wrong = text;
            }
        }
    }

    private Object value(String name) throws ReflectiveOperationException {
        Field f = net.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private JsonObject get(String path) throws Exception {
        try {
            return (JsonObject) call.invoke(null, "GET", path, null);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    private void branch() throws Exception {
        if (!(Boolean) net.getMethod("connected").invoke(null)) return;
        Object self = value("selfUuid");
        if (self == null) return;
        JsonElement r = get("/v1/branches/access?uuid=" + self).get("rev");
        if (r == null || r.isJsonNull() || r.getAsString().equals(rev)) return;
        JsonObject list = open(get("/v1/branches/list?branch=" + branch));
        look(list, list.get("version").getAsString());
        rev = r.getAsString();
    }

    /** The server answers "not changed" with a few bytes as long as the list is the one from last time. */
    private void release() throws Exception {
        HttpURLConnection c = connect(LIST);
        c.setRequestProperty("Accept-Encoding", "gzip");
        c.setRequestProperty("Cache-Control", "no-cache");
        if (rev != null) c.setRequestProperty("If-None-Match", rev);
        int code = c.getResponseCode();
        if (code == 304) return;
        if (code != 200) throw new IOException("the list was refused: " + code);
        String tag = c.getHeaderField("ETag");
        byte[] text = read("gzip".equalsIgnoreCase(c.getContentEncoding()) ? new GZIPInputStream(c.getInputStream()) : c.getInputStream(), 4 << 20);
        JsonObject list = open(new JsonParser().parse(new String(text, StandardCharsets.UTF_8)).getAsJsonObject());
        String version = list.getAsJsonArray("changelog").get(0).getAsJsonObject().get("version").getAsString();
        look(list, version);
        rev = tag;
    }

    /** A list that was checked: sees what is new in it, and remembers how new it is. */
    private void look(JsonObject list, String version) throws Exception {
        long at = list.get("sequence").getAsLong();
        if (at < sequence) throw new IOException("the list is older than the last one");
        JsonObject set = set(list);
        if (set != null) take(version, set);
        sequence = at;
        Files.createDirectories(seen.getParent());
        Files.write(seen, Long.toString(at).getBytes(StandardCharsets.UTF_8));
    }

    /** The part for this version of the game. */
    private static JsonObject set(JsonObject list) {
        String game = FabricLoader.getInstance().getModContainer("minecraft").get().getMetadata().getVersion().getFriendlyString();
        if (game.equals("1.8.9")) return list;
        JsonObject others = list.getAsJsonObject("versions");
        return others == null ? null : others.getAsJsonObject(game);
    }

    private JsonObject open(JsonObject signed) throws Exception {
        String key = KEY;
        if (branch.isEmpty() ? HERE : here((String) net.getMethod("api").invoke(null))) key = System.getProperty("luka.live.key", key);
        String text = signed.get("manifest").getAsString();
        PublicKey k = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key)));
        Signature s = Signature.getInstance("Ed25519");
        s.initVerify(k);
        s.update(text.getBytes(StandardCharsets.UTF_8));
        if (!s.verify(Base64.getDecoder().decode(signed.get("signature").getAsString()))) throw new IOException("the list's signature is wrong");
        JsonObject list = new JsonParser().parse(text).getAsJsonObject();
        if (!branch.equals(list.has("branch") ? list.get("branch").getAsString() : "")) throw new IOException("the list is not for this build");
        return list;
    }

    private static List<JsonObject> files(JsonObject set) {
        List<JsonObject> all = new ArrayList<>();
        for (String group : new String[] {"mods", "dependencies"}) if (set.has(group)) add(all, set.getAsJsonArray(group));
        if (set.has("renderers")) for (Map.Entry<String, JsonElement> e : set.getAsJsonObject("renderers").entrySet()) {
            List<JsonObject> one = new ArrayList<>();
            add(one, e.getValue().getAsJsonArray());
            if (one.stream().anyMatch(f -> Live.LOADED.containsKey(f.get("file").getAsString()))) all.addAll(one); // only the renderer in use
        }
        return all;
    }

    private void take(String version, JsonObject set) throws Exception {
        Map<String, JsonObject> changed = new HashMap<>();
        Set<String> now = new HashSet<>(), waiting = new HashSet<>(), hashes = new HashSet<>();
        boolean start = false, ours = true;
        for (JsonObject e : files(set)) {
            String file = e.get("file").getAsString(), sha = e.get("sha512").getAsString().toLowerCase(java.util.Locale.ROOT);
            now.add(file);
            hashes.add(sha);
            if (names != null && !names.contains(file) && !Live.LOADED.containsKey(file)) start = true;
            Path p = Live.RUNNING.getOrDefault(file, Live.LOADED.get(file));
            if (p == null || hash(p).equals(sha)) continue;
            if (!Live.RUNNING.containsKey(file)) {
                start = true;
                packages(p, waiting);
            } else if (!file.equals(Live.SELF)) {
                changed.put(file, e);
                ours &= released.contains(hash(p));
            }
        }
        if (branch.isEmpty() && !ours && !newer(version, Live.version())) {
            Live.say(version + " is not newer than this build");
        } else if (!changed.isEmpty()) {
            Live.say(version + " is out: " + changed.keySet());
            Map<String, byte[]> jars = new HashMap<>();
            for (Map.Entry<String, JsonObject> e : changed.entrySet()) jars.put(e.getKey(), fetch(e.getValue()));
            Live.arrived(version, jars, waiting, start);
        } else if (start) {
            Live.later(version, "a part that is only read at the start is new");
        }
        names = now;
        released.addAll(hashes);
    }

    /** Whether the first version is higher, by its numbers. */
    static boolean newer(String a, String b) {
        String[] x = a.split("-")[0].split("\\."), y = b.split("-")[0].split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = number(x, i) - number(y, i);
            if (d != 0) return d > 0;
        }
        return false;
    }

    private static int number(String[] parts, int i) {
        return i < parts.length && parts[i].matches("\\d{1,8}") ? Integer.parseInt(parts[i]) : 0;
    }

    /** The packages of a jar, by the first two parts of their names. */
    private static void packages(Path jar, Set<String> to) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            z.stream().map(ZipEntry::getName).filter(n -> n.endsWith(".class") && !n.startsWith("META-INF/") && !n.startsWith("net/minecraft/")).forEach(n -> {
                String[] p = n.split("/");
                if (p.length > 2) to.add(p[0] + "/" + p[1] + "/");
            });
        }
    }

    private static void add(List<JsonObject> to, JsonArray from) {
        for (JsonElement e : from) to.add(e.getAsJsonObject());
    }

    private String hash(Path p) throws Exception {
        String h = hashes.get(p.toString());
        if (h == null) hashes.put(p.toString(), h = hash(Files.readAllBytes(p)));
        return h;
    }

    static String hash(byte[] data) throws Exception {
        StringBuilder out = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-512").digest(data)) out.append(String.format("%02x", b & 255));
        return out.toString();
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20_000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "luka");
        return c;
    }

    private static byte[] read(InputStream from, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = from) {
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (out.size() > max) throw new IOException("the file is too large");
            }
        }
        return out.toByteArray();
    }

    private byte[] fetch(JsonObject e) throws Exception {
        String url = e.get("url").getAsString(), sha = e.get("sha512").getAsString().toLowerCase(java.util.Locale.ROOT);
        boolean own = url.startsWith("branch:") && !branch.isEmpty();
        if (own) url = net.getMethod("api").invoke(null) + "/v1/branches/file?branch=" + branch + "&sha512=" + sha;
        else if (!url.startsWith("https://") && !(branch.isEmpty() && HERE && here(url))) throw new IOException("not a safe address");
        HttpURLConnection c = connect(url);
        Object token = own ? value("token") : null;
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        else c.setInstanceFollowRedirects(!own);
        if (c.getResponseCode() != 200) throw new IOException("the file was refused: " + c.getResponseCode());
        byte[] data = read(c.getInputStream(), MAX);
        if (!hash(data).equals(sha)) throw new IOException("the file is not the one in the list");
        return data;
    }
}
