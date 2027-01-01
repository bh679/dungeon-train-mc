package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.NapWokePacket;
import games.brennan.dungeontrain.compat.photo.album.CarriedPhotos;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ProfileIntegrity;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

/**
 * The last of waking ({@link NapWake} already started the train at the nap and loaded the player):
 * carry the run's Free Play over, and once the join placement has put the player on the deck, turn
 * them to face -X when that is the way they were heading (the placement faces +X).
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class NapWakeEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Facing -X; the join placement lands the player facing +X (yaw -90). */
    private static final float FACING_NEGATIVE_X = 90.0F;

    /** Woken players to turn once placed. Server-thread only. */
    private static final Set<UUID> TURNING = new HashSet<>();

    private NapWakeEvents() {}

    /**
     * A nap whose file was changed outside the game: its run is Free Play for good, with that cause. First,
     * so the session mark put on at server start ({@link NapWake#takeTamperedWake}) can be lifted before the
     * login notices read it: the permanent mark covers the run from here, and the player is told once.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLoginTampered(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        NapWake.takeTamperedWake(player.getUUID()).ifPresent(markedHere -> {
            RunIntegrity.markCheated(player, ProfileIntegrity.cause());
            if (markedHere) ProfileIntegrity.clear(player.getUUID());
        });
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (NapWake.takeNotWoken(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.nap.not_woken"));
        }
        NapWake.takeWoken(player.getUUID()).ifPresent(nap -> {
            // The Free Play that came from the old world itself (keepInventory, portal tuning) isn't in
            // the player tag; carry it so a nap can never clean a run. For good, even when this session is
            // Free Play already: that may be for a reason that goes away again (custom content, a mod).
            if (nap.cheated() && !RunIntegrity.isPermanentlyCheated(player)) {
                Component cause = Component.translatable("gui.dungeontrain.nap.free_play_cause");
                // A guest's own Free Play stays theirs: it must not end the host's Ranked run.
                if (nap.guestOf() != null) RunIntegrity.markOwnAction(player, cause, false);
                else RunIntegrity.markCheated(player, cause);
            }
            if (nap.direction() < 0) TURNING.add(player.getUUID());
            // The ride photos the client kept from before the nap come back into its gallery.
            DungeonTrainNet.sendTo(player, new NapWokePacket(nap.photoKey()));
            // Carried photos get their pictures back first; a camera shot whose picture still didn't
            // come (a nap saved before photos were carried) would only show as "photo lost".
            int dropped = CarriedPhotos.dropLostRunFrames(player);
            if (dropped > 0) {
                LOGGER.info("[DungeonTrain] Nap {}: {} camera frame(s) left behind, their photo did not come",
                    nap.napId(), dropped);
            }
            LOGGER.info("[DungeonTrain] Nap {} woke {} at x={} carriage={}", nap.napId(),
                player.getName().getString(), Math.round(nap.x()), nap.carriage());
        });
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        // Left before finishing: the nap's gear is in this world now; once saved here it can't wake again.
        if (event.getEntity() instanceof ServerPlayer player) NapWake.finishLoading(player);
        TURNING.remove(event.getEntity().getUUID());
        NapWakeGrace.close(event.getEntity().getUUID());
    }

    /**
     * For a start the train bootstrap skipped (the train is already there, as in a world reopened
     * through crash recovery): a nap bound to this world is still used up or woken again. No-op when
     * the bootstrap already planned this start.
     */
    /** Fresh wake state for every start, even if the last server's exit skipped ServerStoppedEvent. */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        NapWake.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        NapWake.planFor(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TURNING.clear();
        NapWake.clear();
        NapWakeGrace.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        NapWakeGrace.tick(PlayerJoinEvents::isPlacementPending);
        MinecraftServer server = event.getServer();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (NapWake.isLoading(player) && player.tickCount >= 20
                    && !PlayerJoinEvents.isPlacementPending(player.getUUID())) {
                NapWake.finishLoading(player);
            }
        }
        if (TURNING.isEmpty()) return;
        Iterator<UUID> it = TURNING.iterator();
        while (it.hasNext()) {
            ServerPlayer player = server.getPlayerList().getPlayer(it.next());
            if (player == null) {
                it.remove();
                continue;
            }
            if (PlayerJoinEvents.isPlacementPending(player.getUUID()) || player.tickCount < 20) continue;
            it.remove();
            player.teleportTo(player.serverLevel(), player.getX(), player.getY(), player.getZ(),
                FACING_NEGATIVE_X, player.getXRot());
        }
    }
}
