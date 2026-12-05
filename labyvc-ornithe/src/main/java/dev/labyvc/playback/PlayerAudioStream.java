package dev.labyvc.playback;

import dev.labyvc.client.user.VoiceUserInfo;

public class PlayerAudioStream extends AudioStream {
    public final VoiceUserInfo userInfo;

    public PlayerAudioStream(VoiceUserInfo userInfo) {
        this.userInfo = userInfo;
        this.playerId = userInfo.userId;
    }

}
