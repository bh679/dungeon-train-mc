package games.brennan.dungeontrain.editor;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

/**
 * What a variant cell holds once its mob has been picked: normally air, but water when a water
 * animal was authored into water.
 *
 * <p>A mob row blanks its cell to air. In a pond that left every fish in a dry hole, and the holes
 * lasted: a dimensional carriage is built before its visitor arrives and nothing ticks there until
 * then, so no water flowed back. Even once it did, the cells only ever held shallow flowing water.</p>
 *
 * <p>The water has to be there already: the cell itself, or a source beside or above it. A source
 * only <i>below</i> does not count, since filling that cell would stack water on top of a pond, and
 * neither does flowing water, whose edge is the author's.</p>
 */
public final class WaterMobCell {

    private WaterMobCell() {}

    /** The block to write into {@code pos} for the mob row {@code picked}. Call before the write. */
    public static BlockState stateFor(BlockGetter level, BlockPos pos, VariantState picked) {
        return stateFor(level, pos, isWaterAnimal(picked));
    }

    static BlockState stateFor(BlockGetter level, BlockPos pos, boolean waterAnimal) {
        return waterAnimal && inWater(level, pos)
            ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    /** Vanilla's aquatic mobs, plus the drowned. */
    private static boolean isWaterAnimal(VariantState picked) {
        if (picked == null || !picked.isMob()) return false;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(picked.entityId()).orElse(null);
        return type != null && (type == EntityType.DROWNED || type.is(EntityTypeTags.AQUATIC));
    }

    private static boolean inWater(BlockGetter level, BlockPos pos) {
        if (isSource(level, pos) || isSource(level, pos.above())) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (isSource(level, pos.relative(side))) return true;
        }
        return false;
    }

    /** A full water block. A waterlogged stair or fence is not one: its water stays inside it. */
    private static boolean isSource(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(Blocks.WATER) && state.getFluidState().isSourceOfType(Fluids.WATER);
    }
}
