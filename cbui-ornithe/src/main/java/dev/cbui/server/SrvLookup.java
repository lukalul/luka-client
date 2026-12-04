package dev.cbui.server;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.List;
import java.util.Random;
import javax.naming.NamingEnumeration;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

/**
 * The server's "_minecraft._tcp" SRV record, read like the RFC says (2026-12-05, owner: "why cant i get on faithfulmc.net").
 * Vanilla takes the first record DNS gives and nothing else. faithfulmc.net lists two with the same priority,
 * "faithfulmc.net" (no address of its own) and "tcpshield.faithfulmc.net" (the real one); when the DNS cache answered
 * with the empty one first, every join failed with "No such host is known (faithfulmc.net)". Here the records are ordered
 * by priority, then by weight at random, and the first target that has an address is used.
 */
public final class SrvLookup {
  private static final Random RANDOM = new Random();
  private static final org.apache.logging.log4j.Logger LOG = org.apache.logging.log4j.LogManager.getLogger("luka");

  private SrvLookup() {}

  private static final class Record {
    final int priority, weight, port;
    final String target;
    int order;

    Record(int priority, int weight, int port, String target) {
      this.priority = priority;
      this.weight = weight;
      this.port = port;
      this.target = target;
    }
  }

  /** {host, port} for vanilla's ServerAddress, or null to leave it to vanilla (no SRV, one record, or none resolves). */
  public static String[] resolve(String host) {
    List<Record> records = read(host);
    if (records.size() < 2) return null;
    List<Record> ordered = order(records);
    for (Record r : ordered) {
      try {
        InetAddress.getByName(r.target);
        if (r != records.get(0)) {
          LOG.info("[SRV] {}: using {}:{} (DNS listed {} first, which did not resolve or ranks lower)",
              host, r.target, r.port, records.get(0).target);
        }
        return new String[] {r.target, Integer.toString(r.port)};
      } catch (Exception unresolved) {
        LOG.info("[SRV] {}: target {} has no address, trying the next record", host, r.target);
      }
    }
    return null;
  }

  private static List<Record> read(String host) {
    List<Record> out = new ArrayList<>();
    try {
      Hashtable<String, String> env = new Hashtable<>();
      env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
      env.put("java.naming.provider.url", "dns:");
      env.put("com.sun.jndi.dns.timeout.retries", "1");
      DirContext context = new InitialDirContext(env);
      try {
        Attributes attributes = context.getAttributes("_minecraft._tcp." + host, new String[] {"SRV"});
        Attribute srv = attributes.get("srv");
        if (srv == null) return out;
        NamingEnumeration<?> all = srv.getAll();
        while (all.hasMore()) {
          String[] parts = String.valueOf(all.next()).trim().split("\\s+");
          if (parts.length < 4) continue;
          String target = parts[3].endsWith(".") ? parts[3].substring(0, parts[3].length() - 1) : parts[3];
          if (target.isEmpty()) continue; // "." means: no service here
          out.add(new Record(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), target));
        }
      } finally {
        context.close();
      }
    } catch (Exception ignored) {
      // no SRV record: vanilla connects to the name itself
    }
    return out;
  }

  /** Lowest priority first; within one priority, a weighted random order (RFC 2782). */
  private static List<Record> order(List<Record> records) {
    List<Record> sorted = new ArrayList<>(records);
    Collections.sort(sorted, Comparator.comparingInt(r -> r.priority));
    List<Record> result = new ArrayList<>();
    int i = 0;
    while (i < sorted.size()) {
      int j = i;
      while (j < sorted.size() && sorted.get(j).priority == sorted.get(i).priority) j++;
      List<Record> group = new ArrayList<>(sorted.subList(i, j));
      while (!group.isEmpty()) {
        int total = 0;
        for (Record r : group) total += r.weight;
        Record pick = group.get(0);
        if (total > 0) {
          int roll = RANDOM.nextInt(total + 1), sum = 0;
          for (Record r : group) {
            sum += r.weight;
            if (sum >= roll) { pick = r; break; }
          }
        } else {
          pick = group.get(RANDOM.nextInt(group.size()));
        }
        result.add(pick);
        group.remove(pick);
      }
      i = j;
    }
    return result;
  }
}
