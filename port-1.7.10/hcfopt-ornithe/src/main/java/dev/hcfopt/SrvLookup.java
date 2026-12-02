package dev.hcfopt;

import java.util.Hashtable;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
 */
public final class SrvLookup {
    private static final long KEEP_MS = 10 * 60_000L;
    private static final long KEEP_FAILED_MS = 30_000L;
    private static final Map<String, Object[]> CACHE = new ConcurrentHashMap<>();

    private SrvLookup() {
    }

    public static String[] lookup(String host) {
        String key = host.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Object[] hit = CACHE.get(key);
        // -Dluka.srvNoCache=true: every lookup asks again (for testing)
        if (hit != null && (Long) hit[1] > now && !Boolean.getBoolean("luka.srvNoCache")) return ((String[]) hit[0]).clone();

        String[] found = null;
        boolean none = false;
        for (int attempt = 0; attempt < 3 && found == null && !none; attempt++) {
            DirContext context = null;
            try {
                Hashtable<String, String> env = new Hashtable<>();
                env.put("java.naming.factory.initial", SrvDnsFactory.class.getName());
                env.put("java.naming.provider.url", "dns:");
                env.put("com.sun.jndi.dns.timeout.initial", Integer.toString(1000 + 1000 * attempt));
                env.put("com.sun.jndi.dns.timeout.retries", "2");
                context = new InitialDirContext(env);
                Attribute srv = context.getAttributes("_minecraft._tcp." + host, new String[] {"SRV"}).get("srv");
                if (srv == null) {
                    none = true;
                    break;
                }
                String[] parts = srv.get().toString().split(" ", 4);
                if (parts.length < 4) {
                    none = true;
                    break;
                }
                String target = parts[3].trim();
                if (target.endsWith(".")) target = target.substring(0, target.length() - 1);
                found = new String[] {target, parts[2].trim()};
            } catch (NameNotFoundException noRecord) {
                none = true;
            } catch (Throwable hiccup) {
                HcfOptMod.LOG.debug("[srv] lookup of {} failed (try {}): {}", host, attempt + 1, hiccup.toString());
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
        String[] result = found != null ? found : new String[] {host, Integer.toString(25565)};
        if (found == null && !none) HcfOptMod.LOG.warn("[srv] no answer for _minecraft._tcp.{} after 3 tries; using the name itself", host);
        CACHE.put(key, new Object[] {result, now + (found != null || none ? KEEP_MS : KEEP_FAILED_MS)});
        return result.clone();
    }
}
