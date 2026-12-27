package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * Server Test: the mode every dedicated-server world is in while servers are still being tested.
 *
 * <p>It is not Free Play. Nothing is unlocked; the world simply plays apart from everything else:
 * its own profile ({@link #PROFILE}) for advancements, chests, tribute rooms and perks, and nothing
 * sent to leaderboards, the relay or Discord ({@link RunIntegrity#isOffRecordWorld}). Free Play
 * still applies on top when its own causes do.</p>
 *
 * <p><b>The switch is {@link #ACTIVE}.</b> While it is true, a dedicated server marks every world it
 * loads ({@code DungeonTrainWorldData#markServerTest}), old worlds included. The mark is saved in the
 * world and never cleared, so a marked world stays Server Test in any later build and when copied
 * into singleplayer. The release that ends testing sets {@code ACTIVE} to false: worlds made from
 * then on are ordinary ones. {@code scripts/serverpack/boot-check.sh} asserts the marking line on
 * every pull request, so that release changes that check with it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ServerTest {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Are dedicated-server worlds still being marked? Flip to false in the release that ends testing. */
    public static final boolean ACTIVE = true;

    /** The save profile Server Test worlds use, apart from every difficulty's and the perks test one. */
    public static final String PROFILE = "servertest";

    /** The line {@code boot-check.sh} looks for. */
    static final String MARKED_LOG_LINE = "[DungeonTrain] Server Test world";

    /** Mirror of the loaded world's mark, so the hot paths never touch SavedData. */
    private static volatile boolean world = false;

    private ServerTest() {}

    /** Is the loaded world a Server Test world? */
    public static boolean isWorld() {
        return world;
    }

    /** Should a world be marked now? Only by a dedicated server, only while {@link #ACTIVE}. */
    static boolean marks(boolean active, boolean dedicatedServer) {
        return active && dedicatedServer;
    }

    /** Ahead of everything that picks a profile: the overworld is the first level to load. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onOverworldLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(Level.OVERWORLD)) return;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);
        if (marks(ACTIVE, overworld.getServer().isDedicatedServer())) {
            data.markServerTest();
        }
        world = data.isServerTest();
        if (world) {
            LOGGER.info("{}: kept apart from Ranked play, saved to its own profile, nothing sent to leaderboards.",
                MARKED_LOG_LINE);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        world = false;
    }

    /** Unit tests only: set the mirror without a level. */
    public static void setWorldForTests(boolean on) {
        world = on;
    }
}
