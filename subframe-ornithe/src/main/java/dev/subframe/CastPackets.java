package dev.subframe;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S38PacketPlayerListItem;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The player names in a recording's packets. Here a spawning player only has an id; the tab list knows the name. */
final class CastPackets {
    private CastPackets() {
    }

    static void read(Recording rec, Set<String> near, Set<String> all) {
        Map<UUID, String> names = new HashMap<UUID, String>();
        Set<UUID> spawned = new LinkedHashSet<UUID>();
        for (Recording.Pkt p : rec.packets) {
            try {
                if (p.id == 0x38) {
                    S38PacketPlayerListItem list = new S38PacketPlayerListItem();
                    list.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
                    if (list.getAction() != S38PacketPlayerListItem.Action.ADD_PLAYER) {
                        continue;
                    }
                    for (S38PacketPlayerListItem.AddPlayerData e : list.getEntries()) {
                        GameProfile g = e.getProfile();
                        if (g != null && g.getId() != null && g.getName() != null) {
                            names.put(g.getId(), g.getName());
                            all.add(g.getName());
                        }
                    }
                } else if (p.id == 0x0C) {
                    S0CPacketSpawnPlayer s = new S0CPacketSpawnPlayer();
                    s.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
                    spawned.add(s.getPlayer());
                }
            } catch (Throwable unreadable) {
                // that entry only
            }
        }
        for (UUID id : spawned) {
            near.add(names.get(id));
        }
    }
}
