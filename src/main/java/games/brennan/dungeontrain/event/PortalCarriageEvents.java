package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCarriageLayout;
import games.brennan.dungeontrain.portal.PortalCarriageRevival;
import games.brennan.dungeontrain.portal.PortalCarriageRole;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.portal.PortalClear;
import games.brennan.dungeontrain.portal.PortalCorridorKind;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.portal.PortalConnectionStats;
import games.brennan.dungeontrain.portal.PortalCorridorSize;
import games.brennan.dungeontrain.portal.PortalCrossingLight;
import games.brennan.dungeontrain.portal.PortalRoomCell;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeontrain.portal.PortalEditMirror;
import games.brennan.dungeontrain.portal.PortalExitBindings;
import games.brennan.dungeontrain.portal.PortalExitTransit;
import games.brennan.dungeontrain.portal.PortalFacing;
import games.brennan.dungeontrain.portal.PortalFrames;
import games.brennan.dungeontrain.portal.PortalGroupOrigin;
import games.brennan.dungeontrain.portal.PortalPrewarmHints;
import games.brennan.dungeontrain.portal.PortalCorridorEntities;
import games.brennan.dungeontrain.portal.PortalEntityTransit;
import games.brennan.dungeontrain.portal.PortalOccupants;
import games.brennan.dungeontrain.portal.PortalPairIndex;
import games.brennan.dungeontrain.portal.PortalWalkThrough;
import games.brennan.dungeontrain.portal.PortalPairResidency;
import games.brennan.dungeontrain.portal.PortalOrbPull;
import games.brennan.dungeontrain.portal.PortalPuppets;
import games.brennan.dungeontrain.portal.PortalRegistry;
import games.brennan.dungeontrain.portal.PortalRoomLayout;
import games.brennan.dungeontrain.portal.PortalRoomMemory;
import games.brennan.dungeontrain.portal.PortalRoomMobs;
import games.brennan.dungeontrain.portal.PortalRoomRescue;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.portal.PortalRoomTiler;
import games.brennan.dungeontrain.portal.PortalRoomTiling;
import games.brennan.dungeontrain.portal.PortalSever;
import games.brennan.dungeontrain.portal.PortalStampRecord;
import games.brennan.dungeontrain.portal.PortalStranding;
import games.brennan.dungeontrain.portal.PortalSwapDiagnostics;
import games.brennan.dungeontrain.portal.PortalSwapDrift;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.portal.PortalArrivalHold;
import games.brennan.dungeontrain.portal.PortalTrainFreeze;
import games.brennan.dungeontrain.portal.PortalTripTracker;
import games.brennan.dungeontrain.portal.PortalTwinDrift;
import games.brennan.dungeontrain.portal.PortalTwinLanes;
import games.brennan.dungeontrain.portal.PortalTwinRegion;
import games.brennan.dungeontrain.portal.PortalRoomOccupancy;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.net.PortalRoomDepthPacket;
import games.brennan.dungeontrain.net.PortalRoomBorderPacket;
import games.brennan.dungeontrain.net.PortalRoomFogPacket;
import games.brennan.dungeontrain.net.PortalCrossingPacket;
import games.brennan.dungeontrain.net.PortalRoomSkyPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PortalSwapPacket;
import games.brennan.dungeontrain.net.SpawnDeckHoldPacket;
import games.brennan.dungeontrain.net.PortalTrainAudioPacket;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.ShipAabbs;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.template.GateContext;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.TrainMotionFreeze;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.WorldFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3d;
import org.joml.primitives.AABBdc;
import org.slf4j.Logger;

import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Runs the hallway portal for corridors that ride the train.
 *
 * <p>Unlike {@link PortalTransitEvents}, which shifts a player by a constant {@code deltaY} between
 * two stationary copies, the carriage copy moves. So the rule here is a mapping between frames
 * (see {@link PortalFrames}): crossing the midpoint outbound drops the player off the moving train
 * into a static twin corridor, and crossing back re-reads the carriage's position <i>at that
 * moment</i>, so they rejoin the train wherever it has since travelled to.</p>
 *
 * <p><b>Per carriage, not per sub-level.</b> One Sable sub-level holds a whole group —
 * {@code [BACK pad | groupSize carriages | FRONT pad]} — so a ship's AABB spans several carriages
 * and its minimum corner is a pad, not a corridor. Each portal carriage's origin is derived from
 * the group's anchor index and {@link CarriagePlacer#halfPadLen}.</p>
 *
 * <p><b>Origins are read as exact doubles, never floored.</b> The carriage frame comes straight from
 * the live ship AABB. That matters twice over: flooring to a block would make the mapping lurch a
 * whole block as the train rolls, and reading the origin live means the train's known positional
 * jitter cancels — the corridor's blocks and its origin move together, so the player's position
 * within the corridor stays correct however much the group is drifting.</p>
 *
 * <p><b>The twin is stamped on approach, not at the crossing.</b> It goes in the empty basement a DT
 * overworld keeps <b>below its bedrock</b> — world no terrain reaches and no player can dig into —
 * in the carriage's <b>own chunk columns</b>, which is what makes it already loaded, sent to the
 * client and meshed by the time the swap happens ({@code ViewArea} sizes its render grid to the full
 * build height, so any Y in the same column qualifies). Doing it on approach also keeps a few
 * thousand block writes away from the instant the player crosses. See {@link PortalTwinLanes} for
 * the depth and the per-pair Y lanes, and {@link WorldFloor} for the basement itself.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PortalCarriageEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Logger PERF_LOGGER =
        org.slf4j.LoggerFactory.getLogger(games.brennan.dungeontrain.util.DtLogging.PERF);

    /**
     * All five axes relative: the render interpolation baseline survives the move, so the camera
     * does not smear across the jump, and so does the player's own momentum — an absolute axis
     * would zero both. The carriage's motion is not in that velocity at all; Sable keeps it
     * elsewhere on the entity, and it is shed separately after the teleport. See
     * {@code SableEntityCarry}.
     */
    private static final Set<RelativeMovement> RELATIVE_ALL = EnumSet.allOf(RelativeMovement.class);

    /**
     * Stamp the twin once a player is this close to the portal carriage — near enough to be about to
     * walk in. Deliberately tight: with a portal every few carriages, a generous range would keep
     * several twins alive at once and re-stamp each of them every time the train rolled on, which is
     * thousands of block writes a second for corridors nobody is walking into.
     *
     * <p><b>Tried at 32 (2026-09-07) and put back.</b> The reasoning was that a destination stamped
     * two seconds before a crossing had not had time to be built on the client; measured, the client
     * builds it fine in that time, and the wider range made every pair ACTIVE — fog, sky and
     * crossing ramps included — three carriages early, which showed up as the lighting fade running
     * backwards on the approach. The runway is reported on the swap line for the next time this is
     * suspected.</p>
     */
    private static final double APPROACH_RANGE = 12.0;

    /**
     * How near a player must be for an unrecorded group to be asked to prove it holds a corridor.
     *
     * <p>Measured from the group's minimum corner, so it has to clear the group's own length before
     * it reaches anybody standing at the far end of it — three carriages plus both pads. Generous on
     * top of that: the read wants the plot loaded, which happens as the player approaches rather than
     * on arrival, and confirming a tick early costs one lookup while confirming a tick late is a
     * portal that did nothing when it was walked into.</p>
     */
    private static final double CONFIRM_RANGE = 96.0;

    /**
     * Re-stamp the twin once the carriage has rolled this far from it. The twin has to stay inside
     * the chunks the client already has, or the swap would land the player in unloaded space — the
     * one thing this whole approach exists to avoid. 24 blocks keeps it within a chunk or two of the
     * carriage even at the smallest render distances.
     */
    private static final double TWIN_MAX_DRIFT = PortalTwinDrift.MIN_ALLOWANCE;

    /**
     * Pair key → the last anchor X its {@code ensureStructure} saw, and the sign of the last move it
     * made, which is the train's direction of travel: a re-stamp lays the twin ahead of it (see
     * {@link PortalTwinDrift}). The sign survives a stop, so a parked train keeps its last lead
     * rather than snapping the room back under the carriage.
     */
    private static final Map<Integer, Double> LAST_ANCHOR_X = new HashMap<>();
    private static final Map<Integer, Integer> TRAVEL_SIGN = new HashMap<>();

    /** Pair key → the drift allowance its last {@code ensureStructure} measured, for the status line. */
    private static final Map<Integer, Double> DRIFT_ALLOWANCE = new HashMap<>();

    /**
     * Pair key → why {@link #ensureStructure} last came back without a twin, for the refusal log. One
     * message for every cause used to say the room did not fit, which hid a room with no ground.
     */
    private static final Map<Integer, String> NO_TWIN_WHY = new HashMap<>();

    /**
     * Pair key → the game time its twin was last stamped, for the one number that says whether a
     * destination had time to be built before it was walked into.
     *
     * <p>Kept because it cannot be reconstructed afterwards: a swap that flashed and a swap that did
     * not look identical in a log, and the difference between them is how long the room had been
     * standing. Reported on the swap line itself rather than gated behind a debug flag, for the same
     * reason the swap is logged at all.</p>
     */
    private static final Map<Integer, Long> STAMPED_AT = new HashMap<>();

    /**
     * Keep the twin this far below the build ceiling. Shared with {@link PortalTwinSpace}, which folds
     * the same margin into the attic region's ceiling — one number, so the lane allocator cannot hand
     * out a lane this gate then refuses.
     */
    private static final int CEILING_MARGIN = PortalTwinSpace.CEILING_MARGIN;

    /**
     * ENTRY carriage index → world origin of that pair's structure. Carriage indices are global
     * along the track, so the entry index keys a pair on its own. In-memory only: the blocks are
     * re-stamped on the next approach anyway.
     */
    private static final Map<Integer, PortalStructure> STRUCTURES = new HashMap<>();

    /**
     * Pair key → the record of a structure that was erased because another pair needed its space
     * ({@link #clearOverlapping}). Kept only so the pair keeps its room when it next needs a twin —
     * a pair rolls its room once, and re-planning from wherever its carriage is by then could roll
     * a different one.
     */
    private static final Map<Integer, PortalStructure> EVICTED = new HashMap<>();

    /** Pair key → game time a blocked stamp was last logged, so a wait is one line per 10s. */
    private static final Map<Integer, Long> OVERLAP_WARNED_AT = new HashMap<>();

    /**
     * How far outside the corridor's own cross-section the room extends <b>sideways</b>, for the "is
     * anyone in this structure" test. The room is wider than a corridor, and a player standing in it
     * must still pin the structure against being re-stamped.
     *
     * <p>A floor, not the figure: {@link #structureBox} takes the larger of this and what the
     * pair's actual room needs, so an authored room bigger than the built-in one widens the box
     * rather than falling outside it.</p>
     *
     * <p>Z only. It used to pad the box's top as well, eight rows over a lane that is only one row
     * clear of the next — see {@link PortalRoomLayout#structureCeilingY} for what that did.</p>
     */
    private static final int POCKET_ROOM_SLACK = 8;

    /**
     * Ticks after a swap during which that player is left alone.
     *
     * <p>Belt to the hysteresis band's braces, and it covers a different cause: the band absorbs
     * positional disagreement, this absorbs the round trip. A teleport leaves the server ignoring
     * the client's movement until the acknowledgement arrives, so for a tick or two the position it
     * is judging is not one the client has agreed to yet.</p>
     */
    private static final int SWAP_COOLDOWN_TICKS = 20;

    /**
     * The cooldown a <b>facing</b> swap answers to instead — 0.2s rather than a full second.
     *
     * <p>The long one above is about an unacknowledged <i>position</i>, and
     * {@link PortalFacing} does not read one: its verdict is a function of yaw, which the client
     * owns and which a pending teleport cannot invalidate. Holding a facing swap for a whole second
     * would instead do harm — turn round a block from a door and you would walk into it while the
     * copy you are in still has the dummy, which is exactly the case the facing rule exists to
     * prevent.</p>
     *
     * <p>Not zero, though. Without any floor a player wiggling the mouse across the threshold gets a
     * teleport and a {@code PortalSwapPacket} every tick. Four ticks caps that at five a second while
     * staying far below the ~1s it takes to walk from the {@link PortalFacing#MIN_DEPTH} gate to a
     * door.</p>
     */
    private static final int FACING_SWAP_COOLDOWN_TICKS = 4;

    /** Player → game time at which they may swap again. */
    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();

    /** Player → game time their last swap was recorded at, for the shorter facing cooldown. */
    private static final Map<UUID, Long> LAST_SWAP = new HashMap<>();

    /**
     * Ticks between repeat warnings about one skipped group.
     *
     * <p>A group stays non-resident for a whole cull episode, so an ungated log would fire every
     * tick for every portal pair — the per-tick chatter {@code TrainCarriageAppender} collapses for
     * the same reason. 200 ≈ 10s: often enough to show an episode's shape in a test log, quiet
     * enough to read.</p>
     */
    private static final int SKIP_WARN_PERIOD_TICKS = 200;

    /** Group anchor pIdx → game time of the last skip warning logged for it. */
    private static final Map<Integer, Long> SKIP_WARNED_AT = new HashMap<>();

    /**
     * How far below a landing a supporting block may be and still count, in blocks.
     *
     * <p>A grounded player is placed on the destination's floor surface, so the support sits
     * exactly one block down and any depth would do. The margin is for the airborne case, where the
     * carried-across local Y can be most of a corridor's headroom above the floor. Deliberately
     * shallow: the question being asked is "is there a corridor here at all", and a stamped
     * corridor's floor is always within its own headroom, while the basement void has nothing for
     * hundreds of blocks.</p>
     */
    private static final int LANDING_SUPPORT_DEPTH = 4;

    /**
     * Pair keys somebody was near this tick, refilled from scratch each time.
     *
     * <p>Collected in the carriage loop, where the approach range is already being measured against
     * the carriage's live position, and read afterwards by {@link #tickRoomTiling} — which walks
     * structures rather than carriages and so has no way to work it out for itself. It is what lets
     * an endless room start building its copies while the player is still walking up to the corridor,
     * instead of filling in behind their back once they are inside.</p>
     */
    private static final Set<Integer> ACTIVE_PAIRS = new HashSet<>();

    /**
     * Pair keys whose corridors actually ran this tick, refilled from scratch each time.
     *
     * <p>A different question from {@link #ACTIVE_PAIRS}, which means "somebody is near". This one
     * means "this pair's group was reached and its swap plane exists", and the gap between the two is
     * the whole of {@link #tickStrandedPairs}: a player standing in a room is unquestionably near
     * their pair, and the pair can still be doing nothing at all because its carriage group has been
     * culled out from under them.</p>
     */
    private static final Set<Integer> LIVE_PAIRS = new HashSet<>();

    /**
     * How often somebody waiting on a revived carriage group is told so, in ticks — one second.
     *
     * <p>An action-bar line lingers on the client for a couple of seconds by itself, so this is about
     * keeping it up rather than about how fast it can be read.</p>
     */
    private static final int WAITING_MESSAGE_PERIOD_TICKS = 20;

    /**
     * How long a corridor may be waiting before the player is told anything, in ticks — two seconds.
     *
     * <p><b>Silence is the point here, not a nicety.</b> Since {@link PortalTrainFreeze} stops a train
     * whose room somebody is inside, a corridor that leads nowhere for a moment is a race that should
     * not happen and, when it does, resolves in a few ticks. Announcing it immediately turned that
     * into the player standing in a doorway reading a message about the train — which is worse than
     * the dead corridor it replaced, because it makes an invisible recovery into a visible wait.</p>
     *
     * <p>Past two seconds something is genuinely stuck, and saying so beats a portal that silently
     * does nothing.</p>
     */
    private static final int WAITING_MESSAGE_DELAY_TICKS = 40;

    /** Pair key → the game tick its corridors were first found inert. Cleared when they come back. */
    private static final Map<Integer, Long> WAITING_SINCE = new HashMap<>();

    /**
     * How long a room whose train is <b>gone</b> is left alone before its occupants are carried out,
     * in ticks — two seconds, the same instant the message used to appear.
     *
     * <p>Not immediate, because the state can be momentary and a teleport is a heavy way to answer a
     * hiccup: the freeze, the force-load ticket and the reload-from-holding all get their chance
     * inside this window, and a corridor that comes back clears the clock so nobody is moved at all.
     * Not longer, because past it the room is sealed and repeating forever, and every extra second is
     * a second the player spends looking for a way out that does not exist.</p>
     */
    private static final int RESCUE_DELAY_TICKS = 40;

    /**
     * The same, for a group being brought back from holding — five seconds.
     *
     * <p>Longer on purpose. This one is actively recovering and normally surfaces within a few ticks,
     * and walking out through the corridor is a better way to leave than being teleported, so the
     * teleport waits for the recovery to fail rather than racing it.</p>
     */
    private static final int RESCUE_DELAY_REVIVING_TICKS = 100;

    /** Said while the pair's carriage group is on its way back from holding. */
    private static final String WAITING_KEY_REVIVING = "chat.dungeontrain.portal.reviving";

    /** Said when it is neither resident nor in holding, so there is nothing to bring back. */
    private static final String WAITING_KEY_NO_TRAIN = "chat.dungeontrain.portal.no_train";

    /**
     * Player → the fog region they were last told about, so an unchanged one is not re-sent every
     * tick. Cleared for anyone who leaves a room, and pruned of players who leave the world.
     */
    private static final Map<UUID, PortalRoomFogPacket> LAST_FOG = new HashMap<>();

    /**
     * The World Border region each player was last sent, deduped on the same "only when it changes"
     * rule as {@link #LAST_FOG}.
     */
    private static final Map<UUID, PortalRoomBorderPacket> LAST_BORDER = new HashMap<>();

    /**
     * Player → the daylit-room box they were last told about, on the same "only when it changes"
     * rule as {@link #LAST_FOG}.
     */

    /**
     * Player → the debug-screen Y disguise they were last told about, on the same "only when it
     * changes" rule as {@link #LAST_FOG}. A player standing still in a room therefore sends nothing.
     */
    private static final Map<UUID, PortalRoomDepthPacket> LAST_DEPTH = new HashMap<>();

    /**
     * Player → the corridor hold they were last told about, on the same "only when it changes" rule
     * as {@link #LAST_FOG}. A player standing still in a corridor therefore sends nothing at all.
     */
    private static final Map<UUID, PortalCrossingPacket> LAST_CROSSING = new HashMap<>();

    /**
     * Player → the strongest corridor hold anything found for them <b>this tick</b>, rebuilt from
     * empty each time.
     *
     * <p>Accumulated rather than sent where it is measured, for the reason the puppets are: a pair's
     * base corridor and each of its exit copies are separate frames covering overlapping ground, and
     * a player near two of them would otherwise receive two messages, the second undoing the first.
     * The strongest wins, so a player who is deep in one corridor is never talked out of it by
     * another frame that merely contains them.</p>
     */
    private static final Map<UUID, Double> CROSSING_THIS_TICK = new HashMap<>();

    /**
     * Player → where a swap would put them <b>this tick</b>, rebuilt from empty each time, for the
     * reason {@link #CROSSING_THIS_TICK} is: a player standing inside a pair's base corridor and one
     * of its copies at once is inside two frames, and should be told about one destination rather
     * than about two in an order nothing defines. The first frame to claim them wins, which is the
     * same one {@link PortalExitTransit} would have swapped them through.
     *
     * <p>What has already been sent lives in {@link PortalPrewarmHints}, shared with the
     * free-standing portals so both systems dedupe on one rule.</p>
     */
    private static final Map<UUID, BlockPos> PREWARM_THIS_TICK = new HashMap<>();

    /**
     * Pair keys whose swap was wanted and refused this tick for a reason that does not clear on its
     * own — what {@link PortalWalkThrough} is fed. Rebuilt from empty every tick, like
     * {@link #CROSSING_THIS_TICK}: it describes this tick's refusals and nothing older.
     *
     * <p><b>Per pair, so a refusal at either corridor speaks for both.</b> Every reason that lands
     * here is about one role's own destination — the entry twin and the exit twin are different
     * places — so keyed per corridor this let a pair's entrance die while its exit went on taking
     * people in. The first refusal of a tick wins; a second one from the other end has nothing to
     * add, since the decision is only "was this pair refused at all".</p>
     */
    private static final Map<Integer, PortalSwapDiagnostics.Reason> REFUSED_THIS_TICK = new HashMap<>();

    /** Action-bar line for a corridor whose plate has been opened for walking through. */
    private static final String WALK_THROUGH_MESSAGE = "chat.dungeontrain.portal.walk_through";

    /**
     * Player → the engine-audio region they were last told about, on the same "only when it changes"
     * rule as {@link #LAST_FOG}.
     */
    private static final Map<UUID, PortalTrainAudioPacket> LAST_TRAIN_AUDIO = new HashMap<>();

    /**
     * How far past a corridor mouth the train's engine takes to fade to silence, in blocks.
     *
     * <p>Short on purpose. The corridor is a copy of a carriage and sounds like one; the room is
     * somewhere else, and the walk between them is a few paces. A longer fade would have the engine
     * trailing a player around a room that is meant to read as off the train entirely.</p>
     */
    private static final float TRAIN_AUDIO_FADE_BLOCKS = 3.0f;

    private PortalCarriageEvents() {}

    /**
     * True when {@code (x, y, z)} is anywhere a portal pair owns — either corridor, the room between
     * them, any copy of that room currently standing, and the clearance a
     * {@link games.brennan.dungeontrain.portal.PortalRoomMode#VOID} room swept around itself.
     *
     * <p>Read by {@code PortalRoomSpawnGuard} to keep the dark from filling a portal room with
     * skeletons. The structures live here because this is what stamps and moves them, so the query
     * lives here too rather than the spawn rule keeping its own idea of where they are.</p>
     *
     * <p><b>Why the clearance counts.</b> In an ordinary world the swept space is basement void with
     * no floor in it, and nothing spawns on nothing. A Compatible Terrain world has no basement: the
     * twin is cut into rock, and the sweep leaves a wide unlit cavern with a solid floor right beside
     * the room — the textbook spawning volume this guard exists for, and one the ordinary structure
     * box stops well short of.</p>
     *
     * <p>Padded here rather than in {@link #structureBox}, which must not grow: that box is also the
     * occupancy, carry and despawn-protection volume, so widening it by the clearance would have a
     * pair adopting mobs fifty blocks away and dragging them along on every re-stamp.</p>
     */
    public static boolean isInsidePortalStructure(CarriageDims dims, double x, double y, double z) {
        // A tribute room visit stands in its own band, off every pair; it is a portal structure to the
        // spawn guard, the rescue and the freeze all the same.
        if (games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions.contains(x, y, z)) return true;
        if (STRUCTURES.isEmpty()) return false;
        for (PortalStructure structure : STRUCTURES.values()) {
            AABB box = structureBox(dims, structure);
            // Horizontally only, matching the sweep — see PortalRoomLayout#VOID_CLEARANCE for why the
            // clearance has no vertical term.
            int pad = structure.fogPad();
            if (pad > 0) box = box.inflate(pad, 0.0, pad);
            if (box.contains(x, y, z)) return true;
        }
        return false;
    }

    /**
     * The pair whose structure — room body <b>and</b> corridors — contains {@code (x, y, z)}, or
     * {@code null} for anywhere else.
     *
     * <p>This is the time-on-train volume: a player anywhere inside a dimensional carriage is riding
     * the train, doorway included, so {@code BoardingProgressEvents} banks their time against this
     * and not against {@link #portalRoomBodyPairKey}, whose body-only answer is for the things a
     * corridor must not count towards — the distance trip, the "Train inside a train?" dwell, and
     * the library greeter. Unpadded like that query and unlike {@link #isInsidePortalStructure}:
     * the fog margin is spawning slack, not somewhere the train is ridden from.</p>
     */
    @Nullable
    public static Integer portalStructurePairKey(CarriageDims dims, double x, double y, double z) {
        if (STRUCTURES.isEmpty()) return null;
        for (Map.Entry<Integer, PortalStructure> entry : STRUCTURES.entrySet()) {
            if (structureBox(dims, entry.getValue()).contains(x, y, z)) return entry.getKey();
        }
        return null;
    }

    /** {@code pairKey}'s standing structure, or null when none stands. Server thread only. */
    @Nullable
    public static PortalStructure standingStructure(int pairKey) {
        return STRUCTURES.get(pairKey);
    }

    /** Origin of {@code pairKey}'s standing structure, whose X and Z are its carriage's; null when none stands. */
    @Nullable
    public static BlockPos portalStructureOrigin(int pairKey) {
        PortalStructure structure = STRUCTURES.get(pairKey);
        return structure == null ? null : structure.origin();
    }

    /**
     * The pair whose room <b>body</b> contains {@code (x, y, z)}, or {@code null} for anywhere else.
     *
     * <p>The room body is the structure minus its corridors: past the entry twin's far door, before
     * the exit twin's, and not inside any of the copies the endless modes scattered through the
     * tiling. Read by {@code BoardingProgressEvents} for the two things that must not count a
     * doorway as a room — the trip that credits the train's travel to somebody who has gone inside,
     * and the dwell behind "Train inside a train?".</p>
     *
     * <p><b>Why the corridor mask rather than an X range.</b> The pair's own exit can stand beside
     * another tile entirely and the copies stand anywhere, so the corridors are not one span either
     * side of the room. {@link PortalCarriageBuilder#allCorridorMask} is what <i>places</i> them, so
     * asking it cannot disagree about where they are — the same reason {@link #structureBox} reads
     * it instead of computing its own bounds.</p>
     *
     * <p><b>Unpadded, unlike {@link #isInsidePortalStructure}.</b> That query's {@code fogPad} is
     * spawning margin — deliberately generous, because a skeleton appearing just outside the room is
     * still the room's problem. Credit is not: the swept void beside a Compatible Terrain room is
     * not somewhere a player is riding the train from.</p>
     */
    @Nullable
    public static Integer portalRoomBodyPairKey(CarriageDims dims, double x, double y, double z) {
        if (STRUCTURES.isEmpty()) return null;
        for (Map.Entry<Integer, PortalStructure> entry : STRUCTURES.entrySet()) {
            PortalStructure structure = entry.getValue();
            if (!structureBox(dims, structure).contains(x, y, z)) continue;
            if (PortalCarriageBuilder.allCorridorMask(structure, dims)
                    .covers(Mth.floor(x), Mth.floor(y), Mth.floor(z))) {
                continue;
            }
            return entry.getKey();
        }
        return null;
    }

    /**
     * The pairs whose own room, not one of the copies an endless room lays around it, overlaps
     * {@code area}, each with that room's box. What a blast is matched against to find the middle
     * carriage it should also damage ({@code PortalEditMirror.onRoomExploded}).
     */
    public static Map<Integer, BoundingBox> baseRoomsTouching(CarriageDims dims, BoundingBox area) {
        if (STRUCTURES.isEmpty()) return Map.of();
        Map<Integer, BoundingBox> rooms = new HashMap<>();
        for (Map.Entry<Integer, PortalStructure> entry : STRUCTURES.entrySet()) {
            PortalStructure structure = entry.getValue();
            BlockPos min = structure.roomOrigin(dims,
                PortalCarriageBuilder.layoutFor(dims, structure.kind()));
            Vec3i size = structure.roomSize();
            BoundingBox room = new BoundingBox(min.getX(), min.getY(), min.getZ(),
                min.getX() + size.getX() - 1, min.getY() + size.getY() - 1, min.getZ() + size.getZ() - 1);
            if (room.intersects(area)) rooms.put(entry.getKey(), room);
        }
        return rooms;
    }

    /**
     * The single room copy {@code (x, y, z)} stands in, or {@code null} when it isn't in a room body
     * at all. See {@link PortalRoomCell} for why a caller wants the one copy rather than
     * {@link #structureBox}, which is the whole tiled rectangle.
     *
     * <p>Reads the same two sources as {@link #portalRoomBodyPairKey} — the structure box to find
     * the pair, {@link PortalCarriageBuilder#allCorridorMask} to find the corridors — so it cannot
     * disagree with it about where a room ends and a corridor begins.</p>
     */
    @Nullable
    public static PortalRoomCell portalRoomCell(CarriageDims dims, double x, double y, double z) {
        if (STRUCTURES.isEmpty()) return null;
        for (PortalStructure structure : STRUCTURES.values()) {
            if (!structureBox(dims, structure).contains(x, y, z)) continue;
            PortalCorridorMask mask = PortalCarriageBuilder.allCorridorMask(structure, dims);
            if (mask.covers(Mth.floor(x), Mth.floor(y), Mth.floor(z))) continue;

            PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
            PortalRoomTiling.Tile tile = structure.tileAt(dims, layout, x, z);
            BlockPos min = structure.tileOrigin(dims, layout, tile);
            Vec3i size = structure.roomSize();
            BoundingBox body = new BoundingBox(
                min.getX(), min.getY(), min.getZ(),
                min.getX() + size.getX() - 1, min.getY() + size.getY() - 1, min.getZ() + size.getZ() - 1);

            // Only the corridors standing INSIDE this copy matter; the rest of the structure's
            // corridors are somewhere the confinement box already rules out.
            List<BoundingBox> inside = new ArrayList<>();
            for (BoundingBox corridor : mask.boxes()) {
                if (corridor.intersects(body)) inside.add(corridor);
            }
            return new PortalRoomCell(body, inside);
        }
        return null;
    }

    /**
     * True if this player may not swap yet.
     *
     * <p>Which cooldown applies depends on what asked for the move — see
     * {@link #FACING_SWAP_COOLDOWN_TICKS}. A facing swap answers to the short anti-spam floor
     * measured from the last swap of any kind; the midpoint rule keeps the full
     * {@link #SWAP_COOLDOWN_TICKS} round-trip guard.</p>
     */
    private static boolean onCooldown(ServerPlayer player, long gameTime, boolean byFacing) {
        UUID id = player.getUUID();
        if (byFacing) {
            Long last = LAST_SWAP.get(id);
            return last != null && gameTime < last + FACING_SWAP_COOLDOWN_TICKS;
        }
        Long until = COOLDOWNS.get(id);
        if (until == null) return false;
        if (gameTime >= until) {
            COOLDOWNS.remove(id);
            return false;
        }
        return true;
    }

    /**
     * Note that a group was passed over because its pose could not be trusted.
     *
     * <p>Logged rather than swallowed because the skip is invisible from the outside: the pair
     * simply stops working for as long as the episode lasts, and without a line saying so a report
     * of "the portal did nothing" has no way to be told apart from one about a portal that was
     * never there. Throttled per anchor — see {@link #SKIP_WARN_PERIOD_TICKS}.</p>
     *
     * <p>Kept as its own throttle rather than folded into {@link PortalSwapDiagnostics} because the
     * subject is a group rather than a player, and a non-residency episode lasts far longer than a
     * player standing at a midpoint — hence the longer period. The reason text is shared so both
     * kinds of line read the same way in a log.</p>
     */
    private static void warnSkippedGroup(ServerLevel level, int anchorPIdx,
                                         PortalSwapDiagnostics.Reason reason) {
        long now = level.getGameTime();
        Long last = SKIP_WARNED_AT.get(anchorPIdx);
        if (last != null && now - last < SKIP_WARN_PERIOD_TICKS) return;
        // A stamp older than the period can never suppress anything again, and anchors march with
        // the train, so without this the map grows for the whole session.
        SKIP_WARNED_AT.values().removeIf(t -> now - t >= SKIP_WARN_PERIOD_TICKS);
        SKIP_WARNED_AT.put(anchorPIdx, now);
        LOGGER.warn("[DungeonTrain] Portal swap refused [{}] for group anchorPIdx={}: {}. "
            + "There is no swap plane for it this tick — running one off a stale pose would freeze "
            + "the plane in world space.", reason.name(), anchorPIdx, reason.explanation());
    }

    /**
     * Whether a landing has anything under it to stand on.
     *
     * <p>Reads the world only where it is already loaded and never forces a chunk — a
     * {@code getChunk(FULL, true)} on the server tick is the shape of the Sable worldgen deadlock
     * (see {@code WorldgenForceGuard}), and an unloaded destination is one this should be refusing
     * anyway.</p>
     *
     * <p>Support only, with no headroom or suffocation test on purpose. The failure being guarded
     * is falling out of the world; adding a "is the destination clear" clause would start refusing
     * legitimate swaps into corridors that happen to have a trapdoor or a carpet where the player
     * lands, and trade a rare drop for a common dead portal.</p>
     */
    private static boolean landingSupported(ServerLevel level, double x, double y, double z) {
        for (int dy = 1; dy <= LANDING_SUPPORT_DEPTH; dy++) {
            BlockPos pos = BlockPos.containing(x, y - dy, z);
            if (!level.isLoaded(pos)) return false;
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return true;
        }
        return false;
    }

    /**
     * Forget every structure when the server stops.
     *
     * <p>All three maps are static and would otherwise survive into the next world a single-player
     * client opens, where the same pair keys mean different places. That was survivable while a
     * structure was only a position — the next approach re-stamped it — but a stale record now also
     * claims room copies that were never built there, which {@code eraseTwin} would sweep at the
     * wrong coordinates.</p>
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STRUCTURES.clear();
        games.brennan.dungeontrain.portal.PortalRoomSaveHold.clear();
        STAMPED_AT.clear();
        LAST_ANCHOR_X.clear();
        TRAVEL_SIGN.clear();
        DRIFT_ALLOWANCE.clear();
        NO_TWIN_WHY.clear();
        EVICTED.clear();
        games.brennan.dungeontrain.portal.PortalTwinChunkHold.clear();
        OVERLAP_WARNED_AT.clear();
        // The ServerStopping captures are all queued by now. Nobody is left to feel the wait.
        PortalRoomMemory.flushSaves();
        PortalRoomMemory.clearSession();
        games.brennan.dungeontrain.portal.PortalTurnedCopies.clear();
        // Same for swept carriage mobs: the next start hands back the pets frozen in these files.
        games.brennan.dungeontrain.train.ContentsSnapshotStore.flushOnServerStopped();
        games.brennan.dungeontrain.portal.PortalCorridorResync.clear();
        // Each pairing holds its carriage's plot; a pair key names a different carriage next world.
        games.brennan.dungeontrain.portal.PortalPairIndex.clear();
        // The author each locked room settled on, and the catalogues behind them. Keyed by pair key
        // like everything else here, so the same stale-record hazard applies: the next world's pair 12
        // is a different room and must not inherit this one's library.
        games.brennan.dungeontrain.portal.PortalRoomAuthorLocks.clear();
        games.brennan.dungeontrain.portal.PortalRoomLibrarian.clear();
        games.brennan.dungeontrain.portal.PortalRoomGravestones.clear();
        games.brennan.dungeontrain.narrative.PortalLibraryGreeter.clear();
        games.brennan.dungeontrain.narrative.PortalBuilderGreeter.clear();
        ACTIVE_PAIRS.clear();
        PortalSwapDrift.clear();
        PortalTrainFreeze.clear();
        PortalArrivalHold.clear();
        LAST_FOG.clear();
        LAST_BORDER.clear();
        games.brennan.dungeontrain.portal.PlayerSkyRegions.clearAll();
        LAST_CROSSING.clear();
        CROSSING_THIS_TICK.clear();
        PortalPrewarmHints.clear();
        PREWARM_THIS_TICK.clear();
        LAST_TRAIN_AUDIO.clear();
        COOLDOWNS.clear();
        LAST_SWAP.clear();
        SKIP_WARNED_AT.clear();
        REFUSED_THIS_TICK.clear();
        PortalWalkThrough.clear();
        PortalConnectionStats.clear();
        PortalSwapDiagnostics.clear();
        // Where each player left a room goes with the rooms themselves — a pair key means a different
        // place in the next world opened, so a surviving binding would name a corridor that is not
        // there.
        PortalExitBindings.clear();
        // Same reason again for both of these: a pair key names a different carriage in the next
        // world, so a surviving group handle would be about somebody else's train. Any force-load
        // ticket still outstanding — only possible for a player who quit standing in a room — is
        // released by the bootstrap sweep in TrainAssembler before the train re-fills.
        LIVE_PAIRS.clear();
        WAITING_SINCE.clear();
        PortalPairResidency.clear();
        PortalCarriageRevival.clear();
        PortalRoomRescue.clear();
        // The confirmation throttle keys on a group anchor, which names a different group in the
        // next world opened — a surviving entry would delay one legacy group's proof by a second.
        PortalStampRecord.reset();
        // The trips into test carriages go too: their return positions name a place in the world
        // that is closing, and the structures they describe are not in the next one.
        games.brennan.dungeontrain.portal.PortalTestSession.clear();
        games.brennan.dungeontrain.train.CarriageTestSession.clear();
        games.brennan.dungeontrain.portal.PortalTestPending.clear();
        // The sampled chunks. Pair-keyed like everything else here, so the next world opened must
        // not inherit them.
        games.brennan.dungeontrain.portal.PortalChunkTerrain.clear();
        games.brennan.dungeontrain.portal.PortalChunkDimension.clear();
        // Chunk room frames: the templates and room lists are re-read from disk by the next world,
        // which may be another pack's or have had them edited.
        games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore.clearCache();
        games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMetaStore.clearCache();
        games.brennan.dungeontrain.portal.chunkframe.ChunkFramePlacer.clear();
        games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.clear();
        games.brennan.dungeontrain.portal.chunkframe.ChunkFrameVariants.clearCache();
    }

    /**
     * The structure a pair is currently standing, or null when it stands none.
     *
     * <p>Handed to {@code PortalChunkDimension.applyPendingDecoration} so a room is only rewritten
     * where one is actually standing, and at the coordinates it is standing at now. A test room is
     * not in {@link #STRUCTURES} — {@code PortalTestCommand} builds its structure itself — so its
     * one pair key falls back to the live session's own.</p>
     */
    /**
     * Every live pair's structure, read-only. Test rooms are not in it — see {@link #liveStructure}.
     * Server thread only, like everything else that reads {@link #STRUCTURES}.
     */
    public static java.util.Collection<PortalStructure> liveStructures() {
        return java.util.Collections.unmodifiableCollection(STRUCTURES.values());
    }

    /**
     * Everything {@code structure} wrote or swept: its footprint, and the clearance some rooms clear around
     * them. What has to go unseen for none of it to show — wider than {@link #structureBox}.
     */
    static BoundingBox sweptBox(ServerLevel level, CarriageDims dims, PortalStructure structure) {
        BoundingBox footprint = PortalCarriageBuilder.footprintOf(level, structure, dims);
        AABB box = structureBox(dims, structure);
        int pad = structure.fogPad();
        return new BoundingBox(
            Math.min(footprint.minX(), Mth.floor(box.minX)) - pad,
            Math.min(footprint.minY(), Mth.floor(box.minY)),
            Math.min(footprint.minZ(), Mth.floor(box.minZ)) - pad,
            Math.max(footprint.maxX(), Mth.ceil(box.maxX) - 1) + pad,
            Math.max(footprint.maxY(), Mth.ceil(box.maxY) - 1),
            Math.max(footprint.maxZ(), Mth.ceil(box.maxZ) - 1) + pad);
    }

    private static PortalStructure liveStructure(int pairKey) {
        PortalStructure live = STRUCTURES.get(pairKey);
        if (live != null) return live;
        if (pairKey != games.brennan.dungeontrain.portal.PortalTestSession.PAIR_KEY) return null;
        for (Map.Entry<UUID, games.brennan.dungeontrain.portal.PortalTestSession.Session> entry
                : games.brennan.dungeontrain.portal.PortalTestSession.entries()) {
            return entry.getValue().structure();
        }
        return null;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;

        // Rooms whose sampled chunk has since grown its structure and its features — the second
        // half of a chunk dimension's two-pass sample. Above the early returns below so an author
        // standing in a test room with the portal lottery off still watches it fill in. Free when
        // nothing is waiting, which is every tick but the handful after one is built.
        games.brennan.dungeontrain.portal.PortalChunkDimension.applyPendingDecoration(
            level, DungeonTrainWorldData.get(level).dims(), PortalCarriageEvents::liveStructure);

        List<ServerPlayer> players = level.players();

        // Name the graves of any graveyard copy still waiting on the list of recent deaths. Up here
        // for the same reason: a test room's signs are written like any other's.
        games.brennan.dungeontrain.portal.PortalRoomGravestones.tick(level, players, player ->
            portalStructurePairKey(DungeonTrainWorldData.get(level).dims(), player.getX(), player.getY(), player.getZ()));

        // Anyone put down in a twin in the last couple of seconds: is anything still moving them?
        // Free unless somebody has just swapped.
        PortalSwapDrift.tick(players, SableEntityCarry::carrierName);
        // Both of these stop the freeze rule being asked at all, so anything it stopped has to be
        // let go here — a train held frozen by a verdict nobody is restating would sit still with
        // nothing counting the ticks it spends doing it. Cheap: a no-op unless something is frozen.
        if (players.isEmpty() || PortalRegistry.get(level).carriageEvery()
                <= PortalCarriageSelection.CARRIAGE_EVERY_OFF) {
            TrainMotionFreeze.thawAll();
            // The rooms' force-load tickets have to go the same way, and for the same reason: nobody
            // is in a room, so nothing should be holding a carriage group loaded on their behalf.
            // Reached by the last player quitting while standing in one — the only way a ticket is
            // ever live with no player to release it — and the ticket is DT's own type now, so no
            // other subsystem's reconcile will sweep it. Free when nothing is held.
            PortalPairResidency.syncTo(level, Set.of());
            // No walk this tick means no pairing is live; the entries hold carriage plots.
            games.brennan.dungeontrain.portal.PortalPairIndex.clear();
            // Nothing below will restate a held player's room ticket, so hand them back to vanilla
            // loading before it lapses under them.
            games.brennan.dungeontrain.portal.PortalTwinChunkHold.releaseLevel(level);
            return;
        }

        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        // No tick-wide layout: two pairs on the same train can have drawn different corridor kinds
        // (PortalCarriageSelection.corridorKindFor), and the layout is what the midpoint, the far
        // door and the containment bounds all come from. It is resolved per pair, below.
        int groupSize = DungeonTrainConfig.getGroupSize();
        int padLen = CarriagePlacer.halfPadLen(dims);

        // Puppets are accumulated across every pair and sent once per player at the end of the tick.
        // Sending per pair would have a player near two of them receive two snapshots, each looking
        // like the whole picture, and the second would wipe the first.
        PortalPuppets.Session puppets = PortalPuppets.begin();
        ACTIVE_PAIRS.clear();
        LIVE_PAIRS.clear();
        // Rebuilt from empty every tick: it describes where players are now, and a leftover entry
        // would hold a lift on somebody who has walked out of the corridor it came from.
        CROSSING_THIS_TICK.clear();
        PREWARM_THIS_TICK.clear();
        REFUSED_THIS_TICK.clear();

        for (UUID trainId : Trains.byTrainId(level).keySet()) {
            for (Map.Entry<Integer, ManagedShip> group : Trains.knownGroups(trainId).entrySet()) {
                int anchorPIdx = group.getKey();
                ManagedShip ship = group.getValue();

                // Portal groups only, asked before the pose guards rather than per slot below —
                // not to save the work, which is a lookup, but because those guards WARN. "This
                // pair has no swap plane this tick" is only meaningful about a group that would
                // otherwise have had one, and most groups on a train are ordinary carriages that
                // never had a portal in them. Warning for those buries the signal the log exists to
                // carry. The verdict answers for the whole group from any index in it.
                //
                // Asked of the STAMP RECORD, never of the lottery: PortalCarriageSelection.rateFor
                // reads the level's live game modes, so re-deriving here let a mode switch hand this
                // walk a carriage that had been stamped as an ordinary one — and the swap plane
                // below covers a whole carriage interior, so walking down it teleported the player
                // into a pocket room. See PortalStampRecord.
                PortalStampRecord.Verdict verdict =
                    PortalStampRecord.groupVerdict(level, anchorPIdx, groupSize);
                if (verdict == PortalStampRecord.Verdict.ORDINARY) continue;

                // knownGroups is a grow-only registry, so a handle in it can outlive its sub-level.
                // A stale one still answers worldAABB() with its LAST pose (ManagedShip#isResident
                // says so explicitly), and the carriage frame below is derived straight from that
                // box — so reading a dead handle freezes the swap plane in world space while the
                // train rolls on. An ordinary carriage then carries a player through the frozen
                // plane and the swap fires on somebody who never walked into a portal, which is
                // exactly the "dropped into the under-bedrock void" report. Every other reader of
                // this registry already gates the same way; see TrainFluidBarrier and
                // TrainCarriageAppender.
                // Covers null and the [0,0,0,0,0,0] box Sable hands back for a sub-level that has
                // not ticked yet: arithmetic on that lands the frame near the world origin.
                AABBdc bb = ship.worldAABB();
                if (!ship.isResident()) {
                    // Said only when somebody is near enough to be affected. A culled group far
                    // behind the train is the ordinary case for most of a session, and warning
                    // about every one of them buried the refusals this log exists to show (nine
                    // hundred lines of this to three of anything else, in a census of dev logs).
                    // The stale pose is exactly right for the question: it is where the corridor
                    // WAS, which is where a player standing in it still is.
                    if (!ShipAabbs.isDegenerate(bb)
                        && anyPlayerWithin(players, bb.minX(), bb.minY(), bb.minZ(), CONFIRM_RANGE)) {
                        warnSkippedGroup(level, anchorPIdx,
                            PortalSwapDiagnostics.Reason.GROUP_NOT_RESIDENT);
                    }
                    continue;
                }
                if (ShipAabbs.isDegenerate(bb)) {
                    warnSkippedGroup(level, anchorPIdx, PortalSwapDiagnostics.Reason.DEGENERATE_AABB);
                    continue;
                }

                // A world saved before the stamp record existed carries none, so its standing
                // corridors have to prove themselves from their own blocks once — and a group the
                // lottery claims but that holds no corridor is refused here rather than teleporting
                // anybody. Needs the pose, which is why it waits until after the guards above.
                if (verdict == PortalStampRecord.Verdict.UNCONFIRMED) {
                    // Only for a group somebody is actually near. A carriage's voxels live in its
                    // Sable sub-level, and a group across the map has no plot chunks loaded to read
                    // — so asking there answers "no corridor" about every distant carriage on the
                    // train, once a second, in the log. Proximity is also when the answer starts to
                    // matter: nothing swaps for a player who is nowhere near it.
                    if (!anyPlayerWithin(players, bb.minX(), bb.minY(), bb.minZ(), CONFIRM_RANGE)) {
                        continue;
                    }
                    // The shell corner, not the box's: see PortalGroupOrigin — a block built onto
                    // the outside of the train grows the box and would slide every frame with it.
                    Vector3d shell = PortalGroupOrigin.of(ship, bb);
                    PortalStampRecord.Proof proof = PortalStampRecord.confirmGroup(
                        level, ship, dims, anchorPIdx, groupSize, shell.x, shell.y, shell.z);
                    // REFUTED is the disagreement worth reporting. UNREADABLE is "ask again in a
                    // moment" — the plot has not loaded — and saying so would be the same line at
                    // the same rate for a state that resolves itself.
                    if (proof == PortalStampRecord.Proof.REFUTED) {
                        warnSkippedGroup(level, anchorPIdx, PortalSwapDiagnostics.Reason.NOT_STAMPED);
                    }
                    if (proof != PortalStampRecord.Proof.CONFIRMED) continue;
                }

                Vector3d origin = PortalGroupOrigin.of(ship, bb);
                handleGroup(level, players, dims, anchorPIdx, ship,
                    origin.x, origin.y, origin.z, groupSize, padLen, puppets);
            }
        }

        // Pairs the walk above never reached, with somebody standing in their room. Before the
        // dispatch, so a pair revived or picked up here contributes its puppets to the same snapshot —
        // a second dispatch would look like the whole picture and wipe the first.
        tickStrandedPairs(level, players, dims, groupSize, padLen, puppets);

        // Every live corridor has republished its pairing by now; anything left from an earlier
        // tick belongs to a carriage the walk no longer reaches, and its entry pins that carriage's
        // plot. The index's readers only ever want live pairs.
        games.brennan.dungeontrain.portal.PortalPairIndex.sweep();

        puppets.dispatch(players);

        // Same reason as the puppets' single dispatch, and after it for tidiness rather than
        // necessity: every frame that could have something to say about a player has now spoken.
        dispatchCrossing(players);

        // …and the destinations, on the same "every frame has spoken" footing, and for the same
        // reason as the hold above: a player inside two overlapping frames is told one thing.
        dispatchPrewarm(players, level.getGameTime());

        // Once per pair rather than once per carriage, and outside the loop above so it also runs for
        // pairs nobody is near any more — those are exactly the ones that need draining.
        tickRoomTiling(level, dims, players);
    }

    /**
     * Run every portal corridor in one carriage group off that group's live pose.
     *
     * <p>Shared by the two ways a group is reached — the walk over live trains, and
     * {@link #tickStrandedPairs} picking up a pair the walk missed — so a corridor's origin is
     * derived in exactly one place. Two callers deriving it separately is how a swap plane ends up
     * sitting a few blocks off the corridor a player is actually walking down.</p>
     *
     * <p>The group's box arrives as three doubles rather than whole: its minimum corner is the only
     * part a corridor origin is made of, and both callers have already had to look at the box to
     * reject a degenerate one.</p>
     *
     * @param minX the group's world AABB minimum corner, already checked for degeneracy by the caller
     */
    private static void handleGroup(ServerLevel level, List<ServerPlayer> players, CarriageDims dims,
                                    int anchorPIdx, ManagedShip ship,
                                    double minX, double minY, double minZ,
                                    int groupSize, int padLen, PortalPuppets.Session puppets) {
        // The pair's corridors that actually ran this tick, in slot order. Collected rather than
        // acted on inside the loop because the give-up decision below is the PAIR's — see
        // decideWalkThrough — and it cannot be made until both ends have had their say.
        List<CorridorSite> ran = new ArrayList<>();

        for (int slot = 0; slot < groupSize; slot++) {
            int carriageIndex = anchorPIdx + slot;
            // The record again, not the lottery — see the walk above. The slot arithmetic that
            // separates the two corridors from the cart between them is pure and stays where it is.
            if (!PortalStampRecord.isStampedPortalCarriage(level, carriageIndex, groupSize)) continue;

            // A portal is one group, so both its corridors key on that group's anchor and the role
            // falls out of which end of the group this one is.
            PortalCarriageRole role = PortalCarriageRole.roleFor(carriageIndex, groupSize);
            int pairKey = PortalCarriageRole.entryIndexOf(carriageIndex, groupSize);
            // A standing pair keeps the kind it was planned with; one not yet planned draws it from
            // the same function planStructure will. Either way both of a pair's corridors answer
            // alike, because the key is the group's anchor — and the layout follows the kind, which
            // is why there is no tick-wide one.
            PortalCorridorKind kind = kindFor(level, pairKey);
            PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, kind);

            // The pair's structure is anchored on the ENTRY corridor's origin whichever corridor is
            // asking — the same number from both slots, which is what lets either of them place or
            // relocate it without the two disagreeing about where it goes.
            double anchorX = corridorOriginX(minX, padLen, PortalCarriageSelection.SLOT_ENTRY, dims,
                PortalCarriageRole.ENTRY, kind);

            double originX = corridorOriginX(minX, padLen, slot, dims, role, kind);
            if (handlePortalCarriage(level, players, layout, dims, carriageIndex, role, pairKey,
                    ship, originX, minY, minZ, anchorX, groupSize, puppets)) {
                ran.add(new CorridorSite(role, layout, kind, originX));
            }
        }

        if (ran.isEmpty()) {
            // Nobody was near either end. Drop the pair's walk-through episode, if it had one: the
            // next player to be refused here starts a fresh one and gets the line in the log.
            PortalWalkThrough.forget(anchorPIdx);
            return;
        }

        // Last: everything above has had its say about whether this tick's swap was refused, at
        // either end.
        decideWalkThrough(level, players, ship, dims, anchorPIdx, ran, minY, minZ,
            REFUSED_THIS_TICK.get(anchorPIdx));
    }

    /**
     * One portal corridor that ran this tick, as the pair-wide give-up decision needs it: which end
     * it is, the shape it was built with, and where it starts in world X.
     *
     * <p>{@code originY} and {@code originZ} are the group's own and shared by both corridors, so
     * they stay with the caller rather than being repeated per site.</p>
     */
    private record CorridorSite(PortalCarriageRole role, PortalCarriageLayout layout,
                                PortalCorridorKind kind, double originX) {}

    /**
     * Where one carriage's corridor starts, in world X.
     *
     * <p>Group layout: {@code [BACK pad | carriage 0 | carriage 1 | … ]}. Exact doubles, so the
     * mapping neither lurches on a block boundary nor fights the group's jitter.</p>
     *
     * <p>The corridor is longer than its slot and the EXIT one is pulled back into the cart
     * ({@link PortalCorridorSize}), by an amount that depends on the pair's
     * {@link PortalCorridorKind} — so its frame origin is NOT its slot's. This has to match where
     * {@code CarriagePlacer} actually stamped the blocks, or the swap plane would sit a few blocks off
     * the corridor the player is walking down.</p>
     */
    private static double corridorOriginX(double groupMinX, int padLen, int slot, CarriageDims dims,
                                          PortalCarriageRole role, PortalCorridorKind kind) {
        return PortalCorridorSize.corridorOriginX(groupMinX, padLen, slot, dims, role, kind);
    }

    /**
     * Give a pair whose group the walk never reached a way of working anyway, for as long as somebody
     * is inside its room.
     *
     * <p><b>What this is for.</b> Every swap — the base twin and every extra corridor an endless room
     * scatters through its tiles — runs off the walk over live carriage groups. A player eight rooms
     * out is nowhere near the train, so nothing holds the group in the simulation bubble; Sable culls
     * it, the walk skips it, and <i>every corridor in the room goes inert at once</i>. An endless room
     * repeats forever and is sealed, so there is nowhere else to walk: without this the only way out
     * is to die. {@link PortalPairResidency} stops it happening at all in the common case, and this is
     * what is left for the player who was already deep in the room when the group went.</p>
     *
     * <p>Three outcomes, and only the first does any work here. A group that is <b>resident but
     * missed</b> — a transient {@code findAll} dropout, or a registry entry the train grouping no
     * longer lists — is simply run, which is the same swap the walk would have done. A <b>culled</b>
     * one is asked back from holding and the player waits a moment in the corridor
     * ({@link PortalCarriageRevival} explains why nothing is teleported off a stale pose). One that is
     * neither is said out loud, because there is nothing else to be done about it.</p>
     */
    private static void tickStrandedPairs(ServerLevel level, List<ServerPlayer> players,
                                          CarriageDims dims,
                                          int groupSize, int padLen, PortalPuppets.Session puppets) {
        if (STRUCTURES.isEmpty()) return;

        // Snapshot: handlePortalCarriage can relocate a structure, which replaces the entry.
        List<Map.Entry<Integer, PortalStructure>> entries = new ArrayList<>(STRUCTURES.entrySet());

        // Every room whose corridors ran this tick. A player inside one of them is that pair's, not
        // stranded — even when a dead pair's room one lane below shares their X and its box reaches
        // them. See PortalStranding.
        List<AABB> liveBoxes = new ArrayList<>();
        for (Map.Entry<Integer, PortalStructure> entry : entries) {
            if (LIVE_PAIRS.contains(entry.getKey())) {
                liveBoxes.add(structureBox(dims, entry.getValue()));
            }
        }

        for (Map.Entry<Integer, PortalStructure> entry : entries) {
            int pairKey = entry.getKey();
            if (LIVE_PAIRS.contains(pairKey)) continue;
            // Only for somebody who is actually in there. A pair the train has simply rolled away
            // from is not stranding anybody, and reviving it would pin a sub-level for nothing.
            List<ServerPlayer> stranded = PortalStranding.strandedIn(players, Entity::position,
                structureBox(dims, entry.getValue()), liveBoxes);
            if (stranded.isEmpty()) {
                // Nobody left inside, so whatever this pair was waiting for, nobody is waiting on it.
                // Left running, the clock made the NEXT visit start already past the grace: a player
                // who stepped back in three seconds later was carried out on their first tick.
                WAITING_SINCE.remove(pairKey);
                continue;
            }

            ManagedShip ship = PortalPairResidency.groupFor(pairKey);
            PortalCarriageRevival.Status status =
                PortalCarriageRevival.ensureLive(level, pairKey, ship);

            if (status == PortalCarriageRevival.Status.LIVE) {
                AABBdc bb = ship.worldAABB();
                if (ShipAabbs.isDegenerate(bb)) {
                    warnSkippedGroup(level, pairKey, PortalSwapDiagnostics.Reason.DEGENERATE_AABB);
                    continue;
                }
                Vector3d origin = PortalGroupOrigin.of(ship, bb);
                handleGroup(level, players, dims, pairKey, ship,
                    origin.x, origin.y, origin.z, groupSize, padLen, puppets);
                continue;
            }

            boolean reviving = status == PortalCarriageRevival.Status.REVIVING;
            PortalStructure structure = entry.getValue();

            // Past the grace, this room is not getting its train back on its own, and the player is
            // in a sealed room that repeats forever. Carry them out rather than keep describing it.
            //
            // The grace is what makes this safe rather than trigger-happy: the freeze, the force-load
            // ticket and the reload-from-holding all get their chance first, and a corridor that comes
            // back — which is nearly always — clears WAITING_SINCE and this never runs. REVIVING waits
            // longer than GONE because it is actively recovering, and walking out through a corridor
            // beats being teleported.
            long inertFor = inertTicks(level, pairKey);
            long grace = reviving ? RESCUE_DELAY_REVIVING_TICKS : RESCUE_DELAY_TICKS;
            if (inertFor >= grace && rescueOccupants(level, stranded, structure, pairKey)) {
                continue;
            }

            tellWaiting(level, stranded, pairKey,
                reviving
                    ? PortalSwapDiagnostics.Reason.GROUP_REVIVING
                    : PortalSwapDiagnostics.Reason.PAIR_NOT_WALKED,
                reviving ? WAITING_KEY_REVIVING : WAITING_KEY_NO_TRAIN);
        }
    }

    /**
     * How long this pair's corridors have led nowhere, in ticks, starting the clock if this is the
     * first tick of it.
     *
     * <p>One clock shared by the rescue and the message, so "long enough to say something" and "long
     * enough to carry somebody out" are measured from the same instant — and so a pair that recovers
     * resets both at once, in {@code handlePortalCarriage}.</p>
     */
    private static long inertTicks(ServerLevel level, int pairKey) {
        long now = level.getGameTime();
        return now - WAITING_SINCE.computeIfAbsent(pairKey, key -> now);
    }

    /**
     * Put everybody stranded in this room back on the train.
     *
     * <p>{@code occupants} is gathered by the caller, before any of them is moved, and is already a
     * copy rather than the level's live list — a teleport is exactly the kind of thing that has no
     * business happening while something is walking it. It is also already only the players this pair
     * is stranding: one inside a live pair's room is left alone (see {@link PortalStranding}).</p>
     *
     * @return true if anybody was moved — false when there is no settled carriage anywhere to land
     *         on, which is the one case where saying so is still all that can be done
     */
    private static boolean rescueOccupants(ServerLevel level, List<ServerPlayer> occupants,
                                           PortalStructure structure, int pairKey) {
        if (occupants.isEmpty()) return false;

        for (ServerPlayer player : occupants) {
            // The deck lookup does not depend on the player, so this fails for all of them or none —
            // the first refusal ends the pass with nobody half-moved.
            if (!PortalRoomRescue.returnToTrain(level, player, structure, pairKey)) return false;
            // Landing on a deck must not be read as walking into a corridor on the tick they arrive.
            COOLDOWNS.put(player.getUUID(), level.getGameTime() + SWAP_COOLDOWN_TICKS);
            // The trip they were on ends here rather than at a way out, so it is not a trip any more:
            // a remembered entry point would be measured against whichever corridor they use next.
            PortalTripTracker.forget(player.getUUID());
        }

        // Same reasoning as the recovery path in handlePortalCarriage: whatever this pair was waiting
        // for, the waiting is over. Left behind, the clock would have a later stranding skip the whole
        // grace and teleport on its first tick, and the wake budget would still be spent.
        WAITING_SINCE.remove(pairKey);
        PortalRoomRescue.forget(pairKey);
        return true;
    }

    /**
     * Tell whoever is in the room that its corridors are waiting on the train rather than broken.
     *
     * <p>On the action bar, because the alternative is a portal that silently does nothing — the exact
     * experience this whole pass exists to remove. Every {@link #WAITING_MESSAGE_PERIOD_TICKS} rather
     * than every tick: an action-bar line persists on the client for a couple of seconds on its own,
     * so re-sending it twenty times a second is a packet per player per tick for no visible
     * difference.</p>
     */
    private static void tellWaiting(ServerLevel level, List<ServerPlayer> occupants, int pairKey,
                                    PortalSwapDiagnostics.Reason reason, String messageKey) {
        if (PortalSwapDiagnostics.due(level, reason, pairKey)) {
            PortalSwapDiagnostics.refused(reason, "pair " + pairKey,
                "somebody is in this pair's room and no walk reached its carriage group");
        }

        // Nothing said for the first couple of seconds — see WAITING_MESSAGE_DELAY_TICKS. The log
        // above still carries it from the first tick, so a recovery that never surfaces to the player
        // is still diagnosable afterwards.
        //
        // Reached only while the rescue has not fired: either it is still inside its grace, or there
        // is no settled carriage anywhere to land on. The second is the one case left where telling
        // somebody their corridors lead nowhere is the whole of what can be done.
        if (inertTicks(level, pairKey) < WAITING_MESSAGE_DELAY_TICKS) return;

        long now = level.getGameTime();
        if (now % WAITING_MESSAGE_PERIOD_TICKS != 0) return;
        for (ServerPlayer player : occupants) {
            player.displayClientMessage(
                Component.translatable(messageKey).withStyle(ChatFormatting.GRAY), true);
        }
    }

    /**
     * Keep each structure's room copies up to date: one stamp or one erase per pair per tick.
     *
     * <p>Runs over {@link #STRUCTURES} rather than over portal carriages because a pair is one
     * structure however many of its carriages are in range, and because a structure whose carriages
     * have all rolled out of range still has copies to shed. A structure that is not drained cannot
     * be re-stamped ({@link PortalRoomTiler#drainedEnoughToRestamp}), so leaving one full would strand
     * its twin at a position the train has left.</p>
     */
    private static void tickRoomTiling(ServerLevel level, CarriageDims dims,
                                       List<ServerPlayer> players) {
        // A `portal test` twin has no carriage behind it: PortalTestTicker sends its occupant the
        // room's fog, sky and audio every tick, and this pass — seeing no structure of its own —
        // cleared them every tick, so the client saw a room for one tick in two and never engaged.
        // The tester's ambience is the ticker's to send and to clear.
        players = withoutSelfLitPlayers(players);
        if (STRUCTURES.isEmpty()) {
            clearFogFor(players, Set.of());
            clearBorderFor(players, Set.of());
            clearSkyFor(players, Set.of());
            clearTrainAudioFor(players, Set.of());
            clearDepthFor(players, Set.of());
            PortalPairResidency.syncTo(level, Set.of());
            // Still called with nothing occupied: this is what un-freezes a train whose last
            // structure has just gone, and the tick that advances a frozen train's counter.
            PortalTrainFreeze.tick(level, players, dims, Set.of(), PortalCarriageEvents::isInRoom);
            games.brennan.dungeontrain.portal.PortalTwinChunkHold.tick(
                level, dims, players, withCarriageTestRadii(level, players, Map.of()), List.of(), List.of());
            return;
        }

        // Snapshot: the tiler replaces entries as it works, and every candidate copy is tested
        // against the others so no two pairs stamp into each other.
        List<Map.Entry<Integer, PortalStructure>> pairs = new ArrayList<>(STRUCTURES.entrySet());
        // What the debug screen's Y disguise is measured against — the world's own train height, so a
        // world that was built at a different one disguises to its own surface rather than to a
        // config value that has since changed. Read once: it is the same answer for every pair.
        int groundY = DungeonTrainWorldData.get(level).getTrainY();
        Set<UUID> fogged = new HashSet<>();
        Set<UUID> bordered = new HashSet<>();
        Set<UUID> skied = new HashSet<>();
        Set<UUID> inStructure = new HashSet<>();
        Set<UUID> depthed = new HashSet<>();
        Map<UUID, BlockPos> roofs = roofsUnder(players, dims, STRUCTURES.values());
        Set<Integer> occupiedPairs = new HashSet<>();
        // What PortalTwinChunkHold needs: how far each occupant's room reaches, and which rooms have
        // somebody in them (as they stand after this tick's tiling).
        Map<UUID, Integer> roomRadii = new HashMap<>();
        List<PortalStructure> occupiedStructures = new ArrayList<>();

        for (Map.Entry<Integer, PortalStructure> pair : pairs) {
            PortalStructure structure = pair.getValue();
            PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
            List<PortalStructure> others = new ArrayList<>(pairs.size());
            for (Map.Entry<Integer, PortalStructure> other : pairs) {
                if (!other.getKey().equals(pair.getKey())) others.add(other.getValue());
            }

            // Copies start going up as soon as a player is near enough for the structure to have been
            // stamped at all, not once they walk in — so the room around them is already there when
            // they arrive rather than filling in behind their back. But only one ring of them until
            // somebody is actually inside: riding past a portal carriage is far more common than
            // going through it, and the full window is a hundred copies of a room nobody looked at.
            // Nobody near at all is the signal to drain.
            //
            // Every occupant is passed down, not just the first: the tilers centre a window on each
            // of them. Handing over one player's tile is what left everybody else on a one-room
            // island with the floor erased around them the moment the first walked the other way.
            Set<PortalRoomTiling.Tile> standingIn = occupiedTiles(players, dims, layout, structure);
            // Somebody is in this room, so its carriage group must not be culled out from under
            // them — that is what turns every corridor in the room, copies included, into a dead
            // end with nowhere else to walk. Read here because the occupancy has just been measured
            // against the same box anyPlayerInStructure uses.
            if (!standingIn.isEmpty()) {
                occupiedPairs.add(pair.getKey());
                recordRoomRadii(level, dims, structure, players, roomRadii);
            }
            // A copy somebody stands in is one they can mine or loot, so it is captured before the
            // tiler erases it and laid back as they left it (PortalRoomMemory). Real occupants only —
            // not the approach ring below, which nobody has set foot in.
            if (!games.brennan.dungeontrain.portal.PortalTestSession.isTestStamp(pair.getKey())) {
                for (PortalRoomTiling.Tile tile : standingIn) {
                    PortalRoomMemory.markTileTouched(pair.getKey(), tile);
                }
            }
            int radius = PortalRoomTiling.MAX_RADIUS;
            if (standingIn.isEmpty() && ACTIVE_PAIRS.contains(pair.getKey())) {
                standingIn = Set.of(PortalRoomTiling.Tile.BASE);
                radius = PortalRoomTiling.APPROACH_RADIUS;
            }

            PortalStructure next =
                PortalRoomTiler.tick(level, dims, structure, standingIn, radius, others, pair.getKey());
            if (next != structure) {
                STRUCTURES.put(pair.getKey(), next);
                games.brennan.dungeontrain.portal.PortalRoomSaveHold.hold(pair.getKey(), structureBox(dims, next));
            }
            if (occupiedPairs.contains(pair.getKey())) occupiedStructures.add(next);

            sendFogFor(players, dims, layout, next, roofs, fogged);
            sendBorderFor(players, dims, layout, next, roofs, bordered);
            sendSkyFor(players, dims, layout, next, roofs, skied);
            sendTrainAudioFor(players, dims, next, inStructure);
            sendDepthFor(players, dims, next, groundY, roofs, depthed);
        }

        clearFogFor(players, fogged);
        clearBorderFor(players, bordered);
        clearSkyFor(players, skied);
        clearTrainAudioFor(players, inStructure);
        clearDepthFor(players, depthed);
        // Take and release in one pass, so a ticket's lifetime is exactly a room's occupancy.
        PortalPairResidency.syncTo(level, occupiedPairs);
        // And stop the trains whose rooms those are, when nobody is left outside to see it. The
        // ticket above keeps the group loaded; this is what stops it going anywhere.
        PortalTrainFreeze.tick(level, players, dims, occupiedPairs, PortalCarriageEvents::isInRoom);
        // Players in twin space stop loading the overworld above them; the room's own chunks are held
        // instead. After the tiling, so the copies it holds are the ones now standing.
        games.brennan.dungeontrain.portal.PortalTwinChunkHold.tick(
            level, dims, players, withCarriageTestRadii(level, players, roomRadii),
            STRUCTURES.values(), occupiedStructures);
        // Stock any library room still waiting on its author. Costs one map check on a world where
        // every library has been filled, which is every world after the first few seconds: a room
        // leaves the pending set the moment its shelves are dealt.
        games.brennan.dungeontrain.portal.PortalRoomLibrarian.tick(level, players,
            player -> portalStructurePairKey(dims, player.getX(), player.getY(), player.getZ()));
    }

    /**
     * Is this player inside any portal structure — the exclusion {@link PortalTrainFreeze} needs.
     *
     * <p>A method reference rather than the public {@link #isInsidePortalStructure} directly, because
     * that one takes loose coordinates and the freeze rule asks about players; keeping the adapter
     * here also keeps {@link #STRUCTURES} private.</p>
     */
    private static boolean isInRoom(CarriageDims dims, ServerPlayer player) {
        if (isInsidePortalStructure(dims, player.getX(), player.getY(), player.getZ())) return true;
        // Over a room's roof or under its floor is still in it, for the freeze as for the drain —
        // see PortalRoomOccupancy. Otherwise a player on the roof thawed the train while the room
        // under them was being held for them.
        for (PortalStructure structure : STRUCTURES.values()) {
            if (occupies(player, dims, structure)) return true;
        }
        return false;
    }

    /**
     * What room a position is standing in, for the F3+4 debug panel: its name, how its copies are
     * made, and which tile of it this is.
     *
     * <p>A room has no {@code CarriageContents} the way a carriage does — {@link PortalStructure}
     * rolls block variants and container contents from a per-tile seed index instead — so the panel
     * reports the room's own identity rather than inventing a contents analogue. The tile matters
     * because under {@link games.brennan.dungeontrain.portal.PortalRoomCopies.Kind#DYNAMIC} each one
     * rerolls, so two copies of the same room are not the same room.</p>
     *
     * <p>{@code variantIndex} is what the tile actually rolled from: identical across every copy
     * under EXACT, and different per tile under DYNAMIC. It is the only field here that separates
     * one copy from another, the room's name and copies mode being properties of the structure.</p>
     *
     * <p>Null when the position is in no room. Another adapter that keeps {@link #STRUCTURES}
     * private, like {@link #isInRoom}.</p>
     */
    public static RoomFacts roomFactsAt(CarriageDims dims, double x, double y, double z) {
        for (Map.Entry<Integer, PortalStructure> pair : STRUCTURES.entrySet()) {
            PortalStructure structure = pair.getValue();
            AABB box = structureBox(dims, structure);
            int pad = structure.fogPad();
            if (pad > 0) box = box.inflate(pad, 0.0, pad);
            if (!box.contains(x, y, z)) continue;
            PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
            games.brennan.dungeontrain.portal.PortalRoomTiling.Tile tile =
                structure.tileAt(dims, layout, x, z);
            // The index THIS tile rolled from, not the structure's. Under DYNAMIC it mixes the tile
            // in, so it is the one value that separates one copy from another — which is the whole
            // reason a copy looks different from the base room.
            return new RoomFacts(
                structure.roomName(),
                structure.settings().effectiveCopies().kind(),
                tile,
                structure.variantIndexFor(tile, pair.getKey()));
        }
        return null;
    }

    /** One room's identity at a position — see {@link #roomFactsAt}. */
    public record RoomFacts(String roomName,
                            games.brennan.dungeontrain.portal.PortalRoomCopies.Kind copiesKind,
                            games.brennan.dungeontrain.portal.PortalRoomTiling.Tile tile,
                            int variantIndex) {}

    /**
     * Whether the room standing at {@code pairKey} locks its books to an author, and how it picks one.
     *
     * <p>Reads the STANDING structure's settings rather than a fresh lookup of the room variant, so it
     * agrees with what the room was actually stamped with — the same promise every other consumer of
     * {@link PortalStructure#settings()} relies on. An unknown pair (retired, or never stamped) reads
     * as unlocked. Another adapter that keeps {@link #STRUCTURES} private, like {@link #isInRoom}.</p>
     */
    public static games.brennan.dungeontrain.portal.PortalRoomBooks portalRoomBooksFor(int pairKey) {
        PortalStructure structure = STRUCTURES.get(pairKey);
        return structure == null
            ? games.brennan.dungeontrain.portal.PortalRoomBooks.DEFAULT
            : structure.settings().books();
    }

    /**
     * The {@code portal_room} variant standing at {@code pairKey}, or {@code null} for an unknown
     * pair (retired, or never stamped). The STANDING structure's name, for the same reason as
     * {@link #portalRoomBooksFor}: it is what the builder greeter must credit, whatever the lottery
     * would roll now. Another adapter that keeps {@link #STRUCTURES} private.
     */
    public static String portalRoomNameFor(int pairKey) {
        PortalStructure structure = STRUCTURES.get(pairKey);
        return structure == null ? null : structure.roomName();
    }

    /**
     * Tell whoever is inside a structure where its corridors are, so the engine sound can follow them
     * through the corridor copy and fade out in the room.
     *
     * <p>Sent for <b>every</b> room mode, unlike the fog, which only the modes with an edge to hide
     * ask for. The sound rule is about the corridors and the walk out of them, which every portal
     * has.</p>
     */
    /**
     * Send one structure's fog, sky, train audio and depth disguise to whoever is inside it, and take
     * all four back from whoever is not — the ambience half of {@link #tickRoomTiling}, for a caller
     * that has exactly one structure rather than every live pair.
     *
     * <p><b>Why this exists rather than a second implementation.</b> The four senders below dedupe
     * against {@link #LAST_FOG}, {@code PlayerSkyRegions}, {@link #LAST_TRAIN_AUDIO} and
     * {@link #LAST_DEPTH}, so a packet only goes out when the answer changes. A parallel copy in
     * another class would not merely duplicate them, it would fight them over that state — and a
     * test room lit differently from a live one is a room inspected wrong. {@code PortalTestTicker}
     * calls this.</p>
     *
     * <p>The live tick keeps its own loop rather than calling this per pair: it accumulates the
     * still-inside sets across every structure and clears once at the end, and clearing per pair
     * would take the fog off a player standing in the next one.</p>
     */
    public static void sendRoomAmbience(CarriageDims dims, PortalCarriageLayout layout,
                                        PortalStructure structure, int groundY,
                                        List<ServerPlayer> players) {
        Set<UUID> fogged = new HashSet<>();
        Set<UUID> bordered = new HashSet<>();
        Set<UUID> skied = new HashSet<>();
        Set<UUID> inStructure = new HashSet<>();
        Set<UUID> depthed = new HashSet<>();
        Map<UUID, BlockPos> roofs = roofsUnder(players, dims, List.of(structure));

        sendFogFor(players, dims, layout, structure, roofs, fogged);
        sendBorderFor(players, dims, layout, structure, roofs, bordered);
        sendSkyFor(players, dims, layout, structure, roofs, skied);
        sendTrainAudioFor(players, dims, structure, inStructure);
        sendDepthFor(players, dims, structure, groundY, roofs, depthed);

        clearFogFor(players, fogged);
        clearBorderFor(players, bordered);
        clearSkyFor(players, skied);
        clearTrainAudioFor(players, inStructure);
        clearDepthFor(players, depthed);
    }

    private static void sendTrainAudioFor(List<ServerPlayer> players, CarriageDims dims,
                                          PortalStructure structure, Set<UUID> inStructure) {
        AABB box = structureBox(dims, structure);
        BlockPos entry = structure.origin();
        BlockPos exit = structure.exitOrigin(dims);
        PortalTrainAudioPacket region = new PortalTrainAudioPacket(
            (int) Math.floor(box.minX), (int) Math.floor(box.minY), (int) Math.floor(box.minZ),
            (int) Math.ceil(box.maxX), (int) Math.ceil(box.maxY), (int) Math.ceil(box.maxZ),
            entry.getX(), entry.getY(), entry.getZ(),
            exit.getX(), exit.getY(), exit.getZ(),
            // The corridor's length, not the carriage's — the client fades the engine along the
            // corridor it is actually standing in.
            PortalCorridorSize.corridorLength(dims, structure.kind()), dims.height(), dims.width(),
            TRAIN_AUDIO_FADE_BLOCKS);

        for (ServerPlayer player : players) {
            if (!box.contains(player.getX(), player.getY(), player.getZ())) continue;
            inStructure.add(player.getUUID());
            if (region.equals(LAST_TRAIN_AUDIO.get(player.getUUID()))) continue;
            LAST_TRAIN_AUDIO.put(player.getUUID(), region);
            PacketDistributor.sendToPlayer(player, region);
        }
    }

    /** Hand the engine back to its ordinary distance curve for anyone who has left a structure. */
    private static void clearTrainAudioFor(List<ServerPlayer> players, Set<UUID> stillInside) {
        if (LAST_TRAIN_AUDIO.isEmpty()) return;
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (stillInside.contains(id) || !LAST_TRAIN_AUDIO.containsKey(id)) continue;
            LAST_TRAIN_AUDIO.remove(id);
            PacketDistributor.sendToPlayer(player, PortalTrainAudioPacket.none());
        }
        // Same reasoning as the fog: somebody who left the world never gets the message, which is why
        // the client holds a region it can simply stop being inside.
        LAST_TRAIN_AUDIO.keySet().removeIf(id -> !ownsItsAmbience(id)
            && players.stream().noneMatch(p -> p.getUUID().equals(id)));
    }

    /**
     * Tell whoever is inside a structure how far its readouts have to move for the debug screen to
     * report the depth they believe they are at, with the room's own centre as X 0, Z 0.
     *
     * <p><b>Why the client cannot work this out.</b> A twin corridor is stamped into twin space — the
     * sealed basement under the world's bedrock, or the attic over the upside-down band's lid — and
     * which lane inside it a pair was handed is a server-side allocation ({@code PortalTwinLanes}).
     * The client knows it is somewhere unusual; it has no way to know how far unusual.</p>
     *
     * <p>The shift is measured from the twin's own floor to the train's Y, so a player standing in a
     * corridor reads the Y the carriage it stands in for would have given them. A room whose door
     * carries a height offset stands its floor a few rows under the corridor lane and reads
     * correspondingly lower — which is the honest answer for a room a few rows down, and still
     * nowhere near the depth it is actually at.</p>
     *
     * <p>Sent for <b>every</b> room mode, like the train audio and unlike the fog: this is about
     * where the structure was stamped, which is true of all of them.</p>
     */
    private static void sendDepthFor(List<ServerPlayer> players, CarriageDims dims,
                                     PortalStructure structure, int groundY,
                                     Map<UUID, BlockPos> roofs, Set<UUID> inStructure) {
        AABB box = structureBox(dims, structure);
        PortalRoomDepthPacket region = depthRegion(dims, structure, box, groundY);

        for (ServerPlayer player : players) {
            if (!isInRoomOrOnRoof(player, box, structure, roofs)) continue;
            inStructure.add(player.getUUID());
            sendDepthIfChanged(player, region);
        }
    }

    /**
     * Send a player walking into a structure its depth region <b>before</b> the swap moves them.
     *
     * <p><b>Why ahead.</b> The region is not only the debug screen's: it is the one "inside a
     * dimensional carriage" box every client has, and {@code DistantHorizonsSuppression} cancels DH's
     * frame on it. Sent by {@link #sendDepthFor} it goes out at the end of the tick, after the room
     * tiler — behind the position packet the swap sent earlier in the same tick. Measured on twenty
     * walk-ins the gap was 0.2 to 3.5 ms and never straddled a frame, but nothing guaranteed it: a
     * frame drawn between the two would put DH's surface horizon in the room. Sent here, the client
     * holds the box before it holds the position.</p>
     *
     * <p>Recorded in {@link #LAST_DEPTH}, so the end-of-tick pass sends nothing unless the tiler grew
     * the box this tick, in which case the bigger box replaces it.</p>
     */
    private static void sendDepthAhead(ServerPlayer player, CarriageDims dims,
                                       PortalStructure structure, int groundY) {
        sendDepthIfChanged(player,
            depthRegion(dims, structure, structureBox(dims, structure), groundY));
    }

    private static void sendDepthIfChanged(ServerPlayer player, PortalRoomDepthPacket region) {
        if (region.equals(LAST_DEPTH.get(player.getUUID()))) return;
        LAST_DEPTH.put(player.getUUID(), region);
        PacketDistributor.sendToPlayer(player, region);
    }

    /** A structure's depth region: its box, and the shift that disguises it. */
    private static PortalRoomDepthPacket depthRegion(CarriageDims dims, PortalStructure structure,
                                                     AABB box, int groundY) {
        // The entry twin's minimum corner is the corridor's floor; the exit twin shares that Y — it
        // is offset along X only — so one shift covers the whole structure.
        // X and Z centre on the base room, so standing in its middle reads 0, 0; its tiled copies
        // and the corridors read whatever their distance from that middle is.
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        Vec3i room = structure.roomSize();
        return new PortalRoomDepthPacket(
            (int) Math.floor(box.minX), (int) Math.floor(box.minY), (int) Math.floor(box.minZ),
            (int) Math.ceil(box.maxX), (int) Math.ceil(box.maxY), (int) Math.ceil(box.maxZ),
            -(roomOrigin.getX() + room.getX() / 2),
            groundY - structure.origin().getY(),
            -(roomOrigin.getZ() + room.getZ() / 2));
    }

    /**
     * The room each player is standing on the roof of, by its structure's origin; nobody inside a room
     * is in here. Settled once per tick, before any sender runs, so exactly one room speaks to a player
     * over two stacked ones. By origin because the tiler swaps a pair's record for a new one mid-tick.
     */
    private static Map<UUID, BlockPos> roofsUnder(List<ServerPlayer> players, CarriageDims dims,
                                                  Collection<PortalStructure> structures) {
        List<PortalStructure> standing = List.copyOf(structures);
        List<AABB> boxes = null;
        Map<UUID, BlockPos> roofs = new HashMap<>();
        for (ServerPlayer player : players) {
            if (!PortalTwinSpace.isInside(player.serverLevel(), player.getBlockX(), player.getY())) continue;
            // Only built once somebody is down here: the usual tick has everyone on the train.
            if (boxes == null) boxes = standing.stream().map(s -> structureBox(dims, s)).toList();
            int roof = PortalRoomOccupancy.roofUnder(
                player.getX(), player.getY(), player.getZ(), true, boxes);
            if (roof >= 0) roofs.put(player.getUUID(), standing.get(roof).origin());
        }
        return roofs;
    }

    /**
     * Whether {@code player} should have {@code structure}'s look: in {@code box}, the sender's own
     * reach, or on its roof. A player on a roof hears from that room alone.
     */
    private static boolean isInRoomOrOnRoof(ServerPlayer player, AABB box, PortalStructure structure,
                                            Map<UUID, BlockPos> roofs) {
        BlockPos roof = roofs.get(player.getUUID());
        if (roof != null) return roof.equals(structure.origin());
        return box.contains(player.getX(), player.getY(), player.getZ());
    }

    /** Hand the debug screen back its honest numbers for anyone who has left a structure. */
    private static void clearDepthFor(List<ServerPlayer> players, Set<UUID> stillInside) {
        if (LAST_DEPTH.isEmpty()) return;
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (stillInside.contains(id) || !LAST_DEPTH.containsKey(id)) continue;
            LAST_DEPTH.remove(id);
            PacketDistributor.sendToPlayer(player, PortalRoomDepthPacket.none());
        }
        // Same reasoning as the fog: somebody who left the world never gets the message, which is why
        // the client holds a region it can simply stop being inside.
        LAST_DEPTH.keySet().removeIf(id -> !ownsItsAmbience(id)
            && players.stream().noneMatch(p -> p.getUUID().equals(id)));
    }

    /**
     * Tell whoever is inside an endless room how far they can see, when that has changed.
     *
     * <p>The bounds sent are of the copies that have actually been stamped, not of the window the
     * mode asked for. A copy can fail to appear — an unloaded chunk, a spent budget, another pair's
     * structure in the way — and a fog reaching past the built edge would be describing a room the
     * player could walk out of.</p>
     *
     * <p><b>The test is against the padded region, not the structure.</b> A Void room's fog
     * reaches into the clearance it swept, and a player who steps off the structure into that void is
     * precisely who the fog is for — the ramp thickens it the further out they get. Testing the bare
     * {@link #structureBox} instead sent {@code none()} at the room's own wall, taking the fog away
     * at the exact step it should have started closing in. Same inflate as
     * {@link #isInsidePortalStructure}, and horizontal for the same reason: the clearance has no
     * vertical term.</p>
     */
    /** How far along X a Plank bridge chunk's bridges reach past its box; zero for any other room. */
    static int bridgeReach(games.brennan.dungeontrain.portal.PortalStructure structure) {
        return structure.mode().laysPlankBridge() ? structure.doorGap() : 0;
    }

    private static void sendFogFor(List<ServerPlayer> players, CarriageDims dims,
                                   PortalCarriageLayout layout, PortalStructure structure,
                                   Map<UUID, BlockPos> roofs, Set<UUID> fogged) {
        if (!structure.settings().fogs()) return;

        // Void reaches past its own copies — there are none — into the clearance it swept, so
        // that mining out through the room's shell does not leave the fog behind while the player is
        // still standing in the void it was hiding. Every other mode pads by nothing and the bounds
        // stay what was stamped.
        int pad = structure.fogPad();
        AABB box = structureBox(dims, structure);
        if (pad > 0) box = box.inflate(pad, 0.0, pad);
        // Y off the ROOM, not off the corridor lane: they are the same row only while the door sits
        // at the room's own floor. A door-height offset stands the floor below the lane, so a region
        // measured from the lane left the bottom rows of the room — the very rows moving the door
        // created — unfogged and unlit, while reaching the same distance up into the rock above the
        // ceiling. The room's own box still covers both corridors' full height: the offset can never
        // exceed the room's slack over PortalRoomLayout.minHeight, which is the corridor's height.
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        // A Plank bridge chunk's bridges are part of the room: the fog holds at the room's own
        // distance out along them to the doors, and only thickens past the gap.
        int bridge = bridgeReach(structure);
        PortalRoomFogPacket region = new PortalRoomFogPacket(
            structure.tiledMinX(dims, layout) - bridge - pad,
            roomOrigin.getY(),
            structure.tiledMinZ(dims, layout) - pad,
            structure.tiledMaxX(dims, layout) + bridge + pad,
            roomOrigin.getY() + structure.roomSize().getY(),
            structure.tiledMaxZ(dims, layout) + pad,
            structure.fogRadius(),
            // The pad is also the ramp: the fog closes in over exactly the space that was swept, so
            // the walk into the void and the fog hiding its end are one distance.
            pad,
            structure.fogMinRadius());

        for (ServerPlayer player : players) {
            if (!isInRoomOrOnRoof(player, box, structure, roofs)) continue;
            fogged.add(player.getUUID());
            if (region.equals(LAST_FOG.get(player.getUUID()))) continue;
            LAST_FOG.put(player.getUUID(), region);
            LOGGER.info("[DungeonTrain] room fog -> {}: x[{}..{}] y[{}..{}] z[{}..{}] r={} min={} pad={}",
                player.getName().getString(), region.minX(), region.maxX(), region.minY(), region.maxY(),
                region.minZ(), region.maxZ(), region.radius(), region.minRadius(), region.falloff());
            PacketDistributor.sendToPlayer(player, region);
        }
    }

    /**
     * Tell whoever is in a room that asked to be lit as though it stood outdoors where that room is,
     * so their client can lift its own lightmap inside it.
     *
     * <p>Sent for any wall mode — this is a property of the template, not of what the room does at
     * its boundary — but only for a template that opted in, which is almost none of them. A room
     * that said nothing sends nothing and costs one enum comparison a tick.</p>
     *
     * <p><b>Delivered on the padded box, carried as the bare one.</b> The test that decides who
     * hears about the room is {@link #structureBox}, the same generous box the fog uses, so the
     * region is cached before the player walks in and the crossfade has somewhere to start. What the
     * packet describes is the room's own stamped extent, because that is where the lift stops: the
     * corridors back to the train are not daylit, and neither is the emptiness a Void room swept.</p>
     */
    private static void sendSkyFor(List<ServerPlayer> players, CarriageDims dims,
                                   PortalCarriageLayout layout, PortalStructure structure,
                                   Map<UUID, BlockPos> roofs, Set<UUID> skied) {
        games.brennan.dungeontrain.portal.PortalRoomSky sky = structure.settings().sky();
        if (!sky.lights() || !DungeonTrainConfig.isPortalRoomDaylight()) return;

        BoundingBox lit = skyBox(dims, layout, structure);
        PortalRoomSkyPacket region = PortalRoomSkyPacket.inWorld(
            lit.minX(), lit.minY(), lit.minZ(), lit.maxX(), lit.maxY(), lit.maxZ(), sky.ordinal());

        AABB box = structureBox(dims, structure);
        for (ServerPlayer player : players) {
            if (!isInRoomOrOnRoof(player, box, structure, roofs)) continue;
            skied.add(player.getUUID());
            // Logged when it actually goes out, which the shared memory decides — main added this
            // line inside the dedup it replaced, so it would otherwise fire every tick.
            if (games.brennan.dungeontrain.portal.PlayerSkyRegions.send(player, region)) {
                LOGGER.info("[DungeonTrain] room sky -> {}: {} x[{}..{}] y[{}..{}] z[{}..{}]",
                    player.getName().getString(), sky, region.minX(), region.maxX(), region.minY(),
                    region.maxY(), region.minZ(), region.maxZ());
            }
        }
    }

    /**
     * The blocks a room's sky lights: every standing copy of the room, never its corridors. What the client is
     * told to light and what plants grow by ({@code PortalRoomGrowthLight}) are both this box.
     */
    public static BoundingBox skyBox(CarriageDims dims, PortalCarriageLayout layout, PortalStructure structure) {
        // Y off the ROOM rather than the corridor lane, for the reason sendFogFor gives: a room with
        // a door-height offset stands its floor below the lane, and the rows below it are the room.
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        // An Endless open chunk is daylit across its whole plain, not only inside the chunk: the
        // grass a player walks out onto stands under the same sky as the tower in the middle of it.
        int plain = structure.mode().laysGroundPlain() ? PortalRoomLayout.VOID_CLEARANCE : 0;
        // A Plank bridge chunk is daylit out along its bridges to the doors.
        int bridge = bridgeReach(structure);
        return new BoundingBox(
            structure.tiledMinX(dims, layout) - plain - bridge,
            roomOrigin.getY(),
            structure.tiledMinZ(dims, layout) - plain,
            structure.tiledMaxX(dims, layout) + plain + bridge,
            roomOrigin.getY() + structure.roomSize().getY() - 1,
            structure.tiledMaxZ(dims, layout) + plain);
    }

    /**
     * Tell everyone standing in a portal corridor how far along it they are, so their client can
     * hold its lightmap at a constant across the crossing — see {@code PortalCrossingLight} for what
     * the number means and {@code PortalCrossingPacket} for why it is a number rather than a box.
     *
     * <p>Both halves in one pass: whoever is in a corridor hears the ramp, and whoever was in one
     * last tick and is not now hears a zero. The client also expires the value on its own, so a
     * dropped message costs a second of lighting rather than a stuck lift — this pass is what makes
     * walking out immediate.</p>
     */
    private static void dispatchCrossing(List<ServerPlayer> players) {
        if (CROSSING_THIS_TICK.isEmpty() && LAST_CROSSING.isEmpty()) return;

        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            Double held = CROSSING_THIS_TICK.get(id);
            if (held == null) {
                if (LAST_CROSSING.remove(id) == null) continue;
                PacketDistributor.sendToPlayer(player, PortalCrossingPacket.none());
                continue;
            }

            PortalCrossingPacket packet =
                new PortalCrossingPacket(PortalCrossingLight.toWire(held));
            if (packet.equals(LAST_CROSSING.get(id))) continue;
            LAST_CROSSING.put(id, packet);
            PacketDistributor.sendToPlayer(player, packet);
        }
        // A player who left the world entirely never gets the zero, which is what the client's own
        // countdown is for. Dropping the record here keeps the map from growing across a session.
        LAST_CROSSING.keySet().removeIf(id -> players.stream().noneMatch(p -> p.getUUID().equals(id)));
    }

    /**
     * Record where a swap would put this player, keeping the first frame to answer for them.
     *
     * <p>Only the world-side destination is worth a word: a move back to the carriage lands on the
     * train, whose sections have been compiled the whole time the player has been riding it, and
     * which Sable draws from a sub-level rather than from the world sections a prewarm builds.
     * A null move — the player is in neither half of this frame — is not a destination at all.</p>
     */
    private static void notePrewarm(ServerPlayer player, PortalFrames.Move move) {
        if (move == null || move.toFrame() != PortalFrames.FRAME_TWIN) return;
        PREWARM_THIS_TICK.putIfAbsent(player.getUUID(),
            BlockPos.containing(move.x(), move.y(), move.z()));
    }

    /**
     * Tell each player about the destination this tick found for them, when it is news.
     *
     * <p>Shaped like {@link #dispatchCrossing} and differing in what "news" means: a destination is
     * news when its <b>section</b> changes, because that is the granularity the client builds at, or
     * when the last one was sent long enough ago to be worth restating. A player who has left every
     * corridor is sent nothing — their client's own expiry is what ends the prewarm, so there is no
     * "you have stopped" message to drop.</p>
     */
    private static void dispatchPrewarm(List<ServerPlayer> players, long gameTime) {
        if (PREWARM_THIS_TICK.isEmpty() && !PortalPrewarmHints.anyOutstanding()) return;

        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            BlockPos destination = PREWARM_THIS_TICK.get(id);
            if (destination == null) {
                PortalPrewarmHints.forget(id);
                continue;
            }

            PortalPrewarmHints.send(player, destination, gameTime);
        }
        // And whoever left the world entirely, who by definition never appears in the loop above.
        PortalPrewarmHints.retain(players);
    }

    /**
     * Everyone whose room ambience is not this pass' to touch: players inside a {@code portal test}
     * twin and players on a tribute room visit. Both stand in a structure with no live pair behind it,
     * and both have a ticker of their own ({@code PortalTestTicker}, {@code TributeRoomVisitTicker})
     * that sends their fog, border, sky and depth every tick. Left in, this pass sees them in no
     * structure and clears all of it every tick, so the client never engages the room: dark, no
     * World Border, and Distant Horizons drawing the surface overhead.
     */
    static boolean ownsItsAmbience(UUID id) {
        return games.brennan.dungeontrain.portal.PortalTestSession.has(id)
            || games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions.isVisiting(id);
    }

    /** {@code players} without anyone who {@link #ownsItsAmbience}. */
    private static List<ServerPlayer> withoutSelfLitPlayers(List<ServerPlayer> players) {
        boolean any = false;
        for (ServerPlayer p : players) {
            if (ownsItsAmbience(p.getUUID())) { any = true; break; }
        }
        if (!any) return players;
        List<ServerPlayer> out = new java.util.ArrayList<>(players.size());
        for (ServerPlayer p : players) {
            if (!ownsItsAmbience(p.getUUID())) out.add(p);
        }
        return out;
    }

    /** Take the daylight back off anyone who was near a daylit room this tick and is not any more. */
    private static void clearSkyFor(List<ServerPlayer> players, Set<UUID> stillSkied) {
        if (games.brennan.dungeontrain.portal.PlayerSkyRegions.isEmpty()) return;
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (stillSkied.contains(id)) continue;
            // An editor plot's sky is EditorPlotSky's to take back. Clearing it here undid that send
            // every tick, so a plot never kept its Sky long enough to fade in.
            if (games.brennan.dungeontrain.portal.PlayerSkyRegions.holdsEditor(id)) continue;
            games.brennan.dungeontrain.portal.PlayerSkyRegions.clear(player);
        }
        // A player who left the world entirely never gets the message, which is exactly why the
        // client holds a box rather than a flag — it stops applying the moment they are not in it.
        // Nothing to prune here any more — PlayerSkyRegions forgets a player when they log out.
    }

    /** Take the fog back off anyone who was in a room this tick and is not any more. */
    /**
     * Tell whoever is in or around a World Border room where its walls are, so their client can draw
     * the border on them.
     *
     * <p>Delivered on the padded box, like the fog, so a player who walks out through the border
     * into the clearance keeps it — standing outside it is exactly when it turns red. What it carries
     * is the room's own box: that is where the walls are.</p>
     */
    private static void sendBorderFor(List<ServerPlayer> players, CarriageDims dims,
                                      PortalCarriageLayout layout, PortalStructure structure,
                                      Map<UUID, BlockPos> roofs, Set<UUID> bordered) {
        if (!structure.mode().drawsBorder()) return;
        int pad = structure.fogPad();
        AABB box = structureBox(dims, structure);
        if (pad > 0) box = box.inflate(pad, 0.0, pad);
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        int maxX = roomOrigin.getX() + structure.roomSize().getX();
        BlockPos exit = structure.exitOrigin(dims);
        PortalRoomBorderPacket region = new PortalRoomBorderPacket(
            roomOrigin.getX(), roomOrigin.getY(), roomOrigin.getZ(),
            maxX,
            roomOrigin.getY() + structure.roomSize().getY(),
            roomOrigin.getZ() + structure.roomSize().getZ(),
            // The entry corridor always ends on the west face. The exit only starts on the east one
            // while it stands on the base tile; moved elsewhere, it never meets this box.
            corridorMouth(structure.origin(), layout),
            exit.getX() == maxX ? corridorMouth(exit, layout) : PortalRoomBorderPacket.Door.NONE);

        for (ServerPlayer player : players) {
            if (!isInRoomOrOnRoof(player, box, structure, roofs)) continue;
            bordered.add(player.getUUID());
            if (region.equals(LAST_BORDER.get(player.getUUID()))) continue;
            LAST_BORDER.put(player.getUUID(), region);
            PacketDistributor.sendToPlayer(player, region);
        }
    }

    /** A corridor's whole cross-section, shell included, from its twin origin. */
    private static PortalRoomBorderPacket.Door corridorMouth(BlockPos corridor,
                                                             PortalCarriageLayout layout) {
        return new PortalRoomBorderPacket.Door(corridor.getY(), corridor.getZ(),
            corridor.getY() + layout.height(), corridor.getZ() + layout.width());
    }

    /** Take the border away from anyone who has left every World Border room. */
    private static void clearBorderFor(List<ServerPlayer> players, Set<UUID> stillBordered) {
        if (LAST_BORDER.isEmpty()) return;
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (stillBordered.contains(id) || !LAST_BORDER.containsKey(id)) continue;
            LAST_BORDER.remove(id);
            PacketDistributor.sendToPlayer(player, PortalRoomBorderPacket.none());
        }
        // Pruned on the fog's rule, and for its reason: a `portal test` occupant is not gone.
        List<UUID> present = new ArrayList<>(players.size() + 1);
        for (ServerPlayer p : players) present.add(p.getUUID());
        LAST_BORDER.keySet().removeIf(id -> !present.contains(id)
            && !ownsItsAmbience(id));
    }

    private static void clearFogFor(List<ServerPlayer> players, Set<UUID> stillFogged) {
        if (LAST_FOG.isEmpty()) return;
        for (ServerPlayer player : players) {
            UUID id = player.getUUID();
            if (stillFogged.contains(id) || !LAST_FOG.containsKey(id)) continue;
            LAST_FOG.remove(id);
            PacketDistributor.sendToPlayer(player, PortalRoomFogPacket.none());
        }
        // A player who left the world entirely never gets the message, which is exactly why the
        // client holds a region rather than a flag — it stops applying the moment they are not in it.
        //
        // A `portal test` occupant is NOT gone: the live pass hands this a list with the testers
        // taken out (withoutSelfLitPlayers), and pruning them here dropped the tester's dedup entry
        // every tick, so PortalTestTicker re-sent the same fog every tick for the whole test.
        List<UUID> present = new ArrayList<>(players.size() + 1);
        for (ServerPlayer p : players) present.add(p.getUUID());
        LAST_FOG.keySet().removeIf(id -> !present.contains(id)
            && !ownsItsAmbience(id));
        // Where each player left a room is pruned on the same pass and for the same reason: a
        // crash-disconnected player would otherwise leave a binding behind for the life of the
        // server, and a rejoining one starts from the corridor that is definitely there. The
        // tester keeps theirs too — they are coming back to the plot, not leaving the world.
        for (UUID id : games.brennan.dungeontrain.portal.PortalTestSession.entries().stream()
                .map(Map.Entry::getKey).toList()) {
            if (!present.contains(id)) present.add(id);
        }
        PortalExitBindings.pruneTo(present);
    }

    /**
     * Which room copies players are standing in, in the order they were found.
     *
     * <p>A player in one of the twin corridors resolves to whichever corridor-row copy that corridor
     * stands in — a real cell of the grid, since the corridor row tiles like any other. So walking
     * into a doorway is already enough to open the window, and it opens centred on where they are
     * rather than on the room they have not reached yet.</p>
     */
    /**
     * {@code radii} plus a chunk-hold radius for everyone standing in a Test the Carriage copy. The
     * copy is stamped in twin space with no structure behind it, so the hold saw its author in no room
     * and gave them the floor radius, which draws a single chunk: half the copy was invisible until
     * they walked across the chunk line. Sized to the copy's own box instead.
     */
    private static Map<UUID, Integer> withCarriageTestRadii(ServerLevel level, List<ServerPlayer> players,
                                                            Map<UUID, Integer> radii) {
        if (!games.brennan.dungeontrain.train.CarriageTestSession.anyActive()) return radii;
        int viewDistance = level.getServer().getPlayerList().getViewDistance();
        Map<UUID, Integer> out = new HashMap<>(radii);
        for (ServerPlayer player : players) {
            games.brennan.dungeontrain.train.CarriageTestSession.Session session =
                games.brennan.dungeontrain.train.CarriageTestSession.get(player.getUUID());
            if (session == null) continue;
            int radius = games.brennan.dungeontrain.portal.PortalTwinChunkReach.boxRadius(
                session.box().getXSpan(), session.box().getZSpan(), viewDistance);
            out.merge(player.getUUID(), radius, Math::max);
        }
        return out;
    }

    /** Each player inside {@code structure}'s box gets its chunk-hold radius, the widest if two rooms claim them. */
    private static void recordRoomRadii(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                        List<ServerPlayer> players, Map<UUID, Integer> radii) {
        int radius = -1;
        for (ServerPlayer player : players) {
            if (!occupies(player, dims, structure)) continue;
            if (radius < 0) {
                radius = games.brennan.dungeontrain.portal.PortalTwinChunkHold.roomRadius(level, dims, structure);
            }
            radii.merge(player.getUUID(), radius, Math::max);
        }
    }

    /**
     * A player did something to the block at {@code pos}: broke it, placed one, or opened what stands
     * there. The copy it is in is marked as visited so it is captured before it is erased.
     *
     * <p>{@link #occupiedTiles} marks the copies players <b>stand</b> in, and that is not the same
     * set: a player can reach across a seam and mine a barrel in the next copy over, or loot a chest
     * through an authored opening, without ever setting foot in it. That copy was never captured, so
     * it came back whole from its template on the next visit (reported by Dowl and Akazuki_ruru on
     * v0.1494.0, reproduced by Brennan). The base tile goes through {@link PortalRoomMemory#markTouched}
     * for the same reason.</p>
     */
    public static void markTouchedAt(ServerLevel level, BlockPos pos) {
        if (STRUCTURES.isEmpty()) return;
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        for (Map.Entry<Integer, PortalStructure> pair : STRUCTURES.entrySet()) {
            PortalStructure structure = pair.getValue();
            if (!structureBox(dims, structure).contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) continue;
            if (games.brennan.dungeontrain.portal.PortalTestSession.isTestStamp(pair.getKey())) return;
            PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
            PortalRoomTiling.Tile tile = structure.tileAt(dims, layout, pos.getX(), pos.getZ());
            if (PortalRoomTiling.Tile.BASE.equals(tile)) {
                PortalRoomMemory.markTouched(pair.getKey());
            } else {
                PortalRoomMemory.markTileTouched(pair.getKey(), tile);
            }
            return;
        }
    }

    private static Set<PortalRoomTiling.Tile> occupiedTiles(List<ServerPlayer> players,
                                                            CarriageDims dims,
                                                            PortalCarriageLayout layout,
                                                            PortalStructure structure) {
        Set<PortalRoomTiling.Tile> occupied = new LinkedHashSet<>();
        for (ServerPlayer player : players) {
            if (!occupies(player, dims, structure)) continue;
            occupied.add(structure.tileAt(dims, layout, player.getX(), player.getZ()));
        }
        return occupied;
    }

    /**
     * @return true if this corridor ran — somebody was near enough for it to matter. False means
     *         nobody is here, which is what lets {@link #handleGroup} tell an idle pair from one
     *         that is being walked into and refusing.
     */
    private static boolean handlePortalCarriage(ServerLevel level, List<ServerPlayer> players,
                                             PortalCarriageLayout layout, CarriageDims dims,
                                             int carriageIndex, PortalCarriageRole role, int pairKey,
                                             ManagedShip ship,
                                             double originX, double originY, double originZ,
                                             double structureAnchorX,
                                             int groupSize, PortalPuppets.Session puppets) {
        // Which group this pair rides on, remembered before anything can return early — this is the
        // only place both facts are in hand, and it is what lets the group be found again once it has
        // been culled and dropped out of every train-side lookup. See PortalPairResidency.
        PortalPairResidency.note(pairKey, ship);

        // One structure per pair, stamped from the ENTRY carriage's approach and keyed on its index,
        // so both carriages of a pair address the same room rather than building one each.
        PortalStructure structure = STRUCTURES.get(pairKey);

        // Two different questions, deliberately not one.
        //
        // PINNED is "would relocating the structure move the ground out from under somebody" — which
        // only a player who is actually IN it can be, so it asks about the structure alone.
        //
        // NEARBY is "is this pair worth running at all", and a player in the carriage corridor counts
        // for that. It used to count for the other one too, and that was the bug: a player standing in
        // the corridor pinned the structure, so ensureStructure — and with it the TWIN_MAX_DRIFT check
        // — was never reached while they were in there. The train kept rolling; the twin stayed
        // stamped in the chunk columns the carriage occupied when they walked in; those columns fell
        // behind the train and unloaded; and then the swap was refused by the corridorLoaded guard in
        // swapPlayers. Walk straight in and it worked, dawdle and it silently did nothing.
        //
        // Relocating the twin under a player still on the TRAIN side is harmless — they have not
        // crossed, and both corridors are identical anyway — and it is precisely what keeps the
        // destination inside the columns the client already has.
        boolean pinned = structure != null && anyPlayerInStructure(players, dims, structure);
        // Somebody inside is somebody who can mine or loot it — from now on the room is captured
        // before any erase, so its next stamp lays it as they left it (PortalRoomMemory).
        if (pinned && !games.brennan.dungeontrain.portal.PortalTestSession.isTestStamp(pairKey)) {
            PortalRoomMemory.markTouched(pairKey);
        }
        boolean occupied = pinned
            || anyPlayerInCorridor(players, layout, originX, originY, originZ);

        // Approach is measured from the corridor's TRAIN-SIDE door, not its origin: an ENTRY's
        // origin is that door, but an EXIT's origin is its room-side end, a corridor's length away
        // from the door a player walking the train backwards actually comes in through. Measuring
        // from the origin had that player a corridor length further off than a forward walker,
        // and the structure was placed only once they were already inside.
        double approachX = role == PortalCarriageRole.ENTRY ? originX : originX + layout.length();
        // A chunk dimension's ground takes seconds to sample, so it is asked for at confirm range,
        // long before the pair is planned at approach range. See PortalChunkPrefetch.
        if (structure == null) {
            prefetchChunkRoom(level, players, dims, pairKey, structureAnchorX, originY, originZ);
        }
        if (!occupied && !anyPlayerWithin(players, approachX, originY, originZ, APPROACH_RANGE)) {
            // Nobody near this pair. Drop its puppets rather than leaving the last set standing in a
            // corridor the train has since rolled away from — and log the removals on the way out.
            // Deliberately does not mark the pair active: an unvisited structure sheds its room
            // copies, which is what lets it be re-stamped when the train has rolled on.
            PortalPuppets.forget(carriageIndex);
            // The pair's walk-through episode is dropped by handleGroup once BOTH ends report this,
            // not here: one corridor going quiet while a player stands in the other is not the end
            // of the pair's episode.
            return false;
        }
        ACTIVE_PAIRS.add(pairKey);

        // EITHER corridor places the structure, and both anchor it on the ENTRY corridor's origin.
        //
        // It used to be the ENTRY's job alone: an EXIT reached first simply waited, on the reasoning
        // that only one corridor may fix where the room sits. True — but the rule was written as
        // "only the entry", which made a train walked backwards a dead end: the exit corridor did
        // nothing until somebody had been within APPROACH_RANGE of an entry origin two carriage
        // lengths behind it, and from inside the corridor that is a door onto a wall.
        //
        // The bug the old rule was guarding against was real, and this is why the anchor is passed
        // in rather than derived: an EXIT that measured drift from ITS OWN origin, which sits two
        // carriage lengths ahead of the entry's, had most of TWIN_MAX_DRIFT spent before the train
        // had moved at all, and the pair re-laid its room over and over at two overlapping spots —
        // carrying and re-spawning its mobs each time. With both roles handing ensureStructure the
        // same anchor, both ask for the same `wanted`, and the second caller in a tick hits the
        // "already standing exactly there" early-out instead of moving anything.
        //
        // PINNED still wins: relocating the ground out from under somebody in the room is never
        // right, whichever corridor noticed the drift.
        PortalStructure built = structure != null && pinned
            ? structure
            : ensureStructure(level, players, dims, pairKey, structureAnchorX, originY, originZ,
                groupSize);
        if (built == null) {
            // No twin — a world too shallow to hold one. With only half a pair there is no opposite
            // corridor for a puppet to stand in.
            //
            // Said out loud, and gated on somebody actually being in the corridor, because this is a
            // corridor that IS a portal and does nothing at all: the fit test in ensureStructure is
            // against the room this pair rolled, so a taller room can fail here where the built-in one
            // fits, and from in-game the two are indistinguishable.
            if (anyPlayerInCorridor(players, layout, originX, originY, originZ)
                && PortalSwapDiagnostics.due(level,
                    PortalSwapDiagnostics.Reason.NO_TWIN_STRUCTURE, carriageIndex)) {
                PortalTwinRegion region = PortalTwinSpace.regionFor(
                    level, Mth.floor(originX), tallestWanted(dims));
                PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.NO_TWIN_STRUCTURE,
                    "carriage " + carriageIndex,
                    "pair=" + pairKey + " lane=" + PortalTwinLanes.twinFloorY(
                        region.base(), region.ceiling(), pairKey, groupSize,
                        laneStructureHeight(dims, region))
                        + " region=" + (PortalTwinSpace.isAttic(level, region)
                            ? "attic (upside-down band)"
                            : region.equals(PortalTwinSpace.amplifiedAtticAt(level, Mth.floor(originX)))
                                ? "attic (amplified band)" : "basement")
                        + " floor=" + region.base() + " ceiling=" + region.ceiling()
                        + " carriageY=" + fmt(originY)
                        + " — " + NO_TWIN_WHY.getOrDefault(pairKey, "no reason recorded"));
            }
            PortalPuppets.forget(carriageIndex);
            // A corridor that is a portal and does nothing is exactly what the walk-through is for.
            // Counted only with somebody in it — the plate is opened for a player, not for a pair —
            // and recorded against the PAIR, which is who gives up. handleGroup decides.
            if (anyPlayerInCorridor(players, layout, originX, originY, originZ)) {
                REFUSED_THIS_TICK.putIfAbsent(pairKey,
                    PortalSwapDiagnostics.Reason.NO_TWIN_STRUCTURE);
            }
            return true;
        }

        // The entry twin sits at the structure's origin; the exit twin one corridor and one room
        // along — read off the structure, because the room's length is whatever this pair rolled.
        BlockPos twinOrigin = role == PortalCarriageRole.ENTRY
            ? built.origin()
            : built.exitOrigin(dims);

        PortalFrames frames = new PortalFrames(layout,
            new PortalFrames.Origin(originX, originY, originZ),
            new PortalFrames.Origin(twinOrigin.getX(), twinOrigin.getY(), twinOrigin.getZ()),
            role);

        // From here the pair has a swap plane, which is what LIVE_PAIRS means — noted before the
        // swap rather than after, because a tick in which nobody happened to cross is still a tick
        // this pair was working, and tickStrandedPairs must not go looking for a train to revive.
        LIVE_PAIRS.add(pairKey);
        // Whatever it was waiting for, it has it: the next wait starts its own clock rather than
        // inheriting one that would have it speak immediately — and its own escalation budget rather
        // than one a previous stranding already spent.
        if (!WAITING_SINCE.isEmpty()) WAITING_SINCE.remove(pairKey);
        PortalRoomRescue.forget(pairKey);

        // Publish for PortalEditMirror, which needs to answer "is this block in a portal corridor?"
        // on the hot path of every sub-level block change and cannot re-derive train geometry there —
        // and for PortalPuppetAttack, which needs the frames to measure a hit through the mirror.
        PortalPairIndex.Entry published = publishPairing(carriageIndex, ship, dims, built.kind(),
            originX, originY, originZ, twinOrigin, frames);
        // A twin re-stamped from its template has lost whatever a player changed in this corridor;
        // the carriage kept it. Copied across once per stamp, before anybody can cross into it.
        Long stampedAt = STAMPED_AT.get(pairKey);
        if (published != null && stampedAt != null) {
            games.brennan.dungeontrain.portal.PortalCorridorResync.syncIfRestamped(level, published, stampedAt);
        }

        swapPlayers(level, players, frames, carriageIndex, pairKey, built, dims, role,
            PortalRoomTiling.Tile.BASE, /*copyOnly*/ false);

        // Everything anywhere in the structure — both twin corridors and the pocket room between
        // them — is noted as being in a portal room, so vanilla's despawn rule leaves it alone. The
        // corridor scan below would miss the room, which is most of where things actually stand.
        protectStructureOccupants(level, dims, built);

        // One scan of the corridors, shared by the two things that act on their occupants — so a mob
        // that transits is necessarily a mob that had a puppet, and neither can see an entity the
        // other missed.
        List<Entity> occupants = PortalCorridorEntities.inCorridors(level, frames);

        // Both corridors, not only the structure: a mob standing in the carriage copy while its
        // player is in the twin is 140 blocks from the nearest player, and vanilla's distance rule
        // discards it the same tick. The structure pass above cannot see the carriage — it is on
        // the train — so the horde a player just walked away from went with them, in one tick.
        protectCorridorOccupants(occupants, level.getGameTime());

        // Everything that is not a player crosses the midpoint on the same rule players do. Without
        // this a corridor is only half a portal: a villager followed in would stay behind on the
        // train, and a thrown ender pearl would land in the copy its thrower had just left.
        //
        // The override is what keeps a led villager with its player: whoever is in this carriage's
        // corridor decides where things walking IN out of it end up, so a player bound to a copy
        // eight rooms out takes their followers there rather than leaving them at the original twin.
        PortalEntityTransit.run(level, frames, occupants, carriageIndex, disconnected(level, pairKey),
            PortalExitBindings.followerTwinFor(level, built, dims, pairKey, role,
                level.getGameTime()),
            built.settings().entrance().blocksMove(PortalFrames.FRAME_CARRIAGE, role, false));

        // Stand-ins for whoever is in the other copy, so two players either side of the midpoint can
        // still see each other. Last, so everything is described from where it ended up this tick
        // rather than where it was about to leave.
        PortalPuppets.gather(level, players, frames, ship, carriageIndex, occupants, puppets);

        // An orb dropped in the copy the player is not in drifts towards their mirrored position,
        // over the midpoint, and into the transit above on the next tick — after which it is a
        // vanilla orb next to a real player.
        PortalOrbPull.run(level, players, PortalPuppets.poseAligned(frames, ship, carriageIndex),
            occupants);

        // The endless modes may have scattered further copies of this carriage's corridor through the
        // room (PortalRoomExits). Each is the same pairing at a different origin, so the same swap
        // runs again once per copy — outbound only, because walking in from the train always leads to
        // the original twin. Deliberately after the puppets: a copy has none, and gathering them per
        // copy would multiply that cost by however many are standing.
        for (PortalExitTransit.Copy copy : PortalExitTransit.framesFor(
                built, dims, layout, role, frames.carriage(), players)) {
            swapPlayers(level, players, copy.frames(), carriageIndex, pairKey, built, dims, role,
                copy.site().tile(), /*copyOnly*/ true);
            // A copy is a way OUT and nothing else, so the pair's verdict never blocks it: false.
            PortalEntityTransit.run(level, copy.frames(),
                inCopyOnly(copy.frames(), PortalCorridorEntities.inCorridors(level, copy.frames())),
                carriageIndex, /*disconnected*/ false);
        }

        return true;
    }

    /**
     * True when this pair takes nobody in any more — the two ways that can happen, in one place.
     *
     * <p>{@link PortalSever} is the permanent-ish one: a hole in a corridor's shell, recorded until
     * the group is re-stamped. {@link PortalWalkThrough} is the transient one: a run of refusals
     * this tick's walk could do nothing about, which opens the plate between the pair's doors. Both
     * close the way <b>in</b> at <i>both</i> corridors and neither touches the way out — see
     * {@link PortalSever#blocksMove}.</p>
     */
    private static boolean disconnected(ServerLevel level, int pairKey) {
        return PortalSever.isSevered(level, pairKey) || PortalWalkThrough.isOpen(pairKey);
    }

    /**
     * Feed this tick's verdict to {@link PortalWalkThrough} and open the corridor's centre-wall
     * plate when it says to.
     *
     * <p>The open is a write into the carriage's plot, the same one {@code PortalSever} makes for a
     * severed pair — but nothing is recorded: the next re-stamp of the group closes the plate and
     * the portal gets another chance. What a player sees is the door at the corridor's far end
     * opening onto the other corridor instead of onto a wall, two seconds after they first reached
     * it, with a line on the action bar saying why.</p>
     *
     * <p><b>Once per pair, after both ends have reported.</b> Called from {@link #handleGroup}
     * rather than from the per-corridor pass: the refusals that reach here are about one role's own
     * destination, and a pair whose entrance has given up while its exit still takes people in is
     * half a portal. While the episode is open {@link #swapPlayers} refuses inbound swaps at both
     * corridors ({@code PAIR_GAVE_UP}); every way out keeps working.</p>
     */
    private static void decideWalkThrough(ServerLevel level, List<ServerPlayer> players,
                                          ManagedShip ship, CarriageDims dims, int pairKey,
                                          List<CorridorSite> sites,
                                          double originY, double originZ,
                                          PortalSwapDiagnostics.Reason refused) {
        PortalWalkThrough.Decision decision =
            PortalWalkThrough.noteTick(pairKey, level.getGameTime(), refused != null);
        if (decision == PortalWalkThrough.Decision.NONE) return;

        // One opening for the pair, from whichever of its corridors ran. The two roles address the
        // same cells of the cart between them — PortalCentreWall.doorwayCellsFromCorridor carries
        // the shift — so opening it from either end opens the one plate there is.
        CorridorSite site = sites.get(0);
        PortalSever.openCentreWall(level, ship, new Vec3(site.originX(), originY, originZ),
            dims, site.kind(), site.role());

        if (decision != PortalWalkThrough.Decision.OPEN_AND_LOG) return;
        String reason = refused == null ? "UNKNOWN" : refused.name();
        LOGGER.warn("[DungeonTrain] Portal pair {} has refused every swap for {} ticks [{}] — "
                + "opening the plate between its two doors so the group can be walked through, and "
                + "closing BOTH ends to entry until the refusals stop. Ways out are unaffected. "
                + "Not recorded: the next re-stamp closes it.",
            pairKey, PortalWalkThrough.OPEN_AFTER_TICKS, reason);
        // Said to whoever is in EITHER corridor: the pair gave up at both ends, and the player who
        // is about to meet the open plate may be standing in the end that was working.
        for (ServerPlayer player : players) {
            for (CorridorSite each : sites) {
                if (!each.layout().insideCorridor(player.getX() - each.originX(),
                        player.getY() - originY, player.getZ() - originZ)) {
                    continue;
                }
                // The breakage this life's tally reports at death, once per door per player.
                PortalConnectionStats.noteBroken(player.getUUID(),
                    PortalCarriageRole.corridorIndexOf(pairKey, each.role()), reason);
                player.displayClientMessage(Component.translatable(WALK_THROUGH_MESSAGE), true);
            }
        }
    }

    /**
     * Move every player this pairing says is on the wrong side of its midpoint.
     *
     * <p>{@code copyOnly} is the guard {@link PortalExitTransit} exists to describe: an extra
     * corridor's frame covers the carriage as well, and a player standing on the train sits inside
     * every copy's frame at once. Without it they would be flung to a different copy every tick.</p>
     *
     * <p>{@code tile} is where this pairing's twin half stands — {@code BASE} for the original, the
     * copy's anchor for a copy. Coming out through it binds the player to it, so the way back in
     * leads where they came out; see {@link PortalExitBindings}.</p>
     */
    private static void swapPlayers(ServerLevel level, List<ServerPlayer> players,
                                    PortalFrames frames, int carriageIndex, int pairKey,
                                    PortalStructure structure, CarriageDims dims,
                                    PortalCarriageRole role, PortalRoomTiling.Tile tile,
                                    boolean copyOnly) {
        for (ServerPlayer player : players) {
            double px = player.getX(), py = player.getY(), pz = player.getZ();
            if (copyOnly && !PortalExitTransit.inCopy(frames, px, py, pz)) continue;

            // Measured before any of the refusals below, and deliberately: the lighting hold is
            // about where the player is standing, not about whether this tick's swap is allowed to
            // fire. A corridor that is severed, on cooldown or waiting for chunks is still a
            // corridor being walked down, and taking its lighting away would be a tell.
            noteCrossing(player, frames.crossingIntensityAt(px, py, pz));

            // Walking IN goes to whichever copy this player last came out of, when that copy is
            // still standing. Resolved per player and re-checked every time, so a retired copy or a
            // relocated structure quietly falls back to the original twin rather than dropping
            // somebody into rock. Never applied to a copy's own frame: a copy is only a way out.
            PortalFrames.Origin boundTwin = copyOnly ? null : PortalExitBindings.twinFrameFor(
                level, structure, dims, player.getUUID(), pairKey, role);

            // Where this player would land if they crossed right now — the counterpart position, not
            // the swap decision, so it is answered on BOTH sides of the midpoint and for the whole
            // walk rather than only on the tick the swap fires. That tick is far too late to be worth
            // telling a renderer about; see net/PortalPrewarmPacket.
            notePrewarm(player, frames.redirectedTo(frames.mirror(px, py, pz), boundTwin));

            // Asked BEFORE the passenger and cooldown tests, which it did not used to be. Nothing
            // about the order changes what happens — all three merely skip the player — but it
            // changes what gets logged: every refusal below is now about somebody the rule actually
            // wanted to move, so a player merely walking past a corridor is silent, and a line in
            // the log always means a swap that should have fired and did not.
            // The FACING rule, not the midpoint one: a player belongs in whichever copy has a real
            // door in the direction they are looking (PortalFacing). PortalEntityTransit still runs
            // everything else through frames.requiredMove — a mob's yaw is its pathfinding's
            // business and a thrown pearl's tracks nothing at all.
            PortalFrames.Move move = frames.redirectedTo(
                frames.requiredMoveFacing(px, py, pz, player.getYRot()), boundTwin);
            if (move == null) continue;

            // Every diagnostic below is wrapped in its own `due` test rather than handed a message to
            // throw away. See PortalSwapDiagnostics#due: it is what keeps these lines costing nothing
            // on the tick after the first one, which is what lets them stay switched on.
            UUID id = player.getUUID();

            if (player.isPassenger()) {
                if (PortalSwapDiagnostics.due(level, PortalSwapDiagnostics.Reason.PASSENGER, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.PASSENGER,
                        player.getName().getString(),
                        "carriage=" + carriageIndex
                            + " riding=" + player.getVehicle().getType().toShortString());
                }
                continue;
            }
            if (onCooldown(player, level.getGameTime(), move.byFacing())) {
                if (PortalSwapDiagnostics.due(level, PortalSwapDiagnostics.Reason.COOLDOWN, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.COOLDOWN,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " until=" + COOLDOWNS.get(id)
                            + " now=" + level.getGameTime());
                }
                continue;
            }

            // A one-way room's entrance does not lead back to the train: once across its portal the
            // traveller stays in the twin, facing its plugged dummy door, and has to find the exit.
            // Deliberately kept out of REFUSED_THIS_TICK and the connection stats — this is the room
            // working as authored, and counting it would have PortalWalkThrough open the centre
            // plate and close both ends as though the pair were broken. See PortalRoomEntrance.
            if (structure.settings().entrance().blocksMove(move.toFrame(), role, copyOnly)) {
                if (PortalSwapDiagnostics.due(
                        level, PortalSwapDiagnostics.Reason.ONE_WAY_ENTRANCE, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.ONE_WAY_ENTRANCE,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " pair=" + pairKey
                            + " room=" + structure.roomName());
                }
                continue;
            }

            // A pair whose shell has been broken open past the midpoint no longer takes anyone in,
            // at EITHER of its corridors. Only inbound: a move back to the carriage is never gated,
            // so nobody who is already in the room can be shut out of the train. See PortalSever.
            if (PortalSever.blocksMove(move.toFrame(),
                PortalSever.isSevered(level, pairKey))) {
                // A breakage the player sees, whatever the design says about it — once per door.
                if (!copyOnly) {
                    PortalConnectionStats.noteBroken(id, carriageIndex,
                        PortalSwapDiagnostics.Reason.SEVERED.name());
                }
                if (PortalSwapDiagnostics.due(level, PortalSwapDiagnostics.Reason.SEVERED, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.SEVERED,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " pair=" + pairKey
                            + " — the two blocks between the pair's doors are open instead, so the "
                            + "group can be walked straight through; '/dungeontrain portal severed "
                            + "clear' repairs it");
                }
                continue;
            }

            // Nor does one that has given up — the transient twin of the above. Something this
            // pair's swap could not do anything about kept refusing, so PortalWalkThrough opened
            // the plate between its doors and the group is a walk-through for now. Closing BOTH
            // ends is the point: the refusal that started the episode is about one role's own
            // destination, and letting the other end go on taking people into a room whose way in
            // is a dead end is the half-working portal this exists to remove. It lapses on its own
            // once the refusals stop, and nothing is recorded.
            if (PortalSever.blocksMove(move.toFrame(), PortalWalkThrough.isOpen(pairKey))) {
                if (!copyOnly) {
                    PortalConnectionStats.noteBroken(id, carriageIndex,
                        PortalSwapDiagnostics.Reason.PAIR_GAVE_UP.name());
                    // Re-armed, or the episode would lapse the moment it started refusing on its
                    // own behalf: with the swap gated here, the reasons that opened it never get
                    // asked again while the player keeps walking into it.
                    REFUSED_THIS_TICK.putIfAbsent(pairKey,
                        PortalSwapDiagnostics.Reason.PAIR_GAVE_UP);
                }
                if (PortalSwapDiagnostics.due(level, PortalSwapDiagnostics.Reason.PAIR_GAVE_UP, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.PAIR_GAVE_UP,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " pair=" + pairKey
                            + " — walk the group straight through; it reconnects by itself when "
                            + "whatever was refusing stops, or when the group is next re-stamped");
                }
                continue;
            }

            // Nor into a corridor the world has not got loaded. The original twin is safe by
            // construction — it sits in the carriage's own chunk columns — but a pair that stood its
            // exit beside another tile, or a player bound to a copy, can be sent somewhere a long way
            // off. Refusing means they walk through the carriage as though it were an ordinary one;
            // teleporting them anyway means dropping them through a floor that has not arrived.
            PortalFrames.Origin destination = boundTwin != null ? boundTwin : frames.twin();
            if (move.toFrame() == PortalFrames.FRAME_TWIN
                && !PortalExitBindings.corridorLoaded(level, destination, dims, structure.kind())) {
                if (PortalSwapDiagnostics.due(
                        level, PortalSwapDiagnostics.Reason.TWIN_NOT_LOADED, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.TWIN_NOT_LOADED,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " twin=(" + fmt(destination.x()) + ", "
                            + fmt(destination.y()) + ", " + fmt(destination.z()) + ")"
                            + (boundTwin != null ? " (bound copy)" : " (original)")
                            + " carriage now at (" + fmt(frames.carriage().x()) + ", "
                            + fmt(frames.carriage().y()) + ", " + fmt(frames.carriage().z()) + ")");
                }
                if (!copyOnly) {
                    REFUSED_THIS_TICK.putIfAbsent(pairKey,
                        PortalSwapDiagnostics.Reason.TWIN_NOT_LOADED);
                }
                continue;
            }

            // Never below the destination's floor surface — the two frames' block grids differ by the
            // ship's fractional pose, and landing a fraction inside a twin that hangs in open air
            // drops them through it. Never pulled DOWN to it either: this used to snap anyone the
            // server thought was on the ground, and for a rider on a Sable carriage that flag is
            // wrong often enough that a player swapped mid-jump landed on the room's floor.
            double targetY = Math.max(move.y(), frames.floorSurfaceY(move.toFrame(), boundTwin));

            // Last line of defence: never put anybody where there is nothing to stand on. The
            // guards above establish that the destination corridor is not severed and its chunks
            // are present, but "loaded" is not "stamped" — corridorLoaded only asks hasChunk, so a
            // loaded-but-empty destination sails through it and the player is dropped into the
            // basement void. Refusing turns that into the portal briefly doing nothing.
            //
            // TWIN only, and not because the carriage side is trusted: a carriage corridor's blocks
            // live in the ship's LevelPlot, not the world, so a world read at those coordinates
            // reports the empty air the train is passing through and would refuse every legitimate
            // way back onto the train. The twin is stamped into the world proper, so the read means
            // what it says there.
            if (move.toFrame() == PortalFrames.FRAME_TWIN
                && !landingSupported(level, move.x(), targetY, move.z())) {
                if (PortalSwapDiagnostics.due(level, PortalSwapDiagnostics.Reason.NO_LANDING, id)) {
                    PortalSwapDiagnostics.refused(PortalSwapDiagnostics.Reason.NO_LANDING,
                        player.getName().getString(),
                        "carriage=" + carriageIndex + " landing=(" + fmt(move.x()) + ", "
                            + fmt(targetY) + ", " + fmt(move.z()) + ") — chunks are loaded but empty "
                            + "for " + LANDING_SUPPORT_DEPTH
                            + " blocks down. Leaving them where they are.");
                }
                if (!copyOnly) {
                    REFUSED_THIS_TICK.putIfAbsent(pairKey, PortalSwapDiagnostics.Reason.NO_LANDING);
                }
                continue;
            }

            // Nobody stands in a room that is still being written: what is left lands now, in the
            // tick they cross.
            if (move.toFrame() == PortalFrames.FRAME_TWIN) {
                games.brennan.dungeontrain.portal.PortalChunkDimension.finishAround(level, dims, pairKey, structure,
                    net.minecraft.util.Mth.floor(move.x()), net.minecraft.util.Mth.floor(move.z()));
            }

            // Coming out: remember which copy of the room they left from. BASE clears the binding,
            // so a trip back through the original twin puts them at the start again — which is what
            // a player who deliberately walked back to it has asked for.
            if (move.toFrame() == PortalFrames.FRAME_CARRIAGE) {
                PortalExitBindings.bind(player.getUUID(), pairKey, tile);
                // Asked before anything below can thaw it: a train that is standing still for this
                // room keeps standing until this player is aboard. From a far exit copy their client
                // has neither the chunks nor the carriage yet, and a train that started this tick
                // would slide out from under them. See PortalArrivalHold.
                UUID trainId = PortalTrainFreeze.trainIdOf(pairKey);
                if (TrainMotionFreeze.isFrozen(trainId)) {
                    PortalArrivalHold.noteArrival(player, trainId, level.getGameTime());
                }
                // Back to being somebody who can see the train. While they were in the room their
                // carriages may have been parked (PhysicsFreezeController counts a secluded tracker
                // as nobody); wake the one they are stepping onto now rather than on the next
                // reconcile, and stop counting them as secluded so that reconcile agrees.
                PortalTrainFreeze.noteLeftRoom(player);
                games.brennan.dungeontrain.ship.sable.PhysicsFreezeController.thaw(
                    PortalPairResidency.groupFor(pairKey));
                // How far this way out is from the way in — measured from where they are standing
                // NOW, before the teleport, because that is the exit corridor's position rather than
                // the carriage's. Empty for a player whose way in we never saw (logged in inside a
                // room, or joined after the trip began), which earns nothing rather than guessing.
                PortalTripTracker.noteExited(player.getUUID(), px, pz)
                    .ifPresent(metres -> AchievementEvents.notifyPortalExitDistance(player, metres));
            } else {
                // Going in: where they land is the way in every later exit is measured against.
                PortalTripTracker.noteEntered(player.getUUID(), pairKey, move.x(), move.z());
                // Going in: leave a trail, so whatever is following a second behind arrives where
                // this player did rather than at the original twin. A follower is by definition
                // behind, so by the time it crosses, this player is no longer here to be asked.
                PortalExitBindings.noteInbound(pairKey, role, player.getUUID(), level.getGameTime());
            }

            // Walking IN is the connection that counts: the portal did what it is for. Walking out
            // and the copies' exits are ways back, not crossings.
            if (move.toFrame() == PortalFrames.FRAME_TWIN && !copyOnly) {
                PortalConnectionStats.noteConnected(player.getUUID());
                // A visit, for a group whose sub-variants are ordered or change after the Xth one.
                // Not for a room copied from another world: that pair counts nothing of its own.
                if (!games.brennan.dungeontrain.portal.PortalTurnedCopies.isCopy(level, pairKey)) {
                    games.brennan.dungeontrain.portal.PortalRoomVisits.onEntered(player, pairKey, structure.roomName());
                }
            }
            // Going in, the client must know it is inside before it learns where it is. See
            // sendDepthAhead.
            if (move.toFrame() == PortalFrames.FRAME_TWIN) {
                sendDepthAhead(player, dims, structure,
                    DungeonTrainWorldData.get(level).getTrainY());
            }
            player.connection.teleport(move.x(), targetY, move.z(),
                player.getYRot(), player.getXRot(), RELATIVE_ALL);
            // Off the train and into a room that is not moving: the carriage's own motion is no
            // longer theirs to keep. Sable holds it on the entity outside deltaMovement (an
            // inherited velocity plus a tracking sub-level — see SableEntityCarry), so their own
            // walking is untouched by this. Shed here for the server's view; the client sheds its
            // own copy on the packet below, which is the one the player actually feels. Nothing is
            // done on the way back — Sable picks a player up again by itself (client/SpawnDeckHold
            // waits for exactly that).
            boolean leftCarrier = move.toFrame() == PortalFrames.FRAME_TWIN;
            String shed = leftCarrier ? SableEntityCarry.shed(player) : "-";
            if (leftCarrier) {
                // And watch what happens next: a twin is stamped into the static world, so anything
                // still moving them after this instant is something the swap has not accounted for.
                // See PortalSwapDrift.
                PortalSwapDrift.noteArrival(player, carriageIndex);
            } else {
                // Back on the train, being carried is the point — close the window before it counts.
                PortalSwapDrift.noteDeparture(player);
            }
            // Straight after the position, so the client's renderer knows this frame is the one to
            // finish its occlusion rebuild on — without it the twin's sections, culled behind sealed
            // bedrock, are missing from the frame the player arrives in and it flashes (see
            // client/portal/ClientPortalSwap) — and so the client sheds the carry after
            // handleMovePlayer has kept the momentum the relative teleport preserved.
            PacketDistributor.sendToPlayer(player, new PortalSwapPacket(leftCarrier));
            // Back onto the train: the client may not have this carriage yet. Out of a far exit
            // copy it arrives four or five ticks after the player does, and until then they fall
            // through the deck they were put on and land on the track bed under it, where nothing
            // ever carries them (repro, 24 Oct 2026). Hold them at the deck surface until Sable
            // picks them up; for a carriage the client already has, that is a tick or two.
            if (!leftCarrier) {
                DungeonTrainNet.sendTo(player, new SpawnDeckHoldPacket(
                    frames.floorSurfaceY(PortalFrames.FRAME_CARRIAGE, boundTwin),
                    SpawnDeckHoldPacket.DEFAULT_HOLD_TICKS));
            }
            COOLDOWNS.put(player.getUUID(), level.getGameTime() + SWAP_COOLDOWN_TICKS);
            LAST_SWAP.put(player.getUUID(), level.getGameTime());

            // The runway on the end: how many ticks the destination had been standing when somebody
            // walked into it. A swap that flashed and one that did not read identically otherwise, and
            // this is the difference between them — the client cannot build a room that was still
            // being written. Only meaningful going IN; the carriage was never stamped for this trip.
            Long stampedAt = STAMPED_AT.get(pairKey);
            String runway = move.toFrame() != PortalFrames.FRAME_TWIN || stampedAt == null
                ? ""
                : " twin standing " + (level.getGameTime() - stampedAt) + " ticks";
            // What was shed is logged alongside the move for the same reason: the correction is
            // invisible when it works and indistinguishable from never having run when it does not.
            LOGGER.info("[DungeonTrain] Portal carriage swap: player={} carriage={}{} → {} ({}, {}, {}) → ({}, {}, {}){} shed carrier {}",
                player.getName().getString(), carriageIndex, copyOnly ? " (exit copy)" : "",
                move.toFrame() == PortalFrames.FRAME_TWIN ? "TWIN" : "CARRIAGE",
                fmt(px), fmt(py), fmt(pz), fmt(move.x()), fmt(targetY), fmt(move.z()), runway, shed);
        }
    }

    /**
     * Record a corridor hold for this player, keeping the strongest one offered this tick.
     *
     * <p>{@code 0} is not recorded at all: an entry means "this player is in a corridor", and a
     * frame that merely contains someone without holding anything should not stop
     * {@link #dispatchCrossing} from sending them the zero they are owed.</p>
     */
    private static void noteCrossing(ServerPlayer player, double intensity) {
        if (intensity <= PortalCrossingLight.OFF) return;
        CROSSING_THIS_TICK.merge(player.getUUID(), intensity, Math::max);
    }

    /**
     * Only the entities actually standing in the copy, never the carriage half its frame also covers.
     *
     * <p>The entity equivalent of {@code swapPlayers}' {@code copyOnly}: a villager riding the train
     * is inside every copy's frame, and left in the list it would be carried down into a corridor at
     * the bottom of the world.</p>
     */
    private static List<Entity> inCopyOnly(PortalFrames copy, List<Entity> occupants) {
        List<Entity> out = new ArrayList<>(occupants.size());
        for (Entity entity : occupants) {
            if (PortalExitTransit.inCopy(copy, entity.getX(), entity.getY(), entity.getZ())) {
                out.add(entity);
            }
        }
        return out;
    }

    /**
     * The height the world's twin lanes are spaced on.
     *
     * <p>The lane has to be picked before the structure is planned — it is where the plan gets
     * stamped — so this cannot be the pair's own room. It is the tallest room the world knows how to
     * stamp instead, held down to what the basement can stand up, which is the one number every pair
     * can agree on. See {@code PortalRoomSizes.tallestKnown} for what a taller room costs.</p>
     *
     * <p>The corridor floors it: a twin is a room <b>and</b> two corridors, so a world whose
     * carriages are taller than every authored room still spaces its lanes on the corridor.</p>
     */
    private static int laneStructureHeight(CarriageDims dims, PortalTwinRegion region) {
        return Math.min(
            PortalTwinLanes.maxStructureHeight(region.base(), region.ceiling()),
            tallestWanted(dims));
    }

    /**
     * The tallest structure this world would stamp given a region deep enough for it — the lane
     * spacing before any region holds it down.
     *
     * <p>Asked before a region is chosen, because choosing one means asking whether it can stand this
     * up: an attic too shallow for a full-height structure would hand out lanes that every pair then
     * failed the fit gate on. See {@link PortalTwinSpace#regionFor}.</p>
     */
    private static int tallestWanted(CarriageDims dims) {
        return Math.max(dims.height(), PortalRoomSizes.tallestKnown(dims));
    }

    /**
     * Whether a structure standing on {@code twinY} keeps clear of the train — which is a different
     * question at each end of the world.
     *
     * <p>In the basement the twin is under the carriage and must stay under it. In the attic it is
     * over the carriage, above a bedrock lid the train runs beneath, and must clear the carriage's own
     * roof. The point either way is that a player crossing meets the structure and never the train.</p>
     */
    private static boolean clearOfTheTrain(PortalTwinRegion region, int twinY, int structureTop,
                                           double carriageY, CarriageDims dims) {
        boolean overhead = twinY >= carriageY;
        return overhead ? twinY > carriageY + dims.height() : structureTop < carriageY;
    }

    /**
     * Whether any chunk column {@code planned} would occupy still has an upside-down mirror plan
     * queued against it.
     *
     * <p>The plan is computed from a pristine snapshot of the column and replayed later, so it does
     * not merge with anything written in between — it simply restates what the column held before the
     * structure arrived. Stamping ahead of one loses the room.</p>
     */
    private static boolean mirrorPending(ServerLevel level, PortalStructure planned,
                                         CarriageDims dims) {
        java.util.Set<Long> pending = DungeonTrainWorldData.get(level).pendingMirrorChunks();
        if (pending.isEmpty()) return false;
        BoundingBox box = PortalCarriageBuilder.footprintOf(level, planned, dims);
        for (int cx = SectionPos.blockToSectionCoord(box.minX());
             cx <= SectionPos.blockToSectionCoord(box.maxX()); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(box.minZ());
                 cz <= SectionPos.blockToSectionCoord(box.maxZ()); cz++) {
                if (pending.contains(ChunkPos.asLong(cx, cz))) return true;
            }
        }
        return false;
    }

    /** The player nearest {@code (originX, originZ)} on the horizontal, or null with nobody about. */
    private static ServerPlayer nearestRider(List<ServerPlayer> players, double originX, double originZ) {
        ServerPlayer nearest = null;
        double best = Double.MAX_VALUE;
        for (ServerPlayer player : players) {
            double dx = player.getX() - originX;
            double dz = player.getZ() - originZ;
            double distanceSq = dx * dx + dz * dz;
            if (distanceSq < best) {
                best = distanceSq;
                nearest = player;
            }
        }
        return nearest;
    }

    /**
     * Start sampling a pair's chunk dimension terrain once a player is within confirm range, from
     * the same inputs {@link #ensureStructure} will plan it with, or from the room an evicted pair
     * kept. Once per pair: {@link games.brennan.dungeontrain.portal.PortalChunkPrefetch}.
     */
    private static void prefetchChunkRoom(ServerLevel level, List<ServerPlayer> players, CarriageDims dims,
                                          int pairKey, double anchorX, double originY, double originZ) {
        if (games.brennan.dungeontrain.portal.PortalChunkPrefetch.asked(pairKey)) return;
        if (!anyPlayerWithin(players, anchorX, originY, originZ, CONFIRM_RANGE)) return;
        ServerPlayer rider = nearestRider(players, anchorX, originZ);
        double distance = rider == null ? -1 : Math.sqrt(rider.distanceToSqr(anchorX, originY, originZ));
        games.brennan.dungeontrain.portal.PortalRoomParty party =
            partyFor(level, players, dims, pairKey, anchorX, originZ);
        PortalStructure evicted = EVICTED.get(pairKey);
        if (evicted != null) {
            if (evicted.settings().mode().generatesTerrain()) {
                games.brennan.dungeontrain.portal.PortalChunkPrefetch.askFor(
                    level, pairKey, evicted.roomName(), distance);
            }
            return;
        }
        games.brennan.dungeontrain.portal.PortalChunkPrefetch.ask(level, pairKey,
            GateContext.forCarriageAtWorldX(level, Mth.floor(anchorX), pairKey, dims.length()),
            ownShelfBoostFor(level, party, pairKey), party, distance);
    }

    /**
     * Whether {@code pairKey} rolls its room with the own-books library weighted up — see
     * {@link games.brennan.dungeontrain.portal.PortalOwnShelves}.
     *
     * <p>True when a rider with the train has written a book this run and not yet walked
     * into a library of their own since, and — because that
     * flag is in memory only and {@link #STRUCTURES} does not outlive the session — for any pair
     * that was stamped that way before. Without the second half a restart would re-roll a standing
     * library as whatever the un-boosted lottery says, under a player who logged out inside it.</p>
     */
    private static boolean ownShelfBoostFor(ServerLevel level,
                                            games.brennan.dungeontrain.portal.PortalRoomParty party,
                                            int pairKey) {
        if (DungeonTrainWorldData.get(level).isOwnShelfPair(pairKey)) return true;
        return party.ownShelfBoostPending();
    }

    /**
     * Everyone {@code pairKey}'s room is rolled for: the players with its train. See
     * {@link games.brennan.dungeontrain.portal.PortalRoomParty}.
     */
    private static games.brennan.dungeontrain.portal.PortalRoomParty partyFor(
            ServerLevel level, List<ServerPlayer> players, CarriageDims dims, int pairKey,
            double originX, double originZ) {
        return games.brennan.dungeontrain.portal.PortalRoomParty.gather(level, players, pairKey, originX, originZ,
            player -> portalStructurePairKey(dims, player.getX(), player.getY(), player.getZ()));
    }

    /**
     * The twin for this carriage, stamping it if there is none yet or the carriage has rolled out of
     * the chunk columns the old one sits in — which is the condition the crossing's seamlessness
     * depends on, so it is also exactly when a fresh one is worth the block writes.
     */
    private static PortalStructure ensureStructure(ServerLevel level, List<ServerPlayer> players,
                                                   CarriageDims dims, int pairKey,
                                                   double originX, double originY, double originZ,
                                                   int groupSize) {
        PortalStructure existing = STRUCTURES.get(pairKey);
        int travelSign = noteTravel(pairKey, originX);

        // Same chunk columns as the carriage — that is what keeps the destination loaded — but in the
        // sealed space outside the world rather than a fixed height above the train, and on a per-pair
        // Y lane so two pairs cannot stamp into each other. Which sealed space depends on where the
        // carriage is: the basement under the bedrock ordinarily, the attic over the inverted lid
        // inside the upside-down band, where the basement is the half of the world that hangs open.
        PortalTwinRegion region =
            PortalTwinSpace.regionFor(level, Mth.floor(originX), tallestWanted(dims));
        int laneOf = laneStructureHeight(dims, region);
        int twinY = PortalTwinLanes.twinFloorY(
            region.base(), region.ceiling(), pairKey, groupSize, laneOf);
        BlockPos wanted = BlockPos.containing(originX, twinY, originZ);

        // Which room this pair rolls, and how big it is.
        //
        // A pair rolls its room ONCE, gated on where its entry carriage was when it first needed one:
        // the Diff-Level and dimension of that carriage decide which rooms (and which of their
        // sub-variants) are eligible, exactly as they do for a carriage or a track tile. A relocation
        // deliberately does NOT re-plan — the gate context travels with the train, so re-planning
        // further down the track could swap a player's room for a different one mid-visit. Relocating
        // keeps the room and the mode it was built with and only moves them.
        // A pair evicted by another one's stamp keeps the room it rolled, the same as a relocation.
        PortalStructure evicted = existing == null ? EVICTED.get(pairKey) : null;
        // The one input to the roll that is not the seed, the key or the gate: who it is rolled for,
        // which is everyone with the train. Whether one of them has written a book this run makes a
        // library of their own books a likelier answer. Asked only for a pair that is actually rolling.
        // A pair that has never stood a room may have been handed another world's, turned, to stand
        // in place of its own: then it is planned from that and never rolls. See PortalTurnedCopies.
        boolean roomless = existing == null && evicted == null;
        if (!roomless) games.brennan.dungeontrain.portal.PortalTurnedCopies.alreadyRoomed(pairKey);
        PortalStructure copied = roomless
            ? games.brennan.dungeontrain.portal.PortalTurnedCopies.planFor(level, dims, wanted, pairKey, region)
            : null;
        boolean rolling = roomless && copied == null;
        games.brennan.dungeontrain.portal.PortalRoomParty party = rolling
            ? partyFor(level, players, dims, pairKey, originX, originZ)
            : games.brennan.dungeontrain.portal.PortalRoomParty.NONE;
        boolean ownShelfBoost = rolling && ownShelfBoostFor(level, party, pairKey);
        PortalStructure planned = existing != null ? existing.movedTo(wanted)
            : evicted != null ? evicted.movedTo(wanted)
            : copied != null ? copied
            : PortalCarriageBuilder.planStructure(level, dims, wanted, pairKey, region,
                GateContext.forCarriageAtWorldX(level, Mth.floor(originX), pairKey, dims.length()),
                ownShelfBoost, party);

        // A pair whose room could not be planned yet — a chunk dimension still sampling its terrain
        // is the only thing that answers null. It keeps whatever it had (nothing, the first time
        // round) and is asked again next tick, the same shape as the mirror wait below.
        if (planned == null) {
            NO_TWIN_WHY.put(pairKey, "still sampling the ground its room is cut from");
            return existing;
        }

        // A world too shallow to hold the structure between its floor and the carriage gets no twin,
        // rather than one stamped through the train — or, in a world with a basement, one that would
        // push up through the bedrock into terrain a player could walk into.
        int structureHeight = Math.max(dims.height(), planned.roomSize().getY());

        // Planning is what loads the room's template, so a room taller than anything seen so far can
        // only be measured now — after its lane was picked on the spacing that room had not yet
        // widened. Re-pick on what it actually turned out to be, or this one structure stands in the
        // floor of the lane above. Every pair chosen after this one already spaces on the new height:
        // planning put the template's size in PortalRoomSizes on its way past.
        if (structureHeight > laneOf) {
            twinY = PortalTwinLanes.twinFloorY(
                region.base(), region.ceiling(), pairKey, groupSize, structureHeight);
            wanted = BlockPos.containing(originX, twinY, originZ);
            planned = planned.movedTo(wanted);
        }

        // twinY is where the structure's BOX goes; the origin is its CORRIDOR LANE, and those stopped
        // being the same row when a room gained a movable doorway. A door-height offset is spent
        // downward — PortalRoomLayout.roomOrigin drops the room's own floor below the lane — so a
        // structure stamped with its lane on the lane floor hung its room into the lane beneath it,
        // and in lane 0 out of the bottom of the world, where setBlock is a silent no-op and the
        // author's lowest rows were simply never written. Lifting the lane by the offset stands the
        // ROOM on the lane floor instead, which is the span PortalTwinLanes.laneHeight sizes a lane
        // for and exactly what every room without an offset already occupied. So every fit test below
        // — the train clearance, the build ceiling, fitsUnderWorld — still reads twinY and is still
        // asking about the whole structure.
        //
        // The exit corridor cannot escape that box either: exitDoorDeltaY is bounded below by this
        // same clamped offset, so the lowest an exit corridor can stand is the room's own floor.
        int doorLift = PortalRoomLayout.clampDoorHeightOffset(
            dims, planned.roomSize().getY(), planned.settings().doorHeightOffset().value());
        if (doorLift > 0) {
            wanted = BlockPos.containing(originX, twinY + doorLift, originZ);
            planned = planned.movedTo(wanted);
        }

        int structureTop = twinY + structureHeight;
        if (!clearOfTheTrain(region, twinY, structureTop, originY, dims)
            || structureTop > level.getMaxBuildHeight() - CEILING_MARGIN
            || !PortalTwinLanes.fitsUnderWorld(
                region.base(), region.ceiling(), twinY, structureHeight)) {
            NO_TWIN_WHY.put(pairKey, "its room '" + planned.roomName() + "' (" + structureHeight
                + " tall) does not fit between that floor and that ceiling");
            return existing;
        }

        // Horizontal drift alone used to decide this, back when every twin in a world shared one
        // height. A carriage crossing into (or out of) the upside-down band changes regions without
        // moving an inch horizontally, and a structure left in the old region is a structure hanging
        // in the open — so a lane change is as good a reason to re-stamp as a drift.
        // How far is far enough follows what the nearby players actually have loaded, and the room's
        // own width — see PortalTwinDrift. Render distance 2 to 4 keeps the old 24.
        double allowance = PortalTwinDrift.allowance(
            nearbyViewDistance(level, players, originX, originZ),
            Math.max(planned.roomSize().getX(), planned.roomSize().getZ()));
        DRIFT_ALLOWANCE.put(pairKey, allowance);
        double drift = existing == null ? 0.0 : horizontalDistance(existing.origin(), originX, originZ);
        if (existing != null
            && existing.origin().getY() == wanted.getY()
            && drift <= allowance) {
            return existing;
        }

        // Laid ahead of the carriage in its direction of travel, so the train rolls up to it, under
        // it and past it before it drifts out again: twice the distance per stamp, never further than
        // the allowance on either side. Not across a twin-region edge (the upside-down band): the
        // room would stand in a sealed space the carriage is not over, so it is laid level instead.
        // A relocation only: a first stamp is for somebody already walking up to the carriage, and
        // laying it a few chunks ahead would only make it wait on chunks further from them.
        double lead = existing == null ? 0.0 : PortalTwinDrift.lead(allowance, travelSign);
        if (lead != 0.0) {
            PortalTwinRegion ahead = PortalTwinSpace.regionFor(
                level, Mth.floor(originX + lead), tallestWanted(dims));
            if (ahead.equals(region)) {
                wanted = wanted.offset(Mth.floor(originX + lead) - Mth.floor(originX), 0, 0);
                planned = planned.movedTo(wanted);
            }
        }

        // Not into a chunk whose mirror is still queued. The upside-down mirror defers its plan until
        // a chunk's 3×3 is complete, and applying one clears everything above the lid — including a
        // structure stamped in between. The plan was computed off a pristine snapshot, so it would
        // overwrite rather than merge. Waiting costs a few ticks; the alternative is a room that
        // silently evaporates. Same shape as the tiler wait below.
        if (PortalTwinSpace.isAttic(level, region) && mirrorPending(level, planned, dims)) {
            NO_TWIN_WHY.put(pairKey, "waiting for the upside-down mirror of its chunks");
            return existing;
        }

        // Already standing exactly where the plan wants it. Nothing below would move a block, but it
        // would erase the room and lay an identical one back down in its place — a second placement
        // over the first, which is the shape of the bug this whole change is about. Cheap, and it
        // holds whatever a future caller decides to measure drift against.
        if (existing != null && existing.origin().equals(wanted)) {
            return existing;
        }

        // Not into a chunk still generating: the stamp's first read would block the whole server until
        // it was done. Up here, ahead of the erase, so a wait leaves the old structure standing.
        if (!PortalCarriageBuilder.footprintReady(level, planned, dims)) {
            NO_TWIN_WHY.put(pairKey, "waiting for the chunks it stands in to generate");
            return existing;
        }

        // Not while the strangers' tribute rooms this world picked are still being read back in: the
        // moment it has them, this pair stands the same one again.
        if (existing == null && games.brennan.dungeontrain.portal.tribute.TributeRooms.TEMPLATE.equals(planned.roomName())
            && !games.brennan.dungeontrain.portal.tribute.FoundTributeRooms.ready()) {
            NO_TWIN_WHY.put(pairKey, "waiting for this world's found tribute rooms");
            return existing;
        }

        // Far enough to want a new one, but not while copies of the room are still standing: the
        // erase below would have to sweep all of them in a single tick. The tiler is shedding them a
        // few per tick, faster than the train can travel the drift distance, so this waits rather
        // than pays. Correctness does not depend on it — eraseTwin covers the tiled bounds either
        // way — but a hitch would be felt.
        if (existing != null && !PortalRoomTiler.drainedEnoughToRestamp(existing)) {
            return existing;
        }

        // Not on top of another pair. Lanes keep neighbouring pairs apart, but a pair the train left
        // behind long ago keeps standing in its lane, and one in the same lane can be relocated right
        // onto it: the two rooms merge, a Void room shows the old one's bedrock where its void
        // should be, and the old pair — still claiming the space — pulls the player out as stranded.
        if (!clearOverlapping(level, dims, pairKey, planned)) {
            NO_TWIN_WHY.put(pairKey, "another pair's room in use stands where it would go");
            return existing;
        }

        // Clear the outgoing structure rather than leaving it hanging in the sky. Without this the
        // train would trail abandoned corridors, a set every time a pair drifted out of range.
        // Both the carry and the erase read the OLD record, so they cover exactly the box that was
        // written even if the room has since been authored at a different length.
        if (existing != null) {
            // A room standing bare while its terrain is resampled has nothing worth carrying. Read
            // before cancelPour, which forgets it.
            boolean bareShell = games.brennan.dungeontrain.portal.PortalChunkDimension.awaitingResample(pairKey);
            // A drifting room somebody has built in — or one lent by another world — is re-laid as
            // it stands, not re-rolled from the template. Captured while the old blocks are still
            // there, before the erase below; null means the template will do.
            boolean regenerated = regeneratedSinceStamp(level, dims, pairKey, existing);
            boolean captured = !bareShell && !regenerated && (SharedRoomEvents.capturesForRelocation(pairKey)
                || PortalRoomMemory.isTouched(pairKey));
            // A room about to be captured is finished first, so the capture is a whole room and not
            // one still being written. One that is not is simply dropped: the erase takes whatever
            // the pour wrote, and the next site pours the same cached sample afresh — finishing it
            // here was up to a whole 3x3 pour and frame in one tick, for blocks deleted a few lines on.
            if (captured) {
                games.brennan.dungeontrain.portal.PortalChunkDimension.finishPourIfReady(level, dims, pairKey, existing);
            }
            games.brennan.dungeontrain.portal.PortalChunkDimension.cancelPour(pairKey);
            games.brennan.dungeontrain.util.AsyncPerfLog.debug(PERF_LOGGER,
                "[portal.relocate] pair={} room={} drift={} allowance={} captured={} pourFlushed={}",
                pairKey, existing.roomName(), fmt(drift), fmt(allowance), captured, captured);
            games.brennan.dungeontrain.portal.PortalRoomBlob carried;
            if (bareShell) {
                // Re-stamped after its terrain left the cache and not poured yet: the shell is all
                // there is, so lay the room afresh (its terrain is resampled to the same ground).
                carried = null;
            } else if (regenerated) {
                // Its chunks were dropped unsaved after it was stamped and came back as empty
                // basement: a capture now would carry an empty room on and overwrite the good copy in
                // memory. The last copy remembered is the room as it was left.
                carried = recallRemembered(level, pairKey, planned);
                LOGGER.warn("[DungeonTrain] Portal pair {} room '{}' was regenerated since it was stamped — "
                        + "not captured; laying {}", pairKey, existing.roomName(),
                    carried == null ? "the template" : "its remembered copy");
            } else {
                carried = SharedRoomEvents.captureForRelocation(pairKey);
                // Any other room a player has been in is carried the same way, from this world's own
                // memory — otherwise the template re-lays every block they mined and refills every chest.
                if (carried == null) carried = rememberIfTouched(level, dims, pairKey, existing);
                else if (PortalRoomMemory.isTouched(pairKey)) {
                    PortalRoomMemory.remember(level, pairKey, existing.roomName(), carried.snapshot());
                }
            }
            // A tribute room carried as a bare live copy is still its owner's.
            carried = games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry.withOwner(level, pairKey, planned, carried);
            if (carried != null) planned = planned.withBlob(carried);
            // The room's OWN mobs go with the room, before anything is carried: the stamp below rolls
            // and spawns a fresh set for the new site, and clearIntruders spares anything carrying
            // DT's contents tag — so a carried authored mob would simply stand next to its
            // replacement, once per relocation. What the carry is for is the villager or pet a player
            // led in, and that has no pair mark, so it is untouched by this.
            PortalRoomMobs.reapPair(level,
                PortalCarriageBuilder.footprintOf(level, existing, dims), pairKey);
            carryStructureOccupants(level, dims, existing, wanted);
            PortalCarriageBuilder.eraseTwin(level, existing, dims);
        }

        // How long the outgoing one had been standing, before the record of it is replaced. A
        // relocation is where a prewarmed destination is thrown away, so a pair that keeps re-laying
        // itself under an approaching player is the first thing to look at when a swap flashes.
        Long stampedAt = STAMPED_AT.get(pairKey);
        if (existing != null) {
            LOGGER.info("[DungeonTrain] Portal pair {} twin relocated: drift {} > {} after {} ticks "
                    + "standing — its blocks are written again, and any client building it starts over",
                pairKey, fmt(drift), fmt(allowance),
                stampedAt == null ? -1 : level.getGameTime() - stampedAt);
        }

        // The room resolves its stage placeholders for the entry corridor's OWN stage (pairKey is
        // the entry carriage index) — the one recorded when that carriage was stamped, so the twin
        // matches it block for block. The same lookup the tiler uses for every copy, so a copy
        // cannot resolve differently. A pair stamped before the stage was recorded gets one from
        // where its carriage stands now, first.
        PortalCarriageBuilder.recordStageIfUnknown(level, pairKey, dims, Mth.floor(originX));
        String stageId = PortalCarriageBuilder.stageIdFor(level, pairKey, dims);
        // A first stamp may lay another world's copy of the room instead of the template. Drawn
        // here, on the way into the stamp, rather than at plan time: every early return above is a
        // plan that never landed, and a lease taken for one of those is a copy locked away from
        // every other world until it expires. A relocation keeps what it carries.
        // A pair this world already stamped and somebody went into — evicted since, or standing before
        // a restart — comes back as they left it, ahead of any lease: the room is already this
        // world's own.
        // A turned copy handed over this session is in hand already and is all the pair stamps.
        if (existing == null && !planned.stampsFromBlob()) {
            games.brennan.dungeontrain.portal.PortalRoomBlob remembered = games.brennan.dungeontrain.portal.tribute
                .TributeRoomRegistry.withOwner(level, pairKey, planned, recallRemembered(level, pairKey, planned));
            if (remembered != null) {
                planned = planned.withBlob(remembered);
                PortalRoomMemory.markTouched(pairKey);
            } else if (games.brennan.dungeontrain.portal.PortalTurnedCopies.isCopy(level, pairKey)) {
                // A turned copy that is no longer remembered: its template is not turned, so it
                // cannot stand in. The pair forgets the copy and plans a room of its own next tick.
                games.brennan.dungeontrain.portal.PortalTurnedCopies.lost(level, pairKey);
                EVICTED.remove(pairKey);
                NO_TWIN_WHY.put(pairKey, "its copied room is no longer remembered");
                return existing;
            } else {
                planned = PortalCarriageBuilder.withDriftedCopy(level, planned, pairKey, stageId);
                // A home pair stands a player's saved room in place of the bare template.
                planned = games.brennan.dungeontrain.portal.tribute.TributeRoomPlacement.withPlayerRoom(level, planned, pairKey);
            }
        }
        final PortalStructure toStamp = planned;
        games.brennan.dungeontrain.train.StagePlacementScope.run(stageId,
            java.util.OptionalLong.of(games.brennan.dungeontrain.block.flag.FlagRoll.roomKey(level.getSeed(), pairKey)),
            () -> PortalCarriageBuilder.stampPairStructure(level, toStamp, dims, pairKey));
        STRUCTURES.put(pairKey, planned);
        NO_TWIN_WHY.remove(pairKey);
        // Before anything below asks whether this pair stands a copy.
        if (copied != null) games.brennan.dungeontrain.portal.PortalTurnedCopies.onStamped(level, pairKey, planned);
        // Smaller saves must write where the room now stands: DT's stamp is not a player change, and
        // a dropped site comes back as empty basement for the next relocation to carry on.
        games.brennan.dungeontrain.portal.PortalRoomSaveHold.hold(pairKey, structureBox(dims, planned));
        EVICTED.remove(pairKey);
        // Only once the room is standing: a plan abandoned above must not leave a pair marked.
        if (ownShelfBoost) DungeonTrainWorldData.get(level).markOwnShelfPair(pairKey);
        // Same rule for a room rolled through visit rules: remembered, and held for its riders.
        if (rolling) {
            games.brennan.dungeontrain.portal.PortalRoomVisits.onStamped(level, pairKey, planned.roomName(), party);
        }
        OVERLAP_WARNED_AT.remove(pairKey);
        STAMPED_AT.put(pairKey, level.getGameTime());
        // A drifting room is registered once its blocks are down (or, on a relocation, told where
        // it now stands), so an edit a player makes from the next tick on is queued for the relay.
        SharedRoomEvents.onStructureStamped(level, pairKey, planned, dims, stageId);
        games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry.onStructureStamped(level, pairKey, planned, dims);
        // Where the exit stands, but only when it is not the ordinary place. A pair that moved it
        // (PortalRoomExits) is a portal a player has to search, and that is worth being able to see
        // in a log without walking the room — it is also the only outward sign the setting fired.
        String exit = PortalRoomTiling.Tile.BASE.equals(planned.exitTile())
            ? ""
            : ", exit moved to tile " + planned.exitTile().x() + "," + planned.exitTile().z();
        LOGGER.info("[DungeonTrain] Stamped portal pair {} at {} (room '{}' {} long{}, entry carriage at {}, {}, {})",
            pairKey, wanted, planned.roomName(), planned.roomLength(), exit,
            fmt(originX), fmt(originY), fmt(originZ));
        return planned;
    }

    /**
     * Make room for {@code planned}: erase every other pair's structure it would land on, or report
     * that it cannot be stamped yet.
     *
     * <p>Only a pair that is <b>not live</b> and has <b>nobody inside</b> is erased — one the train has
     * left behind. It is not lost: its record moves to {@link #EVICTED} and the next time its carriage
     * wants a twin it is stamped afresh with the same room. A live or occupied pair is never touched;
     * the caller waits instead, which is also what stops two live pairs evicting each other in turn.</p>
     *
     * <p>Both sides are measured with {@link PortalCarriageBuilder#claimOf}, which counts a Void
     * room's swept void as its own — something standing in it is what the player would see.</p>
     */
    private static boolean clearOverlapping(ServerLevel level, CarriageDims dims, int pairKey,
                                            PortalStructure planned) {
        BoundingBox claim = PortalCarriageBuilder.claimOf(level, planned, dims);
        List<Integer> toEvict = new ArrayList<>();
        for (Map.Entry<Integer, PortalStructure> entry : STRUCTURES.entrySet()) {
            int otherKey = entry.getKey();
            if (otherKey == pairKey) continue;
            PortalStructure other = entry.getValue();
            if (!PortalCarriageBuilder.claimsConflict(
                    claim, PortalCarriageBuilder.claimOf(level, other, dims))) {
                continue;
            }
            if (LIVE_PAIRS.contains(otherKey) || anyPlayerInStructure(level.players(), dims, other)) {
                warnOverlapWait(level, pairKey, otherKey);
                return false;
            }
            toEvict.add(otherKey);
        }
        for (int otherKey : toEvict) {
            evictStructure(level, dims, otherKey, pairKey);
        }
        return true;
    }

    /** Erase a left-behind pair's structure and forget everything that described it standing. */
    private static void evictStructure(ServerLevel level, CarriageDims dims, int pairKey, int byPair) {
        PortalStructure structure = STRUCTURES.remove(pairKey);
        if (structure == null) return;
        games.brennan.dungeontrain.portal.PortalRoomSaveHold.release(pairKey);
        games.brennan.dungeontrain.portal.PortalChunkDimension.cancelPour(pairKey);
        // Its drifting room goes back to the relay with whatever was last built in it — before the
        // erase, while the blocks can still be read. The evicted record keeps the room it rolled but
        // not the copy: a pair that comes back is stamped afresh, as a culled carriage is.
        SharedRoomEvents.onStructureGone(pairKey);
        games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry.onStructureGone(pairKey);
        // Remembered before the erase, so the stamp it gets when its carriage next wants a twin lays
        // the room as it was left. Before the mob reap too: a living mob is part of how it was left.
        // Loaded for a room nobody has been in too, or its mobs turn up later in what stands here next.
        PortalRoomMemory.ensureLoaded(level, structure.roomOrigin(dims, PortalCarriageBuilder.layoutFor(dims, structure.kind())),
            structure.roomSize(), "portal pair " + pairKey + "'s room '" + structure.roomName() + "'");
        // Pets a save cannot hold leave first; any still here after it were not saved, and leave too.
        net.minecraft.world.level.levelgen.structure.BoundingBox whole =
            PortalCarriageBuilder.footprintOf(level, structure, dims);
        PortalRoomMobs.sendStandingPetsHome(level, whole, "a room being erased");
        rememberAndLeave(level, dims, pairKey, structure);
        PortalRoomMobs.sendPetsHome(level, whole, "a room being erased");
        PortalRoomMobs.reapPair(level, PortalCarriageBuilder.footprintOf(level, structure, dims), pairKey);
        PortalCarriageBuilder.eraseTwin(level, structure, dims);
        // Its sampled ground goes with it: re-sampled (identically) if the pair is ever needed again.
        games.brennan.dungeontrain.portal.PortalChunkTerrain.forget(pairKey);
        EVICTED.put(pairKey, structure.withBlob(null));
        STAMPED_AT.remove(pairKey);
        LAST_ANCHOR_X.remove(pairKey);
        TRAVEL_SIGN.remove(pairKey);
        DRIFT_ALLOWANCE.remove(pairKey);
        PortalWalkThrough.forget(pairKey);
        PortalRoomRescue.forget(pairKey);
        PortalCarriageRevival.forget(pairKey);
        games.brennan.dungeontrain.portal.PortalRoomLibrarian.forget(pairKey);
        games.brennan.dungeontrain.portal.PortalRoomGravestones.forget(pairKey);
        LOGGER.info("[DungeonTrain] Portal pair {} evicted: pair {} is stamping over the space its "
            + "twin ('{}' at {}) was left standing in — it is stamped afresh when next needed",
            pairKey, byPair, structure.roomName(), structure.origin());
    }

    /**
     * Capture and remember {@code structure}'s room box when a player has been inside it, and hand the
     * capture back as the blob its next stamp should lay; null for an untouched room (its template is
     * what it still is). Chunks that have unloaded are loaded for the read: the eviction that calls this
     * erases the room next and loads them regardless, and a skipped capture meant the room came back
     * from its template (see {@link PortalRoomMemory} "Unloaded chunks").
     */
    private static games.brennan.dungeontrain.portal.PortalRoomBlob rememberIfTouched(
            ServerLevel level, CarriageDims dims, int pairKey, PortalStructure structure) {
        games.brennan.dungeontrain.train.CarriageBlockSnapshot.Captured captured =
            captureIfTouched(level, dims, pairKey, structure);
        return captured == null ? null
            : games.brennan.dungeontrain.portal.PortalRoomBlob.live(captured.tag());
    }

    /** {@link #rememberIfTouched}, handing back the whole capture. */
    private static games.brennan.dungeontrain.train.CarriageBlockSnapshot.Captured captureIfTouched(
            ServerLevel level, CarriageDims dims, int pairKey, PortalStructure structure) {
        if (!PortalRoomMemory.isTouched(pairKey)) return null;
        BlockPos roomOrigin = structure.roomOrigin(dims,
            PortalCarriageBuilder.layoutFor(dims, structure.kind()));
        net.minecraft.core.Vec3i size = structure.roomSize();
        if (!PortalRoomMemory.ensureLoaded(level, roomOrigin, size,
                "portal pair " + pairKey + "'s room '" + structure.roomName() + "'")) return null;
        long started = System.nanoTime();
        games.brennan.dungeontrain.train.CarriageBlockSnapshot.Captured captured =
            PortalRoomMemory.capture(level, roomOrigin, size);
        if (captured == null) return null;
        PortalRoomMemory.remember(level, pairKey, structure.roomName(), captured.tag());
        LOGGER.info("[DungeonTrain] Portal pair {} room '{}' remembered as it was left ({} ms)",
            pairKey, structure.roomName(), fmt((System.nanoTime() - started) / 1_000_000.0));
        return captured;
    }

    /**
     * Remember {@code structure}'s room and every copy of it a player has been in, for the two ends that
     * do not go through the tiler or carry the room on: an eviction and the server stopping. What was
     * saved and would otherwise stay in the world as well is then taken away
     * ({@link PortalRoomMobs#discardSaved}), once everything has been read: a boat at a seam is read
     * by both copies.
     *
     * @return the parts that were saved
     */
    private static java.util.Set<PortalRoomTiling.Tile> rememberAndLeave(ServerLevel level, CarriageDims dims,
                                                                         int pairKey, PortalStructure structure) {
        List<PortalRoomMobs.Saved> saved = new ArrayList<>();
        games.brennan.dungeontrain.train.CarriageBlockSnapshot.Captured base =
            captureIfTouched(level, dims, pairKey, structure);
        if (base != null) {
            saved.add(new PortalRoomMobs.Saved(PortalRoomTiling.Tile.BASE,
                structure.roomOrigin(dims, PortalCarriageBuilder.layoutFor(dims, structure.kind())),
                structure.roomSize(), base.entities().saved(), /*ownBoxOnly*/ false));
        }
        for (PortalRoomTiling.Tile tile : structure.tiling().tiles()) {
            PortalRoomMobs.Saved copy = PortalRoomTiler.rememberTile(level, dims, structure, tile, pairKey);
            if (copy != null) saved.add(copy);
        }
        for (PortalRoomMobs.Saved each : saved) PortalRoomMobs.discardSaved(level, each);
        return saved.stream().map(PortalRoomMobs.Saved::tile).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Whether any chunk of {@code structure}'s room was dropped unsaved (Smaller saves) since the pair
     * was last stamped. {@code PortalRoomSaveHold} keeps that from happening; this is the backstop, so a
     * room that slips through is restored from memory rather than carried on empty.
     */
    private static boolean regeneratedSinceStamp(ServerLevel level, CarriageDims dims, int pairKey,
                                                 PortalStructure structure) {
        Long stampedAt = STAMPED_AT.get(pairKey);
        if (stampedAt == null) return false;
        BlockPos roomOrigin = structure.roomOrigin(dims,
            PortalCarriageBuilder.layoutFor(dims, structure.kind()));
        return PortalRoomMemory.regeneratedSince(roomOrigin, structure.roomSize(), stampedAt);
    }

    /** Pair {@code pairKey}'s remembered room as a blob for {@code planned}, or null to use the template. */
    private static games.brennan.dungeontrain.portal.PortalRoomBlob recallRemembered(
            ServerLevel level, int pairKey, PortalStructure planned) {
        if (games.brennan.dungeontrain.portal.PortalTestSession.isTestStamp(pairKey)) return null;
        net.minecraft.nbt.CompoundTag snapshot =
            PortalRoomMemory.recall(level, pairKey, planned.roomName(), planned.roomSize());
        if (snapshot == null) return null;
        LOGGER.info("[DungeonTrain] Portal pair {} room '{}' restored as it was left", pairKey, planned.roomName());
        return games.brennan.dungeontrain.portal.PortalRoomBlob.live(snapshot);
    }

    /**
     * Remember every standing room a player has been in before the server goes down — the structure
     * maps do not survive it, so the first stamp after a restart reads the memory instead. What the
     * template placed anywhere else goes too, in rooms nobody has entered as well: the first stamp after
     * a restart places it again ({@link PortalRoomMobs#reapUnsaved}).
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ServerLevel level = event.getServer().overworld(); // the only level structures stand in (onLevelTick)
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        // A copy: reading an unloaded room runs whatever the server has queued meanwhile.
        for (Map.Entry<Integer, PortalStructure> entry : Map.copyOf(STRUCTURES).entrySet()) {
            try {
                java.util.Set<PortalRoomTiling.Tile> saved = rememberAndLeave(level, dims, entry.getKey(), entry.getValue());
                PortalRoomMobs.reapUnsaved(level, PortalCarriageBuilder.footprintOf(level, entry.getValue(), dims),
                    entry.getKey(), saved);
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] Could not remember portal pair {} at shutdown: {}",
                    entry.getKey(), t.toString());
            }
        }
    }

    private static void warnOverlapWait(ServerLevel level, int pairKey, int blockingKey) {
        long now = level.getGameTime();
        Long last = OVERLAP_WARNED_AT.get(pairKey);
        if (last != null && now - last < SKIP_WARN_PERIOD_TICKS) return;
        OVERLAP_WARNED_AT.put(pairKey, now);
        LOGGER.warn("[DungeonTrain] Portal pair {} twin not stamped yet: pair {} is live or occupied "
            + "where it would go — waiting rather than stamping into it", pairKey, blockingKey);
    }

    /**
     * Publish this carriage's corridor↔twin pairing for {@link PortalEditMirror}.
     *
     * <p>The carriage's blocks do not live at its world position — they are in its sub-level plot at
     * shipyard coordinates — so the world origin is converted with {@code worldToShip}, the same
     * conversion {@code CarriageBlockSnapshot} and {@code SoulCampfireHealEvents} use to reach
     * carriage blocks.</p>
     */
    private static PortalPairIndex.Entry publishPairing(int carriageIndex, ManagedShip ship,
                                                        CarriageDims dims, PortalCorridorKind kind,
                                                        double originX, double originY, double originZ,
                                                        BlockPos twinOrigin, PortalFrames frames) {
        if (!(ship instanceof SableManagedShip sable)) return null;

        ServerSubLevel subLevel = sable.subLevel();
        if (subLevel == null) return null;
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) return null;

        // The world origin, not a precomputed plot origin: the entry converts each point through the
        // ship's own transform, so nothing here has to assume the plot's axes run the same way as the
        // world's — an assumption that reflected mirrored edits onto the opposite side of the corridor.
        PortalPairIndex.Entry entry = new PortalPairIndex.Entry(carriageIndex, plot, ship,
            new Vec3(originX, originY, originZ), twinOrigin, dims, kind, frames);
        PortalPairIndex.publish(carriageIndex, entry);
        return entry;
    }

    /**
     * This pair's corridor kind: the one it was planned with when a structure stands, the one it
     * <i>will</i> be planned with when none does yet.
     *
     * <p>The two agree — {@code planStructure} draws from the same function — but the standing
     * record is authoritative, because it is what the blocks in the ground were built to. Only that
     * distinction matters, and only for the window in which somebody re-weights the corridor
     * variants while a pair is standing; see {@link PortalCarriageSelection#corridorKindFor}.</p>
     */
    private static PortalCorridorKind kindFor(ServerLevel level, int pairKey) {
        PortalStructure standing = STRUCTURES.get(pairKey);
        return standing != null ? standing.kind()
            : PortalCarriageSelection.corridorKindFor(level, pairKey);
    }

    /**
     * True if any player is anywhere inside a pair structure — either corridor, or the room between,
     * or just over its roof or under its floor ({@link #occupies}).
     */
    private static boolean anyPlayerInStructure(List<ServerPlayer> players, CarriageDims dims,
                                                PortalStructure structure) {
        for (ServerPlayer player : players) {
            if (occupies(player, dims, structure)) return true;
        }
        return false;
    }

    /**
     * Whether {@code player} counts as inside {@code structure} for the questions that would take the
     * room away from them — drain it, release its chunks, move it, evict it, thaw its train. The
     * structure's own box, plus a few rows over its roof and under its floor in twin space that no
     * other room claims; see {@link PortalRoomOccupancy} for why each part is there.
     *
     * <p>Only those questions. The room's look (fog, sky, border, coordinates) carries on over the roof
     * by its own rule, {@link #roofsUnder}; sound, spawning and the despawn spare keep the plain box.</p>
     */
    private static boolean occupies(ServerPlayer player, CarriageDims dims, PortalStructure structure) {
        AABB own = structureBox(dims, structure);
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        if (own.contains(x, y, z)) return true;
        // Most players are nowhere near the room; only build the other boxes for those who are.
        if (!PortalRoomOccupancy.grown(own).contains(x, y, z)) return false;
        List<AABB> others = new ArrayList<>();
        for (PortalStructure other : STRUCTURES.values()) {
            // By origin as well as identity: the tiler swaps a pair's record for a new one mid-tick,
            // and a caller holding the old one must not have its own room count as "another".
            if (other == structure || other.origin().equals(structure.origin())) continue;
            others.add(structureBox(dims, other));
        }
        boolean inTwinSpace = PortalTwinSpace.isInside(player.serverLevel(), player.getBlockX(), y);
        return PortalRoomOccupancy.counts(x, y, z, own, inTwinSpace, others);
    }

    /**
     * Note everything standing in the structure, so {@code PortalDespawnEvents} spares it.
     *
     * <p>The room is at the bottom of the world and the train rolls away from it, which to vanilla
     * reads as "nobody is near this mob" — so without this a villager led into the portal world is
     * quietly discarded while its player is away on the train.</p>
     */
    /**
     * Keep everything standing in either corridor from being reaped — the carriage side included.
     *
     * <p>{@link #protectStructureOccupants} covers the twin and the room, which is where a mob is
     * far from a player <i>on the train</i>. This covers the other case: the player is in the twin
     * and the mob is on the train, in the copy they left, 140 blocks straight up. Same registry,
     * same grace, so the two are one rule seen from both ends.</p>
     */
    private static void protectCorridorOccupants(List<Entity> occupants, long gameTime) {
        for (Entity entity : occupants) {
            PortalOccupants.protect(entity, gameTime);
        }
    }

    private static void protectStructureOccupants(ServerLevel level, CarriageDims dims,
                                                  PortalStructure structure) {
        long gameTime = level.getGameTime();
        for (Entity entity : level.getEntities((Entity) null, structureBox(dims, structure), e -> true)) {
            PortalOccupants.protect(entity, gameTime);
        }
    }

    /**
     * The whole pair structure as a box: both twin corridors, the room between them, and every copy
     * of that room currently standing.
     *
     * <p>Sized off the structure's own record. The X span is the room this pair actually rolled,
     * and the Z/Y slack is the larger of {@link #POCKET_ROOM_SLACK} and what that room needs — so
     * an authored room bigger than the built-in one still has its occupants pin the structure
     * against a re-stamp, be spared by the despawn rule, and be carried when it relocates.</p>
     *
     * <p><b>The tiled copies have to be inside it too.</b> This one box answers three questions —
     * is anyone in here (so do not re-stamp), what should the despawn rule spare, and what gets
     * carried when the structure relocates. A mob standing in an appended copy that fell outside the
     * box would be stranded in mid-air at the world floor the moment the structure moved. So the box
     * takes the union of the corridor span and the tiled rectangle; when nothing is tiled those are
     * the same thing and this is the box it always was.</p>
     *
     * <p><b>And so do the extra corridors.</b> One of those outlives the tile it is anchored to
     * ({@link games.brennan.dungeontrain.portal.PortalExitCopies}), so it can stand well outside the
     * tiled rectangle — and a player who walks into one that fell outside this box would not be
     * counted as inside the structure at all, which is what stops it being re-stamped out from under
     * them.</p>
     */
    private static AABB structureBox(CarriageDims dims, PortalStructure structure) {
        BlockPos origin = structure.origin();
        int span = structure.spanX(dims);
        Vec3i room = structure.roomSize();
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        // Half the room's overhang either side of the corridor, plus a block; never less than the
        // slack the built-in room was tuned with.
        int slackZ = Math.max(POCKET_ROOM_SLACK, (room.getZ() - dims.width()) / 2 + 1);

        int minX = Math.min(origin.getX() - 1, structure.tiledMinX(dims, layout) - 1);
        int maxX = Math.max(origin.getX() + span + 1, structure.tiledMaxX(dims, layout) + 2);
        int minZ = Math.min(origin.getZ() - slackZ, structure.tiledMinZ(dims, layout) - 1);
        int maxZ = Math.max(origin.getZ() + dims.width() + slackZ,
            structure.tiledMaxZ(dims, layout) + 2);

        // Read off the masks that place them, so this cannot disagree about where a corridor is —
        // the extra copies, and the pair's own exit when it stands beside another tile entirely.
        BoundingBox corridors = PortalCarriageBuilder.allCorridorMask(structure, dims).bounds();
        // Y as well as X and Z, and for the same reason. The box used to start one row under the
        // corridor LANE, which is the room's own floor only while the door sits at it — a room with a
        // door-height offset stands its floor below the lane, and an exit door placed apart from its
        // entry door stands one corridor below the other. Everything this box drives (the fog, the
        // train audio, "is this player in the structure") then stopped at the lane and left the rest
        // of the room outside it.
        // The ceiling is the room's own, counted up from its floor — counted up from the lane, a
        // sunken room's box reached the train deck overhead (see structureCeilingY).
        int minY = Math.min(origin.getY(), roomOrigin.getY()) - 1;
        int maxY = PortalRoomLayout.structureCeilingY(origin.getY(), roomOrigin.getY(), room.getY(),
            dims.height());
        if (corridors != null) {
            minX = Math.min(minX, corridors.minX() - 1);
            maxX = Math.max(maxX, corridors.maxX() + 2);
            minZ = Math.min(minZ, corridors.minZ() - 1);
            maxZ = Math.max(maxZ, corridors.maxZ() + 2);
            minY = Math.min(minY, corridors.minY() - 1);
            maxY = Math.max(maxY, corridors.maxY() + 2);
        }
        if (structure.mode().laysGroundPlain()) {
            // An Endless open chunk's plain runs out to the swept clearance, and a player walking
            // across it is still in the structure — the fog, the sky and "is anyone here" have to
            // follow them out onto the grass, not stop at the chunk and its corridors.
            int c = PortalRoomLayout.VOID_CLEARANCE;
            minX = Math.min(minX, roomOrigin.getX() - c);
            maxX = Math.max(maxX, roomOrigin.getX() + room.getX() + c);
            minZ = Math.min(minZ, roomOrigin.getZ() - c);
            maxZ = Math.max(maxZ, roomOrigin.getZ() + room.getZ() + c);
        }

        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Move whatever is standing in a structure along with it when it is restamped further down the
     * track.
     *
     * <p>The room is the same room — it is relocated to stay inside the carriage's chunk columns, not
     * replaced — so its occupants should arrive in it rather than be left behind. Without this, a
     * villager led into the portal world is stranded in mid-air at the world floor the moment the
     * player who led it there steps back onto the train and stops pinning the structure, and it falls
     * out of the world a second later. Now that everything transits, that is a routine sequence
     * rather than a curiosity.</p>
     *
     * <p>Players are never here: a structure holding one is never restamped in the first place. They
     * are skipped anyway, because moving a player wants the relative teleport the swap uses.</p>
     */
    private static void carryStructureOccupants(ServerLevel level, CarriageDims dims,
                                                PortalStructure from, BlockPos to) {
        BlockPos origin = from.origin();
        if (origin.equals(to)) return;

        int dx = to.getX() - origin.getX();
        int dy = to.getY() - origin.getY();
        int dz = to.getZ() - origin.getZ();

        int carried = 0;
        for (Entity entity : level.getEntities((Entity) null, structureBox(dims, from), e -> true)) {
            if (entity instanceof ServerPlayer) continue;
            // Loose items are not occupants — they are what a room's containers used to spill every
            // time one was erased. Carrying them meant a world's worth of them followed the rooms
            // around forever; the erase discards them instead (see PortalClear).
            if (PortalClear.isLoose(entity)) continue;
            // Its vehicle takes it along. Moved by itself as well, it would go twice as far.
            if (entity.isPassenger()) continue;

            Vec3 velocity = entity.getDeltaMovement();
            entity.teleportTo(entity.getX() + dx, entity.getY() + dy, entity.getZ() + dz);
            entity.setDeltaMovement(velocity);
            carried++;
        }

        if (carried > 0) {
            LOGGER.info("[DungeonTrain] Portal structure moved {} → {}, carrying {} entities",
                from, to, carried);
        }
    }

    /**
     * Note where {@code pairKey}'s anchor stands this tick and return the sign of the train's travel
     * along X: the last real move it made, 0 before it has made one. Both corridors call this in a
     * tick with the same anchor, so a zero step keeps the sign rather than clearing it.
     */
    private static int noteTravel(int pairKey, double anchorX) {
        Double last = LAST_ANCHOR_X.put(pairKey, anchorX);
        if (last != null) {
            double step = anchorX - last;
            if (Math.abs(step) > 0.01) TRAVEL_SIGN.put(pairKey, step > 0 ? 1 : -1);
        }
        return TRAVEL_SIGN.getOrDefault(pairKey, 0);
    }

    /**
     * The smallest effective view distance, in chunks, of the players near a pair's anchor — the
     * same clamp {@code ChunkMap} applies to what it sends each of them. 0 for nobody near.
     */
    private static int nearbyViewDistance(ServerLevel level, List<ServerPlayer> players,
                                          double x, double z) {
        int server = level.getServer().getPlayerList().getViewDistance();
        int smallest = 0;
        for (ServerPlayer player : players) {
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (dx * dx + dz * dz > CONFIRM_RANGE * CONFIRM_RANGE) continue;
            int effective = Mth.clamp(player.requestedViewDistance(), 2, Math.max(2, server));
            if (smallest == 0 || effective < smallest) smallest = effective;
        }
        return smallest;
    }

    private static double horizontalDistance(BlockPos twin, double x, double z) {
        double dx = twin.getX() - x;
        double dz = twin.getZ() - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** True if any player is inside the corridor whose local origin is at the given world position. */
    private static boolean anyPlayerInCorridor(List<ServerPlayer> players, PortalCarriageLayout layout,
                                               double originX, double originY, double originZ) {
        for (ServerPlayer player : players) {
            if (layout.insideCorridor(player.getX() - originX, player.getY() - originY,
                player.getZ() - originZ)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyPlayerWithin(List<ServerPlayer> players,
                                           double x, double y, double z, double range) {
        double r2 = range * range;
        for (ServerPlayer player : players) {
            if (player.distanceToSqr(x, y, z) <= r2) return true;
        }
        return false;
    }

    private static String fmt(double v) {
        return String.format("%.2f", v);
    }

    // ─── Diagnosis ──────────────────────────────────────────────────────
    // Everything below exists to answer one question on the spot — "I walked in and nothing
    // happened, why?" — for /dungeontrain portal diagnose. It reads the same live state the tick
    // above acts on, and deliberately reads NOTHING of its own: a diagnosis derived from a second
    // copy of the geometry would agree with the code that is working and disagree with the code
    // that is not, which is the wrong way round.

    /**
     * A human-readable account of the nearest portal group's state, for
     * {@code /dungeontrain portal diagnose}.
     *
     * <p>Lives here rather than in the command because {@link #STRUCTURES} and {@link #COOLDOWNS} are
     * this class's private state and are most of the answer. The command formats and sends; this
     * decides what is true.</p>
     *
     * <p><b>The gate lines come first</b>, and are printed even when no group is found. "There is no
     * portal here" and "there is a portal here and it is broken" are the two answers most easily
     * confused, and only the gate arithmetic separates them — a carriage nearer the origin than
     * {@link PortalCarriageSelection#firstEligibleGroup()} never held a portal at all, so there is
     * nothing about it to fix.</p>
     */
    public static List<String> diagnose(ServerLevel level, ServerPlayer player) {
        List<String> out = new ArrayList<>();

        int groupSize = DungeonTrainConfig.getGroupSize();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        PortalRegistry registry = PortalRegistry.get(level);
        int gate = PortalCarriageSelection.firstEligibleGroup();

        out.add("carriageEvery=" + registry.carriageEvery()
            + (registry.carriageEvery() <= PortalCarriageSelection.CARRIAGE_EVERY_OFF
                ? " (OFF — no carriage portals in this world)" : "")
            + ", groupSize=" + groupSize + ", dims=" + dims.length() + "x" + dims.width()
            + "x" + dims.height());
        out.add("gate: minLevel=" + PortalCarriageSelection.MIN_PORTAL_LEVEL
            + ", carriagesPerTier=" + DungeonTrainConfig.getCarriagesPerTier()
            + ", levelDelay=" + DungeonTrainConfig.getProgressionLevelDelay()
            + " → first eligible group ordinal " + gate
            + " (" + (long) gate * groupSize + " carriages from the origin)");

        // Asked before the nearest-group search, because standing in a room is the one case that
        // search cannot answer: a player deep in an endless room is nowhere near the train, and if
        // their pair's group has been culled it is in no train-side lookup either. "No portal group
        // is loaded near you" would then be the reply at exactly the moment the question matters.
        diagnoseRoom(level, player, dims, out);

        Group nearest = nearestPortalGroup(level, player);
        if (nearest == null) {
            out.add("No portal group is loaded near you. If you expect one here, check the gate line "
                + "above: a group nearer the origin than ordinal " + gate + " never holds a portal.");
            return out;
        }

        int anchor = nearest.anchorPIdx();
        long ordinal = Math.floorDiv((long) anchor, Math.max(1, groupSize));
        out.add("nearest portal group: anchorPIdx=" + anchor + ", group ordinal " + ordinal
            + (Math.abs(ordinal) < gate ? " — BEFORE THE GATE, so this is not a portal" : " (past the gate)"));

        ManagedShip ship = nearest.ship();
        if (!ship.isResident()) {
            out.add("  sub-level: NOT RESIDENT — "
                + PortalSwapDiagnostics.Reason.GROUP_NOT_RESIDENT.explanation());
            return out;
        }
        AABBdc bb = ship.worldAABB();
        if (ShipAabbs.isDegenerate(bb)) {
            out.add("  sub-level: DEGENERATE AABB — "
                + PortalSwapDiagnostics.Reason.DEGENERATE_AABB.explanation());
            return out;
        }
        out.add("  sub-level: resident, AABB minX=" + fmt(bb.minX()) + " minY=" + fmt(bb.minY())
            + " minZ=" + fmt(bb.minZ()));
        // The corner the tick builds its frames from — PortalGroupOrigin, not the box above.
        Vector3d shell = PortalGroupOrigin.of(ship, bb);
        out.add("  shell corner: (" + fmt(shell.x) + ", " + fmt(shell.y) + ", " + fmt(shell.z) + ")");

        int pairKey = PortalCarriageRole.entryIndexOf(anchor, groupSize);
        PortalStructure structure = STRUCTURES.get(pairKey);
        out.add("  pair " + pairKey + ": " + (registry.isPairSevered(pairKey)
            ? "SEVERED at both ends — the way in is closed; the two blocks between its doors are "
                + "open so you can walk the group through. The ways out still work. It repairs "
                + "itself when the rolling window next re-stamps the group; "
                + "'/dungeontrain portal severed clear' does it now."
            : "not severed"));
        Long gaveUpAt = PortalWalkThrough.episodeStart(pairKey);
        if (PortalWalkThrough.isOpen(pairKey)) {
            out.add("  pair " + pairKey + ": GAVE UP after " + (level.getGameTime() - gaveUpAt)
                + " ticks of refused swaps — both ends are closed to entry and the plate between "
                + "its doors is open. Transient: it reconnects by itself once whatever was refusing "
                + "stops. See the [" + PortalSwapDiagnostics.Reason.PAIR_GAVE_UP.name()
                + "] lines above it in the log for the reason.");
        } else if (gaveUpAt != null) {
            out.add("  pair " + pairKey + ": refusals began at tick " + gaveUpAt + " — the plate "
                + "opens at " + PortalWalkThrough.OPEN_AFTER_TICKS + " ticks if they keep coming.");
        }

        if (structure == null) {
            out.add("  structure: NONE placed yet — walk within " + (int) APPROACH_RANGE
                + " blocks of either corridor's train-side door to place it (anchored on the ENTRY "
                + "corridor, slot " + PortalCarriageSelection.SLOT_ENTRY + " of the group).");
        } else {
            out.add("  structure: room '" + structure.roomName() + "' at " + structure.origin()
                + ", mode=" + structure.mode());
        }

        // The kind decides the corridor's length, and so the midpoint the lines below quote. Read
        // from the structure when one stands, since that is the one the blocks were built to.
        PortalCorridorKind kind = structure != null ? structure.kind() : kindFor(level, pairKey);
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, kind);
        out.add("  corridor: " + kind + ", " + layout.length() + " blocks"
            + (kind == PortalCorridorKind.SHORT ? " (one carriage; the cart between stands whole)"
                : " (grows into the cart between the pair)"));

        int padLen = CarriagePlacer.halfPadLen(dims);
        for (int slot = 0; slot < groupSize; slot++) {
            int carriageIndex = anchor + slot;
            // Both answers, unlike the tick walk, which trusts only the record: a report exists to
            // show a disagreement rather than to act on one, and a group the lottery claims with
            // nothing stamped in it is exactly what somebody would be running this command about.
            boolean stamped = PortalStampRecord.isStampedPortalCarriage(level, carriageIndex, groupSize);
            boolean drawn = PortalCarriageSelection.isPortalCarriage(level, carriageIndex);
            if (!stamped && !drawn) continue;
            if (stamped != drawn) {
                out.add("  carriage " + carriageIndex + ": stamped=" + stamped + " but the current "
                    + "selection rate says " + drawn + " — the rate has moved since these blocks "
                    + "were laid (game mode changes it). The stamped answer is the one that counts.");
            }
            if (!stamped) continue;

            PortalCarriageRole role = PortalCarriageRole.roleFor(carriageIndex, groupSize);
            // The same helper the tick uses, not a second copy of the arithmetic: a diagnosis that
            // derived the origin itself would agree with working code and disagree with broken code,
            // which is the wrong way round.
            double originX = corridorOriginX(shell.x, padLen, slot, dims, role, kind);
            double originY = shell.y;
            double originZ = shell.z;

            out.add("  carriage " + carriageIndex + " (" + role + ", slot " + slot + "): origin ("
                + fmt(originX) + ", " + fmt(originY) + ", " + fmt(originZ) + ")");

            double localX = player.getX() - originX;
            boolean inside = layout.insideCorridor(localX, player.getY() - originY,
                player.getZ() - originZ);
            // Both rules, because the two are answered separately now: a player swaps on where they
            // are LOOKING (PortalFacing), everything else on the midpoint (PortalEntityTransit). A
            // report of "it did not swap me" has to be readable against the rule that governs the
            // thing that did not move.
            double depth = PortalFacing.depthFromTrainDoor(localX, layout.length(), role);
            double cone = PortalFacing.coneDegreesAt(depth, layout.length());
            out.add("    you: " + (inside ? "INSIDE" : "outside") + " this corridor, localX="
                + fmt(localX) + ", block " + (int) depth + " of " + (layout.length() - 1)
                + " from the train-side door");
            out.add("    facing: yaw " + fmt(player.getYRot()) + " → "
                + PortalFacing.verdict(localX, layout.length(), role, player.getYRot())
                + ", the room claims everything within " + fmt(cone) + "° of its axis in this block");
            out.add("    entities here still swap on the midpoint: " + fmt(layout.midX()) + " ±"
                + fmt(PortalFrames.SWAP_HYSTERESIS));
            // The lighting hold, on the same "quote the real function, never a second copy" rule as
            // the two lines above. It is the one part of the corridor a player can SEE working and
            // cannot otherwise measure — the whole point of it is that nothing appears to happen.
            out.add("    lighting: " + fmt(PortalCrossingLight.intensityAt(localX, layout, role) * 100)
                + "% of the way from the train's world to the room's (0% at the train-side door "
                + "plane, 100% at the room-side one, one transition, never falling)");

            if (structure != null) {
                BlockPos twinOrigin = role == PortalCarriageRole.ENTRY
                    ? structure.origin()
                    : structure.exitOrigin(dims);
                PortalFrames.Origin twin = new PortalFrames.Origin(
                    twinOrigin.getX(), twinOrigin.getY(), twinOrigin.getZ());
                boolean loaded = PortalExitBindings.corridorLoaded(level, twin, dims, kind);
                // Drift the way ensureStructure measures it: the structure's origin against the
                // pair's anchor, which is the ENTRY corridor's origin whichever corridor this is.
                double anchorX = corridorOriginX(bb.minX(), padLen,
                    PortalCarriageSelection.SLOT_ENTRY, dims, PortalCarriageRole.ENTRY, kind);
                out.add("    twin: " + twinOrigin + ", chunks " + (loaded ? "LOADED" : "NOT LOADED — "
                        + PortalSwapDiagnostics.Reason.TWIN_NOT_LOADED.explanation())
                    + ", drift from the pair's anchor "
                    + fmt(horizontalDistance(structure.origin(), anchorX, originZ))
                    + " (restamps past " + fmt(DRIFT_ALLOWANCE.getOrDefault(pairKey, TWIN_MAX_DRIFT)) + ")");
            }
            // The walk-through episode is not reported per corridor: it belongs to the pair and is
            // said once, above, alongside the severed verdict it sits beside.
        }

        if (player.isPassenger()) {
            out.add("  you are a PASSENGER — "
                + PortalSwapDiagnostics.Reason.PASSENGER.explanation());
        }
        Long until = COOLDOWNS.get(player.getUUID());
        if (until != null && level.getGameTime() < until) {
            out.add("  you are on swap COOLDOWN for another " + (until - level.getGameTime())
                + " ticks");
        }
        return out;
    }

    /**
     * If the player is standing in a pair's room, say what that pair's carriage group is doing.
     *
     * <p>The question a player in a room actually has is "why did that corridor not take me back",
     * and the answer is almost always about a group they cannot see: held loaded while they are in
     * here ({@link PortalPairResidency}), culled and being brought back
     * ({@link PortalCarriageRevival}), or gone. Reads the live state rather than re-deriving it,
     * like the rest of this section — including {@link #LIVE_PAIRS}, which is the difference between
     * "your corridors are working" and "they are inert and something is being done about it".</p>
     */
    private static void diagnoseRoom(ServerLevel level, ServerPlayer player, CarriageDims dims,
                                     List<String> out) {
        for (Map.Entry<Integer, PortalStructure> entry : STRUCTURES.entrySet()) {
            PortalStructure structure = entry.getValue();
            if (!structureBox(dims, structure).contains(player.getX(), player.getY(), player.getZ())) {
                continue;
            }

            int pairKey = entry.getKey();
            out.add("you are inside pair " + pairKey + "'s room ('" + structure.roomName()
                + "' at " + structure.origin() + ", mode=" + structure.mode() + ")");

            ManagedShip ship = PortalPairResidency.groupFor(pairKey);
            if (ship == null) {
                out.add("  its carriage group: UNKNOWN — no tick has ever reached this pair, so "
                    + "there is no handle to bring back. Its corridors lead nowhere.");
                return;
            }
            out.add("  its carriage group: " + (ship.isResident() ? "resident" : "CULLED")
                + ", force-loaded by this room: " + (PortalPairResidency.holds(pairKey) ? "yes" : "no")
                + " (" + PortalPairResidency.held() + " held in total)");

            UUID trainId = PortalTrainFreeze.trainIdOf(pairKey);
            out.add("  its train: " + (trainId == null ? "unknown" : trainId
                + (TrainMotionFreeze.isFrozen(trainId)
                    ? " — STOPPED while you are in here"
                    : " — still moving (somebody is on it or near it)")
                + ", " + TrainMotionFreeze.frozenTicks(trainId) + " ticks stopped in total"));
            out.add("  its corridors this tick: " + (LIVE_PAIRS.contains(pairKey)
                ? "live — walking past a midpoint will swap you"
                : "INERT — " + (ship.isResident()
                    ? "the group is resident but no walk reached it; the stranded pass runs it"
                    : "the group is being asked back from holding; wait a moment and try again")));
            return;
        }
    }

    /** A group of the train, as the tick loop sees it. */
    private record Group(int anchorPIdx, ManagedShip ship) {}

    /**
     * The portal group whose last known position is nearest the player, or {@code null} if none is
     * loaded.
     *
     * <p>Measured against the ship's AABB centre rather than a corridor origin, so it still answers
     * for a group whose pose is stale — which is one of the states worth diagnosing, and one that a
     * corridor-origin search would simply not find.</p>
     */
    private static Group nearestPortalGroup(ServerLevel level, ServerPlayer player) {
        Group best = null;
        double bestDistance = Double.MAX_VALUE;

        for (UUID trainId : Trains.byTrainId(level).keySet()) {
            for (Map.Entry<Integer, ManagedShip> group : Trains.knownGroups(trainId).entrySet()) {
                int anchorPIdx = group.getKey();
                // Either answer makes it a candidate — a group the rate claims but that holds no
                // corridor is a state worth diagnosing, and searching only the record would hide it.
                if (PortalStampRecord.groupVerdict(level, anchorPIdx,
                        DungeonTrainConfig.getGroupSize()) == PortalStampRecord.Verdict.ORDINARY) {
                    continue;
                }

                AABBdc bb = group.getValue().worldAABB();
                if (ShipAabbs.isDegenerate(bb)) {
                    // Still a candidate — a degenerate box is a diagnosis, not a disqualification —
                    // but only when nothing with a real position is in the running.
                    if (best == null) best = new Group(anchorPIdx, group.getValue());
                    continue;
                }

                double distance = player.distanceToSqr(
                    (bb.minX() + bb.maxX()) / 2.0,
                    (bb.minY() + bb.maxY()) / 2.0,
                    (bb.minZ() + bb.maxZ()) / 2.0);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = new Group(anchorPIdx, group.getValue());
                }
            }
        }
        return best;
    }
}
