package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.EchoIdentity;
import games.brennan.dungeontrain.train.CarriageSpan;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side, in-memory tracker for item exchanges between a player and
 * individual PlayerMobs. Backs the <em>Simon's Desperation</em> and
 * <em>Come On, Grab Your Friends</em> advancements.
 *
 * <p>Two halves are recorded per (player, mob) pair, in either order:</p>
 * <ul>
 *   <li><b>gave</b> — a PlayerMob picked up an item the player dropped
 *       ({@code creditGift}, surfaced via {@code PlayerMobSocialHooks.onPlayerGift}
 *       and forwarded by {@code compat.PlayerMobSocialBridge}).</li>
 *   <li><b>received</b> — a PlayerMob gifted the player an item
 *       ({@code tossGift}, surfaced via {@code PlayerMobSocialHooks.onMobGift}
 *       and forwarded by {@code compat.PlayerMobSocialBridge}).</li>
 * </ul>
 *
 * <p>Outcomes:</p>
 * <ul>
 *   <li>You give a mob an item and it has given you nothing back →
 *       <em>Simon's Desperation</em> (unrequited giving), but only when that mob is
 *       in the player's carriage (room) or the one next to it ({@link GiftRoomRange}).</li>
 *   <li>Both halves exist for the same pair (either order) →
 *       <em>Come On, Grab Your Friends</em> (mutual exchange).</li>
 * </ul>
 *
 * <p>State is transient (cleared on logout via {@link #forget} and on server
 * restart); granted advancements persist through the existing
 * {@code GlobalAchievementStore} sidecar, so the pairing state only needs to
 * live long enough to observe both halves within a session. All mutations run
 * on the server thread; {@code synchronized} is a cheap guard.</p>
 */
public final class PlayerMobSocialTracker {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** playerUuid → mob UUIDs the player has GIVEN an item to. */
    private static final Map<UUID, Set<UUID>> GAVE_TO = new HashMap<>();

    /** playerUuid → mob UUIDs that have GIVEN the player an item. */
    private static final Map<UUID, Set<UUID>> RECEIVED_FROM = new HashMap<>();

    private PlayerMobSocialTracker() {}

    /**
     * A PlayerMob gifted {@code player} an item. Unlocks <em>Come On, Grab
     * Your Friends</em> if the player has already given this same mob an item
     * (mutual exchange). A mob-initiated gift on its own grants nothing —
     * Simon's Desperation is specifically the <em>unrequited</em> case where
     * the player gives and gets nothing back.
     */
    public static synchronized void recordMobGift(ServerPlayer player, UUID mobUuid) {
        UUID playerUuid = player.getUUID();
        RECEIVED_FROM.computeIfAbsent(playerUuid, k -> new HashSet<>()).add(mobUuid);
        if (GAVE_TO.getOrDefault(playerUuid, Set.of()).contains(mobUuid)) {
            awardBefriend(player, mobUuid);
        }
    }

    /**
     * {@code player} gave a PlayerMob an item (it picked up the player's
     * drop). If the mob has already gifted the player, the exchange is mutual
     * → <em>Come On, Grab Your Friends</em>. Otherwise the gift is unanswered
     * → <em>Simon's Desperation</em>, if the mob is in the player's room or the
     * next one ({@link #takerWithinOneRoom}).
     */
    public static synchronized void recordPlayerGift(ServerPlayer player, UUID mobUuid) {
        UUID playerUuid = player.getUUID();
        GAVE_TO.computeIfAbsent(playerUuid, k -> new HashSet<>()).add(mobUuid);
        if (RECEIVED_FROM.getOrDefault(playerUuid, Set.of()).contains(mobUuid)) {
            awardBefriend(player, mobUuid);
        } else if (takerWithinOneRoom(player, mobUuid)) {
            ModAdvancementTriggers.GAVE_PLAYERMOB_UNREQUITED.get().trigger(player);
        }
    }

    /**
     * True when the PlayerMob {@code mobUuid} stands in the player's carriage or the one next to it,
     * flatbeds joining the carriage on each side,
     * both read from live positions (a mob's spawn tag goes stale once it walks between carriages).
     * Fails closed: an unloaded mob, either side off the train, or any error means no.
     */
    private static boolean takerWithinOneRoom(ServerPlayer player, UUID mobUuid) {
        try {
            ServerLevel level = player.serverLevel();
            Entity mob = level.getEntity(mobUuid);
            if (mob == null) return false;
            CarriageSpan playerRoom = TrainCarriageAppender.carriageSpanAt(level, player.position());
            CarriageSpan mobRoom = TrainCarriageAppender.carriageSpanAt(level, mob.position());
            boolean near = GiftRoomRange.withinOneRoom(playerRoom, mobRoom);
            LOGGER.debug("[DungeonTrain] Unrequited gift by {}: player room {}, mob room {} -> {}",
                player.getGameProfile().getName(), playerRoom, mobRoom, near ? "counts" : "too far");
            return near;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Unrequited gift room check failed; not granting", t);
            return false;
        }
    }

    /**
     * Grant the befriend advancements for a completed mutual exchange with
     * {@code mobUuid}: the generic <em>Come On, Grab Your Friends</em> plus the
     * per-run death-screen tally, and — when the mob is {@linkplain
     * EchoIdentity#isOwnEcho this player's own echo} — the echo-specific
     * <em>Old Friends, New Life</em>. Resolving the live entity is reliable
     * here: the exchange just happened, so the mob is loaded near the player.
     */
    private static void awardBefriend(ServerPlayer player, UUID mobUuid) {
        ModAdvancementTriggers.BEFRIENDED_PLAYERMOB.get().trigger(player);
        // NB: the death-screen "friends" tally is no longer driven by gift exchange —
        // it counts PlayerMobs that like the player above the threshold, recorded in
        // RunStatsEvents' proximity scan. This path only fires the advancements.
        Entity mob = player.serverLevel().getEntity(mobUuid);
        if (EchoIdentity.isOwnEcho(mob, player.getUUID())) {
            ModAdvancementTriggers.BEFRIENDED_ECHO.get().trigger(player);
        } else if (EchoIdentity.sourcePlayer(mob).isPresent()) {
            // Someone else's echo — the remote counterpart to "Old Friends, New Life".
            ModAdvancementTriggers.ECHO_FEAT.get().trigger(player, "remote_befriend");
        }
    }

    /** Drop a player's transient pairing state (called on logout). */
    public static synchronized void forget(UUID playerUuid) {
        GAVE_TO.remove(playerUuid);
        RECEIVED_FROM.remove(playerUuid);
    }
}
