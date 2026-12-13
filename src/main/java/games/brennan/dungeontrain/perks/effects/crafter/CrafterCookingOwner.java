package games.brennan.dungeontrain.perks.effects.crafter;

import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/**
 * Duck interface the brewing stand mixin implements ({@code BrewingStandBrewmasterMixin}): the player
 * whose Brewmaster rank the stand brews with. Ownership is "whoever last opened the menu", kept in
 * memory only (a chunk reload forgets it until the next open). The name dates from Cooking Time, which
 * the furnaces used it for until Eating Speed replaced that perk.
 */
public interface CrafterCookingOwner {

    void dungeontrain$setCookingOwner(Player player);

    /** The current cook's UUID, or null when nobody has opened the block since it loaded. */
    UUID dungeontrain$cookingOwner();
}
