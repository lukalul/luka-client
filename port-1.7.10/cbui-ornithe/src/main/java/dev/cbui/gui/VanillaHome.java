package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.gui.onyx.OnyxAccounts;
import dev.cbui.gui.onyx.OnyxModMenu;
import dev.cbui.gui.onyx.OnyxOptions;
import dev.cbui.gui.onyx.OnyxSkins;
import dev.cbui.render.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;

/**
 * Settings > Menus > Title screen > "Home screen: Minecraft": the game's own title screen, untouched but for luka's mark
 * in the corner. The mark opens a short list of what luka's title screen has and the game's does not.
 */
public final class VanillaHome {
  private static final ResourceLocation MARK = new ResourceLocation("cbui", "logo_mark.png"), CLICK = new ResourceLocation("gui.button.press");
  /** Replays are not here: SubFrame puts its own button on this screen. */
  private static final String[] LINKS = {"Mods", "Accounts", "Skins", "Send logs"};
  private static final String VERSION = "Servers: ";
  private static final int EDGE = 4, SIZE = 14, ROW = 12, WIDTH = 74;

  private static boolean open;

  private VanillaHome() {}

  public static boolean on() {
    return "minecraft".equalsIgnoreCase(OnyxOptions.text("homeScreen", "luka"));
  }

  /** The game's own title screen is what is shown now. */
  public static boolean showing() {
    GuiScreen screen = Minecraft.getMinecraft().currentScreen;
    return screen != null && screen.getClass() == GuiMainMenu.class;
  }

  /** The list, with the version for the next server join on top when the mod for it is there. */
  private static java.util.List<String> links() {
    java.util.List<String> all = new java.util.ArrayList<>();
    if (ServerVersion.there()) all.add(VERSION + (ServerVersion.old() ? "1.7" : "1.8"));
    java.util.Collections.addAll(all, LINKS);
    return all;
  }

  public static void closed() {
    open = false;
  }

  private static int markWidth(Minecraft mc) {
    return SIZE + 4 + mc.fontRendererObj.getStringWidth("luka");
  }

  public static void draw(int mouseX, int mouseY) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      boolean over = Draw.inside(mouseX, mouseY, EDGE, EDGE, markWidth(mc), SIZE);
      Draw.texture(MARK, EDGE, EDGE, SIZE, SIZE, over || open ? 1f : .85f);
      mc.fontRendererObj.drawStringWithShadow("luka", EDGE + SIZE + 4, EDGE + 3, over || open ? 0xFFFFFF : 0xE0E0E0);
      if (!open) return;
      int y = EDGE + SIZE + 3;
      for (String link : links()) {
        boolean on = Draw.inside(mouseX, mouseY, EDGE, y, WIDTH, ROW);
        Draw.rect(EDGE, y, EDGE + WIDTH, y + ROW, on ? 0xF0484848 : 0xE0202020);
        mc.fontRendererObj.drawStringWithShadow(link, EDGE + 5, y + 2, on ? 0xFFFFA0 : 0xE0E0E0);
        y += ROW;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("home screen mark", error);
    }
  }

  /** True when the click was for luka's mark or its list. */
  public static boolean click(GuiMainMenu screen, int mouseX, int mouseY) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (Draw.inside(mouseX, mouseY, EDGE, EDGE, markWidth(mc), SIZE)) {
        sound(mc);
        open = !open;
        return true;
      }
      if (!open) return false;
      int y = EDGE + SIZE + 3;
      for (String link : links()) {
        if (Draw.inside(mouseX, mouseY, EDGE, y, WIDTH, ROW)) {
          sound(mc);
          if (link.startsWith(VERSION)) ServerVersion.old(!ServerVersion.old()); // the list stays open: the words show the change
          else go(mc, screen, link);
          return true;
        }
        y += ROW;
      }
      open = false;
    } catch (Throwable error) {
      Cbui.reportOnce("home screen mark click", error);
    }
    return false;
  }

  private static void sound(Minecraft mc) {
    mc.getSoundHandler().playSound(PositionedSoundRecord.createPositionedSoundRecord(CLICK, 1f));
  }

  private static void go(Minecraft mc, GuiScreen from, String link) {
    switch (link) {
      case "Mods": mc.displayGuiScreen(Onyx.on() ? new OnyxModMenu(from) : new ModuleMenu(from)); break;
      case "Accounts": mc.displayGuiScreen(new OnyxAccounts(from)); break;
      case "Skins": mc.displayGuiScreen(new OnyxSkins(from)); break;
      default: mc.displayGuiScreen(new SendLogsScreen(from));
    }
  }
}
