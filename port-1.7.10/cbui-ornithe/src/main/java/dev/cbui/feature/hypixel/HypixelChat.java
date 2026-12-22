package dev.cbui.feature.hypixel;

import net.minecraft.util.IChatComponent;

/** Entry point for chat lines (called by the chat mixin before a message is added to the chat box). */
public final class HypixelChat {
  private HypixelChat() {}

  /** True when the message should be hidden, which happens only on Hypixel. */
  public static boolean onMessage(IChatComponent message) {
    if (message == null) return false;
    try {
      dev.cbui.feature.kills.Kills.onChat(HypixelText.strip(message.getUnformattedText()));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("kills in chat", error);
    }
    try {
      HypixelState.tick();
      if (!HypixelState.onHypixel) return false;
      String plain = HypixelText.strip(message.getUnformattedText());
      HypixelModule card = HypixelModule.active();
      boolean hide = false;
      for (String raw : plain.split("\n")) {
        String line = raw.trim();
        if (line.isEmpty()) continue;
        HypixelState.onLine(line);
        if (card != null && card.onLine(line)) hide = true;
      }
      if (card != null) card.onMessage(message, plain);
      return hide;
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("hypixel chat", error);
      return false;
    }
  }
}
