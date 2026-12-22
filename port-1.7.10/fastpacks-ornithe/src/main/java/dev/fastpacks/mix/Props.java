package dev.fastpacks.mix;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/** Reading, path rules and writing of the .properties files beside textures. */
final class Props {
    private Props() {}

    static Properties read(PackFiles pack, String path) throws IOException {
        Properties p = new Properties();
        try {
            p.load(new ByteArrayInputStream(pack.read(path, PackFiles.MAX_TEXT)));
        } catch (IllegalArgumentException e) {
            throw new IOException("damaged properties file", e);
        }
        return p;
    }

    static String get(Properties p, String key) {
        String v = p.getProperty(key);
        return v == null ? "" : v.trim();
    }

    /** Sorted keys and no date, so the same input gives the same bytes. */
    static byte[] write(Properties p) {
        Map<String, String> sorted = new TreeMap<String, String>();
        for (String k : p.stringPropertyNames()) sorted.put(k, p.getProperty(k));
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            escape(b, e.getKey(), true);
            b.append('=');
            escape(b, e.getValue(), false);
            b.append('\n');
        }
        return b.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void escape(StringBuilder b, String s, boolean key) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' && (key || i == 0) || c == '\\' || key && (c == '=' || c == ':') || i == 0 && (c == '#' || c == '!')) b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else if (c < 32 || c > 126) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
    }

    /**
     * Where a value points, relative to assets/minecraft: "./x" beside the file, "~/x" in its mcpatcher or optifine folder,
     * "minecraft:x" and anything else from the top. Null for another mod's folder.
     */
    static String resolve(String value, String owner) {
        String v = value.trim().replace('\\', '/');
        if (v.startsWith("./")) return owner.substring(0, owner.lastIndexOf('/') + 1) + v.substring(2);
        if (v.startsWith("~/")) return owner.substring(0, owner.indexOf('/') + 1) + v.substring(2);
        int colon = v.indexOf(':');
        if (colon >= 0) return v.substring(0, colon).equals("minecraft") ? v.substring(colon + 1) : null;
        while (v.startsWith("/")) v = v.substring(1);
        return v;
    }
}
