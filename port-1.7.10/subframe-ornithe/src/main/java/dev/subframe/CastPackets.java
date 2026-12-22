package dev.subframe;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S38PacketPlayerListItem;

import java.util.Set;

/** The player names in a recording's packets. Here a spawning player brings the name along; the tab list only has rows. */
final class CastPackets {
    private CastPackets() {
    }

    static void read(Recording rec, Set<String> near, Set<String> all) {
        for (Recording.Pkt p : rec.packets) {
            try {
                if (p.id == 0x0C) {
                    S0CPacketSpawnPlayer s = new S0CPacketSpawnPlayer();
                    s.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
                    near.add(s.m_88852035().getName());
                } else if (p.id == 0x38) {
                    S38PacketPlayerListItem row = new S38PacketPlayerListItem();
                    row.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
                    all.add(row.m_95002116());
                }
            } catch (Throwable unreadable) {
                // that entry only
            }
        }
    }
}
