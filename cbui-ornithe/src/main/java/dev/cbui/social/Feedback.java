package dev.cbui.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.cbui.Cbui;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * luka's feedback form (gui/FeedbackScreen). The service says at sign-in whether this account is asked, and gives a hat for
 * an answer. Asked once per client, whichever account plays: the launcher's folder remembers that it was answered (every
 * account and Minecraft version of this install shares it), and the service takes one answer per install id.
 */
public final class Feedback {
  /** What the service asks for. */
  public static final class Ask {
    public final String form, name;
    public final LukaNet.CapeRef hat;
    public final int min, max;

    Ask(String form, String name, LukaNet.CapeRef hat, int min, int max) {
      this.form = form; this.name = name; this.hat = hat; this.min = min; this.max = max;
    }
  }

  private static volatile Ask ask;
  private static volatile boolean sending, sent;
  private static volatile String problem = "";

  private Feedback() {}

  /** The form to show now, or null. */
  public static Ask due() { return ask; }
  public static boolean sending() { return sending; }
  public static boolean sent() { return sent; }
  /** Why the last try did not arrive, "" = nothing wrong. */
  public static String problem() { return problem; }

  /** The answer to a sign-in: its "feedback" is there only when this account is to be asked. */
  static void offer(JsonElement e, LukaNet.Info me) {
    if (sending) return;
    ask = null;
    if (e == null || !e.isJsonObject()) return;
    JsonObject o = e.getAsJsonObject();
    LukaNet.CapeRef hat = LukaNet.CapeRef.parse(o.get("hat"), "hat");
    String form = LukaNet.str(o, "form");
    if (hat == null || !form.matches("[a-z0-9_-]{1,32}")) return;
    int min = Math.max(1, LukaNet.num(o, "min", 20)), max = Math.max(min, Math.min(2000, LukaNet.num(o, "max", 500)));
    Ask next = new Ask(form, me.name, hat, min, max);
    if (answeredHere(next)) {
      tellNo(next); // in case the no did not arrive; after an answer the service ignores it
      return;
    }
    sent = false;
    problem = "";
    ask = next;
  }

  static void clear() { ask = null; }

  public static void send(final Ask to, final String text, final int fpsBefore, final int fpsAfter) {
    if (sending || sent) return;
    sending = true;
    problem = "";
    LukaNet.background(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = body(to);
          body.addProperty("text", text);
          body.addProperty("fpsBefore", fpsBefore);
          body.addProperty("fpsAfter", fpsAfter);
          body.addProperty("share", true);
          LukaNet.call("POST", "/v1/feedback", body);
          sent = true;
          ask = null;
          remember(to);
        } catch (LukaNet.ApiException e) {
          problem = e.code == 401 ? "Signing in again. Try once more in a moment." : e.getMessage();
        } catch (Exception e) {
          problem = "Could not reach luka. Try again.";
        } finally {
          sending = false;
        }
      }
    });
  }

  /** Never again on this client. */
  public static void decline(Ask to) {
    ask = null;
    remember(to);
    tellNo(to);
  }

  private static JsonObject body(Ask to) {
    JsonObject body = new JsonObject();
    body.addProperty("form", to.form);
    body.addProperty("installId", new dev.cbui.report.LogSender(Minecraft.getMinecraft().mcDataDir).installId());
    return body;
  }

  private static void remember(Ask to) {
    try {
      File f = file();
      f.getParentFile().mkdirs();
      Files.write(f.toPath(), (to.form + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (Exception e) {
      Cbui.reportOnce("feedback answer", e);
    }
  }

  private static void tellNo(final Ask to) {
    LukaNet.background(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = body(to);
          body.addProperty("decline", true);
          LukaNet.call("POST", "/v1/feedback", body);
        } catch (Exception ignored) {
          // told again at the next sign-in
        }
      }
    });
  }

  /** In the launcher's folder; without the launcher in the game's config folder. */
  private static File file() {
    String home = System.getProperty("luka.home", "").trim();
    return home.isEmpty() ? new File(Minecraft.getMinecraft().mcDataDir, "config/luka-feedback.txt") : new File(home, "feedback-answered.txt");
  }

  private static boolean answeredHere(Ask a) {
    try {
      List<String> lines = Files.readAllLines(file().toPath(), StandardCharsets.UTF_8);
      return lines.contains(a.form);
    } catch (Exception none) {
      return false;
    }
  }
}
