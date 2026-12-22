package dev.subframe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where {@link Cast} changes come from: the people in a recording, a skin picture from the disk, the skin of a player's
 * name. Everything runs on its own thread; answers come back through {@link #poll}.
 */
final class CastSource {
    private static final Pattern NAME = Pattern.compile("\\w{1,16}");
    private static final Map<String, List<String>> PEOPLE = new HashMap<String, List<String>>();
    /** Finished work, run on the game thread by the studio screen. */
    private static final List<Runnable> DONE = new ArrayList<Runnable>();
    private static volatile boolean busy;

    interface Got {
        void skin(File file, Boolean slim);
    }

    private CastSource() {
    }

    static boolean busy() {
        return busy;
    }

    static void poll() {
        List<Runnable> all;
        synchronized (DONE) {
            if (DONE.isEmpty()) {
                return;
            }
            all = new ArrayList<Runnable>(DONE);
            DONE.clear();
        }
        for (Runnable r : all) {
            r.run();
        }
    }

    private static void later(Runnable r) {
        synchronized (DONE) {
            DONE.add(r);
        }
    }

    // ---- the people in a recording ----

    /** The recording player first, then who came near, then the rest of the tab list; null while it is being read. */
    static List<String> people(final File f) {
        final String key = f.getAbsolutePath() + "|" + f.length();
        synchronized (PEOPLE) {
            if (PEOPLE.containsKey(key)) {
                return PEOPLE.get(key);
            }
            PEOPLE.put(key, null);
        }
        Thread t = new Thread("SubFrame people") {
            @Override
            public void run() {
                List<String> found;
                try {
                    found = read(Recording.loadShared(f));
                } catch (Throwable e) {
                    SubFrameMod.LOG.warn("[cast] could not read the players of " + f.getName() + ": " + e);
                    found = Collections.emptyList();
                }
                synchronized (PEOPLE) {
                    PEOPLE.put(key, found);
                }
            }
        };
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return null;
    }

    private static List<String> read(Recording rec) {
        Set<String> near = new LinkedHashSet<String>(), all = new LinkedHashSet<String>();
        CastPackets.read(rec, near, all);
        Set<String> out = new LinkedHashSet<String>();
        if (rec.playerName != null) {
            out.add(rec.playerName);
        }
        out.addAll(sorted(near));
        out.addAll(sorted(all));
        return new ArrayList<String>(out);
    }

    private static List<String> sorted(Set<String> names) {
        List<String> l = new ArrayList<String>();
        for (String n : names) {
            if (n != null && NAME.matcher(n).matches()) {
                l.add(n);
            }
        }
        Collections.sort(l, String.CASE_INSENSITIVE_ORDER);
        return l;
    }

    // ---- skins ----

    static File folder() {
        File d = new File(ReplayManagerScreen.dir(), "skins");
        d.mkdirs();
        return d;
    }

    /** Asks for a picture with the system's own file window. */
    static void pick(final Got got) {
        work("Choose the picture in the window that opened", new Job() {
            @Override
            public void run() throws Exception {
                String path = choose();
                if (path == null) {
                    say("");
                    return;
                }
                File f = new File(path);
                if (f.length() > 4 << 20) {
                    throw new IOException("That picture is too big for a skin");
                }
                keep(Files.readAllBytes(f.toPath()), "picture", null, got);
            }
        });
    }

    /** The skin a player of this name wears now. */
    static void ofPlayer(final String name, final Got got) {
        if (!NAME.matcher(name).matches()) {
            Studio.say("Type a player name first");
            return;
        }
        work("Looking for " + name + "...", new Job() {
            @Override
            public void run() throws Exception {
                byte[] found = get("https://api.mojang.com/users/profiles/minecraft/" + name);
                String id = found == null || found.length == 0 ? null : string(json(found), "id");
                if (id == null) {
                    throw new IOException("No account is called " + name);
                }
                byte[] profile = get("https://sessionserver.mojang.com/session/minecraft/profile/" + id);
                JsonObject skin = null;
                if (profile != null && profile.length > 0) {
                    for (JsonElement e : json(profile).getAsJsonArray("properties")) {
                        JsonObject p = e.getAsJsonObject();
                        if ("textures".equals(string(p, "name"))) {
                            JsonObject t = json(java.util.Base64.getDecoder().decode(string(p, "value"))).getAsJsonObject("textures");
                            skin = t == null ? null : t.getAsJsonObject("SKIN");
                        }
                    }
                }
                String url = skin == null ? null : string(skin, "url");
                if (url == null) {
                    throw new IOException(name + " wears the default skin");
                }
                url = url.replaceFirst("^http:", "https:");
                if (!url.startsWith("https://textures.minecraft.net/")) {
                    throw new IOException("That skin is not on Minecraft's own server");
                }
                byte[] png = get(url);
                if (png == null) {
                    throw new IOException("The skin of " + name + " is gone from Minecraft's server");
                }
                JsonObject meta = skin.getAsJsonObject("metadata");
                keep(png, name, meta != null && "slim".equals(string(meta, "model")), got);
            }
        });
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void work(String what, final Job job) {
        if (busy) {
            return;
        }
        busy = true;
        Studio.say(what);
        Thread t = new Thread("SubFrame skin") {
            @Override
            public void run() {
                try {
                    job.run();
                } catch (java.net.UnknownHostException | java.net.SocketException | java.net.SocketTimeoutException e) {
                    say("No answer: check the internet connection");
                } catch (Throwable e) {
                    say(e.getMessage() == null ? e.toString() : e.getMessage());
                } finally {
                    busy = false;
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private static void say(final String text) {
        later(() -> Studio.say(text));
    }

    /** A copy in SubFrame's own folder, so the change survives when the picture is moved or the player changes skins. */
    private static void keep(byte[] png, String name, final Boolean slim, final Got got) throws Exception {
        BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
        String wrong = Cast.wrong(img);
        if (wrong != null) {
            throw new IOException(wrong);
        }
        byte[] sum = MessageDigest.getInstance("SHA-256").digest(png);
        final File f = new File(folder(), name + String.format("-%02x%02x%02x%02x.png", sum[0], sum[1], sum[2], sum[3]));
        if (!f.isFile() || f.length() != png.length) {
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(png);
            }
        }
        later(() -> {
            Studio.say("Skin set");
            got.skin(f, slim);
        });
    }

    private static JsonObject json(byte[] b) {
        return new JsonParser().parse(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    /** Null when the server says there is no such thing. */
    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        int code = c.getResponseCode();
        if (code == 404 || code == 204) {
            return null;
        }
        if (code == 429) {
            throw new IOException("Too many tries: wait a minute");
        }
        if (code >= 400) {
            throw new IOException("Minecraft's server answered " + code);
        }
        try (InputStream in = c.getInputStream()) {
            return all(in);
        }
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            if (out.size() > 4 << 20) {
                throw new IOException("That picture is too big for a skin");
            }
        }
        return out.toByteArray();
    }

    private static final String WINDOWS = "[Console]::OutputEncoding = [Text.Encoding]::UTF8;Add-Type -AssemblyName System.Windows.Forms;"
            + "$o = New-Object System.Windows.Forms.Form; $o.TopMost = $true; $d = New-Object System.Windows.Forms.OpenFileDialog;"
            + "$d.Title = 'Choose a skin'; $d.Filter = 'PNG pictures (*.png)|*.png';"
            + "if ($d.ShowDialog($o) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Out.Write($d.FileName) }";

    private static String choose() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<List<String>> tries = new ArrayList<List<String>>();
        if (os.contains("win")) {
            tries.add(Arrays.asList("powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command", WINDOWS));
        } else if (os.contains("mac")) {
            tries.add(Arrays.asList("osascript", "-e", "POSIX path of (choose file with prompt \"Choose a skin\" of type {\"png\", \"public.png\"})"));
        } else {
            tries.add(Arrays.asList("zenity", "--file-selection", "--title=Choose a skin", "--file-filter=PNG pictures | *.png *.PNG"));
            tries.add(Arrays.asList("kdialog", "--title", "Choose a skin", "--getopenfilename", System.getProperty("user.home", "."), "*.png *.PNG|PNG pictures"));
        }
        for (List<String> command : tries) {
            Process p;
            try {
                p = new ProcessBuilder(command).start();
            } catch (IOException notInstalled) {
                continue;
            }
            p.getOutputStream().close();
            String path = new String(all(p.getInputStream()), StandardCharsets.UTF_8).trim();
            p.waitFor();
            int line = path.indexOf('\n');
            path = line >= 0 ? path.substring(0, line).trim() : path;
            return path.isEmpty() ? null : path;
        }
        throw new IOException("No file window here: install zenity or kdialog");
    }
}
