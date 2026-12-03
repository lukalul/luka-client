package dev.subframe;

import java.util.HashMap;
import java.util.Map;

/**
 * 1.21.11 runs with intermediary names (field_1234), while the code is written with Mojang's. Reflection by name goes
 * through here: the Mojang name in a dev game (Loom's "named" runtime), the intermediary one in a real game. Only the
 * members luka looks up by name are listed (generated 2026-12-02 from Loom's 1.21.11 mappings.tiny).
 */
public final class Names {
    private static final Map<String, String> INTERMEDIARY = new HashMap<>();
    private static final boolean NAMED;

    static {
        String[][] table = {
            {"clientAvatarState", "field_62645"}, {"abilities", "field_7503"}, {"selected", "field_7545"},
            {"useItem", "field_6277"}, {"useItemRemaining", "field_6222"}, {"usingItemHand", "field_3945"},
            {"DATA_SHARED_FLAGS_ID", "field_5990"}, {"DATA_POSE", "field_18064"}, {"DATA_LIVING_ENTITY_FLAGS", "field_6257"},
            {"getViewBlockingState", "method_24225"}, {"clickCommandAction", "method_71844"}, {"playerInfoMap", "field_3693"},
            {"listedPlayers", "field_40489"}, {"setLatency", "method_2970"}, {"getFov", "method_3196"},
        };
        for (String[] e : table) INTERMEDIARY.put(e[0], e[1]);
        boolean named;
        try {
            named = "named".equals(net.fabricmc.loader.api.FabricLoader.getInstance().getMappingResolver().getCurrentRuntimeNamespace());
        } catch (Throwable t) {
            named = false;
        }
        NAMED = named;
    }

    private Names() {}

    /** The runtime name of a game field or method luka knows by its Mojang name. */
    public static String of(String mojang) {
        return NAMED ? mojang : INTERMEDIARY.getOrDefault(mojang, mojang);
    }
}
