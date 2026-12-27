package games.brennan.dungeontrain.trainperks;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * Dungeon Train's launch switch for perks. They launched on 2026-12-21 and this build says so
 * ({@link #LAUNCHED}): perks are on whatever the relay says, so a first start offline has them too.
 *
 * <p>A world keeps the answer it started with ({@link #latch}): perk saves load as players log in, so
 * perks coming on half-way through a session would miss them.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerksLaunch {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Perks are live in this build whatever the relay says. True since the launch. */
    public static final boolean LAUNCHED = true;

    /** The answer the server running in this game started with; null while none runs. */
    private static volatile Boolean latched;

    /** This client is in a world another machine runs, whose own answer counts. */
    private static volatile boolean inRemoteWorld;

    private PerksLaunch() {}

    /** Are perks live: in the world this game runs, else (menus, someone else's server) for this version? */
    public static boolean live() {
        if (LAUNCHED) return true;
        Boolean world = latched;
        return world != null && world;
    }

    /**
     * {@link #live} for the perks gate, which adds what the server told this client. On someone else's server that
     * is the only answer, so this one stays out of it, launched build or not.
     */
    public static boolean launchedHere() {
        Boolean world = latched;
        if (world != null) return world;
        if (inRemoteWorld) return false;
        return LAUNCHED;
    }

    /** Have perks launched for this version? */
    public static boolean released() {
        return LAUNCHED;
    }

    /** A server is starting in this game: fix the answer for as long as it runs. */
    static void latch() {
        latched = released();
    }

    /** That server has stopped. */
    static void unlatch() {
        latched = null;
    }

    /** The client joined or left a world; {@code remote} when another machine runs it. */
    public static void setInRemoteWorld(boolean remote) {
        inRemoteWorld = remote;
    }

    /** Before any level loads or player joins: keep the answer for this world. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        latch();
        if (live()) LOGGER.info("[DungeonTrain] perks are live in this world");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        unlatch();
    }
}
