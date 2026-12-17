package dev.cbui.account;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/**
 * The account's skin through Minecraft's public profile service: read the active skin, upload a new one (a PNG, with the
 * classic or slim arm model), or go back to the default skin. Another player's current skin can be looked up by name, to
 * be worn the same way. Every call blocks: run them off the game thread.
 */
public final class SkinApi {
  private SkinApi() {}

  private static final String PROFILE = "https://api.minecraftservices.com/minecraft/profile";
  private static final String SKINS = PROFILE + "/skins";
  private static final int MAX_PNG = 24 * 1024;

  /** A skin: its PNG bytes (may be null when only the address is known), its address, and whether it uses slim arms. */
  public static final class Skin {
    public final byte[] png;
    public final String url;
    public final boolean slim;
    public Skin(byte[] png, String url, boolean slim) {
      this.png = png;
      this.url = url;
      this.slim = slim;
    }
  }

  /** A failure worth showing as it is (a refused token, a name with no account, too many changes). */
  public static final class Refused extends IOException {
    public Refused(String message) {
      super(message);
    }
  }

  /** Whether the session's token can be used here: a signed-in account has a long token, an offline one does not. */
  public static boolean usable(String token) {
    return token != null && token.length() > 40 && token.indexOf('.') > 0;
  }

  /** The account's active skin, with its picture; null when it wears the default skin. */
  public static Skin current(String token) throws IOException {
    JsonObject profile = json(request("GET", PROFILE, token, null, null));
    JsonArray skins = profile.has("skins") ? profile.getAsJsonArray("skins") : new JsonArray();
    for (JsonElement e : skins) {
      JsonObject s = e.getAsJsonObject();
      if (!"ACTIVE".equalsIgnoreCase(text(s, "state"))) continue;
      String url = text(s, "url");
      if (url == null) continue;
      return new Skin(download(url), url, "SLIM".equalsIgnoreCase(text(s, "variant")));
    }
    return null;
  }

  /** Another player's current skin by name; null when they wear the default skin. */
  public static Skin ofPlayer(String name) throws IOException {
    String found;
    try {
      found = request("GET", "https://api.mojang.com/users/profiles/minecraft/" + name, null, null, null);
    } catch (Refused r) {
      throw new Refused("No account is called " + name + ".");
    }
    String id = found.isEmpty() ? null : text(json(found), "id");
    if (id == null) throw new Refused("No account is called " + name + ".");
    JsonObject profile = json(request("GET", "https://sessionserver.mojang.com/session/minecraft/profile/" + id, null, null, null));
    if (!profile.has("properties")) return null;
    for (JsonElement e : profile.getAsJsonArray("properties")) {
      JsonObject p = e.getAsJsonObject();
      if (!"textures".equals(text(p, "name"))) continue;
      JsonObject textures = json(new String(Base64.getDecoder().decode(text(p, "value")), StandardCharsets.UTF_8));
      JsonObject all = textures.has("textures") ? textures.getAsJsonObject("textures") : null;
      JsonObject skin = all != null && all.has("SKIN") ? all.getAsJsonObject("SKIN") : null;
      if (skin == null) return null;
      String url = text(skin, "url");
      JsonObject meta = skin.has("metadata") ? skin.getAsJsonObject("metadata") : null;
      boolean slim = meta != null && "slim".equalsIgnoreCase(text(meta, "model"));
      return new Skin(download(url), url, slim);
    }
    return null;
  }

  /** Wears `png` with the given arm model. */
  public static void upload(String token, byte[] png, boolean slim) throws IOException {
    if (png == null || png.length == 0) throw new Refused("No picture to upload.");
    if (png.length > MAX_PNG) throw new Refused("That picture is too big for a skin.");
    String boundary = "luka" + UUID.randomUUID().toString().replace("-", "");
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n" + (slim ? "slim" : "classic") + "\r\n"
        + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n";
    body.write(head.getBytes(StandardCharsets.UTF_8));
    body.write(png);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    request("POST", SKINS, token, "multipart/form-data; boundary=" + boundary, body.toByteArray());
  }

  /** Back to the default skin. */
  public static void reset(String token) throws IOException {
    request("DELETE", SKINS + "/active", token, null, null);
  }

  /** A skin picture from any web address (a page that is the PNG itself). */
  public static byte[] fromLink(String link) throws IOException {
    URL url;
    try { url = new URL(link); } catch (Exception bad) { throw new Refused("That is not a link."); }
    String protocol = url.getProtocol();
    if (!"http".equals(protocol) && !"https".equals(protocol)) throw new Refused("Only http and https links work.");
    if (link.startsWith("http://textures.minecraft.net/")) link = "https://" + link.substring(7);
    HttpURLConnection c = open(link, "GET");
    int code = c.getResponseCode();
    if (code >= 400) throw new Refused("That link answered " + code + ".");
    try {
      return read(c.getInputStream(), MAX_PNG * 3);
    } catch (IOException tooLong) {
      throw new Refused("That link is not a skin picture.");
    }
  }

  /** A skin picture from the texture server. */
  public static byte[] download(String url) throws IOException {
    if (url == null || !(url.startsWith("http://textures.minecraft.net/") || url.startsWith("https://textures.minecraft.net/")))
      throw new Refused("That skin is not on Minecraft's texture server.");
    HttpURLConnection c = open(url.replace("http://", "https://"), "GET");
    if (c.getResponseCode() >= 400) throw new IOException("HTTP " + c.getResponseCode() + " from the texture server");
    return read(c.getInputStream(), MAX_PNG * 4);
  }

  private static HttpURLConnection open(String url, String method) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(30000);
    c.setRequestMethod(method);
    c.setRequestProperty("User-Agent", "luka");
    return c;
  }

  private static String request(String method, String url, String token, String type, byte[] body) throws IOException {
    HttpURLConnection c = open(url, method);
    c.setRequestProperty("Accept", "application/json");
    if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
    if (body != null) {
      c.setDoOutput(true);
      c.setRequestProperty("Content-Type", type);
      c.setFixedLengthStreamingMode(body.length);
      try (OutputStream out = c.getOutputStream()) {
        out.write(body);
      }
    }
    int code = c.getResponseCode();
    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
    String text = in == null ? "" : new String(read(in, 1 << 20), StandardCharsets.UTF_8);
    if (code == 401 || code == 403) throw new Refused("The account's sign-in ran out: sign in again in the launcher.");
    if (code == 429) throw new Refused("Too many skin changes: wait a minute and try again.");
    if (code == 404) throw new Refused("Not found.");
    if (code == 400) {
      String message = null;
      try { message = text(json(text), "errorMessage"); } catch (Throwable ignored) { }
      throw new Refused(message != null ? message : "Minecraft refused that skin.");
    }
    if (code >= 400) throw new IOException("HTTP " + code + " from " + url);
    return text;
  }

  private static byte[] read(InputStream in, int max) throws IOException {
    try (InputStream stream = in) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int n;
      while ((n = stream.read(buffer)) > 0) {
        out.write(buffer, 0, n);
        if (out.size() > max) throw new IOException("answer too long");
      }
      return out.toByteArray();
    }
  }

  private static JsonObject json(String text) {
    JsonElement e = new JsonParser().parse(text);
    return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
  }

  private static String text(JsonObject o, String key) {
    JsonElement e = o.get(key);
    return e == null || e.isJsonNull() ? null : e.getAsString();
  }
}
