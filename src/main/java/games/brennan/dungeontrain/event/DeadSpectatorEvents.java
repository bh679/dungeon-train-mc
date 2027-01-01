package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.SharedRun;
import games.brennan.dungeontrain.player.leave.LeftBodySpawner;
import games.brennan.dungeontrain.player.restart.PartyRestart;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies the {@link DeadSpectators} rule on a shared world: a player who dies while someone else is
 * alive comes back watching them; once nobody is alive, everyone returns to the train together.
 *
 * <p>{@link RespawnDimensionEvents} asks {@link #spectateOnReturn} at its two return points (the
 * respawn, and the way out of a tribute room visit) and calls {@link #returnParty} when the player
 * returning is the last one. Once a second, strayed spectators are put back and a party with nobody
 * left alive online (the last one logged out) is returned too. On a host's own world {@link PartyRestart}
 * asks the host first, and the return waits for that.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DeadSpectatorEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CHECK_EVERY_TICKS = 20;

    /**
     * Players who were dead (on the death screen, or on their tribute room visit) when the party
     * returned: they return alive too, whoever is alive by the time they arrive.
     */
    private static final Set<UUID> RETURNING = ConcurrentHashMap.newKeySet();

    private DeadSpectatorEvents() {}

    /** Does the dead-spectator rule apply on this server at all: a train world, shared, not hardcore? */
    static boolean applies(@Nullable MinecraftServer server) {
        return server != null && !server.isHardcore() && SharedRun.sharedNow(server)
            && DungeonTrainWorldData.get(server.overworld()).startsWithTrain();
    }

    /** Was {@code player} dead when the party last returned, so that they return alive as well? Asked once. */
    public static boolean takeReturning(ServerPlayer player) {
        return RETURNING.remove(player.getUUID());
    }

    /**
     * {@code player} is coming back from a death. True when they are now watching the party; false when
     * nobody is left to watch, and the caller puts them (and the party) on the train.
     */
    public static boolean spectateOnReturn(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        List<Entity> watchable = DeadSpectators.watchable(server, player);
        Entity target = DeadSpectators.nearest(player, watchable);
        if (!DeadSpectators.shouldSpectate(watchable.size()) || target == null) return false;
        DeadSpectators.begin(player, target);
        LOGGER.info("[DungeonTrain] {} died with {} other(s) alive: watching {}",
            player.getName().getString(), watchable.size(), target.getName().getString());
        return true;
    }

    /**
     * Nobody is alive: every dead spectator returns alive on the train in {@code target}, with a new
     * life, and anyone still on the death screen or in their tribute room is remembered to follow.
     * {@code except} is the player the caller has already placed.
     */
    public static void returnParty(MinecraftServer server, ServerLevel target, @Nullable ServerPlayer except) {
        int returned = 0;
        for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (player == except) continue;
            if (DeadSpectators.is(player)) {
                DeadSpectators.end(player);
                AchievementEvents.resetLifeState(player);
                player.setData(ModDataAttachments.LIFE_STARTED_AT.get(), System.currentTimeMillis());
                RespawnDimensionEvents.placeReturned(player, target);
                StartingBookEvents.strikeAfterTributeRoom(player);
                BoardingProgressEvents.stampLifeOrigin(player);
                returned++;
            } else if (!player.isAlive() || player.isDeadOrDying()
                    || TributeRoomVisitSessions.isVisiting(player.getUUID())) {
                RETURNING.add(player.getUUID());
            }
        }
        if (returned > 0) {
            LOGGER.info("[DungeonTrain] Nobody left alive: {} watching player(s) returned to the train in {}",
                returned, target.dimension().location());
        }
    }

    /**
     * A death on a shared world drops the player's respawn point. A bed on the train gives a Sable
     * respawn point that would pull the returning player onto it, away from where this rule puts them;
     * the bed's own message already says it set none. Lowest priority, so a cancelled death changes nothing.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.getRespawnPosition() == null || !applies(player.getServer())) return;
        player.setRespawnPosition(Level.OVERWORLD, null, 0.0F, false, false);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_EVERY_TICKS != 0) return;
        List<ServerPlayer> watching = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (DeadSpectators.is(player) && player.isAlive()) watching.add(player);
        }
        if (watching.isEmpty()) {
            PartyRestart.over(server);
            return;
        }

        List<Entity> watchable = DeadSpectators.watchable(server, null);
        if (watchable.isEmpty()) {
            // On a host's own world the host chooses first: a new train for everyone, or this one.
            if (PartyRestart.holds(server, watching)) return;
            returnParty(server, returnLevel(server, watching.get(0)), null);
            return;
        }
        PartyRestart.over(server);
        for (ServerPlayer player : watching) {
            if (player.gameMode.getGameModeForPlayer() != GameType.SPECTATOR) player.setGameMode(GameType.SPECTATOR);
            Entity target = DeadSpectators.nearest(player, watchable);
            if (target == null) continue;
            boolean same = target.level() == player.level();
            double leash = DeadSpectators.leashFor(LeftBodySpawner.isBody(target));
            if (DeadSpectators.strayed(same, same ? target.distanceToSqr(player) : 0.0, leash)) {
                DeadSpectators.watch(player, target);
            }
            // The first camera message can reach a client before it knows the player it names
            // (it has only just respawned) and is then dropped, so say it again while it holds.
            Entity camera = player.getCamera();
            if (camera != player && camera.isAlive()) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCameraPacket(camera));
            }
        }
    }

    /** The party waited for its host ({@link PartyRestart}) and goes back to this train. */
    public static void returnWaiting(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!DeadSpectators.is(player) || !player.isAlive()) continue;
            returnParty(server, returnLevel(server, player), null);
            return;
        }
    }

    /** Where a party with nobody alive returns: the train they were watching, else the world's starting one. */
    private static ServerLevel returnLevel(MinecraftServer server, ServerPlayer watcher) {
        ServerLevel here = watcher.serverLevel();
        if (TrainBootstrapEvents.trainKnownIn(here)) return here;
        ServerLevel start = server.getLevel(DungeonTrainWorldData.get(server.overworld()).startingDimension().levelKey());
        return start != null ? start : server.overworld();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RETURNING.clear();
    }
}
