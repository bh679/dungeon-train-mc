package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.ContainerContentsEntry;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live Eyes are ten times as likely to roll while nobody is live, until the first one turns up.
 *
 * <p>The boost is armed when the server starts and again whenever the Live Feed goes from someone live
 * to nobody live ({@link ServerLiveStatus#isLiveForEyes}). While it is armed and nobody is live, every
 * {@code dungeontrain:random_live_headpiece} loot weight is multiplied by {@link #BOOST} before the roll
 * ({@link #forCarriage}). The first real Live Eye a player is given (loot resolving to an eye, or the
 * train's hand-out) disarms it; rates are then as authored.</p>
 *
 * <p>Pending eyes baked while boosted are stamped ({@code LiveHeadpiecePendingTag#markBoosted}). One seen
 * after the boost ended is a "boosted spare" and stays a Live Eye only {@code 1 / BOOST} of the time
 * ({@link LiveEyeLootResolver}), so carriages built during the boost don't keep the boosted rate.</p>
 *
 * <p>Per carriage the answer is fixed the first time it is asked, so all its containers agree. The
 * snapshot is dropped whenever the boost turns on or off. With no server running nothing is boosted.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveEyeBoost {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How much heavier a Live Eye loot entry is while boosted: x10, "1000%". */
    public static final int BOOST = 10;
    /** Share of boosted spares that stay a Live Eye once the boost has ended. */
    public static final float SPARE_KEEP_CHANCE = 1f / BOOST;

    static final ResourceLocation LIVE_EYE_ENTRY =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "random_live_headpiece");

    /** How often the live answer is re-read: once a second. */
    private static final int CHECK_TICKS = 20;

    /** Carriage indices whose boost answer is remembered — far more than are ever built at once. */
    private static final int SNAPSHOT_CAPACITY = 512;

    private static volatile boolean running;
    private static volatile boolean armed;
    private static volatile boolean nobodyLive;
    /** Last tick's live answer; null until the first tick after start. Server thread only. */
    @Nullable private static Boolean wasLive;

    private static final Map<Integer, Boolean> SNAPSHOTS = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Boolean> eldest) {
            return size() > SNAPSHOT_CAPACITY;
        }
    };

    private LiveEyeBoost() {}

    // ---- pure rules -------------------------------------------------------------------------------

    /** The next armed state. Pure for the tests. */
    static boolean nextArmed(boolean armed, boolean wasLive, boolean nowLive, boolean eyeFound) {
        if (eyeFound) return false;
        if (wasLive && !nowLive) return true;
        return armed;
    }

    /**
     * {@code pool} with every Live Eye entry's weight times {@link #BOOST} (its vault Best tier too) when
     * {@code on}; otherwise, or when it has no Live Eye entry, the same pool. Never mutates {@code pool}.
     */
    @Nullable
    static ContainerContentsPool boost(@Nullable ContainerContentsPool pool, boolean on) {
        if (pool == null || !on) return pool;
        List<ContainerContentsEntry> entries = new ArrayList<>(pool.entries().size());
        boolean changed = false;
        for (ContainerContentsEntry e : pool.entries()) {
            if (LIVE_EYE_ENTRY.equals(e.itemId()) && e.weight() > 0) {
                entries.add(e.withWeight(e.weight() * BOOST));
                changed = true;
            } else {
                entries.add(e);
            }
        }
        ContainerContentsPool best = boost(pool.best(), true);
        if (!changed && best == pool.best()) return pool;
        return new ContainerContentsPool(List.copyOf(entries), pool.fillMin(), pool.fillMax(),
            pool.vaultKey(), best);
    }

    /** Whether a boosted spare seen after the boost ended stays a Live Eye. {@code roll} in [0, 1). */
    static boolean keepBoostedSpare(float roll) {
        return roll < SPARE_KEEP_CHANCE;
    }

    // ---- live state -------------------------------------------------------------------------------

    /** True while the boost is armed and nobody is live: Live Eye loot rolls boosted right now. */
    public static boolean isActive() {
        return running && armed && nobodyLive;
    }

    /** True while the boost is armed (whether or not someone is live). */
    public static boolean isArmed() {
        return running && armed;
    }

    /** Whether {@code carriageIndex} rolls its Live Eye loot boosted, fixed the first time it asks. */
    public static boolean boostedFor(int carriageIndex) {
        if (!running) return false;
        synchronized (SNAPSHOTS) {
            return SNAPSHOTS.computeIfAbsent(carriageIndex, k -> isActive());
        }
    }

    /** {@code pool} as {@code carriageIndex} rolls it: Live Eye entries boosted while the boost is on. */
    @Nullable
    public static ContainerContentsPool forCarriage(@Nullable ContainerContentsPool pool, int carriageIndex) {
        if (pool == null || !running) return pool;
        return boost(pool, boostedFor(carriageIndex));
    }

    /** The first real Live Eye turned up ({@code how}: loot / handout): rates go back to normal. */
    public static void disarm(String how) {
        if (!armed) return;
        armed = false;
        clearSnapshots();
        LOGGER.info("[DungeonTrain] Live Eye boost off: first Live Eye found ({})", how);
    }

    private static void clearSnapshots() {
        synchronized (SNAPSHOTS) {
            SNAPSHOTS.clear();
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        running = true;
        armed = true;
        nobodyLive = !ServerLiveStatus.isLiveForEyes(event.getServer());
        wasLive = null;
        clearSnapshots();
        LOGGER.info("[DungeonTrain] Live Eye boost armed (server start)");
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!running) return;
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_TICKS != 0) return;
        boolean nowLive = ServerLiveStatus.isLiveForEyes(server);
        boolean wasActive = isActive();
        if (wasLive != null) {
            boolean next = nextArmed(armed, wasLive, nowLive, false);
            if (next && !armed) LOGGER.info("[DungeonTrain] Live Eye boost armed (stream ended)");
            armed = next;
        }
        wasLive = nowLive;
        nobodyLive = !nowLive;
        if (wasActive != isActive()) clearSnapshots();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        running = false;
        armed = false;
        nobodyLive = false;
        wasLive = null;
        clearSnapshots();
    }
}
