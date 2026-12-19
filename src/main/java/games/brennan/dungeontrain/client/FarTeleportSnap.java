package games.brennan.dungeontrain.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.util.DtLogging;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Places a client mob at once when the server moves it a long way, instead of sliding it there.
 *
 * <p>1.21.1 smooths every teleport over three ticks. A pet that jumps hundreds of blocks to its
 * owner lands a third of the way along on the first step; if the client has no chunks there the mob
 * stops ticking, so it never takes the next step and stays there, unseen, while the real one keeps
 * following and fighting (bug report HR1DWB60). Newer Minecraft skips the smoothing past 64 blocks
 * ({@code ClientPacketListener#handleEntityPositionSync}); this is the same rule.</p>
 *
 * <p>Distances are measured in world space, so a target on a carriage (sent in Sable plot
 * coordinates) is converted first. Two cases are left alone: a mob already in plot space, which
 * Sable keeps there on purpose (#2454), and a target whose carriage the client does not have, which
 * {@link PlotLerpRecovery} handles.</p>
 */
public final class FarTeleportSnap {

    private static final Logger LOGGER = LoggerFactory.getLogger(DtLogging.JITTER);

    /** Newer Minecraft's own limit: 64 blocks, squared. */
    static final double MAX_SMOOTHED_DISTANCE_SQR = 4096.0;

    /** Where a position sits: the world, a carriage the client has, or one it does not. */
    enum Space { WORLD, CARRIAGE, MISSING_CARRIAGE }

    private FarTeleportSnap() {}

    /** Whether to place the mob at once. {@code worldDistanceSqr} is measured in world space. */
    static boolean shouldSnap(Space self, Space target, double worldDistanceSqr) {
        return self == Space.WORLD
            && target != Space.MISSING_CARRIAGE
            && worldDistanceSqr > MAX_SMOOTHED_DISTANCE_SQR;
    }

    /**
     * Runs before vanilla and Sable smooth toward {@code target}, as the server sent it. Clearing
     * the plot position makes Sable work it out again from where the mob now stands.
     */
    public static void beforeTeleport(Entity entity, Vec3 target) {
        if (!(entity instanceof LivingEntity) || entity.isControlledByLocalInstance()) return;
        if (!(entity.level() instanceof ClientLevel level)) return;
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;

        SubLevel carriage = Sable.HELPER.getContaining(level, target);
        Vec3 worldTarget = carriage == null ? target : carriage.logicalPose().transformPosition(target);
        Space targetSpace = spaceOf(container, target, carriage != null);
        // Only WORLD matters for the mob itself, so which carriage holds it is not looked up.
        Space selfSpace = spaceOf(container, entity.position(), true);
        double distanceSqr = entity.position().distanceToSqr(worldTarget);
        if (!shouldSnap(selfSpace, targetSpace, distanceSqr)) return;

        LOGGER.info("[DungeonTrain] Placed {} (id {}) at once after a {} block jump",
            entity.getType().toShortString(), entity.getId(), Math.round(Math.sqrt(distanceSqr)));
        ((EntityStickExtension) entity).sable$setPlotPosition(null);
        entity.setPos(worldTarget);
        entity.setOldPosAndRot();
    }

    private static Space spaceOf(SubLevelContainer container, Vec3 pos, boolean carriageLoaded) {
        if (!container.inBounds(BlockPos.containing(pos))) return Space.WORLD;
        return carriageLoaded ? Space.CARRIAGE : Space.MISSING_CARRIAGE;
    }
}
