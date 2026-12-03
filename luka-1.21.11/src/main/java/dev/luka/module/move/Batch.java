package dev.luka.module.move;

import dev.luka.module.Module;
import java.util.List;

/** The "move" batch: movement keys, camera and view mods, and the sky and light mods that came with them. */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new ToggleSprintModule());
        out.add(new ZoomModule());
        out.add(new FreelookModule());
        out.add(new SnapTapModule());
        out.add(new FovChangerModule());
        out.add(new RawInputModule());
        out.add(new FullbrightModule());
        out.add(new TimeChangerModule());
        out.add(new SmoothSkiesModule());
        out.add(new HideBlocksModule());
    }
}
