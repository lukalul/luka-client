package dev.cbui.hud.module;

import dev.cbui.hud.Anchor;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;

/**
 * Server latency as reported by the tab list entry for the local player. Color by value uses the Tab List's Good ping and
 * Bad ping (green, yellow between, red), so the two never disagree; the Tab List card is the one place to change them.
 */
public final class PingModule extends ValueModule {
    public PingModule() { super("Ping", false, Anchor.TOP_RIGHT, -5, 27, "ms", "48", new Range(1000, 1, 50, GREEN, 150, RED)); }

    @Override protected String colorRuleTip() {
        return "Colour the ping green, yellow or red by the Good ping and Bad ping set on the Tab List card";
    }

    @Override protected int ruleColor(double ms) { return dev.cbui.feature.tablist.TabListModule.pingColorFor((int) ms); }

    @Override public void tick() {
        NetHandlerPlayClient net = mc.getNetHandler();
        NetworkPlayerInfo info = net == null || mc.thePlayer == null ? null : net.getPlayerInfo(mc.thePlayer.getUniqueID());
        if (info == null || mc.isSingleplayer()) noValue("--"); else value(info.getResponseTime());
    }
}
