package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.event.RespawnDimensionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * The main menu's tribute room button, on the server: the owner of the singleplayer world that button made
 * goes straight to their room when they join, alive, without ever standing on the train. They leave it as
 * after any death, into a new run.
 *
 * <p>Armed by {@code WorldLifecycleEvents} for a brand-new world only ({@link PendingMenuVisit}) and spent on
 * the owner's first login. The join handlers that would start a run for them (train placement, the intro,
 * the starting book) ask {@link #awaits} and stand aside.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeMenuVisit {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** This world was made by the button and its owner has not joined yet. */
    private static volatile boolean armed;
    /** The owner, from their login until the tick after it, when every login handler has run. */
    private static volatile UUID joining;

    private TributeMenuVisit() {}

    /** This new world was made for a visit from the main menu. */
    public static void arm() {
        armed = true;
        joining = null;
    }

    /** Whether {@code player}, joining now, is going to their room instead of starting a run on the train. */
    public static boolean awaits(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return (armed || player.getUUID().equals(joining))
            && server != null && server.isSingleplayer() && server.isSingleplayerOwner(player.getGameProfile());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !armed || !awaits(player)) return;
        armed = false;
        joining = player.getUUID();
    }

    /**
     * The tick after login, after {@link TributeVisitRestore}'s turn in it (LOWEST): a visit record waiting
     * from a crash has been put back by then, so the room that stands is the newest one.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerTick(ServerTickEvent.Post event) {
        UUID id = joining;
        if (id == null) return;
        joining = null;
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
        if (player == null) return;
        PlayerJoinEvents.cancelPlacement(id);
        boolean started = false;
        try {
            // Tribute rooms come with perks (PerksGate): none while they are off.
            started = games.brennan.dungeonperks.perks.PerksGate.isOn() && TributeRoomVisitService.beginFromMenu(player);
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] tribute room: the visit from the main menu failed for {}", player.getName().getString(), e);
        }
        if (started) return;
        LOGGER.warn("[DungeonTrain] tribute room: no visit from the main menu for {}; their run starts on the train",
            player.getName().getString());
        RespawnDimensionEvents.placeAfterTributeRoom(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        armed = false;
        joining = null;
    }
}
