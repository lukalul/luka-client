package dev.labyvc.playback.realistic;

import dev.labyvc.client.user.VoiceUserInfo;
import dev.labyvc.playback.PlayerAudioStream;
import dev.labyvc.playback.VoiceFilterChain;
import net.minecraft.entity.player.EntityPlayer;

public class RealisticAudioStream extends PlayerAudioStream {
    public final EntityPlayer entity;

    public RealisticAudioStream(EntityPlayer entity, VoiceUserInfo userInfo) {
        super(userInfo);
        this.entity = entity;
    }

    @Override
    public boolean isTalking() { return lastPacketTime + 500L > System.currentTimeMillis(); }

    @Override
    public boolean isExpired() { return super.isExpired() || entity.isDead; }
}
