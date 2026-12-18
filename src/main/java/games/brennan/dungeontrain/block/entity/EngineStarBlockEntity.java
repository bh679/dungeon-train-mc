package games.brennan.dungeontrain.block.entity;

import games.brennan.dungeontrain.perks.block.OwnedStar;
import games.brennan.dungeontrain.client.enginestar.EngineStarIndex;
import games.brennan.dungeontrain.perks.EngineStarPlacement;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * The Engine Star's block entity. On the client it tells {@link EngineStarIndex} where the stars are as
 * chunks and carriage plots load and unload. On the server it remembers whose star it is and, every
 * {@link #CHECK_TICKS}, clears itself once no online player's spot points at it, so a star whose owner
 * left, crashed or wandered off while it was unloaded never stays behind unbreakable.
 */
public class EngineStarBlockEntity extends BlockEntity implements OwnedStar {

    static final int CHECK_TICKS = 40;
    private static final String OWNER = "owner";

    private UUID owner;

    public EngineStarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.ENGINE_STAR.get(), pos, state);
    }

    @Override
    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, EngineStarBlockEntity be) {
        if (!(level instanceof ServerLevel server) || (level.getGameTime() + pos.hashCode()) % CHECK_TICKS != 0) return;
        ServerPlayer player = be.owner == null ? null : server.getServer().getPlayerList().getPlayer(be.owner);
        if (player != null && EngineStarPlacement.ownsStar(player, server, pos)) return;
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID(OWNER, owner);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID(OWNER) ? tag.getUUID(OWNER) : null;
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
