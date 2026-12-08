package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.version.MinimumVersion;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * A build older than the {@link MinimumVersion} runs the whole server session in Free Play: the
 * release that raised the floor fixed something an older build still allows.
 *
 * <p><b>Session-only</b>, like {@link CheatModIntegrity}: nothing is written to the world or the
 * player, so updating restores normal play on the next boot. Asked live rather than snapshotted at
 * boot, so a floor that arrives from the relay mid-session applies from then on (and the login
 * notice reaches whoever joins next).</p>
 *
 * <p>Which floor: in single player the integrated server shares the JVM with the client, so it
 * uses the client's own launcher. A dedicated server cannot know its players' launchers and uses the
 * lower of the two, so a server is never held to CurseForge's floor before CurseForge lists the build.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class OutdatedBuildIntegrity {

    private static volatile boolean running;
    private static volatile boolean dedicated;

    private OutdatedBuildIntegrity() {}

    /** Is the current server session Free Play because this build is below the minimum version? */
    public static boolean isSessionFreePlay() {
        if (!running) return false;
        return dedicated ? MinimumVersion.isBelowLowest() : MinimumVersion.isBelow(Platform.current());
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        dedicated = server.isDedicatedServer();
        running = true;
        MinimumVersion.refreshIfStale();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        running = false;
    }
}
