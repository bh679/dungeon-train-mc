package games.brennan.dungeontrain.perks.effects.crafter;

import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/**
 * Duck interface for blocks that work with their user's rank: furnaces, smokers and blast furnaces
 * cook with the owner's Cooking Time ({@code AbstractFurnaceCookingTimeMixin}), the brewing stand brews
 * with their Brewmaster ({@code BrewingStandBrewmasterMixin}). Ownership is "whoever last opened the
 * menu", kept in memory only (a chunk reload forgets it until the next open).
 */
public interface CrafterCookingOwner {

    void dungeontrain$setCookingOwner(Player player);

    /** The current cook's UUID, or null when nobody has opened the block since it loaded. */
    UUID dungeontrain$cookingOwner();
}
