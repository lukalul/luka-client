package dev.cbui.feature;

/** A HUD box that can be used with the mouse while the chat is open (Now Playing, which is a mod of its own). */
public interface ChatBox {
  /** Called after the chat has drawn itself. */
  void overChat(int mouseX, int mouseY);

  /** A click with the chat open; true when it was on the box. */
  boolean clickInChat(int mouseX, int mouseY, int button);
}
