package games.brennan.dungeontrain.event;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

class SoulCampfirePlacementTest {

    private static BlockState lit(Block block) {
        return block.defaultBlockState().setValue(CampfireBlock.LIT, true);
    }

    @Test
    void survivalPlayersPlaceSoulCampfiresUnlit() {
        BlockState placed = SoulCampfirePlacement.placedState(lit(Blocks.SOUL_CAMPFIRE), true);
        assertFalse(placed.getValue(CampfireBlock.LIT));
    }

    @Test
    void creativeAndPlayerlessPlacementIsUntouched() {
        BlockState vanilla = lit(Blocks.SOUL_CAMPFIRE);
        assertSame(vanilla, SoulCampfirePlacement.placedState(vanilla, false));
    }

    @Test
    void normalCampfiresStayLit() {
        BlockState vanilla = lit(Blocks.CAMPFIRE);
        assertSame(vanilla, SoulCampfirePlacement.placedState(vanilla, true));
    }
}
