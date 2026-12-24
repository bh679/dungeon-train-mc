package games.brennan.dungeontrain.client.crash;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.builder.BuilderWorldCheck;
import games.brennan.dungeontrain.data.CrashRunState;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Keeps {@link CrashRunState} honest: writes it when a Dungeon Train run starts and clears it on
 * every clean way out, so that the file surviving a restart means one thing only — the last
 * session crashed mid-run.
 *
 * <p>The clean exits, all of which must be covered or the title screen would greet a player who
 * simply quit with "you crashed":</p>
 * <ul>
 *   <li>{@link ClientPlayerNetworkEvent.LoggingOut} — quit to title, a fresh world via
 *       {@code DeathScreenLayoutHandler.launchWorld}, any disconnect.</li>
 *   <li>{@link GameShuttingDownEvent} — Alt+F4 / window close straight from in-world. Fires only
 *       on a graceful close, which is exactly what makes it a valid clean signal.</li>
 *   <li>{@link #runEnded()} — called when the narrative death screen opens. The run is over, so a
 *       crash <em>on</em> the death screen must not offer to reload a world you're dead in.</li>
 * </ul>
 *
 * <p>Only singleplayer play worlds are tracked: a server world can't be reopened from the title
 * screen, and a Train Builder world has no run to lose. The world's identity is its save folder
 * name — the same {@code getWorldPath(ROOT)} expression the death screen's reboard-delete uses —
 * because that is what {@code WorldOpenFlows.openWorld} needs to bring it back.</p>
 *
 * <p>Also answers {@link #isSalvageSession()} for the HUD banner and the pause menu: true while
 * the open world is one the player reopened through the crash offer.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CrashRunTracker {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Save folder of the world the player is salvaging, or null when this isn't a salvage session. */
    @Nullable private static String salvagingLevelId = null;

    /**
     * The game is crashing ({@code MinecraftEmergencyCrashMixin}): vanilla's emergency save disconnects
     * before the crash report is written, and that disconnect must not read as a clean exit.
     */
    private static volatile boolean crashing = false;

    private CrashRunTracker() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) return;
        if (BuilderWorldCheck.isBuilderWorld()) return;
        String levelId = levelIdOf(server);
        if (levelId == null) return;

        // A world reopened through the offer stays SALVAGING rather than being re-marked ACTIVE, so
        // a second crash still knows it was one. Its clock restarts either way: only a crash of this
        // session is evidence about this session (CrashEvidence).
        crashing = false;
        Optional<CrashRunState.RunState> existing = CrashRunState.read(PlayerDataPaths.root());
        boolean salvage = isSalvageJoin(existing, levelId);
        salvagingLevelId = salvage ? levelId : null;
        if (salvage) {
            LOGGER.info("[DungeonTrain] Crash recovery: salvage session open in '{}'.", levelId);
        }

        String worldName = server.getWorldData().getLevelName();
        CrashRunState.write(PlayerDataPaths.root(),
                new CrashRunState.RunState(levelId, worldName, System.currentTimeMillis(),
                        salvage ? CrashRunState.Status.SALVAGING : CrashRunState.Status.ACTIVE));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        exited(event.getPlayer() != null);
    }

    @SubscribeEvent
    public static void onGameShuttingDown(GameShuttingDownEvent event) {
        exited(Minecraft.getInstance().level != null);
    }

    /**
     * The run is over by a route we own: a clean exit from its world, or a death. Forget it, so
     * nothing is offered next launch.
     */
    public static void runEnded() {
        exited(true);
    }

    /**
     * @param worldOpen whether there was a world to leave. Vanilla disconnects before it opens any
     *                  world, title screen included, and the game can be closed from there: neither
     *                  is the end of the run on record, which may be the one about to be salvaged.
     */
    private static void exited(boolean worldOpen) {
        if (!worldOpen) return;
        salvagingLevelId = null;
        if (!shouldClearOnExit(worldOpen, crashing)) {
            LOGGER.info("[DungeonTrain] Crash recovery: the game is crashing; keeping the run record for the next launch.");
            return;
        }
        CrashRunState.clear(PlayerDataPaths.root());
    }

    /** Vanilla is crashing: the logout its emergency save causes is not a clean exit. */
    public static void markCrashing() {
        crashing = true;
    }

    /** The game is on its way down after a crash: a logout now is not the player leaving. */
    public static boolean isCrashing() {
        return crashing;
    }

    /** Save folder of the singleplayer world that is open, or null (a server, or unreadable). */
    @Nullable
    public static String currentLevelId() {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        return server == null ? null : levelIdOf(server);
    }

    /** Whether an exit clears the run record: every clean one out of a world does, a crash never does. */
    static boolean shouldClearOnExit(boolean worldOpen, boolean crashing) {
        return worldOpen && !crashing;
    }

    /** Whether joining {@code levelId} is the salvage the record says was asked for. */
    static boolean isSalvageJoin(Optional<CrashRunState.RunState> record, String levelId) {
        return record.isPresent()
                && record.get().status() == CrashRunState.Status.SALVAGING
                && record.get().levelId().equals(levelId);
    }

    /** True while the open world is one the player came back to through the crash offer. */
    public static boolean isSalvageSession() {
        return salvagingLevelId != null && Minecraft.getInstance().level != null;
    }

    /** The save folder name of {@code server}'s world, or null if it can't be resolved. */
    @Nullable
    static String levelIdOf(MinecraftServer server) {
        try {
            return server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString();
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Crash recovery: couldn't resolve the current save folder; not tracking this run.", e);
            return null;
        }
    }
}
