package dev.envoy.render;

import dev.envoy.Envoy;
import dev.envoy.module.beam.BeamState;
import dev.envoy.module.border.BorderState;
import dev.envoy.module.hologram.HologramState;
import dev.envoy.module.team.TeamState;
import dev.envoy.module.tntcountdown.TntCountdownState;
import dev.envoy.module.waypoint.LocalWaypoints;
import dev.envoy.module.waypoint.WaypointState;

/** The marks in the world, at the end of a shader pack when one is on. */
public final class WorldMarks {
    private WorldMarks() { }

    public static void draw(final float partialTicks) {
        // the renderer copies the depth of the world for this, so it is only asked when there is a mark
        if (any() && AfterPack.takes(new Runnable() {
            @Override public void run() {
                Envoy.onRenderWorld(partialTicks);
            }
        })) return;
        Envoy.onRenderWorld(partialTicks);
    }

    private static boolean any() {
        return LocalWaypoints.hasCurrent() || !WaypointState.all().isEmpty() || !BeamState.isEmpty() || !BorderState.isEmpty()
            || !HologramState.isEmpty() || !TntCountdownState.isEmpty() || !TeamState.members().isEmpty();
    }
}
