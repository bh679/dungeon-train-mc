package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.worldgen.UpsideDownGravity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.FallingBlock;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Credits the {@code what_goes_up} advancement: a player places a gravity block where gravity is
 * reversed ({@link UpsideDownGravity#isReversedBlock}) and it then actually falls up.
 *
 * <p>Placements are remembered by position as the placement event reports them; the fall is reported by
 * {@code FallingBlockUpsideDownMixin} at the moment {@code FallingBlock#tick} turns the block into a
 * rising entity. A block that stays put (something above it) never fires. A block placed on a Sable
 * carriage counts too while the carriage is in the flipped zone
 * ({@link UpsideDownGravity#isReversedShipBlock}); it rises to the carriage ceiling.</p>
 *
 * <p>In memory only, server thread only, like {@code WitherRoseCredit}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class UpsideDownFallUpCredit {

    public static final String ACTION_ID = "what_goes_up";

    /**
     * How long after placement a fall still counts. A gravity block's fall is scheduled 2 ticks after
     * placement; the slack covers a lagging tick or a block that waits for the cell above to clear.
     */
    static final long FALL_WINDOW_TICKS = 100L;

    /** Most placements remembered at once; the oldest is forgotten past this. */
    private static final int MAX_PLACEMENTS = 1024;

    record Placement(UUID player, long tick) {}

    private static final Map<Long, Placement> PLACEMENTS = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Placement> eldest) {
            return size() > MAX_PLACEMENTS;
        }
    };

    private UpsideDownFallUpCredit() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        if (event.getEntity() instanceof ServerPlayer player
                && event.getPlacedBlock().getBlock() instanceof FallingBlock
                && (UpsideDownGravity.isReversedBlock(level, pos)
                    || UpsideDownGravity.isReversedShipBlock(level, pos))) {
            record(pos.asLong(), player.getUUID(), level.getGameTime());
        } else {
            PLACEMENTS.remove(pos.asLong());
        }
    }

    /** Called from {@code FallingBlockUpsideDownMixin} when a reversed gravity block starts to rise. */
    public static void onFellUp(ServerLevel level, BlockPos pos) {
        if (PLACEMENTS.isEmpty()) return;
        UUID placer = claim(pos.asLong(), level.getGameTime());
        if (placer == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(placer);
        if (player != null) ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, ACTION_ID);
    }

    static void record(long pos, UUID player, long tick) {
        PLACEMENTS.put(pos, new Placement(player, tick));
    }

    /** The placer of the block at {@code pos} if it was placed within the window; forgets it either way. */
    static UUID claim(long pos, long now) {
        Placement placement = PLACEMENTS.remove(pos);
        if (placement == null) return null;
        long age = now - placement.tick();
        return age >= 0 && age <= FALL_WINDOW_TICKS ? placement.player() : null;
    }

    /** Whether a player placed the block at {@code pos} within the window. Forgets nothing. */
    public static boolean isPending(BlockPos pos, long now) {
        return isPending(pos.asLong(), now);
    }

    static boolean isPending(long pos, long now) {
        Placement placement = PLACEMENTS.get(pos);
        if (placement == null) return false;
        long age = now - placement.tick();
        return age >= 0 && age <= FALL_WINDOW_TICKS;
    }

    static void clear() {
        PLACEMENTS.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }
}
