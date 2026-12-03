package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.OptionInstance;

/**
 * Menu Blur: a switch over 26.3's own "Menu Background Blur" option (Options.menuBackgroundBlurriness, 0..10, vanilla 5).
 * On, the option is held at the Strength slider; off (the default, as on 1.8.9), it is held at 0, so menus show the world
 * sharp. The value is only written when it differs, so the game saves it in options.txt as usual.
 */
public final class MenuBlur extends Module {
    private final Setting.Slider strength = add(new Setting.Slider("Strength", 5, 1, 10, 1,
            "How strongly the world behind a menu is blurred"));

    public MenuBlur() {
        super("Menu Blur", "VISUALS", "Blurs the world behind open menus", false);
    }

    @Override
    protected void onEnable() { apply(); }

    @Override
    protected void onDisable() { apply(); }

    @Override
    public void tick() { apply(); }

    private void apply() {
        try {
            if (mc.options == null) return;
            OptionInstance<Integer> blur = mc.options.menuBackgroundBlurriness();
            int want = enabled() ? Math.round(strength.get()) : 0;
            Integer now = blur.get();
            if (now == null || now != want) blur.set(want);
        } catch (Throwable t) {
            dev.luka.Luka.report("Menu Blur", t);
        }
    }
}
