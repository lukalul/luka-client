package dev.luka.module.chat;

/** Added to vanilla's ChatComponent by the chat mixin: which message is under a point of the screen. */
public interface ChatLines {
    /** The plain text of the whole chat message drawn at GUI point (x, y), or null when no message is there. */
    String luka$messageAt(double x, double y);
}
