package dev.labyvc.util;

import com.mojang.util.UUIDTypeAdapter;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Session;

public final class SessionHelper {
    private SessionHelper() {}

    public static UUID resolveSessionUuid(Session session) {
        if (session == null) return null;
        String playerId = session.getPlayerID();
        if (playerId != null && !playerId.isEmpty()) {
            try {
                return UUIDTypeAdapter.fromString(playerId);
            } catch (IllegalArgumentException ignored) {
                // Offline/dev launch without --uuid passes non-UUID playerID such as "Player0".
            }
        }
        UUID profileId = session.getProfile() != null ? session.getProfile().getId() : null;
        if (profileId != null) return profileId;
        String username = session.getUsername();
        return username != null ? EntityPlayer.getOfflineUUID(username) : new UUID(0L, 0L);
    }

    public static Block getBlock(BlockPos pos) {
        Minecraft mc = Minecraft.getMinecraft();
        return mc.theWorld == null ? null : mc.theWorld.getBlockState(pos).getBlock();
    }
}
