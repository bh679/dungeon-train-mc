package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Puts the name over a plant somebody sent ({@link PlantTagEntity}), and keeps the ones that would grow or spread as
 * they are. A plant is placed long before anyone is near; its tag comes with its carriage's mobs, when the world
 * around it is loaded.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlantTags {

    /** A tag whose carriage is not on its train after this long never will be. */
    private static final long GIVE_UP_TICKS = 1200;

    private record Pending(ResourceKey<Level> dimension, UUID train, int anchor, BlockPos pos, Block block, String name,
                           double lift, long since) {}

    private static volatile List<Pending> pending = List.of();
    private static final Set<GlobalPos> HELD = ConcurrentHashMap.newKeySet();

    private PlantTags() {}

    /**
     * Name the plant {@code block} at plot {@code pos} in the group {@code anchor} of {@code train} once people are
     * near. {@code name} is already filtered; empty for none. {@code lift}: how much higher than usual it floats.
     */
    public static void await(ServerLevel level, UUID train, int anchor, BlockPos pos, Block block, String name, double lift) {
        boolean grows = PlantBlocks.grows(block);
        if (name.isBlank() && !grows) return;
        if (grows) hold(level, pos);
        List<Pending> next = new ArrayList<>(pending);
        next.add(new Pending(level.dimension(), train, anchor, pos.immutable(), block, name, lift, level.getGameTime()));
        pending = List.copyOf(next);
    }

    /** Every boarding scan. */
    public static void tick(ServerLevel level, List<Trains.Carriage> carriages) {
        SentMobs.tick(level, carriages);
        if (pending.isEmpty()) return;
        pending = pending.stream().filter(p -> !p.dimension().equals(level.dimension()) || !settle(level, carriages, p)).toList();
    }

    /** Whether {@code p} is dealt with: its tag is up, or it never will be. */
    private static boolean settle(ServerLevel level, List<Trains.Carriage> carriages, Pending p) {
        for (Trains.Carriage c : carriages) {
            TrainTransformProvider group = c.provider();
            if (group.getPIdx() != p.anchor() || !group.getTrainId().equals(p.train())) continue;
            if (!c.ship().isResident() || !group.isPlacedSuccessfully() || group.hasPendingContentsEntitySpawns()) return false;
            if (level.getBlockState(p.pos()).is(p.block())) {
                level.addFreshEntity(PlantTagEntity.over(level, c.ship(), p.pos(), p.block(), p.name(), p.lift()));
            } else {
                release(level, p.pos());
            }
            return true;
        }
        return level.getGameTime() - p.since() > GIVE_UP_TICKS && !Trains.knownAnchors(p.train()).contains(p.anchor());
    }

    static void hold(Level level, BlockPos pos) {
        HELD.add(GlobalPos.of(level.dimension(), pos.immutable()));
    }

    static void release(Level level, BlockPos pos) {
        HELD.remove(GlobalPos.of(level.dimension(), pos.immutable()));
    }

    /** Whether the plant at {@code pos} was sent by someone and must stay as it is. */
    public static boolean isHeld(LevelAccessor level, BlockPos pos) {
        return !HELD.isEmpty() && level instanceof Level l && HELD.contains(GlobalPos.of(l.dimension(), pos.immutable()));
    }

    /** Four saplings in a square grow as one, from their low corner. */
    @SubscribeEvent
    public static void onGrow(BlockGrowFeatureEvent event) {
        if (HELD.isEmpty()) return;
        BlockPos pos = event.getPos();
        for (BlockPos p : List.of(pos, pos.east(), pos.south(), pos.east().south())) {
            if (isHeld(event.getLevel(), p) && PlantBlocks.grows(event.getLevel().getBlockState(p).getBlock())) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        pending = List.of();
        HELD.clear();
    }
}
