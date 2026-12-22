package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Dungeon Chest's lid, and nothing else: the items are the player's, kept outside the world by
 * {@link games.brennan.dungeontrain.player.DungeonChestStore}, so every Dungeon Chest opens on the same
 * gear. Built like vanilla's Ender Chest block entity (an opener count driving the lid and the sounds).
 *
 * <p>Deliberately not a {@link net.minecraft.world.Container}: that keeps it out of authored loot pools
 * and the difficulty-swap clear, neither of which is about this chest. Opening one still counts as
 * opening a chest: {@code AchievementEvents#isLootContainer} names the block itself.</p>
 */
public class DungeonChestBlockEntity extends BlockEntity implements LidBlockEntity {

    /** The block event vanilla chests use to tell clients how many have the lid open. */
    private static final int EVENT_OPENERS = 1;

    private final ChestLidController lid = new ChestLidController();
    private final ContainerOpenersCounter openers = new ContainerOpenersCounter() {
        @Override
        protected void onOpen(Level level, BlockPos pos, BlockState state) {
            playSound(level, pos, SoundEvents.CHEST_OPEN);
        }

        @Override
        protected void onClose(Level level, BlockPos pos, BlockState state) {
            playSound(level, pos, SoundEvents.CHEST_CLOSE);
        }

        @Override
        protected void openerCountChanged(Level level, BlockPos pos, BlockState state, int before, int now) {
            level.blockEvent(pos, state.getBlock(), EVENT_OPENERS, now);
        }

        @Override
        protected boolean isOwnContainer(Player player) {
            return player.containerMenu instanceof DungeonChestMenu menu && menu.isFor(DungeonChestBlockEntity.this);
        }
    };

    public DungeonChestBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.DUNGEON_CHEST.get(), pos, state);
    }

    /** Client ticker: eases the lid towards open or shut. */
    public static void lidAnimateTick(Level level, BlockPos pos, BlockState state, DungeonChestBlockEntity chest) {
        chest.lid.tickLid();
    }

    @Override
    public boolean triggerEvent(int id, int type) {
        if (id == EVENT_OPENERS) {
            lid.shouldBeOpen(type > 0);
            return true;
        }
        return super.triggerEvent(id, type);
    }

    public void startOpen(Player player) {
        if (!remove && !player.isSpectator() && level != null) {
            openers.incrementOpeners(player, level, getBlockPos(), getBlockState());
        }
    }

    public void stopOpen(Player player) {
        if (!remove && !player.isSpectator() && level != null) {
            openers.decrementOpeners(player, level, getBlockPos(), getBlockState());
        }
    }

    /** The block's scheduled tick: drops openers who walked away without closing. */
    public void recheckOpen() {
        if (!remove && level != null) {
            openers.recheckOpeners(level, getBlockPos(), getBlockState());
        }
    }

    @Override
    public float getOpenNess(float partialTick) {
        return lid.getOpenness(partialTick);
    }

    private static void playSound(Level level, BlockPos pos, SoundEvent sound) {
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, sound, SoundSource.BLOCKS,
            0.5F, level.random.nextFloat() * 0.1F + 0.9F);
    }
}
