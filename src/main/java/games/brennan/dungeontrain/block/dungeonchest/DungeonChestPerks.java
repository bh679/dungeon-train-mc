package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * The Dungeon Chest is a perk feature. Where perks are off ({@link PerksGate#isOn}), every Dungeon Chest
 * a carriage, room or variant stamps comes out as an Ender Chest, facing the same way.
 *
 * <p>Called from {@code StagePlacementScope.resolve}, so only play-side stamps swap it: editor stamps run
 * unscoped, and the author keeps seeing the real block in the template.</p>
 */
public final class DungeonChestPerks {

    private DungeonChestPerks() {}

    /** {@code state} as a stamp should place it right now. */
    public static BlockState forStamp(BlockState state) {
        return forStamp(state, PerksGate.isOn());
    }

    /** {@code state}, or the Ender Chest standing in for a Dungeon Chest when perks are off. */
    public static BlockState forStamp(BlockState state, boolean perksOn) {
        if (perksOn || !(state.getBlock() instanceof DungeonChestBlock)) return state;
        return Blocks.ENDER_CHEST.defaultBlockState()
            .setValue(EnderChestBlock.FACING, state.getValue(BlockStateProperties.HORIZONTAL_FACING))
            .setValue(EnderChestBlock.WATERLOGGED, state.getValue(BlockStateProperties.WATERLOGGED));
    }
}
