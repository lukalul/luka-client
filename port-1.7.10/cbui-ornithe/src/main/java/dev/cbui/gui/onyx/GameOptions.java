package dev.cbui.gui.onyx;

import dev.cbui.config.PerfOptions;
import dev.cbui.config.VideoOptions;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundCategory;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.GameSettings$Options;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer$EnumChatVisibility;

/** Minecraft's own options as rows of the mod menu's search: video, mouse, sounds, chat, every key, and its other pages. */
final class GameOptions {
  /** A row and the page of Options it is from; {@link #apply} is null for the Video Settings rows, which apply by name. */
  static final class Option {
    final Setting<?> s;
    final String page;
    private final Runnable apply;
    /** Not null: a page that is only opened from here. */
    final Runnable open;
    /** Shows the row on the page of the game's options it is from, with a light on it; the menu is where Done leads back to. */
    java.util.function.Consumer<GuiScreen> show;

    private Option showing(java.util.function.Consumer<GuiScreen> show) {
      this.show = show;
      return this;
    }

    private Option(Setting<?> s, String page, Runnable apply, Runnable open) {
      this.s = s;
      this.page = page;
      this.apply = apply;
      this.open = open;
    }

    void apply() {
      if (apply == null) PerfOptions.apply(s);
      else {
        apply.run();
        unsaved = true;
      }
    }
  }

  private static boolean unsaved;

  private GameOptions() {}

  static List<Option> all(GuiScreen from) {
    final Minecraft mc = Minecraft.getMinecraft();
    final GameSettings g = mc.gameSettings;
    List<Option> out = new ArrayList<>();
    Set<String> names = new HashSet<>();
    List<Setting<?>> video = new ArrayList<>(VideoOptions.build());
    video.addAll(PerfOptions.build());
    for (Setting<?> s : video) if (names.add(s.name())) out.add(new Option(s, "Video", null, null).showing(menu -> dev.cbui.gui.VideoSettingsScreen.showRow(s)));
    // Controls
    Setting.Slider fov = slider("FOV", g.fovSetting, 30, dev.cbui.config.OptionSteps.MAX_FOV, "How wide your view is");
    out.add(new Option(fov, "Options", () -> g.fovSetting = fov.get(), null).showing(menu -> ShowOption.button(new net.minecraft.client.gui.GuiOptions(menu, g), GameSettings$Options.FOV.returnEnumOrdinal())));
    Setting.Slider speed = slider("Mouse sensitivity (%)", (int) (g.mouseSensitivity * 200f), 0, 200, "How far your view turns when you move the mouse. 100 is the game's own");
    out.add(new Option(speed, "Controls", () -> g.mouseSensitivity = dev.cbui.config.OptionSteps.percent(Math.round(speed.get())), null).showing(menu -> ShowOption.button(new net.minecraft.client.gui.GuiControls(menu, g), GameSettings$Options.SENSITIVITY.returnEnumOrdinal())));
    Setting.Toggle invert = toggle("Invert mouse", g.invertMouse, false, "Moving the mouse up looks down");
    out.add(new Option(invert, "Controls", () -> g.invertMouse = invert.get(), null).showing(menu -> ShowOption.button(new net.minecraft.client.gui.GuiControls(menu, g), GameSettings$Options.INVERT_MOUSE.returnEnumOrdinal())));
    Setting.Toggle touch = toggle("Touchscreen mode", g.touchscreen, false, "For playing on a touchscreen");
    out.add(new Option(touch, "Controls", () -> g.touchscreen = touch.get(), null).showing(menu -> ShowOption.button(new net.minecraft.client.gui.GuiControls(menu, g), GameSettings$Options.TOUCHSCREEN.returnEnumOrdinal())));
    for (final KeyBinding key : g.keyBindings) {
      Setting.Key row = new Setting.Key(I18n.format(key.getKeyDescription()), key.getKeyCodeDefault(), I18n.format(key.getKeyCategory()));
      row.bind(new Setting.Key.Binding() {
        @Override public int get() { return key.getKeyCode(); }
        @Override public Object control() { return key; }
        @Override public void set(int code) {
          key.setKeyCode(code);
          KeyBinding.resetKeyBindingArrayAndHash();
        }
      });
      out.add(new Option(row, "Controls", () -> { }, null).showing(menu -> ShowOption.key(new net.minecraft.client.gui.GuiControls(menu, g), key)));
    }
    // Music & Sounds
    for (final SoundCategory c : SoundCategory.values()) {
      Setting.Slider volume = slider(I18n.format("soundCategory." + c.getCategoryName()) + " (%)", Math.round(g.getSoundLevel(c) * 100), 0, 100, "The volume, as in Options > Music & Sounds");
      volume.setDefault(100f);
      volume.set((float) Math.round(g.getSoundLevel(c) * 100));
      out.add(new Option(volume, "Sounds", () -> g.setSoundLevel(c, volume.get() / 100f), null).showing(menu -> ShowOption.button(new net.minecraft.client.gui.GuiScreenOptionsSounds(menu, g), c.getCategoryId())));
    }
    // Chat Settings
    final EntityPlayer$EnumChatVisibility[] shown = EntityPlayer$EnumChatVisibility.values();
    String[] words = {"Shown", "Commands only", "Hidden"};
    Setting.Choice chat = Setting.tip(new Setting.Choice("Chat", words[0], words), "Which messages are shown in chat");
    chat.set(words[Math.min(words.length - 1, g.chatVisibility.ordinal())]);
    out.add(new Option(chat, "Chat", () -> { g.chatVisibility = shown[chat.choices().indexOf(chat.get())]; tell(g); }, null).showing(menu -> chatPage(menu, g, GameSettings$Options.CHAT_VISIBILITY)));
    Setting.Toggle colours = toggle("Chat colours", g.chatColours, true, "Messages keep the colours the server gives them");
    out.add(new Option(colours, "Chat", () -> { g.chatColours = colours.get(); tell(g); }, null).showing(menu -> chatPage(menu, g, GameSettings$Options.CHAT_COLOR)));
    Setting.Toggle links = toggle("Web links", g.chatLinks, true, "Links in chat can be clicked");
    out.add(new Option(links, "Chat", () -> g.chatLinks = links.get(), null).showing(menu -> chatPage(menu, g, GameSettings$Options.CHAT_LINKS)));
    Setting.Toggle prompt = toggle("Prompt on links", g.chatLinksPrompt, true, "Asks before a link is opened");
    out.add(new Option(prompt, "Chat", () -> g.chatLinksPrompt = prompt.get(), null).showing(menu -> chatPage(menu, g, GameSettings$Options.CHAT_LINKS_PROMPT)));
    out.add(chatSlider(g, "Chat opacity (%)", g.chatOpacity, GameSettings$Options.CHAT_OPACITY, 100));
    out.add(chatSlider(g, "Chat scale (%)", g.chatScale, GameSettings$Options.CHAT_SCALE, 100));
    out.add(chatSlider(g, "Chat width (%)", g.chatWidth, GameSettings$Options.CHAT_WIDTH, 100));
    out.add(chatSlider(g, "Focused chat height (%)", g.chatHeightFocused, GameSettings$Options.CHAT_HEIGHT_FOCUSED, 100));
    out.add(chatSlider(g, "Unfocused chat height (%)", g.chatHeightUnfocused, GameSettings$Options.CHAT_HEIGHT_UNFOCUSED, 44));
    // pages of their own
    out.add(page("Resource packs", () -> new net.minecraft.client.gui.GuiScreenResourcePacks(from)));
    out.add(page("Language", () -> new net.minecraft.client.gui.GuiLanguage(from, g, mc.getLanguageManager())));
    out.add(page("Shaders", () -> new dev.cbui.gui.ShadersScreen(from)));
    return out;
  }

  private static Option chatSlider(final GameSettings g, String name, float value, final GameSettings$Options option, float normal) {
    final Setting.Slider s = slider(name, Math.round(value * 100), 0, 100, "As in Options > Chat Settings");
    s.setDefault(normal);
    s.set((float) Math.round(value * 100));
    return new Option(s, "Chat", () -> g.setOptionFloatValue(option, s.get() / 100f), null).showing(menu -> chatPage(menu, g, option));
  }

  private static void chatPage(GuiScreen menu, GameSettings g, GameSettings$Options option) {
    ShowOption.button(new net.minecraft.client.gui.ScreenChatOptions(menu, g), option.returnEnumOrdinal());
  }

  private static Option page(String name, java.util.function.Supplier<GuiScreen> screen) {
    return new Option(new Setting.Toggle(name, false), "Options", null, () -> Minecraft.getMinecraft().displayGuiScreen(screen.get()));
  }

  private static Setting.Slider slider(String name, float value, float min, float max, String tip) {
    return new Setting.Slider(name, value, min, max, 1, tip);
  }

  private static Setting.Toggle toggle(String name, boolean value, boolean normal, String tip) {
    Setting.Toggle t = new Setting.Toggle(name, normal, tip);
    t.set(value);
    return t;
  }

  /** The server hears which messages are wanted, as after a change in the game's own page. */
  private static void tell(GameSettings g) {
    g.sendSettingsToServer();
  }

  /** The menu closes or shows something else: what was changed is written, and what needs the world built again does so. */
  static void flush() {
    PerfOptions.flush();
    if (!unsaved) return;
    unsaved = false;
    Minecraft.getMinecraft().gameSettings.saveOptions();
  }
}
