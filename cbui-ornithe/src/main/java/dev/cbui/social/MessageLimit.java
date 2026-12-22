package dev.cbui.social;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How many friend messages may call for attention: a few a minute from one friend, so many a minute in all, and one sound
 * in a while. What is over the limit is only counted, and reported once as a number. No game classes.
 */
public final class MessageLimit {
  static final long MINUTE = 60_000L, SOUND_GAP = 10_000L;
  static final int PER_FRIEND = 3;

  private final ArrayDeque<Long> all = new ArrayDeque<Long>();
  private final Map<String, ArrayDeque<Long>> byFriend = new HashMap<String, ArrayDeque<Long>>();
  private final Map<String, Integer> held = new LinkedHashMap<String, Integer>();
  private long lastSound = Long.MIN_VALUE / 2, lastReport = Long.MIN_VALUE / 2;

  private static void forget(ArrayDeque<Long> times, long now) {
    while (!times.isEmpty() && now - times.peekFirst() >= MINUTE) times.removeFirst();
  }

  /** Whether {@code count} new messages of this friend may be shown now; else they are counted for {@link #report}. */
  public synchronized boolean allow(String friend, int count, long now, int perMinute) {
    forget(all, now);
    for (Iterator<ArrayDeque<Long>> it = byFriend.values().iterator(); it.hasNext(); ) {
      ArrayDeque<Long> times = it.next();
      forget(times, now);
      if (times.isEmpty()) it.remove();
    }
    ArrayDeque<Long> own = byFriend.get(friend);
    if (all.size() >= perMinute || own != null && own.size() >= PER_FRIEND) {
      Integer n = held.get(friend);
      held.put(friend, (n == null ? 0 : n) + count);
      if (held.size() == 1 && n == null) lastReport = now; // the first report comes a minute from now
      return false;
    }
    if (own == null) byFriend.put(friend, own = new ArrayDeque<Long>());
    own.addLast(now);
    all.addLast(now);
    return true;
  }

  /** Whether a sound may play now. */
  public synchronized boolean sound(long now) {
    if (now - lastSound < SOUND_GAP) return false;
    lastSound = now;
    return true;
  }

  /** Once a minute what was held back: friend to number of messages. Empty when there is nothing (yet). */
  public synchronized Map<String, Integer> report(long now) {
    if (held.isEmpty() || now - lastReport < MINUTE) return new LinkedHashMap<String, Integer>();
    Map<String, Integer> out = new LinkedHashMap<String, Integer>(held);
    held.clear();
    lastReport = now;
    return out;
  }

  /** That friend's messages were read: nothing to report any more. */
  public synchronized void read(String friend) {
    held.remove(friend);
  }

  public synchronized void clear() {
    all.clear();
    byFriend.clear();
    held.clear();
  }
}
