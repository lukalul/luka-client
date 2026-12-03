package dev.luka.module.online;

import dev.luka.module.Module;
import java.util.List;

/** The online batch: Luka Online (sign-in, presence, friends, requests, messages, the luka mark on nametags). */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new LukaOnlineModule());
    }
}
