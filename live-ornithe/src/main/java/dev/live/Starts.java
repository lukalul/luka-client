package dev.live;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.MethodNode;

/** What a jar does while the game starts: that does not happen again. */
final class Starts {
    /** Says something about the mod only, or nothing changes with it. */
    private static final Set<String> TEXT = new HashSet<>(Arrays.asList("version", "name", "description", "authors", "contributors", "contact", "license", "icon"));

    private Starts() { }

    /** @return whether a part of the new jar only counts after the next start; the rest can go in */
    static boolean differ(String file, Map<String, byte[]> was, Map<String, byte[]> now) throws Remake.Cannot {
        JsonObject a = json(was), b = json(now);
        Set<String> keys = new HashSet<>();
        for (Map.Entry<String, JsonElement> e : a.entrySet()) keys.add(e.getKey());
        for (Map.Entry<String, JsonElement> e : b.entrySet()) keys.add(e.getKey());
        for (String k : keys) if (!TEXT.contains(k) && !String.valueOf(a.get(k)).equals(String.valueOf(b.get(k)))) throw new Remake.Cannot(file + " starts differently: " + k);
        boolean rest = false;
        for (Map.Entry<String, byte[]> e : now.entrySet()) if (e.getKey().startsWith("META-INF/jars/")) rest |= !Arrays.equals(e.getValue(), was.get(e.getKey()));
        if (b.has("entrypoints")) for (Map.Entry<String, JsonElement> e : b.getAsJsonObject("entrypoints").entrySet()) for (JsonElement c : e.getValue().getAsJsonArray()) {
            if (!c.isJsonPrimitive()) continue;
            String n = c.getAsString().replace('.', '/') + ".class";
            if (was.containsKey(n) && now.containsKey(n)) rest |= !start(was.get(n)).equals(start(now.get(n)));
        }
        return rest;
    }

    private static JsonObject json(Map<String, byte[]> jar) {
        return new JsonParser().parse(new String(jar.get("fabric.mod.json"), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** What the loader calls, without version numbers in it. */
    private static String start(byte[] code) {
        StringBuilder s = new StringBuilder();
        for (MethodNode m : Text.node(code).methods) if (m.name.startsWith("onInitialize") || m.name.equals("onPreLaunch")) s.append(Text.of(m).replaceAll("\\d+\\.\\d+\\.\\d+(-x\\d+)?", "#"));
        return s.toString();
    }
}
