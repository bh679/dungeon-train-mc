package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.event.RoofRunStreaks.Reading;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3d;
import org.joml.primitives.AABBdc;

import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Awards the "Roof Runner" advancement: travel the length of N carriage
 * groups along the train's exterior top in one continuous run, without ever
 * dropping inside an enclosed carriage.
 *
 * <h2>What counts as "on the roof"</h2>
 * The train is a string of Sable sub-levels, each a
 * {@code [back half-pad | groupSize enclosed carriages | front half-pad]}
 * group. The enclosed carriages have a glass roof; the half-pad couplings
 * between groups are open flatbeds sitting ~{@code height} blocks lower. So
 * a player running the train cannot stay at roof height across a coupling —
 * they drop to the pad deck and climb back up. "Without going below the
 * roof" therefore means <em>never entering an enclosed carriage interior</em>:
 * standing on a roof, on a coupling/pad deck, or airborne above the train all
 * count as on-top; only dropping <em>inside</em> an enclosed carriage (or off
 * the train entirely) ends the run.
 *
 * <h2>Detection</h2>
 * Each scan, for the group whose world AABB (loosely) contains the player, we
 * transform the player's feet into that ship's model space via
 * {@link games.brennan.dungeontrain.ship.ManagedShip#worldToShip} and compare
 * against the known sub-level layout (shipyard origin + {@code halfPadLen} +
 * dims). Model-Y is the train's up axis (trains only yaw), so the roof line is
 * a fixed model-space plane regardless of where the train is in the world.
 *
 * <h2>Progress</h2>
 * Per player we track how far along the train the current uninterrupted on-top
 * streak has reached in each direction (one coordinate across all groups) and
 * which roofs it was over; a roof counts once the streak has been on top both
 * behind its back end and past its front end. Stepping onto a roof and back
 * down the same end, or standing level with the roof beside the train, crosses
 * nothing. The streak is "continuous" only if it is touched on consecutive
 * scans ({@link #SCAN_PERIOD_TICKS} apart) in the same level — any gap (dropping
 * inside, falling off, changing dimension, disconnecting, dying, a new world) restarts
 * it. The bookkeeping lives in {@link RoofRunStreaks}. Transient per-player
 * state only; advancement completion is persisted by vanilla, so nothing here
 * touches {@link games.brennan.dungeontrain.player.PlayerRunState}.
 *
 * <p>Tracked per player (every boarded player can earn it independently),
 * mirroring the per-level scan cadence of {@link BoardingProgressEvents}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class RoofRunEvents {

    /** Per-level scan period, in ticks. Matches {@link BoardingProgressEvents}. */
    private static final int SCAN_PERIOD_TICKS = 10;

    /**
     * Slack (blocks) along the train's length on group footprints, to bridge coupling
     * seams. Also used for the cheap world-space pre-filter. Across the train the
     * footprint is the carriage width plus {@link #SIDE_SLACK} only.
     */
    private static final double HORIZONTAL_PADDING = 2.0;

    /**
     * Extra tolerance (blocks) on each X end of the enclosed section when
     * deciding whether a <em>roof-height</em> player counts as "over enclosed."
     * Catches players standing on stair blocks at the roof ends, which may sit
     * 1 block past the enclosedMinX/enclosedMaxX boundary.
     */
    private static final double ENCLOSED_END_PADDING = 1.0;

    /**
     * How far below a roof's top face (model-Y) the player's feet may be and
     * still count as "on the roof" — absorbs the block-top vs feet offset and
     * float noise. Comfortably smaller than the gap to an enclosed-interior
     * stance, so a player jumping <em>inside</em> a carriage never reads as
     * on-roof.
     */
    private static final double ROOF_EPS = 0.6;

    /**
     * How far past the carriage's side faces (model-Z) the player's centre may be and still count as
     * on top: a player's half-width, so someone on the very edge of the roof still counts but someone
     * standing on a block beside the train does not.
     */
    private static final double SIDE_SLACK = 0.3;

    /** How far below the floor (model-Y) still counts as "aboard" vs fallen off. */
    private static final double FLOOR_TOLERANCE = 1.0;

    /** World-Y headroom above a group's AABB top kept in the cheap pre-filter (covers jumps). */
    private static final double JUMP_HEADROOM = 3.0;

    /** Per-player in-progress roof runs. Presence ⇒ a streak is active. */
    private static final RoofRunStreaks STREAKS = new RoofRunStreaks(SCAN_PERIOD_TICKS);

    private RoofRunEvents() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (now % SCAN_PERIOD_TICKS != 0) return;

        // Drop streaks for players who have fully disconnected, so the map doesn't leak. Runs before
        // the empty-train return so it is not skipped while no train is loaded.
        STREAKS.retainOnly(level.getServer().getPlayerList().getPlayers().stream()
            .map(ServerPlayer::getUUID).collect(Collectors.toSet()));

        List<Trains.Carriage> carriages = Trains.allCarriages(level);
        if (carriages.isEmpty()) return;

        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            // A dead body, a spectator or a player still waiting to be put on the train is not running
            // anything: it ends any streak rather than being classified like a runner.
            if (!player.isAlive() || player.isSpectator() || PlayerJoinEvents.isPlacementPending(id)) {
                STREAKS.clear(id);
                continue;
            }
            OptionalInt groups = STREAKS.observe(id, level, classify(carriages, player), now);
            if (groups.isPresent()) {
                ModAdvancementTriggers.ROOF_RUN_GROUPS.get().trigger(player, groups.getAsInt());
            }
        }
    }

    // A run is one life in one place: any of these ends it. Board anew starts a new server in the same
    // JVM with the same player UUID, so without these a streak from the dying world would carry over.

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        STREAKS.clearAll();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STREAKS.clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        STREAKS.clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        STREAKS.clear(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) STREAKS.clear(player.getUUID());
    }

    /**
     * Classify the player's position against every loaded group, returning the highest-priority
     * reading: {@code BELOW_ROOF > ON_ROOF > ON_TOP_OTHER > OFF}. BELOW_ROOF wins outright so a
     * player inside any carriage ends the run, even when a neighbouring group (sitting at another
     * height while it settles) would read them as on top of it.
     */
    private static Reading classify(List<Trains.Carriage> carriages, ServerPlayer player) {
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        Reading best = Reading.OFF;

        for (Trains.Carriage c : carriages) {
            AABBdc bb = c.ship().worldAABB();
            // Cheap world-space pre-filter (the world AABB of a yawed ship is
            // conservatively large, so this only over-includes; the precise
            // test runs in model space below).
            if (px < bb.minX() - HORIZONTAL_PADDING || px > bb.maxX() + HORIZONTAL_PADDING) continue;
            if (pz < bb.minZ() - HORIZONTAL_PADDING || pz > bb.maxZ() + HORIZONTAL_PADDING) continue;
            if (py < bb.minY() - FLOOR_TOLERANCE || py > bb.maxY() + JUMP_HEADROOM) continue;

            Reading r = classifyAgainst(c, px, py, pz);
            if (r.kind().ordinal() > best.kind().ordinal()) best = r;
        }
        return best;
    }

    /** The player's reading against one group, in that group's model space. */
    private static Reading classifyAgainst(Trains.Carriage c, double px, double py, double pz) {
        TrainTransformProvider provider = c.provider();
        CarriageDims dims = provider.dims();
        int groupSize = Math.max(1, provider.getGroupSize());
        int length = dims.length();
        int height = dims.height();
        int width = dims.width();
        boolean wrapWithPads = groupSize > 1;
        int halfPadLen = wrapWithPads ? CarriagePlacer.halfPadLen(dims) : 0;

        BlockPos so = provider.getShipyardOrigin();
        double originX = so.getX();
        double originY = so.getY();
        double originZ = so.getZ();
        double subLevelLength = wrapWithPads ? (groupSize * (double) length + 2.0 * halfPadLen) : length;
        double enclosedMinX = originX + halfPadLen;
        double enclosedMaxX = enclosedMinX + groupSize * (double) length;
        double roofTopY = originY + height;

        // Precise model-space position (un-rotated shipyard frame).
        Vector3d local = new Vector3d(px, py, pz);
        c.ship().worldToShip(local);

        boolean withinX = local.x >= originX - HORIZONTAL_PADDING
            && local.x <= originX + subLevelLength + HORIZONTAL_PADDING;
        if (!withinX) return Reading.OFF;
        // Over the train's own width only: a player standing on world blocks beside the train is
        // never on top of it.
        boolean withinWidth = local.z >= originZ - SIDE_SLACK && local.z <= originZ + width + SIDE_SLACK;
        // Strict X range: used for the below-roof check so players approaching
        // from the coupling pad floor don't inadvertently get BELOW_ROOF.
        boolean overEnclosed = local.x >= enclosedMinX && local.x <= enclosedMaxX;
        boolean bodyHeight = local.y >= originY - FLOOR_TOLERANCE && local.y < roofTopY - ROOF_EPS;
        if (bodyHeight && overEnclosed && local.z >= originZ && local.z <= originZ + width) {
            return Reading.BELOW_ROOF;
        }
        if (!withinWidth) return Reading.OFF;

        // Position along the whole train: every group of a world shares one stride and the groups
        // are laid in +X by anchor pIdx, so this is continuous across couplings.
        double groupStartT = Math.floorDiv(provider.getPIdx(), groupSize) * subLevelLength;
        double t = groupStartT + (local.x - originX);

        if (local.y >= roofTopY - ROOF_EPS) {
            // At or above roof height: on the roof (over enclosed, edge stairs included) or
            // airborne over a pad/coupling.
            boolean overEnclosedOrEdge = local.x >= enclosedMinX - ENCLOSED_END_PADDING
                && local.x <= enclosedMaxX + ENCLOSED_END_PADDING;
            if (!overEnclosedOrEdge) return Reading.onTopOther(t, groupSize);
            double roofStartT = groupStartT + halfPadLen;
            double roofEndT = roofStartT + groupSize * (double) length;
            return Reading.onRoof(t, groupSize, provider.getPIdx(), roofStartT, roofEndT);
        }
        // Down at deck height outside the enclosed span: standing on an open pad deck.
        if (bodyHeight && !overEnclosed) return Reading.onTopOther(t, groupSize);
        return Reading.OFF;
    }
}
