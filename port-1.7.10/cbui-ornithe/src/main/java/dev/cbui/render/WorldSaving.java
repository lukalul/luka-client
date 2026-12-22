package dev.cbui.render;

import net.minecraft.server.MinecraftServer;

/**
 * The singleplayer server saves its world after the client has left it. The game closes the world's files at that same
 * moment, opens the next world or exits, and a chunk that was still being written is lost. This knows whether the last
 * server is still saving, so those steps can leave the files alone or wait.
 */
public final class WorldSaving {
  private static final long LONGEST_WAIT = 60_000;
  private static volatile MinecraftServer server;
  private static volatile Thread thread;

  private WorldSaving() {}

  /** On the server's own thread, as its loop starts. */
  public static void started(MinecraftServer started) {
    server = started;
    thread = Thread.currentThread();
  }

  /** The last server was told to stop and has not finished saving. */
  public static boolean active() {
    Thread t = thread;
    MinecraftServer s = server;
    return t != null && s != null && t != Thread.currentThread() && t.isAlive() && !s.isServerRunning();
  }

  /** Returns once the last server has finished saving (at once when there is none, or when it is still in use). */
  public static void await() {
    if (!active()) return;
    try {
      thread.join(LONGEST_WAIT);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }
}
