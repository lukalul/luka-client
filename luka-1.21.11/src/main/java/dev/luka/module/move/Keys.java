package dev.luka.module.move;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import net.minecraft.client.KeyMapping;

/** Reads what the player's hands are doing on a vanilla key, whatever its toggle state says. */
final class Keys {
    private Keys() { }

    /** Whether the key or mouse button bound to {@code mapping} is held right now. */
    static boolean physicallyDown(KeyMapping mapping) {
        try {
            if (mapping == null || mapping.isUnbound()) return false;
            InputConstants.Key key = InputConstants.getKey(mapping.saveString());
            if (key.getType() == InputConstants.Type.KEYSYM) return InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), key.getValue());
            if (key.getType() == InputConstants.Type.MOUSE) return Luka.isDown(-key.getValue());
            return false;
        } catch (Throwable notReady) {
            return false;
        }
    }
}
