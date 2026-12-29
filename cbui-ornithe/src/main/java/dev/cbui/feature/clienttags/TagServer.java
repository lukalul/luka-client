package dev.cbui.feature.clienttags;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.cbui.Cbui;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * The ClientTag server by ooTruffle (https://github.com/ooTruffle/ClientTag): players tell it which client they are on,
 * and it answers which client the players around them said. luka reports itself as "luka". Used with permission.
 *
 * Signing in works as on an online-mode server: the game joins a random server id at Mojang and the tag server asks Mojang
 * whether this account did. The access token goes to Mojang only.
 */
final class TagServer {
  private static final String REAL = "https://clienttags.fluffykiwi.net";
  private static final String URL = address(System.getProperty("luka.clientTagServer"));
  static final boolean TEST = !URL.equals(REAL);
  private static final String LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
  private static final int MAX_ANSWER = 1 << 20;

  private String token;
  private UUID signedIn;
  private long tokenUntil;

  /** Refused: signing in again soon cannot help (an account Mojang does not vouch for). */
  static final class Refused extends IOException {
    Refused() { super("the tag server does not accept this account"); }
  }

  private static final class NotSignedIn extends IOException {
    NotSignedIn() { super("signed out"); }
  }

  /** Another address only for a test on this computer. */
  private static String address(String asked) {
    return asked != null && asked.matches("http://127\\.0\\.0\\.1:\\d{1,5}") ? asked : REAL;
  }

  /** Reports this player as online on luka and returns the clients of those {@code players} the server knows. */
  Map<UUID, Set<String>> sync(Set<UUID> players) throws IOException {
    UUID me = Minecraft.getMinecraft().getSession().getProfile().getId();
    if (token == null || System.currentTimeMillis() > tokenUntil || me != null && !me.equals(signedIn)) signIn(me);
    JsonObject body = new JsonObject();
    JsonArray clients = new JsonArray(), lookup = new JsonArray();
    clients.add(new JsonPrimitive("luka"));
    for (UUID id : players) lookup.add(new JsonPrimitive(id.toString()));
    body.add("clients", clients);
    body.addProperty("showTag", false);
    body.add("lookup", lookup);
    JsonObject answer;
    try {
      answer = post("/v1/sync", body);
    } catch (NotSignedIn expired) {
      signIn(me);
      answer = post("/v1/sync", body);
    }
    Map<UUID, Set<String>> out = new HashMap<>();
    if (!answer.has("users") || !answer.get("users").isJsonObject()) return out;
    for (Map.Entry<String, JsonElement> e : answer.getAsJsonObject("users").entrySet()) {
      if (!e.getValue().isJsonArray()) continue;
      Set<String> on = new HashSet<>();
      for (JsonElement client : e.getValue().getAsJsonArray()) if (client.isJsonPrimitive()) on.add(client.getAsString());
      try {
        out.put(UUID.fromString(e.getKey()), on);
      } catch (IllegalArgumentException notAnId) {
        // skip it
      }
    }
    return out;
  }

  /** Off the list at once; without this the server forgets a player after 90 seconds. */
  void leave() throws IOException {
    if (token != null) post("/v1/leave", new JsonObject());
  }

  private void signIn(UUID me) throws IOException {
    token = null;
    Minecraft mc = Minecraft.getMinecraft();
    SecureRandom random = new SecureRandom();
    StringBuilder serverId = new StringBuilder();
    for (int i = 0; i < 32; i++) serverId.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
    try {
      mc.getSessionService().joinServer(mc.getSession().getProfile(), mc.getSession().getToken(), serverId.toString());
    } catch (Exception notJoined) {
      // an offline account cannot; the server refuses it below
    }
    JsonObject body = new JsonObject();
    body.addProperty("name", mc.getSession().getUsername());
    body.addProperty("serverId", serverId.toString());
    JsonObject answer;
    try {
      answer = post("/v1/login", body);
    } catch (NotSignedIn refused) {
      throw new Refused();
    }
    if (!answer.has("token")) throw new IOException("no token");
    long seconds = answer.has("expiresIn") ? answer.get("expiresIn").getAsLong() : 3600;
    token = answer.get("token").getAsString();
    tokenUntil = System.currentTimeMillis() + Math.max(60, seconds - 60) * 1000;
    signedIn = me;
  }

  private JsonObject post(String path, JsonObject body) throws IOException {
    HttpURLConnection http = (HttpURLConnection) new URL(URL + path).openConnection();
    try {
      http.setInstanceFollowRedirects(false);
      http.setConnectTimeout(10_000);
      http.setReadTimeout(15_000);
      http.setRequestMethod("POST");
      http.setDoOutput(true);
      http.setRequestProperty("Content-Type", "application/json");
      http.setRequestProperty("Accept", "application/json");
      http.setRequestProperty("User-Agent", "luka/" + Cbui.VERSION + " (Minecraft 1.8.9)");
      if (token != null) http.setRequestProperty("Authorization", "Bearer " + token);
      try (OutputStream out = http.getOutputStream()) {
        out.write(body.toString().getBytes(StandardCharsets.UTF_8));
      }
      int code = http.getResponseCode();
      if (code == 401) throw new NotSignedIn();
      if (code / 100 != 2) throw new IOException("tag server answered " + code);
      ByteArrayOutputStream text = new ByteArrayOutputStream();
      try (InputStream in = http.getInputStream()) {
        byte[] part = new byte[8192];
        for (int n; (n = in.read(part)) > 0; ) {
          text.write(part, 0, n);
          if (text.size() > MAX_ANSWER) throw new IOException("answer too large");
        }
      }
      JsonElement json = new JsonParser().parse(new String(text.toByteArray(), StandardCharsets.UTF_8));
      return json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
    } catch (RuntimeException damaged) {
      throw new IOException("unreadable answer", damaged);
    } finally {
      http.disconnect();
    }
  }
}
