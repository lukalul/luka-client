package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.server.packs.repository.Pack;

/** The resource packs you have on, highest priority first, so a pack swap is visible at a glance. */
public final class ResourcePacksModule extends HudModule {
    private final Setting.Slider maxLines = add(new Setting.Slider("Max packs", 5, 1, 12, 1, ""));
    private final Setting.Slider maxWidth = add(new Setting.Slider("Max width", 160, 60, 300, 10, "Longer pack names are cut short with ..."));

    private List<String> names = List.of("Default");
    private int cooldown;

    public ResourcePacksModule() { super("Resource packs", "Lists the resource packs you have on", false, 0.72f, 0.95f); }

    @Override
    public void tick() {
        // the pack list only changes when you apply packs; every two seconds is plenty
        if (!enabled() || cooldown-- > 0) return;
        cooldown = 40;
        List<Pack> selected = new ArrayList<>(mc.getResourcePackRepository().getSelectedPacks());
        List<String> out = new ArrayList<>();
        int limit = Math.round(maxWidth.get());
        // the repository lists lowest priority first; the pack that wins goes on top. Built-in required packs
        // (the game's own assets, mod resources) are not something you picked, so they are left out.
        for (int i = selected.size() - 1; i >= 0 && out.size() < Math.round(maxLines.get()); i--) {
            Pack p = selected.get(i);
            if (p.isRequired() || "vanilla".equals(p.getId())) continue;
            out.add(fit(strip(p.getTitle().getString()), limit));
        }
        if (out.isEmpty()) out.add("Default");
        names = out;
    }

    private static String strip(String name) {
        String plain = name.replaceAll("§.", "");
        return plain.endsWith(".zip") ? plain.substring(0, plain.length() - 4) : plain;
    }

    private String fit(String text, int width) {
        if (textWidth(text) <= width) return text;
        String out = text;
        while (out.length() > 1 && textWidth(out + "...") > width) out = out.substring(0, out.length() - 1);
        return out + "...";
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        if (editor) cooldown = 0;
        int y = 0, w = 20;
        for (String n : names) {
            text(g, n, 0, y, color());
            w = Math.max(w, textWidth(n));
            y += 10;
        }
        size(w, Math.max(9, y - 1));
    }
}
