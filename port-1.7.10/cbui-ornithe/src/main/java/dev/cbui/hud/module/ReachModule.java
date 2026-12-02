package dev.cbui.hud.module;

import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.util.MovingObjectPosition;

/** Display-only: distance from your eyes to the entity under the crosshair when you last swung. */
public final class ReachModule extends ValueModule {
    private static final String[] EMPTY = {"-", "-.-", "-.--", "-.---"};
    private final Setting.Slider decimals = grouped("Display", add(new Setting.Slider("Decimals", 1, 0, 3, 1,
        "How many digits after the point, like 3 (0), 3.1 (1) or 3.12 (2)")));
    private final Setting.Slider clearAfter = grouped("Display", add(new Setting.Slider("Clear after", 0, 0, 30, 1,
        "Seconds after the last hit before the reach is cleared (0: keep showing the last hit)")));
    private boolean wasSwinging;
    private double last = -1;
    private long lastHit;
    private boolean dirty = true;
    private int builtDecimals = -1;

    public ReachModule() { super("Reach", false, Anchor.TOP_CENTER, 0, 49, "blocks", "3.0", new Range(6, .1f, 2, RED, 3, GREEN)); }

    @Override public void tick() {
        if (mc.thePlayer == null) return;
        boolean swinging = mc.thePlayer.isSwingInProgress;
        if (swinging && !wasSwinging) {
            MovingObjectPosition mop = mc.objectMouseOver;
            if (mop != null && mop.typeOfHit == net.minecraft.util.MovingObjectPosition$MovingObjectType.ENTITY && mop.hitVec != null) {
                double dx = mop.hitVec.xCoord - mc.thePlayer.posX;
                double dy = mop.hitVec.yCoord - (mc.thePlayer.posY + mc.thePlayer.getEyeHeight());
                double dz = mop.hitVec.zCoord - mc.thePlayer.posZ;
                last = Math.sqrt(dx * dx + dy * dy + dz * dz);
                lastHit = System.currentTimeMillis();
                dirty = true;
            }
        }
        wasSwinging = swinging;
        float clear = clearAfter.get();
        if (clear > 0 && last >= 0 && System.currentTimeMillis() - lastHit > clear * 1000f) {
            last = -1;
            dirty = true;
        }
        int places = Math.round(decimals.get());
        if (places != builtDecimals) {
            builtDecimals = places;
            sampleValue(places == 0 ? "3" : "3." + "000".substring(0, places));
            dirty = true;
        }
        if (dirty) {
            dirty = false;
            if (last < 0) { noValue(EMPTY[places]); return; }
            long scale = places == 0 ? 1 : places == 1 ? 10 : places == 2 ? 100 : 1000;
            long n = Math.round(last * scale);
            String text = Long.toString(n / scale);
            if (places > 0) {
                String frac = Long.toString(scale + n % scale).substring(1);
                text = text + "." + frac;
            }
            value((double) n / scale, text);
        }
    }
}
