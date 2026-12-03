package dev.luka.module.move;

import dev.luka.Luka;
import dev.luka.module.Module;
import net.minecraft.client.Minecraft;

/**
 * Raw Input. 1.21.11 has its own "Raw Input" mouse option (GLFW raw mouse motion), so this card is a switch over it:
 * on, the camera turns exactly as the device reports; off, Windows' pointer speed and "Enhance pointer precision" apply
 * first. Same switch as in 1.8.9 and 26.3 (where it set SDL's relative-mode hint instead).
 */
public final class RawInputModule extends Module {
    private Boolean applied;
    private boolean unavailable;

    public RawInputModule() {
        super("Raw Input", "UTILITY", "Mouse movement straight from the device, without Windows' pointer speed and acceleration", true);
    }

    @Override
    public void tick() {
        if (unavailable) return;
        boolean raw = enabled();
        if (applied != null && applied == raw) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options == null) return;
            // the option's own callback updates the window (it only switches when the system supports raw motion)
            if (mc.options.rawMouseInput().get() != raw) mc.options.rawMouseInput().set(raw);
            applied = raw;
        } catch (Throwable t) {
            unavailable = true;
            Luka.report("raw input", t);
        }
    }
}
