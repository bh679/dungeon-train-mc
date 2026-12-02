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

    private static volatile Thread worker;
    private static volatile boolean stopRequested;

    private TemplatePrewarm() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ENABLED) {
            LOGGER.info("[DungeonTrain] Template prewarm off (-Ddungeontrain.templatePrewarm=false)");
            return;
        }
        ServerLevel level = event.getServer().overworld();
        if (level == null) return;
        stopRequested = false;
        Thread thread = new Thread(() -> run(level), "DungeonTrain-template-prewarm");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        worker = thread;
        thread.start();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stopRequested = true;
        Thread thread = worker;
        worker = null;
        if (thread != null) thread.interrupt();
    }

    private static void run(ServerLevel level) {
        long start = System.nanoTime();
        Counts counts = new Counts();
        try {
            // Contents first: the largest phase of a spawn. Then shells, then parts.
            List<CarriageContents> contents = CarriageContentsRegistry.allContents();
            for (CarriageContents c : contents) {
                if (stopRequested) break;
                String id = c.id();
                counts.add(() -> CarriageContentsStore.prewarm(level, id));
                counts.add(() -> VariantSidecarStore.prewarm(CarriageContentsVariantBlocks.address(id)));
                counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.contentsKey(id)));
            }
            List<CarriageVariant> shells = CarriageVariantRegistry.allVariants();
            for (CarriageVariant v : shells) {
                if (stopRequested) break;
                String id = v.id();
                counts.add(() -> CarriageTemplateStore.prewarm(level, id));
                counts.add(() -> VariantSidecarStore.prewarm(CarriageVariantBlocks.address(id)));
                counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.carriageKey(id)));
            }
            for (CarriagePartKind kind : CarriagePartKind.values()) {
                for (String name : CarriagePartRegistry.names(kind)) {
                    if (stopRequested) break;
                    counts.add(() -> CarriagePartTemplateStore.prewarm(level, kind, name));
                    counts.add(() -> VariantSidecarStore.prewarm(CarriagePartVariantBlocks.address(kind, name)));
                    counts.add(() -> ContainerContentsStore.prewarm(BlockVariantPlot.partKey(kind, name)));
                }
            }
            LOGGER.info("[DungeonTrain] Template prewarm {}: {} contents, {} shells; {} loaded, {} already cached or absent, {} failed in {} ms",
                stopRequested ? "stopped" : "done", contents.size(), shells.size(),
                counts.loaded, counts.skipped, counts.failed, (System.nanoTime() - start) / 1_000_000L);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Template prewarm gave up after {} loaded: {}", counts.loaded, e.toString());
        }
    }

    /** Tally of one warm-up; a throwing step is counted and passed over. */
    private static final class Counts {
        int loaded;
        int skipped;
        int failed;

        void add(BooleanSupplier step) {
            if (stopRequested) return;
            try {
                if (step.getAsBoolean()) loaded++;
                else skipped++;
            } catch (RuntimeException | LinkageError e) {
                failed++;
            }
        }
    }
}
