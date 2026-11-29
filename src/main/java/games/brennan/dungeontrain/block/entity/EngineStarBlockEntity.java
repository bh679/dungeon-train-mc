package games.brennan.dungeontrain.block.entity;

import games.brennan.dungeontrain.client.enginestar.EngineStarIndex;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Engine Star's block entity. It holds nothing; it exists so the client knows where the stars are
 * ({@link EngineStarIndex}) as chunks and carriage plots load and unload.
 */
public class EngineStarBlockEntity extends BlockEntity {

    public EngineStarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.ENGINE_STAR.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) EngineStarIndex.add(worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level != null && level.isClientSide) EngineStarIndex.remove(worldPosition);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (level != null && level.isClientSide) EngineStarIndex.remove(worldPosition);
        super.onChunkUnloaded();
    }
}
