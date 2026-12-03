package dev.luka.mixin;

import dev.luka.Luka;
import dev.luka.gui.LukaMenu;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * As on 1.8.9 (LukaPauseMenu): the pause menu gets a row with "Mods & HUD" (the luka menu, opening on the hub) and
 * "Friends" (Luka Online, when it is in this build) right under Advancements / Statistics. Nothing vanilla is taken away:
 * the rows below (26.x's row of small icon buttons, Options, Save and Quit, server links) move down one row, so the
 * Confirm Disconnect hook and other mods' changes keep working.
 */
@Mixin(PauseScreen.class)
public abstract class PauseMenuMixin extends Screen {
    protected PauseMenuMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void luka$modsRow(CallbackInfo ci) {
        try {
            AbstractWidget stats = null, back = null;
            for (GuiEventListener child : children()) {
                if (!(child instanceof AbstractWidget w) || !(w.getMessage().getContents() instanceof TranslatableContents t)) continue;
                if (t.getKey().equals("gui.stats")) stats = w;
                else if (t.getKey().equals("menu.returnToGame")) back = w;
            }
            if (stats == null || back == null) return; // no pause menu buttons (F3+Escape), or a layout this does not know
            int row = stats.getY() + 24;
            for (GuiEventListener child : children()) {
                if (child instanceof AbstractWidget w && w.getY() >= row) w.setY(w.getY() + 24);
            }
            Screen self = this;
            int x = back.getX(), full = back.getWidth(), half = (full - 8) / 2;
            boolean social = friendsScreen(self) != null;
            addRenderableWidget(Button.builder(Component.literal("Mods & HUD"), b -> minecraft.setScreen(new LukaMenu(self)))
                    .bounds(x, row, social ? half : full, 20).build());
            if (social) {
                addRenderableWidget(Button.builder(Component.literal("Friends"), b -> minecraft.setScreen(friendsScreen(self)))
                        .bounds(x + full - half, row, half, 20).build());
            }
        } catch (Throwable t) {
            Luka.report("pause menu buttons", t);
        }
    }

    /** Luka Online's friends screen (found by name: the core does not need that part), or null. */
    private static Screen friendsScreen(Screen parent) {
        try {
            return (Screen) Class.forName("dev.luka.module.online.FriendsScreen").getConstructor(Screen.class).newInstance(parent);
        } catch (Throwable t) {
            return null;
        }
    }
}
