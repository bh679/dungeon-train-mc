package games.brennan.dungeontrain.client;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import games.brennan.dungeontrain.util.DtLogging;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Writes one log line when the mob that just hit the player in melee is not where the player can
 * see it: missing on the client, at carriage plot coordinates, dead, invisible, or far away.
 *
 * <p>Nothing else here: no fix, no packet. Reports of "a mob hit me while invisible" (4SCT0H65) and
 * "it killed me after it died" (WGGXGFZ3) left nothing in the logs to tell which of these it was.
 * Melee only, because a ranged attacker is far away or dead by the time its shot lands.</p>
 */
public final class UnseenAttackerLog {

    private static final Logger LOGGER = LoggerFactory.getLogger(DtLogging.JITTER);

    /** A melee attacker drawn farther than this from the player counts as not where it hit from. */
    static final double MAX_MELEE_DISTANCE_SQR = 6.0 * 6.0;

    /** At most one line per mob in this many ticks. */
    static final long REPEAT_TICKS = 200;

    /** Remembered mobs before the map is emptied. */
    private static final int MAX_REMEMBERED = 64;

    /** Why the attacker counts as unseen, most telling first. */
    enum Reason { MISSING, PLOT, DEAD, INVISIBLE, FAR }

    private static final Map<Integer, Long> LAST_LOGGED = new HashMap<>();

    private UnseenAttackerLog() {}

    /** The reason to log, or {@code null} for a mob the player can see where it hit from. */
    @Nullable
    static Reason reason(boolean present, boolean inPlot, boolean dead, boolean invisible, double distanceSqr) {
        if (!present) return Reason.MISSING;
        if (inPlot) return Reason.PLOT;
        if (dead) return Reason.DEAD;
        if (invisible) return Reason.INVISIBLE;
        return distanceSqr > MAX_MELEE_DISTANCE_SQR ? Reason.FAR : null;
    }

    /** Whether a mob last logged at {@code lastTick} ({@code null} = never) may be logged at {@code now}. */
    static boolean due(@Nullable Long lastTick, long now) {
        return lastTick == null || now < lastTick || now - lastTick >= REPEAT_TICKS;
    }

    /** Called for every damage packet, on the client thread. */
    public static void onDamage(ClientLevel level, int victimId, int causeId, int directId) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || victimId != player.getId() || causeId < 0 || causeId != directId) return;
        Entity attacker = level.getEntity(causeId);
        if (attacker instanceof net.minecraft.world.entity.player.Player) return;

        SubLevelContainer container = SubLevelContainer.getContainer(level);
        boolean inPlot = attacker != null && container != null
            && container.inBounds(BlockPos.containing(attacker.position()));
        boolean dead = attacker instanceof LivingEntity living && living.isDeadOrDying();
        Reason reason = reason(attacker != null, inPlot, dead,
            attacker != null && attacker.isInvisible(),
            attacker == null ? 0.0 : attacker.distanceToSqr(player));
        if (reason == null) return;

        long now = level.getGameTime();
        if (!due(LAST_LOGGED.get(causeId), now)) return;
        if (LAST_LOGGED.size() >= MAX_REMEMBERED) LAST_LOGGED.clear();
        LAST_LOGGED.put(causeId, now);

        if (attacker == null) {
            LOGGER.info("[DungeonTrain] Hit by a mob this client does not have: id {} player=({})",
                causeId, shortPos(player));
            return;
        }
        LOGGER.info("[DungeonTrain] Hit by a mob not where it is drawn [{}]: {} id {} drawn=({}) plot={} "
                + "distance={} deathTime={} player=({})",
            reason, attacker.getType().toShortString(), causeId, shortPos(attacker),
            ((EntityStickExtension) attacker).sable$getPlotPosition(),
            Math.round(Math.sqrt(attacker.distanceToSqr(player))),
            attacker instanceof LivingEntity living ? living.deathTime : 0, shortPos(player));
    }

    private static String shortPos(Entity entity) {
        return String.format("%.1f, %.1f, %.1f", entity.getX(), entity.getY(), entity.getZ());
    }
}
