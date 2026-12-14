package dev.cbui.feature.hypixel;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/** The Hypixel menu: common /play commands, party commands and lobby shortcuts, one click each. */
final class QuickPlayScreen extends GuiScreen {
  /** Heading, then label/command pairs. */
  private static final String[][] SECTIONS = {
    {"Bed Wars", "Solo", "/play bedwars_eight_one", "Doubles", "/play bedwars_eight_two", "3v3v3v3", "/play bedwars_four_three",
        "4v4v4v4", "/play bedwars_four_four", "4v4", "/play bedwars_two_four"},
    {"SkyWars", "Solo Normal", "/play solo_normal", "Solo Insane", "/play solo_insane", "Teams Normal", "/play teams_normal",
        "Teams Insane", "/play teams_insane"},
    {"Duels", "Classic", "/play duels_classic_duel", "Sumo", "/play duels_sumo_duel", "Bridge", "/play duels_bridge_duel",
        "UHC", "/play duels_uhc_duel", "OP", "/play duels_op_duel", "Bow", "/play duels_bow_duel"},
    {"Other games", "Murder Mystery", "/play murder_classic", "Build Battle", "/play build_battle_solo_normal",
        "TNT Run", "/play tnt_tntrun", "The Pit", "/play pit"},
    {"Party", "Warp", "/p warp", "List", "/p list", "Leave", "/p leave", "Kick offline", "/p kickoffline", "Disband", "/p disband"},
    {"Lobby", "Main lobby", "/l", "Bed Wars lobby", "/l bedwars", "Rejoin", "/rejoin"},
  };
  private static final int COL_W = 96, BTN_H = 18, STEP = 20, HEAD = 12, PER_ROW = 3;
  private static String lastPlay;

  private final String[] commands = new String[64];
  private int count;
  private int top;

  @Override
  public void initGui() {
    buttonList.clear();
    count = 0;
    int rowsTall = 0;
    for (String[] s : SECTIONS) rowsTall = Math.max(rowsTall, (s.length - 1) / 2);
    int blockH = HEAD + rowsTall * STEP + 8;
    int totalH = blockH * ((SECTIONS.length + PER_ROW - 1) / PER_ROW) + (lastPlay != null ? 24 : 0);
    top = Math.max(20, (height - totalH) / 2);
    int left = width / 2 - (PER_ROW * COL_W) / 2;
    int y0 = top;
    if (lastPlay != null) {
      buttonList.add(new GuiButton(add(lastPlay), width / 2 - 70, y0, 140, BTN_H, "Play again"));
      y0 += 24;
    }
    for (int i = 0; i < SECTIONS.length; i++) {
      String[] s = SECTIONS[i];
      int x = left + (i % PER_ROW) * COL_W + 2;
      int y = y0 + (i / PER_ROW) * blockH + HEAD;
      for (int k = 1; k + 1 < s.length; k += 2) {
        buttonList.add(new GuiButton(add(s[k + 1]), x, y, COL_W - 4, BTN_H, s[k]));
        y += STEP;
      }
    }
  }

  private int add(String command) {
    commands[count] = command;
    return count++;
  }

  @Override
  protected void actionPerformed(GuiButton button) {
    if (button.id < 0 || button.id >= count) return;
    String command = commands[button.id];
    HypixelModule card = HypixelModule.instance;
    if (card == null) return;
    if (command.startsWith("/play ")) lastPlay = command;
    mc.displayGuiScreen(null);
    card.run(command);
  }

  @Override
  public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    drawDefaultBackground();
    drawCenteredString(fontRendererObj, "Hypixel", width / 2, top - 14, 0xFFFFFF);
    int rowsTall = 0;
    for (String[] s : SECTIONS) rowsTall = Math.max(rowsTall, (s.length - 1) / 2);
    int blockH = HEAD + rowsTall * STEP + 8;
    int left = width / 2 - (PER_ROW * COL_W) / 2;
    int y0 = top + (lastPlay != null ? 24 : 0);
    for (int i = 0; i < SECTIONS.length; i++) {
      int x = left + (i % PER_ROW) * COL_W + COL_W / 2;
      int y = y0 + (i / PER_ROW) * blockH + 1;
      drawCenteredString(fontRendererObj, SECTIONS[i][0], x, y, 0xFFD9C2FF);
    }
    if (!HypixelState.onHypixel) drawCenteredString(fontRendererObj, "Not on Hypixel: the buttons do nothing here", width / 2, height - 14, 0xFFFF7777);
    super.drawScreen(mouseX, mouseY, partialTicks);
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
