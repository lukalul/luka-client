package dev.cbui.skins;

import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.player.EntityPlayer;

/** On the player renderer: the model a player is drawn with (slim, classic, or the game's own for an old skin). */
public interface PlayerModels {
  ModelBiped cbui$modelOf(EntityPlayer player);
}
