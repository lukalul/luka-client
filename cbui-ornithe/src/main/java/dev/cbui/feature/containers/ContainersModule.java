package dev.cbui.feature.containers;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;

/**
 * Card "Containers" (off until switched on): how clicks in container screens behave. In Bed Wars shop menus, on any
 * server, a plain left or right click on a shop item is sent as the game's middle click (window click mode 3): the
 * server sells the item the same way, and the client does not lift it onto the cursor first, so there is no pick-up
 * flicker. A shop item is one whose description has a cost or price line, or any item in a menu titled like a shop
 * page. Number keys (buy into that hotbar slot), shift clicks and clicks on your own inventory are left as they are.
 */
public final class ContainersModule extends FeatureModule {
  /** Menu titles of shop pages (Hypixel's pages and common names on other servers). */
  private static final Set<String> SHOP_PAGES = new HashSet<>(Arrays.asList("quick buy", "blocks", "melee", "armor",
      "tools", "ranged", "potions", "utility", "rotating items", "upgrades & traps", "guns", "item shop", "shop",
      "team upgrades", "upgrades", "bed wars shop", "bedwars shop"));

  private final Setting.Toggle shopClicks = grouped("Bed Wars", add(new Setting.Toggle("Buy without picking up", true,
      "In Bed Wars shop menus a left or right click is sent as a middle click: you buy the item without it jumping onto the cursor")));

  public ContainersModule() {
    super("Containers", false);
  }

  @Override
  public String category() {
    return "UTILITY";
  }

  @Override
  public String searchWords() {
    return "bedwars bed wars shop buy middle click chest inventory menu";
  }

  /**
   * A click in a container screen ({@code mode} 0 = plain click): true when it was sent as a middle click instead (the
   * caller then drops the game's own click).
   */
  public static boolean shopClick(GuiContainer screen, Slot slot, int button, int mode) {
    if (mode != 0 || (button != 0 && button != 1) || slot == null || !slot.getHasStack()) return false;
    ContainersModule m = Features.get(ContainersModule.class);
    if (m == null || !m.enabled() || !m.shopClicks.get()) return false;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null || mc.playerController == null) return false;
    if (mc.thePlayer.inventory.getItemStack() != null) return false;
    if (!(screen.inventorySlots instanceof ContainerChest)) return false;
    ContainerChest chest = (ContainerChest) screen.inventorySlots;
    if (slot.inventory != chest.getLowerChestInventory()) return false;
    if (!shopItem(slot.getStack()) && !shopPage(chest)) return false;
    mc.playerController.windowClick(chest.windowId, slot.slotNumber, 2, 3, mc.thePlayer);
    return true;
  }

  private static boolean shopPage(ContainerChest chest) {
    try {
      String name = EnumChatFormatting.getTextWithoutFormattingCodes(chest.getLowerChestInventory().getDisplayName().getUnformattedText());
      return name != null && SHOP_PAGES.contains(name.trim().toLowerCase(Locale.ROOT));
    } catch (Throwable unreadable) {
      return false;
    }
  }

  /** True when the item's description has a cost or price line ("Cost: 4 Iron", "Price: 12 Gold"). */
  private static boolean shopItem(ItemStack stack) {
    try {
      NBTTagCompound tag = stack.getTagCompound();
      if (tag == null) return false;
      NBTTagList lore = tag.getCompoundTag("display").getTagList("Lore", 8);
      for (int i = 0; i < lore.tagCount(); i++) {
        String line = EnumChatFormatting.getTextWithoutFormattingCodes(lore.getStringTagAt(i));
        if (line == null) continue;
        line = line.trim().toLowerCase(Locale.ROOT);
        if (line.startsWith("cost") || line.startsWith("price")) return true;
      }
    } catch (Throwable unreadable) {
      // no readable description: not a shop item
    }
    return false;
  }
}
