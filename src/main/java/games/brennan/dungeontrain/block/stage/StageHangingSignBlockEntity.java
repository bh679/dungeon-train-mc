package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** {@link StageSignBlockEntity} for the Stage Hanging Sign: vanilla's narrower lines and sounds. */
public final class StageHangingSignBlockEntity extends HangingSignBlockEntity {

    public StageHangingSignBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    /** Vanilla's constructor fixes its own type, so the type is answered here instead. */
    @Override
    public BlockEntityType<?> getType() {
        return ModBlockEntities.STAGE_HANGING_SIGN.get();
    }
}
