package dev.cbui.feature;

import net.minecraft.client.gui.GuiScreen;

/** A mod whose card in the mods menu opens a screen of its own instead of a page of settings. */
public interface ScreenCard {
  /** The screen, or null when it cannot open (the menu then stays). */
  GuiScreen open(GuiScreen parent);
}
