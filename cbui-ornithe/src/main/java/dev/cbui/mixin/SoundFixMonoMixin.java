package dev.cbui.mixin;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.sound.sampled.AudioFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SoundFix plays sounds through OpenAL's own distance model, and OpenAL never places or fades a stereo sound: it plays
 * at full volume from anywhere. Some of the game's sounds are stereo files (wooden footsteps, cats, horse breathing,
 * portals; many packs' footsteps), so a player walking on wood up to 16 blocks away, out of sight, sounded right next
 * to you. The old sound system faded every sound by distance itself. Short sounds (not music, which streams) are mixed
 * down to mono when loaded, so they are placed and fade out like the rest.
 */
@Pseudo
@Mixin(targets = "io.github.moehreag.soundfix.b3d_audio.SoundBuffer", remap = false)
public abstract class SoundFixMonoMixin {
  @Shadow(remap = false) private ByteBuffer data;
  @Shadow(remap = false) @Final @Mutable private AudioFormat format;

  @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
  private void cbui$mono(ByteBuffer in, AudioFormat inFormat, CallbackInfo ci) {
    try {
      ByteBuffer d = data;
      AudioFormat f = format;
      if (d == null || f == null || f.getChannels() != 2 || f.getSampleSizeInBits() != 16) return;
      if (!AudioFormat.Encoding.PCM_SIGNED.equals(f.getEncoding())) return;
      ByteBuffer b = d.duplicate().order(f.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
      int start = d.position(), frames = d.remaining() / 4;
      // in place: frame i (left, right) becomes sample i, front to back, so nothing is read after it was written
      for (int i = 0; i < frames; i++) {
        int at = start + i * 4;
        b.putShort(start + i * 2, (short) ((b.getShort(at) + b.getShort(at + 2)) / 2));
      }
      d.limit(start + frames * 2);
      format = new AudioFormat(f.getEncoding(), f.getSampleRate(), 16, 1, 2, f.getFrameRate(), f.isBigEndian());
    } catch (Throwable ignored) {
      // keep the sound as it was
    }
  }
}
