package dev.luka.mixin.move;

import dev.luka.module.move.FreelookModule;
import java.nio.charset.StandardCharsets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freelook: vanilla writes no body for a payload on an unknown channel; for luka's "minecraft:register" it writes the
 * channel list ("freelook:disable", and Snap Tap's "snaptap:disable" and "socd:disable"), so servers send those switches
 * to this client. The target is the encoder lambda of DiscardedPayload.codec (26.3 name lambda$codec$0); if it moves, the register is sent empty.
 */
@Mixin(DiscardedPayload.class)
public abstract class DiscardedPayloadMixin {
    @Inject(method = "method_56493", at = @At("HEAD"), require = 0) // 1.21.11 encoder lambda (26.3: lambda$codec$0)
    private static void luka$register(DiscardedPayload payload, FriendlyByteBuf buf, CallbackInfo ci) {
        try {
            if (payload != null && "minecraft:register".equals(payload.id().toString())) {
                // channel ids separated by NUL, as minecraft:register expects
                StringBuilder channels = new StringBuilder(FreelookModule.QUIT_CHANNEL);
                for (String c : dev.luka.module.move.SnapTapModule.QUIT_CHANNELS) channels.append((char) 0).append(c);
                buf.writeBytes(channels.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            dev.luka.Luka.report("freelook register", t);
        }
    }
}
