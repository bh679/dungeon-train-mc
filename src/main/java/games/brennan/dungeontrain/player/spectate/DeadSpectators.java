package games.brennan.dungeontrain.player.spectate;

import games.brennan.dungeontrain.player.leave.LeftBodies;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A player who died on a shared world while someone else was still alive: they come back as a
 * spectator beside the living players and stay one until nobody is left alive, when everyone
 * returns to the train together ({@code event/DeadSpectatorEvents}).
 *
 * <p>The saved flag ({@link ModDataAttachments#DEAD_SPECTATOR}) is the one fact every other system
 * asks: this spectator is dead, not cheating (no Free Play from the mode), and earns nothing.</p>
 */
public final class DeadSpectators {

    /** How far a dead spectator may fly from the nearest living player before being put back. */
    public static final double LEASH_BLOCKS = 128.0;

    /**
     * The same, when the one watched is the body of a player who left: close enough that the body's
     * carriage keeps its mobs ({@code train/ContentsDespawnController}), so what the party waits on
     * is still in danger and its time still passes.
     */
    public static final double BODY_LEASH_BLOCKS = 40.0;

    private static final String FALLEN_KEY = "chat.dungeontrain.spectate.fallen";

    private DeadSpectators() {}

    /** Is {@code player} a dead player watching the party? */
    public static boolean is(ServerPlayer player) {
        return player.hasData(ModDataAttachments.DEAD_SPECTATOR.get())
            && player.getData(ModDataAttachments.DEAD_SPECTATOR.get());
    }

    /** Pure: a returning dead player watches only while somebody else is alive to watch. */
    public static boolean shouldSpectate(int livingOthers) {
        return livingOthers > 0;
    }

    /** Pure: how far a spectator may be from the one they watch. */
    public static double leashFor(boolean watchingLeftBody) {
        return watchingLeftBody ? BODY_LEASH_BLOCKS : LEASH_BLOCKS;
    }

    /** Pure: has a spectator left the party, by dimension or by distance? */
    public static boolean strayed(boolean sameDimension, double distanceSq, double leashBlocks) {
        return !sameDimension || distanceSq > leashBlocks * leashBlocks;
    }

    /**
     * Pure: is the party down to dead players watching, with nobody alive online? Whatever they
     * watch then is a body someone left, and its time runs so that the wait ends
     * ({@code player/leave/BodyClock}).
     */
    public static boolean onlyTheDeadWait(int livingOnline, int deadWatching) {
        return livingOnline == 0 && deadWatching > 0;
    }

    /** Pure: the one spectator switch that is no cheat, a dead player's. */
    public static boolean exemptFromFreePlay(boolean deadSpectator, GameType mode) {
        return deadSpectator && mode == GameType.SPECTATOR;
    }

    /**
     * Pure: does an online player count as alive for the party? Not a dead body on the death screen,
     * not a spectator of any kind, and not someone on the tribute room visit that follows a death.
     */
    public static boolean countsAsLiving(boolean alive, boolean spectator, boolean deadSpectator, boolean visitingTributeRoom) {
        return alive && !spectator && !deadSpectator && !visitingTributeRoom;
    }

    public static boolean isLiving(ServerPlayer player) {
        return countsAsLiving(player.isAlive() && !player.isDeadOrDying(), player.isSpectator(), is(player),
            TributeRoomVisitSessions.isVisiting(player.getUUID()));
    }

    /**
     * Everyone {@code self} could watch: living players online, plus the standing bodies of players
     * who left (their owner is still in the run). A body that is not loaded is not counted: its
     * clock stands still, and nobody should wait on it.
     */
    public static List<Entity> watchable(MinecraftServer server, @Nullable ServerPlayer self) {
        List<Entity> out = new ArrayList<>();
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other != self && isLiving(other)) out.add(other);
        }
        UUID selfId = self == null ? null : self.getUUID();
        for (Map.Entry<UUID, LeftBodies.Entry> body : LeftBodies.get(server).snapshot().entrySet()) {
            if (body.getValue().state() != LeftBodies.State.STANDING) continue;
            if (body.getKey().equals(selfId) || server.getPlayerList().getPlayer(body.getKey()) != null) continue;
            for (ServerLevel level : server.getAllLevels()) {
                Entity entity = level.getEntity(body.getValue().bodyId());
                if (entity != null && entity.isAlive()) {
                    out.add(entity);
                    break;
                }
            }
        }
        return out;
    }

    /** The one of {@code candidates} nearest {@code player}, one in their own dimension first; null for none. */
    @Nullable
    public static Entity nearest(ServerPlayer player, List<Entity> candidates) {
        Entity best = null;
        boolean bestSame = false;
        double bestDist = Double.MAX_VALUE;
        for (Entity other : candidates) {
            boolean same = other.level() == player.level();
            double dist = same ? other.distanceToSqr(player) : Double.MAX_VALUE;
            if (best == null || (same && !bestSame) || (same == bestSame && dist < bestDist)) {
                best = other;
                bestSame = same;
                bestDist = dist;
            }
        }
        return best;
    }

    /** Make {@code player} a dead spectator watching {@code target}. The flag goes on first: the mode switch reads it. */
    public static void begin(ServerPlayer player, Entity target) {
        player.setData(ModDataAttachments.DEAD_SPECTATOR.get(), Boolean.TRUE);
        if (player.gameMode.getGameModeForPlayer() != GameType.SPECTATOR) player.setGameMode(GameType.SPECTATOR);
        watch(player, target);
        player.displayClientMessage(Component.translatable(FALLEN_KEY), true);
    }

    /**
     * Make {@code player} a dead spectator with nobody to watch: the whole party is dead and its host is
     * choosing what comes next ({@code player/restart/PartyRestart}). They wait where they died, which keeps
     * the train there.
     */
    public static void waitForParty(ServerPlayer player) {
        player.setData(ModDataAttachments.DEAD_SPECTATOR.get(), Boolean.TRUE);
        if (player.gameMode.getGameModeForPlayer() != GameType.SPECTATOR) player.setGameMode(GameType.SPECTATOR);
        if (player.isPassenger()) player.stopRiding();
        player.getLastDeathLocation().ifPresent(died -> {
            ServerLevel level = player.server.getLevel(died.dimension());
            if (level == null) return;
            double y = Math.max(level.getMinBuildHeight(), died.pos().getY());
            player.teleportTo(level, died.pos().getX() + 0.5, y, died.pos().getZ() + 0.5, player.getYRot(), player.getXRot());
        });
        player.resetFallDistance();
        player.setCamera(player);
    }

    /** Put a dead spectator back on {@code target}: beside them, camera on them. */
    public static void watch(ServerPlayer player, Entity target) {
        if (player.isPassenger()) player.stopRiding();
        player.teleportTo((ServerLevel) target.level(), target.getX(), target.getY(), target.getZ(), target.getYRot(), target.getXRot());
        player.resetFallDistance();
        player.setCamera(target);
    }

    /** The flag off and the player back in survival. Where they stand next is the caller's job. */
    public static void end(ServerPlayer player) {
        player.setCamera(player);
        player.removeData(ModDataAttachments.DEAD_SPECTATOR.get());
        if (player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) player.setGameMode(GameType.SURVIVAL);
    }
}
