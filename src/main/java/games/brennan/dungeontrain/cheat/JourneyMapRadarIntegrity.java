package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.CheatDetectionEvents;
import games.brennan.dungeontrain.compat.journeymap.JourneyMapRadarLock;
import games.brennan.dungeontrain.net.JourneyMapRadarStatePacket;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JourneyMap's entity radar (mobs, animals, villagers and players drawn on the map) is held
 * <b>off</b> in Dungeon Train worlds. Turning it on is allowed, but asked first and costs the world
 * its ranked status for good: Free Play through {@link WorldSettingsIntegrity}, like any other
 * setting that makes a run easier.
 *
 * <p>This class holds the state and never touches a JourneyMap class, so it loads on every install.
 * The parts that read and write JourneyMap's settings live in {@link JourneyMapRadarLock} and the
 * {@code mixin/journeymap} mixins, all of which run only when JourneyMap is installed.</p>
 *
 * <ol>
 *   <li><b>Held off.</b> Whenever JourneyMap loads its server settings, radar is set to None unless
 *       this world said yes ({@link #isRadarAllowed()}). JourneyMap keeps one settings file per
 *       install, not per world, so this runs again for every world loaded.</li>
 *   <li><b>Asked.</b> The Server Admin screen's Save is held on the client while DT asks. "Turn on"
 *       sends {@code JourneyMapRadarConsentPacket}, which only records a short-lived
 *       {@linkplain #grantConsent consent} for that player; nothing is marked yet.</li>
 *   <li><b>Marked.</b> The world is marked when JourneyMap's save handler actually receives settings
 *       that turn radar on from a player holding that consent ({@link #allowRadarSave}). Any other
 *       save that turns radar on is changed back to None before JourneyMap applies it.</li>
 * </ol>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class JourneyMapRadarIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String JOURNEYMAP_MODID = "journeymap";

    /** Shown in the Free Play cause line: "This world has %s set easier than normal." */
    public static final String SETTING_LABEL = "JourneyMap Entity Radar";

    /** How long a "Turn on" answer waits for the save it belongs to. */
    private static final long CONSENT_MILLIS = 60_000L;

    /** Mirror of the loaded world's flag. False until an overworld is loaded, and after it unloads. */
    private static volatile boolean radarAllowed = false;

    /** Player → when their "Turn on" answer stops counting. */
    private static final Map<UUID, Long> CONSENT = new ConcurrentHashMap<>();

    private JourneyMapRadarIntegrity() {}

    public static boolean isJourneyMapLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(JOURNEYMAP_MODID);
    }

    /** True once a player on this world said yes to the radar, so DT leaves it as set. */
    public static boolean isRadarAllowed() {
        return radarAllowed;
    }

    /**
     * The player answered "Turn on (Free Play)". Counts only for someone JourneyMap itself lets
     * change its server settings, and only for the next minute.
     */
    public static void grantConsent(ServerPlayer player) {
        if (!isJourneyMapLoaded() || !JourneyMapRadarLock.canServerAdmin(player)) {
            LOGGER.info("[DungeonTrain] Ignored a JourneyMap radar answer from {}: not a JourneyMap server admin.",
                player.getGameProfile().getName());
            return;
        }
        if (LiveServer.isEnforcing()) {
            // A Live server never turns it on: this player gets the Live warning. No consent is kept, so
            // the save that follows is changed back to None.
            player.server.execute(() -> CheatDetectionEvents.askLive(player, SETTING_LABEL));
            return;
        }
        CONSENT.put(player.getUUID(), System.currentTimeMillis() + CONSENT_MILLIS);
    }

    /**
     * JourneyMap is about to apply settings from {@code player} that turn the radar on. True lets them
     * through: either the world already said yes, or this player just did, in which case the world is
     * marked and goes to Free Play here, before JourneyMap reloads its settings.
     */
    public static boolean allowRadarSave(ServerPlayer player) {
        if (radarAllowed) return true;
        Long until = CONSENT.remove(player.getUUID());
        if (until == null || until < System.currentTimeMillis()) return false;
        recordRadarOn(player.server, player);
        return true;
    }

    private static void recordRadarOn(MinecraftServer server, ServerPlayer player) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        DungeonTrainWorldData.get(overworld).markJourneyMapRadarOn();
        radarAllowed = true;
        LOGGER.info("[DungeonTrain] {} turned JourneyMap's entity radar on — this world is now Free Play.",
            player.getGameProfile().getName());
        WorldSettingsIntegrity.markEasierModSetting(server, SETTING_LABEL);
        PacketDistributor.sendToAllPlayers(new JourneyMapRadarStatePacket(true));
    }

    /** Mirror the saved flag at overworld load, before JourneyMap's settings are checked. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onOverworldLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(Level.OVERWORLD)) return;
        radarAllowed = DungeonTrainWorldData.get(overworld).isJourneyMapRadarOn();
        if (radarAllowed) {
            LOGGER.info("[DungeonTrain] This world turned JourneyMap's entity radar on — left as set.");
        }
    }

    /**
     * Hold the radar off once the world is up. JourneyMap may have loaded its settings before the
     * overworld (and so before {@link #radarAllowed} was known); this catches that order.
     */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!isJourneyMapLoaded()) return;
        boolean active = JourneyMapRadarLock.enforce();
        LOGGER.info("[DungeonTrain] JourneyMap entity radar lock {}.",
            radarAllowed ? "off (this world said yes)" : active ? "active" : "NOT active (JourneyMap settings unreadable)");
    }

    /** Tell the client whether to ask before saving radar on. */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new JourneyMapRadarStatePacket(radarAllowed));
        }
    }

    /** A second world in the same game session must not inherit the first world's answer. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        radarAllowed = false;
        CONSENT.clear();
    }
}
