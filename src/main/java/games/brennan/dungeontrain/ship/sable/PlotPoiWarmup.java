package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perf.PoiColdReads;
import games.brennan.dungeontrain.world.PoiColumnPrefetch;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.joml.Vector2i;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Reads the POI columns around carriage plots ahead of time, so neither a carriage stamp nor a
 * villager's job-site search over a carriage waits for the disk on the server thread.
 *
 * <p>Each plot is warmed once per world session: every loaded sub-level's plot (a reloaded or held
 * group comes back cold after a world load), and the plot grid in Sable's own order through the
 * next few free plots (a new group is assembled and stamped in one tick, so its plot has to be warm
 * before it exists; a plot in use is included because it can be emptied and reused in one tick).
 * A plot's blocks sit around its centre chunk, so the square of chunks around the centre is all
 * that is read. Columns stay in memory once read.</p>
 *
 * <p>After a world's first look the grid walk is rationed, since nothing needs those plots yet and
 * a burst of reads would sit in the same IO queue as the reads the game is waiting on. A loaded sub-level's plot is asked for the tick
 * it shows up: its villagers start searching within a second or two of a train coming back.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlotPoiWarmup {

    /** How often the plot grid is looked at. */
    private static final int FREE_PERIOD_TICKS = 5;
    /** Plots warmed per look. */
    private static final int FREE_PLOTS_PER_RUN = 4;
    /**
     * Free plots kept warm ahead of the appender. A server start builds several groups back to
     * back with no tick between them, so this has to cover that burst.
     */
    private static final int FREE_PLOTS_AHEAD = 12;
    /**
     * Chunks each way from a plot's centre. A group is under three chunks long and a villager's
     * job-site search reaches 48 blocks.
     */
    static final int RADIUS_CHUNKS = 5;

    /** Plot centres already asked for, per level. Server thread only. */
    private static final Map<ServerLevel, LongSet> WARMED = new WeakHashMap<>();

    private PlotPoiWarmup() {}

    /**
     * Before the train's first groups are built. {@code TrainBootstrapEvents} builds them on this
     * same event at LOW priority, before any tick, after a chunk pre-warm long enough for these
     * reads to finish.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onServerStarted(ServerStartedEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            look(level);
        }
    }

    public static void onLevelTick(ServerLevel level) {
        PoiColdReads.flushIfDue();
        look(level);
    }

    private static void look(ServerLevel level) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        LongSet warmed = WARMED.get(level);
        boolean firstLook = warmed == null;
        if (firstLook) {
            warmed = new LongOpenHashSet();
            WARMED.put(level, warmed);
        }

        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub instanceof ServerSubLevel server && !server.isRemoved()) {
                warm(level, warmed, server.getPlot().getCenterChunk());
            }
        }

        if (!firstLook && level.getGameTime() % FREE_PERIOD_TICKS != 0) return;
        // A world's first look asks for everything at once: the train's first groups are built
        // back to back right after it, with no tick in between for a ration to catch up in.
        int budget = firstLook ? Integer.MAX_VALUE : FREE_PLOTS_PER_RUN;
        Vector2i origin = container.getOrigin();
        int logPlotSize = container.getLogPlotSize();
        for (PlotGridMath.LocalPlot plot : PlotGridMath.throughNextFree(
                container.getOccupancy(), container.getLogSideLength(), FREE_PLOTS_AHEAD)) {
            if (budget == 0) return;
            ChunkPos centre = new ChunkPos(
                PlotGridMath.centreChunk(origin.x, plot.x(), logPlotSize),
                PlotGridMath.centreChunk(origin.y, plot.z(), logPlotSize));
            if (warm(level, warmed, centre)) budget--;
        }
    }

    /** @return whether this plot was new and its columns were asked for */
    private static boolean warm(ServerLevel level, LongSet warmed, ChunkPos centre) {
        if (!warmed.add(centre.toLong())) return false;
        for (int dx = -RADIUS_CHUNKS; dx <= RADIUS_CHUNKS; dx++) {
            for (int dz = -RADIUS_CHUNKS; dz <= RADIUS_CHUNKS; dz++) {
                PoiColumnPrefetch.request(level, new ChunkPos(centre.x + dx, centre.z + dz));
            }
        }
        return true;
    }
}
