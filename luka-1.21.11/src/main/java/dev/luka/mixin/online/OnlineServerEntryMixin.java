package dev.luka.mixin.online;

import dev.luka.module.online.ServerFriends;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "<friend> is here" / "N friends here" after a server's name in the multiplayer list. */
@Mixin(ServerSelectionList.OnlineServerEntry.class)
public abstract class OnlineServerEntryMixin {
    @Inject(method = "renderContent(Lnet/minecraft/client/gui/GuiGraphics;IIZF)V", at = @At("TAIL"), require = 0)
    private void luka$friendsHere(GuiGraphics g, int mouseX, int mouseY, boolean hovered, float delta, CallbackInfo ci) {
        try {
            ServerSelectionList.OnlineServerEntry self = (ServerSelectionList.OnlineServerEntry) (Object) this;
            ServerFriends.draw(g, self.getServerData(), self.getContentX(), self.getContentY());
        } catch (Throwable t) {
            dev.luka.Luka.report("server list friends", t);
        }
    }
}
