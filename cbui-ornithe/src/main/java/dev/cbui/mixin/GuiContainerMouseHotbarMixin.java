package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mouse buttons in inventories and other container screens. Hotbar keys bound to mouse buttons (side buttons, middle)
 * swap the item under the pointer into that hotbar slot, as keyboard keys do; the game only checks keyboard keys there.
 * The middle button always sends the game's middle click (servers' shop menus take it as a click that moves no item),
 * also when Pick Block was moved to another key; the game only sends it while Pick Block is on the middle button.
 * Left and right clicks are left alone.
 * Keys without a number work here too: the game knows them in the world by what they type, but not in these screens.
 */
@Mixin(GuiContainer.class)
public abstract class GuiContainerMouseHotbarMixin {
  @Shadow
  private Slot getSlotAtPosition(int x, int y) {
    return null;
  }

  @Shadow
  protected abstract void handleMouseClick(Slot slot, int slotId, int button, int mode);

  @ModifyVariable(method = {"keyTyped", "checkHotbarKeys"}, at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
  private int cbui$keyWithoutNumber(int keyCode) {
    return dev.cbui.input.Keys.inScreen(keyCode);
  }

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$mouseHotbarKey(int mouseX, int mouseY, int button, CallbackInfo ci) {
    if (button <= 1) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null || mc.thePlayer.inventory.getItemStack() != null) return;
    KeyBinding[] hotbar = mc.gameSettings.keyBindsHotbar;
    for (int i = 0; i < 9 && i < hotbar.length; i++) {
      if (hotbar[i].getKeyCode() != button - 100) continue;
      Slot slot = getSlotAtPosition(mouseX, mouseY);
      if (slot == null) return;
      // mode 2 is the game's own number-key swap (the same packet a keyboard hotbar key sends)
      handleMouseClick(slot, slot.slotNumber, i, 2);
      ci.cancel();
      return;
    }
    if (button == 2 && mc.gameSettings.keyBindPickBlock.getKeyCode() != -98) {
      Slot slot = getSlotAtPosition(mouseX, mouseY);
      if (slot == null) return;
      // mode 3 is the game's own middle click (the same one it sends while Pick Block is on the middle button)
      handleMouseClick(slot, slot.slotNumber, 2, 3);
      ci.cancel();
    }
  }
}
