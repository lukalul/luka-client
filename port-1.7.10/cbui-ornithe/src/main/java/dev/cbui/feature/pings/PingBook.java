package dev.cbui.feature.pings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/** The markers that show now. Client thread only. */
public final class PingBook {
  /** Two presses this close together make a danger marker. */
  static final long TWICE = 450;
  /** Markers one player can have at a time: the oldest makes room. */
  static final int EACH = 4;

  public static final class Mark {
    public final UUID from;
    public final String name;
    public final double x, y, z;
    public final int dim, colour;
    public boolean danger;
    /** When it was set or last renewed, and when it goes (ms). */
    public long at, until;
    /** The distance last written on it. */
    int blocks = -1;
    String distance = "";

    Mark(UUID from, String name, double x, double y, double z, int dim, int colour) {
      this.from = from;
      this.name = name;
      this.x = x;
      this.y = y;
      this.z = z;
      this.dim = dim;
      this.colour = colour;
    }
  }

  private final List<Mark> marks = new ArrayList<Mark>();

  public List<Mark> marks() { return Collections.unmodifiableList(marks); }

  public void clear() { marks.clear(); }

  /** Drops what ran out; whether any is left. */
  public boolean clean(long now) {
    for (Iterator<Mark> it = marks.iterator(); it.hasNext(); ) if (now >= it.next().until) it.remove();
    return !marks.isEmpty();
  }

  /**
   * One of your own at a place {@code far} blocks away. Near one that still shows, that one is renewed where it is, and
   * turned into a danger marker when the last press was just now. The answer is the marker to send.
   */
  public Mark own(UUID me, String name, double x, double y, double z, int dim, int colour, double far, long now, long stay) {
    double near = Math.max(2.5, far * 0.06); // far away the hand moves the spot more
    Mark m = near(me, x, y, z, dim, near);
    if (m != null) {
      if (now - m.at <= TWICE) m.danger = true;
      m.at = now;
      m.until = now + stay;
      return m;
    }
    return add(new Mark(me, name, x, y, z, dim, colour), now, now + stay);
  }

  /** One of somebody else's, {@code age} ms old. */
  public Mark received(UUID from, String name, double x, double y, double z, int dim, int colour, boolean danger, long age, long now, long stay) {
    long until = now + stay - Math.max(0, age);
    if (until <= now) return null;
    Mark m = near(from, x, y, z, dim, 0.5); // a renewed one comes with the same place
    if (m != null) {
      m.danger = danger;
      m.at = now;
      m.until = until;
      return m;
    }
    m = add(new Mark(from, name, x, y, z, dim, colour), now, until);
    m.danger = danger;
    return m;
  }

  /** As it was at some moment of a recording. */
  void put(Mark m, long at, long until) {
    m.at = at;
    m.until = until;
    marks.add(m);
  }

  private Mark add(Mark m, long now, long until) {
    int n = 0;
    Mark oldest = null;
    for (Mark o : marks) {
      if (!o.from.equals(m.from)) continue;
      n++;
      if (oldest == null || o.at < oldest.at) oldest = o;
    }
    if (n >= EACH) marks.remove(oldest);
    m.at = now;
    m.until = until;
    marks.add(m);
    return m;
  }

  private Mark near(UUID from, double x, double y, double z, int dim, double most) {
    Mark best = null;
    double bestD = most * most;
    for (Mark m : marks) {
      if (!m.from.equals(from) || m.dim != dim) continue;
      double dx = m.x - x, dy = m.y - y, dz = m.z - z, d = dx * dx + dy * dy + dz * dz;
      if (d > bestD) continue;
      bestD = d;
      best = m;
    }
    return best;
  }
}
