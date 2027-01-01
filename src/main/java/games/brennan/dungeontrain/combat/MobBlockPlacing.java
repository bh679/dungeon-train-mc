package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.train.MobBreakContext;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

/**
 * How a mob puts a block down, shared by {@link MobBuildGoal}, {@link MobBlockExitGoal} and
 * {@link MobWebTrapGoal}: only with mob griefing on, in a free cell, where nothing protects the place, and never
 * as part of a shared build ({@link MobBreakContext#runPlacing}).
 */
final class MobBlockPlacing {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MobBlockPlacing() {}

    /**
     * Put {@code state} in {@code cell}, with the swing of {@code hand} and the block's sound.
     *
     * @param onlyIfEmpty refuse when somebody else stands in the cell; false for a block that may go around them
     */
    static boolean place(Mob mob, BuildFrame frame, BlockPos cell, BlockState state, InteractionHand hand,
                         boolean onlyIfEmpty) {
        ServerLevel level = frame.level();
        if (!EventHooks.canEntityGrief(level, mob) || !frame.free(cell)) return false;
        if (!frame.onCarriage() && !level.getBlockState(cell).isAir()
                && SharedRoomRegistry.byWorldPos(level, cell) != null) return false;
        if (onlyIfEmpty && !level.getEntities(mob, frame.worldBox(cell), MobBlockPlacing::blocksPlacing).isEmpty()) return false;
        boolean placed = MobBreakContext.runPlacing(() -> {
            BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, cell);
            if (!frame.set(cell, state)) return false;
            if (!EventHooks.onBlockPlace(mob, before, Direction.UP)) return true;
            frame.set(cell, before.getState());   // something protects this place
            return false;
        });
        if (!placed) return false;
        frame.markPlaced(cell);
        mob.swing(hand);
        // At the mob: a carriage block's own position is in its far-off plot, where nobody hears it.
        level.playSound(null, mob.blockPosition(), state.getSoundType().getPlaceSound(), SoundSource.BLOCKS,
                1.0F, 0.9F + mob.getRandom().nextFloat() * 0.1F);
        LOGGER.debug("[DungeonTrain] Mob placed {}: mob={} cell={} carriage={}",
                state.getBlock(), mob.getUUID(), cell, frame.onCarriage());
        return true;
    }

    /** Take back a block {@link #place} put down, if it is still there. */
    static boolean takeBack(BuildFrame frame, BlockPos cell, BlockState placed) {
        if (frame.gone() || frame.state(cell).getBlock() != placed.getBlock()) return false;
        return MobBreakContext.runPlacing(() -> frame.set(cell, Blocks.AIR.defaultBlockState()));
    }

    private static boolean blocksPlacing(Entity e) {
        return !(e instanceof ItemEntity) && !(e instanceof ExperienceOrb) && !e.isSpectator();
    }
}
