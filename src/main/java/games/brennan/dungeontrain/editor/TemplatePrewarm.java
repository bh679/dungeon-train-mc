package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriagePartKind;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Loads every carriage template the train can stamp into the stores' session caches on a background
 * thread at server start, so a carriage group's spawn tick stops reading and parsing files.
 *
 * <p><b>Why.</b> The stores load lazily, on the server thread, inside {@code TrainAssembler.spawnGroup}:
 * the contents template ({@link CarriageContentsStore}), its variant sidecar ({@link VariantSidecarStore}),
 * its container pools ({@link ContainerContentsStore}), and the same for shells and parts. A world has
 * hundreds of them, so a run keeps meeting ones it has never loaded. In player Lag reports (Dec 2026) a
 * group's contents phase rose with each contents template it used for the first time (mean 24 ms with
 * none new, 47 ms with three, p90 51 to 95 ms), and the contents phase was the largest part of the
 * appender's 100 ms+ ticks.</p>
 *
 * <p><b>Safety.</b> Each store's {@code prewarm} reads and decodes outside the store's lock and puts the
 * result only if the key is still absent and nothing was written, invalidated or cleared meanwhile, so
 * a spawn never waits on this thread and an editor save or reload is never undone by it. A failure or
 * a missing file is simply skipped; the ordinary path loads it later, as before. Quiet by design: one
 * INFO line when it finishes, none per file (the uploaded bug-report log is a 512 KB tail).</p>
 *
 * <p>Off with {@code -Ddungeontrain.templatePrewarm=false} ({@code ./gradlew runServer -PtemplatePrewarm=false}),
 * for A/B measurement.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TemplatePrewarm {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Read once at class load; the A/B switch. */
    static final boolean ENABLED =
        !"false".equalsIgnoreCase(System.getProperty("dungeontrain.templatePrewarm", "true"));

    /** The running warm-up, so a stop can reach it; each run checks its own flag, never a shared one. */
    private static volatile Run current;

    /** Set on the warm-up thread so the stores' per-file INFO lines stay out of the log. */
    private static final ThreadLocal<Boolean> QUIET = ThreadLocal.withInitial(() -> false);

    private TemplatePrewarm() {}

    /** The overworld while a server is up (set at ServerStarted, cleared at stopping): what a re-warm uses. */
    private static volatile ServerLevel startedLevel;

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ENABLED) {
            LOGGER.info("[DungeonTrain] Template prewarm off (-Ddungeontrain.templatePrewarm=false)");
            return;
        }
        ServerLevel level = event.getServer().overworld();
        if (level == null) return;
        startedLevel = level;
        start(level);
    }

    /**
     * Warm again after {@code TemplateStores.reloadAll} has dropped every cache (an import, a package
     * switch, a backup restore, a custom-content choice change mid-session). A no-op before the server
     * has started: the start-up warm-up comes after those reloads anyway. A run still going is stopped
     * first; the clear already bumped every store's generation, so its in-flight result is not kept.
     */
    public static void rewarm() {
        ServerLevel level = startedLevel;
        if (level == null || !ENABLED) return;
        stop();
        start(level);
    }

    private static synchronized void start(ServerLevel level) {
        Run run = new Run();
        Thread thread = new Thread(() -> run.go(level), "DungeonTrain-template-prewarm");
        thread.setDaemon(true);
        // A hint only: not every OS lowers a Java thread's priority.
        thread.setPriority(Thread.MIN_PRIORITY);
        run.thread = thread;
        current = run;
        thread.start();
    }

    /**
     * True on the warm-up thread. The stores' per-file "Loaded …" INFO lines check it: hundreds of them
     * at once would push the rest of the session out of the 512 KB log tail a bug report uploads.
     */
    public static boolean isQuietThread() {
        return QUIET.get();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        startedLevel = null;
        stop();
    }

    /**
     * Ask the running warm-up to stop after the item it is on. Never interrupts the thread: a read
     * through an interruptible channel (a user-tier file, the mod jar's file system) would fail or
     * close that channel, and a store would cache its fallback instead of the real file.
     */
    private static synchronized void stop() {
        Run run = current;
        current = null;
        if (run != null) run.stopRequested = true;
    }

    /** One warm-up: its thread and its own stop flag, so a quick stop-then-start never mixes two runs. */
    private static final class Run {
        volatile boolean stopRequested;
        volatile Thread thread;

        void go(ServerLevel level) {
            QUIET.set(true);
            try {
                warm(level, this);
            } finally {
                QUIET.remove();
            }
        }
    }

    private static void warm(ServerLevel level, Run run) {
        long start = System.nanoTime();
        Counts counts = new Counts(run);
        try {
            // Contents first: the largest phase of a spawn. Then shells, then parts.
            List<CarriageContents> contents = CarriageContentsRegistry.allContents();
            for (CarriageContents c : contents) {
                if (run.stopRequested) break;
                String id = c.id();
                counts.add(() -> CarriageContentsStore.prewarm(level, id));
                counts.add(() -> VariantSidecarStore.prewarm(CarriageContentsVariantBlocks.address(id)));
                counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.contentsKey(id)));
                // Whether the template has a TV baked in: asked of every contents in a group's pool
                // while weighing them, and answered by reading the template (LiveTvWeighting).
                counts.add(() -> games.brennan.dungeontrain.compat.vista.LiveTvWeighting.prewarm(id));
            }
            List<CarriageVariant> shells = CarriageVariantRegistry.allVariants();
            for (CarriageVariant v : shells) {
                if (run.stopRequested) break;
                String id = v.id();
                counts.add(() -> CarriageTemplateStore.prewarm(level, id));
                counts.add(() -> VariantSidecarStore.prewarm(CarriageVariantBlocks.address(id)));
                counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.carriageKey(id)));
            }
            for (CarriagePartKind kind : CarriagePartKind.values()) {
                for (String name : CarriagePartRegistry.names(kind)) {
                    if (run.stopRequested) break;
                    counts.add(() -> CarriagePartTemplateStore.prewarm(level, kind, name));
                    counts.add(() -> VariantSidecarStore.prewarm(CarriagePartVariantBlocks.address(kind, name)));
                    counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.partKey(kind, name)));
                }
            }
            LOGGER.info("[DungeonTrain] Template prewarm {}: {} contents, {} shells; {} loaded, {} skipped (cached or absent), {} failed in {} ms",
                run.stopRequested ? "stopped" : "done", contents.size(), shells.size(),
                counts.loaded, counts.skipped, counts.failed, (System.nanoTime() - start) / 1_000_000L);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Template prewarm gave up after {} loaded: {}", counts.loaded, e.toString());
        }
    }

    /** Tally of one warm-up; a throwing step is counted and passed over. */
    private static final class Counts {
        private final Run run;
        int loaded;
        int skipped;
        int failed;

        Counts(Run run) {
            this.run = run;
        }

        void add(BooleanSupplier step) {
            if (run.stopRequested) return;
            try {
                if (step.getAsBoolean()) loaded++;
                else skipped++;
            } catch (RuntimeException | LinkageError e) {
                failed++;
            }
        }
    }
}
