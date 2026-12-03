package dev.luka.module.move;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;

/**
 * Toggle sprint and toggle sneak in one module with one status line on screen (in 1.8.9 this replaced the separate
 * "Always sprint" and "Toggle sneak" modules on 2026-11-13; both live on here as the Sprint "Always" mode and the
 * "Toggle sneak" switch).
 *
 * <p>How it sits with 26.3's own "Sprint: Toggle" and "Sneak: Toggle" options (Controls): those make the sprint and sneak
 * keys {@link net.minecraft.client.ToggleKeyMapping}s that ask the option whether to toggle. While this module is on it
 * answers that question for the two keys instead (ToggleKeyMappingMixin): Sprint "Toggle" and Toggle sneak make the
 * key toggle, the vanilla toggle code does the rest (including keeping the state across menus). Sprint "Always" presses
 * sprint in the movement input every tick (KeyboardInputMixin), exactly what holding the key does, so the game still
 * decides every start and stop as in vanilla. Sprint "Off" and module off leave the vanilla options in charge.
 * options.txt is never changed: switching the module off gives you your own vanilla settings back.
 */
public final class ToggleSprintModule extends HudModule {
    public static final String TOGGLE = "Toggle", ALWAYS = "Always", OFF = "Off";
    private static volatile ToggleSprintModule instance;
    /** While true every toggle key acts as a plain key (used to put a key back to the physical state). */
    private static boolean releasing;

    private final Setting.Choice sprintMode = add(new Setting.Choice("Sprint", TOGGLE,
            "Toggle: tap the sprint key to keep sprinting. Always: sprints whenever you move forward, nothing to press. Off: vanilla sprinting",
            TOGGLE, ALWAYS, OFF));
    private final Setting.Toggle toggleSneak = add(new Setting.Toggle("Toggle sneak", false,
            "Tap the sneak key to keep sneaking, tap again to stop"));
    private final Setting.Toggle inContainers = add(new Setting.Toggle("Sneak in containers", false,
            "While a chest, furnace, crafting table or inventory is open"));
    private final Setting.Toggle showLabel = add(new Setting.Toggle("Show label", true,
            "The status text; off it still works and nothing is drawn"));
    private final Setting.Text sprintToggledText = line("Sprinting (toggled)", "[Sprinting (Toggled)]", "Shown while toggle sprint is on. An empty line shows nothing");
    private final Setting.Text sprintAlwaysText = line("Sprinting (always)", "[Sprinting (Always)]", "Shown while sprinting with Sprint set to Always");
    private final Setting.Text sprintHeldText = line("Sprinting (held)", "[Sprinting (Key Held)]", "Shown while you hold the sprint key");
    private final Setting.Text sprintVanillaText = line("Sprinting (vanilla)", "[Sprinting (Vanilla)]", "Shown while sprinting by double-tapping forward");
    private final Setting.Text sneakToggledText = line("Sneaking (toggled)", "[Sneaking (Toggled)]", "Shown while toggle sneak is on");
    private final Setting.Text sneakHeldText = line("Sneaking (held)", "[Sneaking (Key Held)]", "Shown while you hold the sneak key");
    private final Setting.Text sneakContainerText = line("Sneaking (container)", "[Sneaking (Container)]", "Shown while sneaking in an open container");
    private final Setting.Text flyingText = line("Flying", "[Flying]", "Shown while flying");
    private final Setting.Text descendingText = line("Descending", "[Descending]", "Shown while flying down with the sneak key");
    private final Setting.Text ridingText = line("Riding", "[Riding]", "Shown while riding a horse, boat or minecart");
    private final Setting.Text dismountingText = line("Dismounting", "[Dismounting]", "Shown while pressing the sneak key to get off");

    /** What the module told the toggle keys on the last tick. */
    private String activeMode = OFF;
    private boolean sneakActive;
    private volatile boolean containerSneak;
    private boolean sprintToggled, sneakToggled;
    private String text = "";
    private boolean idle = true;

    public ToggleSprintModule() {
        super("Toggle sprint", "Toggle or always sprint, toggle sneak, and a status line like [Sprinting (Toggled)]", false, 0.43f, 0.78f);
        background.setDefault(false);
        shadow.markBasic(); // UI review 2026-12-03 (player report): Text shadow without unfolding the Text group
        instance = this;
    }

    private Setting.Text line(String name, String value, String tip) {
        // UI review 2026-12-03 (as on 1.8.9): "empty shows nothing" is said once, on the first line, not on all eleven
        return add(new Setting.Text(name, value, 48, tip));
    }

    @Override
    public String category() { return "UTILITY"; }

    // ---- hooks ----

    /** For ToggleKeyMappingMixin: whether {@code key} should toggle, or null to ask the vanilla option. */
    public static Boolean needsToggle(Object key) {
        if (releasing) return Boolean.FALSE;
        ToggleSprintModule m = instance;
        if (m == null || m.mc.options == null) return null;
        if (key == m.mc.options.keySprint && TOGGLE.equals(m.activeMode)) return Boolean.TRUE;
        if (key == m.mc.options.keyShift && m.sneakActive) return Boolean.TRUE;
        return null;
    }

    /** For KeyboardInputMixin: the movement keys after "Always" sprint and "Sneak in containers". */
    public static Input adjust(Input in) {
        ToggleSprintModule m = instance;
        if (m == null || in == null || !m.enabled()) return in;
        boolean sprint = in.sprint(), shift = in.shift();
        if (ALWAYS.equals(m.activeMode) && m.mc.screen == null && m.mc.player != null) sprint = true;
        if (m.containerSneak) shift = true;
        if (sprint == in.sprint() && shift == in.shift()) return in;
        return new Input(in.forward(), in.backward(), in.left(), in.right(), in.jump(), shift, sprint);
    }

    // ---- tick ----

    @Override
    public void tick() {
        if (mc.options == null) return;
        KeyMapping sprintKey = mc.options.keySprint, sneakKey = mc.options.keyShift;
        String mode = enabled() ? sprintMode.get() : OFF;
        boolean sneakOn = enabled() && toggleSneak.on();
        // the module stops answering for a key: give it back its physical state, so it is not left toggled on
        if (TOGGLE.equals(activeMode) && !TOGGLE.equals(mode)) release(sprintKey);
        if (sneakActive && !sneakOn) release(sneakKey);
        activeMode = mode;
        sneakActive = sneakOn;

        boolean noScreen = mc.screen == null;
        boolean container = sneakOn && inContainers.on() && mc.screen instanceof AbstractContainerScreen<?>;
        containerSneak = container;
        // a menu releases the keys and vanilla puts them back on close, so the toggled state is read outside menus
        if (noScreen) {
            sprintToggled = (TOGGLE.equals(mode) || OFF.equals(mode) && vanillaToggle(true)) && sprintKey.isDown();
            sneakToggled = (sneakOn || vanillaToggle(false)) && sneakKey.isDown();
        }
        if (!enabled()) {
            idle = true;
            return;
        }

        LocalPlayer player = mc.player;
        boolean sprinting = player != null && player.isSprinting();
        boolean sprintHeld = Keys.physicallyDown(sprintKey);
        boolean sneakDown = Keys.physicallyDown(sneakKey) && noScreen || sneakToggled;
        Setting.Text line;
        if (player == null) line = null;
        else if (player.isPassenger()) line = sneakDown ? dismountingText : ridingText;
        else if (player.getAbilities().flying) line = sneakDown ? descendingText : flyingText;
        else if (container) line = sneakContainerText;
        else if (sneakToggled) line = sneakToggledText;
        else if (player.isShiftKeyDown()) line = sneakHeldText;
        else if (ALWAYS.equals(mode)) line = sprinting ? sprintAlwaysText : null;
        else if (sprintToggled) line = sprintToggledText;
        else if (sprinting && sprintHeld) line = sprintHeldText;
        else if (sprinting) line = sprintVanillaText;
        else line = null;
        text = line == null ? "" : line.get();
        idle = text.isEmpty();
    }

    private boolean vanillaToggle(boolean sprint) {
        try {
            return Boolean.TRUE.equals(sprint ? mc.options.toggleSprint().get() : mc.options.toggleCrouch().get());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void release(KeyMapping key) {
        releasing = true;
        try {
            key.setDown(Keys.physicallyDown(key));
        } finally {
            releasing = false;
        }
    }

    @Override
    protected void onDisable() {
        containerSneak = false;
        idle = true;
    }

    // ---- drawing ----

    @Override
    protected boolean visible(boolean editor) {
        return showLabel.on() && (editor || !idle);
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        String s = idle ? sprintToggledText.get() : text;
        if (s.isEmpty()) s = "[Sprinting (Toggled)]";
        size(textWidth(s), 9);
        text(g, s, 0, 0, color());
    }
}
