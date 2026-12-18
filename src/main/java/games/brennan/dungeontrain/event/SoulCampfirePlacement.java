package games.brennan.dungeontrain.event;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Off for now ({@link #STARTS_UNLIT}). Soul campfires a player puts down start unlit. A lit one heals ({@link SoulCampfireHealEvents}), so it
 * has to be lit by hand first. Creative players still place them lit, which keeps room building as it was.
 */
public final class SoulCampfirePlacement {

    /** Whether the rule applies at all. Off: soul campfires are placed lit, as in vanilla. */
    public static final boolean STARTS_UNLIT = false;

    private SoulCampfirePlacement() {}

    /** Pure: the state to place, given what vanilla chose and whether a non-creative player is placing it. */
    public static BlockState placedState(BlockState vanilla, boolean bySurvivalPlayer) {
        if (!bySurvivalPlayer || !vanilla.is(Blocks.SOUL_CAMPFIRE)) return vanilla;
        return vanilla.setValue(CampfireBlock.LIT, false);
    }
}
