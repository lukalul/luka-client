package dev.cbui.feature.skyshader;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiScreen;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Sky Shader: the moving sky of the custom sky mod (dev.customsky.ShaderSky). The mod reads the values from system
 * properties, a few times a second. Up to 4.4.2 these were rows on Video Settings (CardRenames carries them over).
 */
public final class SkyShaderModule extends FeatureModule implements Features.Synced {
  public static final String NAME = "Sky Shader";
  private static final boolean THERE = FabricLoader.getInstance().isModLoaded("customsky");
  private static final String AUTO = "Auto", OWN = "My own", PACK = "From my texture pack";
  private static final String MINE = "Make my own", PICTURE = "My picture", MAKER = "Your own sky", SHARE = "Share this sky";
  /** Left out of profile codes: a file on this PC. */
  public static final String PICTURE_FILE = "Picture file";
  private static final String COLOURS = "Colours", MOTION = "Motion", STARS = "Stars, sun and fog", WHERE = "When and where";

  private final Setting.Choice style = add(Setting.tip(new Setting.Choice("Style", "Nebula", "Nebula", "Aurora", "Galaxy", "Gradient", MINE, PICTURE),
      "Gradient: two plain colours. Make my own: put a sky together from clouds, northern lights and stars. My picture: your drawing or photo as the sky"));
  private final Setting.Choice pack = add(Setting.tip(new Setting.Choice("With a texture pack's sky", "Replace it", "Replace it", "Mix with it", "Keep the pack's"),
      "For packs that bring a sky of their own. Mix: the pack's sky with this one glowing over it. Shader packs always draw their own sky"));

  private final Setting.Toggle surprise = own(new Setting.Toggle("Surprise me", false, "A random sky to start from").button("Roll"));
  private final Setting.Color top = own(new Setting.Color("Sky colour", 0xFF0A0E2A, "The colour overhead"));
  private final Setting.Color low = own(new Setting.Color("Horizon colour", 0xFF35266B, ""));
  private final Setting.Slider glow = own(new Setting.Slider("Horizon glow", 40, 0, 100, 5, "A band of light along the horizon"));
  private final Setting.Color glowColour = own(new Setting.Color("Glow colour", 0xFFFF7A59, ""), glow);
  private final Setting.Slider clouds = own(new Setting.Slider("Clouds", 50, 0, 100, 5, "How much of the sky they cover. 0: none"));
  private final Setting.Color cloud = own(new Setting.Color("Cloud colour", 0xFF7A4DFF, ""), clouds);
  private final Setting.Color shade = own(new Setting.Color("Second cloud colour", 0xFFFF5AC8, ""), clouds);
  private final Setting.Slider wisps = own(new Setting.Slider("Thin clouds", 25, 0, 100, 5, "0: soft and round. 100: thin threads"), clouds);
  private final Setting.Slider swirl = own(new Setting.Slider("Swirl", 50, 0, 100, 5, "How much the clouds are twisted"), clouds);
  private final Setting.Slider dust = own(new Setting.Slider("Dark patches", 40, 0, 100, 5, "Dark dust in the clouds"), clouds);
  private final Setting.Slider lights = own(new Setting.Slider("Northern lights", 0, 0, 100, 5, "0: none"));
  private final Setting.Color lightColour = own(new Setting.Color("Lights colour", 0xFF33FF99, ""), lights);
  private final Setting.Color tips = own(new Setting.Color("Lights colour at the top", 0xFF7A4DFF, ""), lights);
  private final Setting.Slider band = own(new Setting.Slider("Milky way", 0, 0, 100, 5, "A bright band of stars across the sky. 0: none"));
  private final Setting.Color bandColour = own(new Setting.Color("Milky way colour", 0xFFBFD0FF, ""), band);
  private final Setting.Slider tilt = own(new Setting.Slider("Milky way tilt", 65, 0, 100, 5, "0: along the horizon. 100: straight overhead"), band);

  private final Setting.Choice picture = Setting.showWhen(grouped(PICTURE, add(Setting.tip(new Setting.Choice(PICTURE_FILE, OwnSky.NO_PICTURE, OwnSky.NO_PICTURE),
      "Every PNG and JPG in the skies folder. Save a drawing again and the sky changes with it"))), () -> PICTURE.equals(style.get()));
  private final Setting.Toggle folder = Setting.showWhen(grouped(PICTURE, add(new Setting.Toggle("Add a picture", false,
      "Opens the folder. Put your picture in and it shows up here").button("Open folder"))), () -> PICTURE.equals(style.get()));
  private final Setting.Choice fit = Setting.showWhen(grouped(PICTURE, add(Setting.tip(new Setting.Choice("The picture is", "Auto", "Auto", "A drawing or photo", "A panorama", "Six sides of a box"),
      "Drawing or photo: in front of you, and mirrored behind you. Panorama: all the way round, twice as wide as high. Six sides: the layout of sky files in texture packs"))),
      () -> PICTURE.equals(style.get()));

  private final Setting.Choice colours = Setting.showWhen(grouped(COLOURS, add(Setting.tip(new Setting.Choice("Colours", AUTO, AUTO, OWN, PACK),
      "From my texture pack: the main colours of the pack's sky, or Auto when it has none"))), this::preset);
  private final Setting.Color first = Setting.showWhen(grouped(COLOURS, add(new Setting.Color("Main colour", 0xFF7A4DFF, ""))), () -> preset() && OWN.equals(colours.get()));
  private final Setting.Toggle useSecond = Setting.showWhen(grouped(COLOURS, add(new Setting.Toggle("Choose the second colour", false,
      "Off: hues that go with the main colour"))), () -> preset() && OWN.equals(colours.get()));
  private final Setting.Color second = Setting.showWhen(grouped(COLOURS, add(new Setting.Color("Second colour", 0xFFFF5AC8, ""))),
      () -> preset() && OWN.equals(colours.get()) && useSecond.get());
  private final Setting.Color ground = Setting.showWhen(grouped(COLOURS, add(new Setting.Color("Background colour", 0xFF000000,
      "Shows between the clouds and lights. Black: as dark as the style makes it"))), () -> preset() && !"Gradient".equals(style.get()));
  private final Setting.Toggle cycle = Setting.showWhen(grouped(COLOURS, add(new Setting.Toggle("Changing colours", false, "The colours slowly go once round the rainbow"))), this::moves);
  private final Setting.Slider brightness = grouped(COLOURS, add(new Setting.Slider("Brightness", 100, 20, 200, 5, "")));
  private final Setting.Slider strength = grouped(COLOURS, add(new Setting.Slider("Strength", 100, 5, 100, 5, "Lower lets the sky behind it show through")));

  private final Setting.Slider speed = Setting.showWhen(grouped(MOTION, add(new Setting.Slider("Speed", 100, 0, 400, 25, "0 keeps it still"))), this::moves);
  private final Setting.Slider size = Setting.showWhen(grouped(MOTION, add(new Setting.Slider("Size", 100, 50, 200, 10, "How big the clouds and lights are"))), this::moves);
  private final Setting.Slider turn = grouped(MOTION, add(new Setting.Slider("Turning", 0, 0, 100, 5, "The whole sky slowly turns around you")));

  private final Setting.Slider stars = Setting.showWhen(grouped(STARS, add(new Setting.Slider("Stars", 100, 0, 300, 10, "How bright the stars are. 0: none"))), this::moves);
  private final Setting.Color starColour = Setting.showWhen(grouped(STARS, add(new Setting.Color("Star colour", 0xFFFFFFFF, ""))), () -> moves() && stars.get() > 0);
  private final Setting.Toggle sun = grouped(STARS, add(new Setting.Toggle("Sun and moon", true, "")));
  private final Setting.Toggle fog = grouped(STARS, add(new Setting.Toggle("Fog in the sky's colour", true, "Far hills fade into this sky instead of a pale band")));

  private final Setting.Choice when = grouped(WHERE, add(new Setting.Choice("When", "Always", "Always", "At night", "By day")));
  private final Setting.Toggle end = grouped(WHERE, add(new Setting.Toggle("In the End too", true, "")));

  private final Setting.Toggle copy = Setting.showWhen(grouped(SHARE, add(new Setting.Toggle("Copy this sky as a code", false,
      "Send it to a friend, they press Paste").button("Copy"))), this::moves);
  private final Setting.Toggle paste = grouped(SHARE, add(new Setting.Toggle("Use a sky code you copied", false, "").button("Paste")));

  private String sent = "";
  /** The settings as they were when {@link #sent} was written. */
  private long seen;
  private int ticks;
  /** When the words on the two buttons go back to what they do. */
  private long said;

  public SkyShaderModule() { super(NAME, false); if (THERE) pictures(); }

  private boolean preset() { return !MINE.equals(style.get()) && !PICTURE.equals(style.get()); }

  private boolean moves() { return !PICTURE.equals(style.get()); }

  /** A row of the sky maker; one that belongs to a part hides while there is none of that part. */
  private <S extends Setting<?>> S own(S setting, Setting.Slider... part) {
    return Setting.showWhen(grouped(MAKER, add(setting)), () -> MINE.equals(style.get()) && (part.length == 0 || part[0].get() > 0));
  }

  /** What a sky code holds. */
  private List<Setting<?>> look() {
    return Arrays.asList(style, top, low, glow, glowColour, clouds, cloud, shade, wisps, swirl, dust, lights, lightColour, tips, band, bandColour, tilt,
        colours, first, useSecond, second, ground, cycle, brightness, strength, speed, size, turn, stars, starColour);
  }

  private List<Setting.Color> ownColours() { return Arrays.asList(top, low, cloud, shade, lightColour, tips, bandColour, glowColour); }

  private List<Setting.Slider> ownParts() { return Arrays.asList(clouds, wisps, swirl, dust, lights, band, tilt, glow); }

  private void pictures() {
    String[] files = OwnSky.pictures();
    if (picture.choices().equals(Arrays.asList(files))) return;
    boolean gone = !Arrays.asList(files).contains(picture.get());
    picture.choices(files);
    if (gone) picture.set(files[0]);
  }

  private void buttons() {
    if (surprise.get()) {
      surprise.set(false);
      OwnSky.surprise(ownColours(), ownParts());
    }
    if (folder.get()) {
      folder.set(false);
      OwnSky.openFolder();
    }
    if (copy.get()) {
      copy.set(false);
      try {
        GuiScreen.setClipboardString(OwnSky.write(look()));
        say(copy, "Copied");
      } catch (Exception error) {
        say(copy, "Failed");
      }
    }
    if (paste.get()) {
      paste.set(false);
      say(paste, OwnSky.read(GuiScreen.getClipboardString(), look()) ? "Done" : "No code found");
    }
    if (said != 0 && System.currentTimeMillis() > said) {
      said = 0;
      copy.button("Copy");
      paste.button("Paste");
    }
  }

  private void say(Setting.Toggle button, String word) {
    button.button(word);
    said = System.currentTimeMillis() + 2000;
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "shader sky skybox nebula aurora galaxy stars custom sky colour color gradient space own make maker picture drawing photo panorama image clouds northern lights milky way"; }

  @Override public boolean visible() { return THERE; }

  /** Hands the values over when they changed. */
  @Override public void sync() {
    if (!THERE) return;
    buttons();
    if (PICTURE.equals(style.get()) && ++ticks % 20 == 0) pictures();
    long state = enabled() ? 1 : 0;
    for (Setting<?> setting : settings()) state = state * 1000003 + setting.get().hashCode();
    if (state == seen && !sent.isEmpty()) return; // twenty times a second: writing it all out is only worth it after a change
    seen = state;
    String look = !enabled() ? "off" : MINE.equals(style.get()) ? "mine" : PICTURE.equals(style.get()) ? "picture" : style.get().toLowerCase(Locale.ROOT);
    boolean own = OWN.equals(colours.get());
    List<String> parts = new ArrayList<>();
    for (Setting.Color colour : ownColours()) parts.add(hex(colour));
    for (Setting.Slider part : ownParts()) parts.add(whole(part));
    String[] values = {
        "color", own ? hex(first) : PACK.equals(colours.get()) ? "pack" : "auto",
        "second", own && useSecond.get() ? hex(second) : "auto",
        "ground", "gradient".equals(look) ? "000000" : hex(ground),
        "cycle", String.valueOf(cycle.get()),
        "brightness", whole(brightness), "strength", whole(strength), "speed", whole(speed), "size", whole(size), "turn", whole(turn),
        "stars", whole(stars), "starColor", hex(starColour), "sun", String.valueOf(sun.get()), "fog", String.valueOf(fog.get()),
        "when", "At night".equals(when.get()) ? "night" : "By day".equals(when.get()) ? "day" : "always",
        "pack", pack.get().startsWith("Mix") ? "mix" : pack.get().startsWith("Keep") ? "keep" : "replace",
        "end", String.valueOf(end.get()), "mine", String.join(",", parts), "picture", "picture".equals(look) ? OwnSky.path(picture.get()) : "",
        "fit", fit.get().startsWith("A d") ? "drawing" : fit.get().startsWith("A p") ? "around" : fit.get().startsWith("Six") ? "box" : "auto"};
    String now = look + String.join("/", values);
    if (now.equals(sent)) return;
    sent = now;
    for (int i = 0; i < values.length; i += 2) System.setProperty("luka.skyShader." + values[i], values[i + 1]);
    System.setProperty("luka.skyShader", look);
  }

  private static String hex(Setting.Color colour) { return String.format(Locale.ROOT, "%06X", colour.get() & 0xFFFFFF); }

  private static String whole(Setting.Slider slider) { return Integer.toString(Math.round(slider.get())); }
}
