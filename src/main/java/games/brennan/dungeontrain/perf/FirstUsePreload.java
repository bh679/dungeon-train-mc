package games.brennan.dungeontrain.perf;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.util.LogFirstN;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads the classes a first villager and a first login need on a background thread while the world loads,
 * instead of on the server thread at the moment they are first used.
 *
 * <p><b>Why.</b> Loading a class reads it from its jar and applies every mod's mixins to it, and the thread
 * that first uses it waits. In a player's log (Dec 2026) the first villager of a session held the server
 * thread for 478 ms with 46 ms of CPU, mixing villager behaviour and trade classes the whole time.</p>
 *
 * <p><b>Load only, never initialise.</b> {@code Class.forName(name, false, loader)} does not run static
 * initialisers. Running those here could deadlock with the server thread initialising the same classes in
 * another order, and could touch registries off-thread. They still run on first use, as before.</p>
 *
 * <p>The list ({@link #LIST}) holds server-side classes only: naming a client class would crash nothing
 * (failures are skipped) but would load it on a dedicated server. A name that no longer exists is skipped
 * and counted. Runs once per game launch; {@code -Ddungeontrain.firstUsePreload=false} turns it off for
 * comparisons.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FirstUsePreload {

    static final String LIST = "/dungeontrain/first_use_classes.txt";
    static final String ENABLED_PROPERTY = "dungeontrain.firstUsePreload";

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final LogFirstN FAILURES = new LogFirstN(5);
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    /** What one pass over the list did. */
    record Result(int loaded, int skipped) {}

    private FirstUsePreload() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        if (!Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true"))) return;
        if (!STARTED.compareAndSet(false, true)) return;
        Thread thread = new Thread(FirstUsePreload::run, "DungeonTrain-first-use-preload");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static void run() {
        long start = System.nanoTime();
        try {
            Result result = load(names(), FirstUsePreload.class.getClassLoader());
            LOGGER.info("[DungeonTrain] First-use preload: {} classes loaded, {} skipped, in {} ms",
                result.loaded(), result.skipped(), (System.nanoTime() - start) / 1_000_000L);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] First-use preload skipped: {}", e.toString());
        }
    }

    /** The class names in {@link #LIST}, without blank lines and {@code #} comments. */
    static List<String> names() throws IOException {
        try (InputStream in = FirstUsePreload.class.getResourceAsStream(LIST)) {
            if (in == null) throw new IOException("missing " + LIST);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                return reader.lines().map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
            }
        }
    }

    /** Loads each class without initialising it. One that fails is skipped: its first use reports it. */
    static Result load(List<String> names, ClassLoader loader) {
        int loaded = 0;
        for (String name : names) {
            try {
                Class.forName(name, false, loader);
                loaded++;
            } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
                FAILURES.debug(LOGGER, "[DungeonTrain] First-use preload skipped {}: {}", name, e.toString());
            }
        }
        return new Result(loaded, names.size() - loaded);
    }
}
