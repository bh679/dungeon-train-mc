package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A Stage Sign's text: a vanilla sign under its own type, so the editor can draw it in the stage's wood
 * ({@code client.render.StageSignRenderer}). Its saved tag has vanilla's shape, so the real sign loads it as is.
 */
public final class StageSignBlockEntity extends SignBlockEntity {

    public StageSignBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STAGE_SIGN.get(), pos, state);
    }
}
