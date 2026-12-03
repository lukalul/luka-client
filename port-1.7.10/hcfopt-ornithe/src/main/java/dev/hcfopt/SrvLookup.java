package dev.hcfopt;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Hashtable;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.naming.NameNotFoundException;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

/**
 * The server list's DNS SRV lookup (_minecraft._tcp.&lt;host&gt;), made dependable (2026-12-01, owner: on 1.7 some
 * servers only pinged with "play." in front).
 *
 * Vanilla asks once with a one-second timeout and, on any hiccup, quietly falls back to the bare domain: pvp.land or
 * hypixel.net were then pinged at the website's address (connection timed out) instead of na-east.pvp.land or
 * mc.hypixel.net. Nothing remembered a good answer either, so the server list's ping and the join could disagree.
 * Here: up to three tries with longer timeouts; "this domain has no SRV record" is an answer, not a hiccup; answers are
 * kept for ten minutes (a failed lookup for half a minute); the target's trailing dot is dropped (it went into the
 * handshake as "geo.minemen.club.", which some proxies refuse). The real cause on luka's Java 25 was Mojang's
 * blocklist breaking the lookup after the first server ping: see {@link SrvDnsFactory}. Returns what vanilla returns:
 * {host, port}.
 *
 * 2026-12-04 (a 2.0.0 player could join no server: every lookup on their PC got no answer, so the game dialled the
 * website): when the computer's own DNS gives no answer at all, ask public DNS servers (Cloudflare 1.1.1.1, Google
 * 8.8.8.8) directly, then over HTTPS (port 443, which gets through where plain DNS is blocked or the PC only has an
 * IPv6 DNS server that Java's IPv4-only mode cannot reach). Only the name "_minecraft._tcp.&lt;server&gt;" is sent.
 * Once the computer's DNS has failed, later lookups go straight to the fallback for ten minutes, so the screen does not
 * hang on it every time.
 */
public final class SrvLookup {
    private static final long KEEP_MS = 10 * 60_000L;
    private static final long KEEP_FAILED_MS = 30_000L;
    private static final Map<String, Object[]> CACHE = new ConcurrentHashMap<>();
    /** Until when the computer's own DNS is skipped (it gave no answer). */
    private static volatile long systemDnsBrokenUntil;
    private static volatile boolean toldCause;

    private static final Pattern DOH_STATUS = Pattern.compile("\"Status\"\\s*:\\s*(\\d+)");
    private static final Pattern DOH_SRV = Pattern.compile("\"type\"\\s*:\\s*33\\s*,[^}]*?\"data\"\\s*:\\s*\"(\\d+) (\\d+) (\\d+) ([^\"]+)\"");

    private SrvLookup() {
    }

    /** One way of asking: found {host, port}, NONE (the domain has no SRV record), or null (no answer). */
    private static final String[] NONE = new String[0];

    public static String[] lookup(String host) {
        String key = host.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Object[] hit = CACHE.get(key);
        // -Dluka.srvNoCache=true: every lookup asks again (for testing)
        if (hit != null && (Long) hit[1] > now && !Boolean.getBoolean("luka.srvNoCache")) return ((String[]) hit[0]).clone();

        String name = "_minecraft._tcp." + host;
        String[] answer = null;
        // -Dluka.srvSkipSystem=true: act as if the computer's DNS gave no answer (for testing the fallback)
        boolean skipSystem = Boolean.getBoolean("luka.srvSkipSystem") || systemDnsBrokenUntil > now;
        if (!skipSystem) {
            for (int attempt = 0; attempt < 3 && answer == null; attempt++) {
                answer = jndi(name, null, 1000 + 1000 * attempt, attempt);
            }
            if (answer == null) systemDnsBrokenUntil = now + KEEP_MS;
        }
        String via = "system";
        // -Dluka.srvSkipPublic=true: skip the public DNS servers too (for testing DNS over HTTPS)
        if (answer == null && !Boolean.getBoolean("luka.srvSkipPublic")) {
            via = "public DNS";
            answer = jndi(name, "dns://1.1.1.1 dns://8.8.8.8", 1500, 3);
        }
        if (answer == null) {
            via = "DNS over HTTPS";
            answer = https(name, "https://cloudflare-dns.com/dns-query?type=SRV&name=");
            if (answer == null) answer = https(name, "https://dns.google/resolve?type=SRV&name=");
        }
        if (answer != null && !"system".equals(via)) HcfOptMod.LOG.info("[srv] {} answered for {} ({})", via, name, answer == NONE ? "no SRV record" : answer[0] + ":" + answer[1]);

        String[] result = answer != null && answer != NONE ? answer : new String[] {host, Integer.toString(25565)};
        if (answer == null) HcfOptMod.LOG.warn("[srv] no answer for {} from any DNS server; using the name itself", name);
        CACHE.put(key, new Object[] {result, now + (answer != null ? KEEP_MS : KEEP_FAILED_MS)});
        return result.clone();
    }

    /** Java's DNS client; servers null = the computer's own DNS servers. */
    private static String[] jndi(String name, String servers, int timeoutMs, int attempt) {
        DirContext context = null;
        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put("java.naming.factory.initial", SrvDnsFactory.class.getName());
            env.put("java.naming.provider.url", servers == null ? "dns:" : servers);
            env.put("com.sun.jndi.dns.timeout.initial", Integer.toString(timeoutMs));
            env.put("com.sun.jndi.dns.timeout.retries", "2");
            context = new InitialDirContext(env);
            Attribute srv = context.getAttributes(name, new String[] {"SRV"}).get("srv");
            if (srv == null) return NONE;
            return parse(srv.get().toString());
        } catch (NameNotFoundException noRecord) {
            return NONE;
        } catch (Throwable hiccup) {
            // the first failure goes into the log at normal level, so a player's log shows why
            if (!toldCause) {
                toldCause = true;
                HcfOptMod.LOG.warn("[srv] DNS lookup of {} failed ({}): {}", name, servers == null ? "this computer's DNS" : servers, hiccup.toString());
            } else {
                HcfOptMod.LOG.debug("[srv] lookup of {} failed (try {}): {}", name, attempt + 1, hiccup.toString());
            }
            return null;
        } finally {
            if (context != null) {
                try {
                    context.close();
                } catch (Throwable ignored) {
                    // closed either way
                }
            }
        }
    }

    /** DNS over HTTPS (JSON answers, the format Cloudflare and Google share). */
    private static String[] https(String name, String base) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(base + URLEncoder.encode(name, "UTF-8")).openConnection();
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            connection.setRequestProperty("Accept", "application/dns-json");
            connection.setRequestProperty("User-Agent", "luka");
            if (connection.getResponseCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) > 0 && out.size() < 65536; ) out.write(buffer, 0, n);
            }
            String json = new String(out.toByteArray(), "UTF-8");
            Matcher status = DOH_STATUS.matcher(json);
            if (!status.find()) return null;
            int code = Integer.parseInt(status.group(1));
            if (code == 3) return NONE; // the name does not exist
            if (code != 0) return null;
            Matcher srv = DOH_SRV.matcher(json);
            if (!srv.find()) return NONE;
            return parse(srv.group(1) + " " + srv.group(2) + " " + srv.group(3) + " " + srv.group(4));
        } catch (Throwable hiccup) {
            HcfOptMod.LOG.debug("[srv] {} failed for {}: {}", base, name, hiccup.toString());
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** "priority weight port target." into {target, port}. */
    private static String[] parse(String record) {
        String[] parts = record.trim().split(" ", 4);
        if (parts.length < 4) return NONE;
        String target = parts[3].trim();
        if (target.endsWith(".")) target = target.substring(0, target.length() - 1);
        if (target.isEmpty()) return NONE;
        return new String[] {target, parts[2].trim()};
    }
}
