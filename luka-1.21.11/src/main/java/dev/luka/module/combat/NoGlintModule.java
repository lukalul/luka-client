package dev.luka.module.combat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * Turns the enchantment shine off. Every enchanted item is otherwise drawn twice (the item, then the moving shine over it), so in
 * fights full of enchanted armour and swords this saves drawing. Items lose it where their render state is filled
 * (ItemStackRenderState layers), armour where the equipment layer asks the stack for foil.
 *
 * <p>The "Glint toggle key" switches the card on and off (shine hidden / shown), also while the card is off.
 */
public final class NoGlintModule extends Module {
    private final Setting.Toggle hand = add(new Setting.Toggle("Hand and inventory", true,
            "No shine on the item in your hand, the hotbar and items in menus"));
    private final Setting.Toggle world = add(new Setting.Toggle("Players, armour and dropped items", true,
            "No shine on armour and held items of every player (you in third person too), mobs, item frames and items on the ground. This is the part that saves FPS"));
    private final Setting.Key key = add(new Setting.Key("Glint toggle key", 0,
            "In game it hides or shows the enchantment shine. Escape clears it"));

    private static NoGlintModule instance;

    public NoGlintModule() {
        super("No Glint", "VISUALS", "Hide the enchantment glint", false);
        instance = this;
    }

    @Override
    public boolean onKey(int code) {
        if (code == 0 || code != key.code() || mc.player == null) return false;
        setEnabled(!enabled());
        try {
            dev.luka.config.Config.save();
        } catch (Throwable t) {
            dev.luka.Luka.report("glint key save", t);
        }
        Combat.actionBar("Enchant glint: " + (enabled() ? "hidden" : "shown"));
        return false;
    }

    /** Whether an item drawn in this display context loses its shine. */
    public static boolean hides(ItemDisplayContext context) {
        NoGlintModule m = instance;
        if (m == null || !m.enabled()) return false;
        boolean own = context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        return own ? m.hand.on() : m.world.on();
    }

    /** Armour, elytra and other worn equipment. */
    public static boolean hidesArmour() {
        NoGlintModule m = instance;
        return m != null && m.enabled() && m.world.on();
    }

    /** The foil a layer of this item state should get. */
    public static ItemStackRenderState.FoilType foil(ItemStackRenderState.FoilType wanted, ItemDisplayContext context) {
        if (wanted == null || wanted == ItemStackRenderState.FoilType.NONE) return wanted;
        try {
            return hides(context) ? ItemStackRenderState.FoilType.NONE : wanted;
        } catch (Throwable t) {
            return wanted;
        }
    }

    /** Implemented by a mixin on ItemStackRenderState (its display context is package-private). */
    public interface ContextAccess {
        ItemDisplayContext luka$displayContext();
    }
}
