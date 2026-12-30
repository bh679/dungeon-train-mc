package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.ship.sable.ColliderBatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * A carriage group's contents pass, held over to the tick after the group was built.
 *
 * <p><b>Why.</b> {@code TrainAssembler.spawnGroup} placed, lifted and filled a group in one server
 * tick. In player Lag reports (16-24 Dec 2026, 5,727 spawns) 12.7% of groups took 100 ms or more that
 * way, and the contents pass was the largest part. A new group is built about a render distance ahead
 * of every player, so nobody can tell whether its chests and furniture went in on the tick it was
 * lifted or the next one. Filling it a tick later halves the longest single tick.</p>
 *
 * <p><b>What may be held.</b> Only a group with no player within {@link #NEAR_BLOCKS} of it, in a level
 * that has players, and only one group per level at a time: anything else is filled on its own tick,
 * as before. The fill itself is the same code with the same inputs; values that depend on the moment
 * are taken when the group is built.</p>
 *
 * <p><b>Nothing is left unfilled.</b> The held fill runs at the start of the level's next appender
 * tick, players or not, and before that on a level save, a level unload and a server stop. If the
 * group is gone by then, its {@link Job#abandon} hands back what the fill would have registered.</p>
 *
 * <p>Server thread only. Off with {@code -Ddungeontrain.deferContents=false}
 * ({@code ./gradlew runServer -PdeferContents=false}) or {@code /dungeontrain debug defer-contents off}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PendingContentsFill {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A player this close to a new group gets it filled on the tick it is built. */
    static final double NEAR_BLOCKS = 64.0;

    private static volatile boolean enabled =
        !"false".equalsIgnoreCase(System.getProperty("dungeontrain.deferContents"));

    /** One held fill. */
    record Job(int anchorPIdx, BooleanSupplier stillThere, Runnable fill, Runnable abandon) {}

    private static final Map<ServerLevel, Deque<Job>> PENDING = new IdentityHashMap<>();

    private PendingContentsFill() {}

    public static boolean enabled() {
        return enabled;
    }

    public static void setEnabled(boolean on) {
        enabled = on;
    }

    /** Fills waiting in {@code level}. */
    public static int pending(ServerLevel level) {
        Deque<Job> queue = PENDING.get(level);
        return queue == null ? 0 : queue.size();
    }

    /**
     * Whether a group built now at {@code origin}, {@code lengthX} blocks long, may be filled next tick.
     */
    static boolean mayHold(ServerLevel level, BlockPos origin, int lengthX) {
        if (!enabled || pending(level) > 0) return false;
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return false;
        return !anyWithin(players.stream().map(p -> new double[] {p.getX(), p.getZ()}).toList(),
            origin.getX(), origin.getX() + lengthX, origin.getZ(), NEAR_BLOCKS);
    }

    /**
     * Whether any {@code {x, z}} point is within {@code reach} blocks, flat distance, of the line from
     * {@code minX} to {@code maxX} at {@code z}. Height is ignored on purpose: a player above or below
     * the train is still near it.
     */
    static boolean anyWithin(List<double[]> points, double minX, double maxX, double z, double reach) {
        double reachSq = reach * reach;
        for (double[] p : points) {
            double dx = p[0] < minX ? minX - p[0] : p[0] > maxX ? p[0] - maxX : 0.0;
            double dz = p[1] - z;
            if (dx * dx + dz * dz <= reachSq) return true;
        }
        return false;
    }

    /** Whether the group {@code anchorPIdx} still waits for its blocks. */
    public static boolean isHeld(ServerLevel level, int anchorPIdx) {
        Deque<Job> queue = PENDING.get(level);
        return queue != null && queue.stream().anyMatch(job -> job.anchorPIdx() == anchorPIdx);
    }

    static void hold(ServerLevel level, Job job) {
        PENDING.computeIfAbsent(level, k -> new ArrayDeque<>()).add(job);
    }

    /**
     * Run every fill held for {@code level}. Called at the start of the level's appender tick and from
     * the save, unload and stop hooks.
     *
     * @return how many ran
     */
    public static int drain(ServerLevel level) {
        Deque<Job> queue = PENDING.get(level);
        if (queue == null || queue.isEmpty()) return 0;
        // Copy out first: a fill never holds another, but nothing here should depend on that.
        List<Job> jobs = new ArrayList<>(queue);
        queue.clear();
        int ran = 0;
        for (Job job : jobs) {
            if (run(job)) ran++;
        }
        return ran;
    }

    private static boolean run(Job job) {
        try {
            if (!job.stillThere().getAsBoolean()) {
                LOGGER.info("[DungeonTrain] Group anchorPIdx={} was removed before its contents went in; nothing to fill",
                    job.anchorPIdx());
                job.abandon().run();
                return false;
            }
            // The same guards the fill ran under inside TrainAssembler.spawnGroup.
            long[] done = new long[2];
            CarriageStampGuard.run(() -> {
                ColliderBatch.run(() -> {
                    job.fill().run();
                    done[0] = System.nanoTime();
                    done[1] = AppenderPhases.cpuNow();
                });
                if (done[0] != 0L) {
                    AppenderPhases.add(AppenderPhases.Phase.COLLIDER, done[0]);
                    AppenderPhases.addCpu(AppenderPhases.Phase.COLLIDER, done[1]);
                }
            });
            return true;
        } catch (RuntimeException e) {
            // One group's fill must not stop the appender tick or a save.
            LOGGER.error("[DungeonTrain] Contents fill failed for group anchorPIdx={}", job.anchorPIdx(), e);
            return false;
        }
    }

    private static void drainAll(MinecraftServer server) {
        for (ServerLevel level : new ArrayList<>(PENDING.keySet())) {
            drain(level);
        }
    }

    /**
     * Fill every waiting group now. Called at the head of a world save: Sable writes a level's
     * sub-levels before {@link LevelEvent.Save} fires for it, so the event alone is too late.
     */
    public static void fillAllNow(MinecraftServer server) {
        drainAll(server);
    }

    @SubscribeEvent
    public static void onLevelSave(LevelEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel level) drain(level);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            drain(level);
            PENDING.remove(level);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        drainAll(event.getServer());
        PENDING.clear();
    }
}
