package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.perks.host.PerksHost;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * Whether perks are switched on. Perks are soft launched: off for everyone, on only in a perks test
 * world ({@link PerksHost#isPerksTestWorld}), which approved testers start from the title
 * screen. Every perk surface asks here: perk effects ({@link Perks#state}), buying, the points chat
 * line, the perks menu and its buttons, the perks death screen, cosmic apples and tribute rooms.
 *
 * <p>Launch day flips {@link PerksHost#launched} to {@code true} and perks are on in every world.</p>
 *
 * <p>The server side mirrors the world flag into a static at overworld load (as
 * {@code KeepInventoryIntegrity} does), so the hot paths never touch SavedData. The client side
 * learns it with every {@link games.brennan.dungeontrain.perks.net.PerkStatePacket}.</p>
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID)
public final class PerksGate {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The save profile perks test worlds use for both perk unlocks and advancements, apart from every
     * difficulty's: a tester's progress carries from one test world to the next and never reaches a
     * real profile. Its files sit beside the difficulty ones ({@code <uuid>.perktest.json}).
     */
    public static final String TEST_PROFILE = "perktest";

    /** Mirror of the loaded world's {@code perksTest} flag (server side). */
    private static volatile boolean testWorld = false;

    /** What the server last told this client (client side). */
    private static volatile boolean clientOn = false;

    private PerksGate() {}

    /** Server side: are perks on in the loaded world? */
    public static boolean isOn() {
        return PerksHost.get().launched() || testWorld;
    }

    /** Server side: is the loaded world a perks test world (Test mode: perks on, off the record, its own profile)? */
    public static boolean isTestWorld() {
        return testWorld;
    }

    /** Are perks on for this player, on whichever side asks? Null reads off. */
    public static boolean isOn(Player player) {
        if (player == null) return false;
        if (player instanceof ServerPlayer) return isOn();
        return isOnClient();
    }

    /** Client side: did the server say perks are on in this world? */
    public static boolean isOnClient() {
        return PerksHost.get().launched() || clientOn;
    }

    /** Client side: the server's answer, from a {@code PerkStatePacket}. */
    public static void setClient(boolean on) {
        clientOn = on;
    }

    /** Client side: leaving the world. */
    public static void clearClient() {
        clientOn = false;
    }

    /** Called by {@code WorldLifecycleEvents} once it has made this new world a perks test world. */
    public static void markTestWorld(ServerLevel overworld) {
        PerksHost.get().markPerksTestWorld(overworld);
        testWorld = true;
        LOGGER.info("[DungeonTrain] New perks test world: Test mode (perks on, off the record).");
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onOverworldLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(Level.OVERWORLD)) return;
        // Never lowers it: WorldLifecycleEvents may have marked this new world first.
        if (PerksHost.get().isPerksTestWorld(overworld)) testWorld = true;
        if (testWorld) LOGGER.info("[DungeonTrain] Perks test world: Test mode (perks on, off the record).");
    }

    /** Unit tests only: set the server-side test world flag without a level. */
    public static void setTestWorldForTests(boolean on) {
        testWorld = on;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        testWorld = false;
    }
}
