package games.brennan.dungeontrain.event;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Soul campfires a player puts down start unlit. A lit one heals ({@link SoulCampfireHealEvents}), so it
 * has to be lit by hand first. Creative players still place them lit, which keeps room building as it was.
 */
public final class SoulCampfirePlacement {

    private SoulCampfirePlacement() {}

    /** Pure: the state to place, given what vanilla chose and whether a non-creative player is placing it. */
    public static BlockState placedState(BlockState vanilla, boolean bySurvivalPlayer) {
        if (!bySurvivalPlayer || !vanilla.is(Blocks.SOUL_CAMPFIRE)) return vanilla;
        return vanilla.setValue(CampfireBlock.LIT, false);
    }
}
