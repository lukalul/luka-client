package dev.cbui.mixin;

import java.util.List;
import net.minecraft.client.gui.GuiListExtended;
import net.minecraft.client.gui.ServerListEntryLanDetected;
import net.minecraft.client.gui.ServerListEntryNormal;
import net.minecraft.client.gui.ServerSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The vanilla server list's entries, for luka's server grid (saved servers, the LAN scan line, LAN games). */
@Mixin(ServerSelectionList.class)
public interface ServerSelectionListAccessor {
  @Accessor("serverListInternet")
  List<ServerListEntryNormal> cbui$internet();

  @Accessor("serverListLan")
  List<ServerListEntryLanDetected> cbui$lan();

  @Accessor("lanScanEntry")
  GuiListExtended.IGuiListEntry cbui$scan();
}
