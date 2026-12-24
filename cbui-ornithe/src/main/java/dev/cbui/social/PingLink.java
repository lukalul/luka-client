package dev.cbui.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Team pings over luka's service. Sending names the teammates it is for. Receiving is one request the service holds until
 * a ping comes (20 seconds at most), on a thread of its own and only while {@link #listen} is given a server.
 */
public final class PingLink {
  /** A ping as it came in; whether its sender is a teammate on the same server is for the game to check. */
  public static final class Got {
    public final UUID from;
    /** The {@link #hash} of the address the sender joined with. One server can have several: example.net and example.com. */
    public final String server;
    public final double x, y, z;
    public final int dim;
    public final boolean danger;
    public final long age;

    Got(UUID from, JsonObject o) {
      this.from = from;
      server = LukaNet.str(o, "server");
      x = o.get("x").getAsDouble();
      y = o.get("y").getAsDouble();
      z = o.get("z").getAsDouble();
      dim = o.get("dim").getAsInt();
      danger = "danger".equals(LukaNet.str(o, "kind"));
      age = o.get("age").getAsLong();
    }
  }

  /** How sending went when it did not arrive. */
  public static final int NOT_THERE = 1, TOO_MANY = 2, NO_ANSWER = 3;

  private static final long OFF_MS = 600_000L, KEEP_MS = 10_000L;
  private static final Queue<Got> got = new ConcurrentLinkedQueue<Got>();
  private static final Object LOCK = new Object();
  private static volatile String server;
  private static volatile long offUntil;
  private static volatile int failed;
  private static Thread thread;

  private static final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), r -> {
    Thread t = new Thread(r, "luka-ping-send");
    t.setDaemon(true);
    return t;
  });

  static { sender.allowCoreThreadTimeOut(true); }

  private PingLink() {}

  /** Every tick: the {@link #hash} of the server to receive pings on, or null for none. */
  public static void listen(String hash) {
    if (hash == null) {
      server = null;
      return;
    }
    if (hash.equals(server)) return;
    server = hash;
    synchronized (LOCK) {
      if (thread != null) {
        LOCK.notifyAll();
        return;
      }
      thread = new Thread(PingLink::run, "luka-pings");
      thread.setDaemon(true);
      thread.start();
    }
  }

  /** The next ping that came in, or null. */
  public static Got poll() { return got.poll(); }

  /** Why the last ping did not go out (once), or 0. */
  public static int failed() {
    int f = failed;
    if (f != 0) failed = 0;
    return f;
  }

  private static boolean off() { return System.currentTimeMillis() < offUntil; }

  public static void send(List<UUID> to, String hash, double x, double y, double z, int dim, boolean danger) {
    if (off()) {
      failed = NOT_THERE;
      return;
    }
    final JsonObject body = new JsonObject();
    JsonArray names = new JsonArray();
    for (UUID id : to) names.add(new com.google.gson.JsonPrimitive(id.toString()));
    body.add("to", names);
    body.addProperty("server", hash);
    body.addProperty("x", x);
    body.addProperty("y", y);
    body.addProperty("z", z);
    body.addProperty("dim", dim);
    body.addProperty("kind", danger ? "danger" : "here");
    sender.execute(() -> {
      for (int i = 0; i < 2; i++) {
        try {
          LukaNet.call("POST", "/v1/pings", body);
          return;
        } catch (LukaNet.ApiException e) {
          if (e.code == 404) offUntil = System.currentTimeMillis() + OFF_MS;
          failed = e.code == 404 ? NOT_THERE : e.code == 429 ? TOO_MANY : NO_ANSWER;
          return;
        } catch (Exception e) {
          if (i == 1 || e instanceof java.net.SocketTimeoutException) { // else a connection that had gone stale: once more
            failed = NO_ANSWER;
            return;
          }
        }
      }
    });
  }

  private static void run() {
    long last = 0, answered = 0, idle = 0;
    int errors = 0;
    while (true) {
      String here = server;
      long now = System.currentTimeMillis();
      if (here == null || !LukaNet.connected() || off()) {
        if (idle == 0) idle = now;
        synchronized (LOCK) {
          if (server == null && now - idle > 30_000L) {
            thread = null;
            return;
          }
          pause(1000);
        }
        continue;
      }
      idle = 0;
      if (now - answered > KEEP_MS) last = 0; // nothing the service still has was seen before
      long rest;
      try {
        JsonArray list = LukaNet.call("GET", "/v1/pings?after=" + last + "&wait=1", null, 30_000).getAsJsonArray("pings");
        answered = System.currentTimeMillis();
        errors = 0;
        int n = 0;
        for (JsonElement e : list) {
          JsonObject o = e.getAsJsonObject();
          last = Math.max(last, o.get("id").getAsLong());
          n++;
          if (here.equals(server)) got.add(new Got(UUID.fromString(LukaNet.str(o, "from")), o));
        }
        // the next request starts a second after this one did; sooner while pings are coming, later when the service holds none
        long took = answered - now;
        rest = n > 0 ? 200 : took < 1000 ? 3000 : 0;
      } catch (LukaNet.ApiException e) {
        if (e.code == 404) offUntil = System.currentTimeMillis() + OFF_MS;
        rest = backOff(errors++);
      } catch (Exception e) {
        rest = backOff(errors++);
      }
      if (rest > 0) synchronized (LOCK) { pause(rest); }
    }
  }

  private static long backOff(int errors) {
    return Math.min(60_000L, 2000L << Math.min(5, errors));
  }

  private static void pause(long ms) {
    try {
      LOCK.wait(ms);
    } catch (InterruptedException e) {
      // looked at again
    }
  }

  /**
   * A short stand-in for a game server's address, the same for all its names (mc.example.net, example.net:25565), so the
   * two games can tell they are on the same one without the address being sent.
   */
  public static String hash(String address) {
    if (address == null) return null;
    String host = address.trim().toLowerCase(Locale.ROOT);
    int port = host.lastIndexOf(':');
    if (port > 0 && host.indexOf(':') == port) host = host.substring(0, port);
    while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    if (!host.matches("[0-9.]+") && host.indexOf(':') < 0) {
      String[] parts = host.split("\\.");
      if (parts.length > 2) host = parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
    if (host.isEmpty()) return null;
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(("luka ping " + host).getBytes(StandardCharsets.UTF_8));
      StringBuilder out = new StringBuilder(16);
      for (int i = 0; i < 8; i++) out.append(String.format("%02x", d[i] & 255));
      return out.toString();
    } catch (java.security.GeneralSecurityException e) {
      return null;
    }
  }

  /** For the test bot. */
  public static String debug() {
    return "listening=" + (server != null) + " thread=" + (thread != null) + " off=" + off() + " waiting=" + got.size();
  }
}
