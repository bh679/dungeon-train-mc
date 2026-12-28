package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.portal.PortalRoomTiling.Tile;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.StagePlacementScope;
import games.brennan.dungeontrain.util.ThrottledLog;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps the copies of a portal room standing around it — the working half of
 * {@link PortalRoomMode#ENDLESS_REPETITION} and {@link PortalRoomMode#ENDLESS_OPEN}.
 *
 * <h2>One tile per tick, and only while somebody is about</h2>
 * <p>{@link #tick} does at most one thing: stamp a copy, or erase one. That holds the per-tick cost
 * at a single room stamp, which is what the base room already costs, and it is why the appending can
 * run on the server tick beside the swap logic without being felt.</p>
 *
 * <p>Copies are only ever added while somebody is near the pair — a ring of them
 * ({@link PortalRoomTiling#APPROACH_RADIUS}) for a player approaching the carriage, the full window
 * once one is actually inside. With several players in one room there is a window around each of
 * them rather than around whichever the server happened to list first; see {@link #tick}. A structure with a player in it is already pinned against being
 * re-stamped by {@code PortalCarriageEvents}, so the expensive path (the train drifting far enough to
 * rebuild the whole thing) never meets a tiled structure. That is not a coincidence to be preserved
 * by review: {@link #drainedEnoughToRestamp} is the gate, and a structure that still has copies
 * standing is drained rather than rebuilt.</p>
 *
 * <h2>Why a copy might not appear</h2>
 * <p>Three reasons, all of which simply leave the tile unbuilt rather than failing:</p>
 * <ul>
 *   <li><b>The budget is spent</b> — see {@link PortalRoomTiling#budgetTiles}.</li>
 *   <li><b>Its chunks are not loaded.</b> Checked, never forced: a forced load here would be a
 *       {@code getChunk(FULL, true)} on the server tick, which is the shape of the Sable worldgen
 *       deadlock. A wide room simply stops tiling at the edge of what is loaded.</li>
 *   <li><b>It would carry the room up to another pair's structure.</b> X tiling reaches far enough to
 *       meet a pair sharing the same Y lane. The test is the room's <i>whole</i> tiled rectangle with
 *       the copy added, not the copy's own box: the fog covers that rectangle, so a room allowed to
 *       grow around another pair would show it, open walls and all, in the middle of its fog.</li>
 * </ul>
 * <p>None of them can be seen, because the fog is clamped to what has actually been built rather
 * than to what was asked for.</p>
 *
 * <h2>Faces</h2>
 * <p>By default ({@link PortalRoomDoorWall#REPEATED}) the tiler leaves every face exactly as the
 * stamp wrote it: copies meet through whatever openings the author drew. Under
 * {@link PortalRoomDoorWall#SEALED} one rule covers both axes and any authored room: <b>a face with
 * a neighbour is carved open, a face without one is closed</b> — except in
 * {@link PortalRoomMode#ENDLESS_OPEN}, which never closes, because that is what "the walls are open"
 * means. Appending then moves the boundary wall outward, which is what makes walking to the edge of
 * one room add another.</p>
 *
 * <p>Carving is driven by what is <i>behind</i> each wall rather than by where the wall is: a cell in
 * the seam opens only when the cell one step inside each room is already air. So the passage that
 * appears is exactly the passage that exists on both sides, whatever the author built, and solid
 * structure is never punched through. Closing is the same idea in reverse — only air is filled, so an
 * authored wall keeps its own blocks.</p>
 *
 * <p>Seams stop one column short of each corner, so the four rooms meeting at a point keep a pillar
 * between them. That is partly a look (it reads as a doorframe) and partly the thing that stops face
 * closing and seam carving from having to be ordered against each other.</p>
 */
public final class PortalRoomTiler {

    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * canStamp rejects a candidate tile every tick while a neighbour pair overlaps it; one line per
     * rejection was thousands of synchronous debug.log writes per session. One summary per window.
     */
    private static final ThrottledLog SKIPPED_OVERLAP_LOG = new ThrottledLog(10_000);

    /**
     * Copies erased per tick once nobody is inside.
     *
     * <p>Faster than they go up on purpose. A structure may not be re-stamped until it is drained,
     * and the train reaching {@code TWIN_MAX_DRIFT} is what asks for the re-stamp — so draining has
     * to outpace the train, or a pair would be stuck at a twin the carriage has rolled away from.</p>
     */
    private static final int ERASES_PER_TICK = 4;

    /** The four ways out of a room. Y is not among them — see {@link PortalRoomMode}. */
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private PortalRoomTiler() {}

    /**
     * True when {@code structure} may be erased and re-stamped somewhere else.
     *
     * <p>False while copies are still standing, so {@code eraseTwin} never has to sweep more than the
     * base structure's own box. Correctness does not depend on this — the erase reads the tiled
     * bounds anyway — only the cost does.</p>
     *
     * <p>Extra corridors are counted too, and there the cost argument is sharper: a copy can stand
     * many tiles outside the tiled bounds ({@link PortalExitCopies}), so a structure re-stamped with
     * one still up would have to sweep the whole span the player walked.</p>
     */
    public static boolean drainedEnoughToRestamp(PortalStructure structure) {
        return structure.tiling().isBaseOnly() && structure.exitCopies().isEmpty();
    }

    /**
     * Advance one structure's copies by at most one stamp or one erase, returning the structure as it
     * now stands.
     *
     * @param standingIn the tiles players are currently in — empty means nobody is inside, which is
     *                   the signal to drain. <b>Every</b> one of them is a centre: the window is the
     *                   union of a square around each, so nothing within {@code radius} of anybody is
     *                   ever erased and the room grows ahead of all of them. Clearing a copy takes its
     *                   floor with it, so a tile retired beside somebody is a step into the world
     *                   floor.
     * @param radius     how far the window reaches — {@link PortalRoomTiling#MAX_RADIUS} for somebody
     *                   actually in the room, {@link PortalRoomTiling#APPROACH_RADIUS} for somebody
     *                   merely near the carriage
     * @param neighbours every other live structure, so a copy is never stamped onto one
     */
    public static PortalStructure tick(ServerLevel level, CarriageDims dims,
                                       PortalStructure structure, Set<Tile> standingIn, int radius,
                                       Collection<PortalStructure> neighbours, int pairKey) {
        // The extra corridors get first refusal on the tick's one piece of work. There are few of
        // them beside the tiles — a whole window owes a handful — and a player walking steadily keeps
        // finding a tile to append, so tiles going first would starve the copies indefinitely and the
        // way out would never appear. A short pause in the window's growth costs nothing: the fog is
        // clamped to what has been built, so what is not there yet is not visible either.
        PortalStructure withCopies = PortalExitCopyTiler.tick(
            level, dims, structure, standingIn, radius, neighbours, pairKey);
        if (withCopies != structure) return withCopies;

        if (!structure.mode().tiles()) {
            // A room that does not tile should have nothing standing. It can still get here carrying
            // copies if its variant's mode was changed between one visit and the next.
            return structure.tiling().isBaseOnly() ? structure : drain(level, dims, structure, standingIn, pairKey);
        }
        if (standingIn.isEmpty()) return drain(level, dims, structure, standingIn, pairKey);

        // Every occupant is a centre. Two players walking opposite ways get a window each — the
        // budget scales with the number of them (PortalRoomTiling#budgetTiles) so neither is starved
        // by the other, and the retire rule below spares everything near either of them regardless of
        // what the budget says.
        PortalRoomTiling tiling = structure.tiling();

        // The same number for both rules below, so they cannot come to disagree about whether the
        // budget is spent — which is the state the whole of PortalRoomTiling#RETIRE_MARGIN is about.
        int budget = structure.tileBudget(standingIn.size());

        // Build ahead of the player before shedding what is behind them. What is ahead is what they
        // can see — the fog sits at the edge of what has been built — whereas what is behind is
        // already out of sight. When the budget is spent this finds nothing, and the retire below
        // frees a slot only for tiles that have fallen a whole tile past the window — so a player
        // genuinely walking still slides it, and a player shifting between two tiles moves nothing.
        // Measured once for the tick, not once per candidate: in a crowded lane most of the window is
        // refused, and each claim walks the other pair's corridor masks.
        List<BoundingBox> otherClaims = claimsOf(level, dims, structure, neighbours);
        Tile next = tiling.nextToAdd(standingIn, radius, budget,
            candidate -> canStamp(level, dims, structure, candidate, otherClaims));
        if (next != null) {
            // Same stage as the base room for the stage placeholders — PortalCarriageBuilder#stageIdFor.
            return StagePlacementScope.with(PortalCarriageBuilder.stageIdFor(level, pairKey, dims),
                java.util.OptionalLong.of(games.brennan.dungeontrain.block.flag.FlagRoll.roomKey(level.getSeed(), pairKey)),
                () -> stampTile(level, dims, structure, next, pairKey));
        }

        // Spared as well as the tile somebody is standing in: the room a bound extra corridor opens
        // into. That corridor is held past the window (PortalExitCopies) so a player can walk back in
        // to it — and walking back in to a doorway with nothing beyond it means stepping out of the
        // door into the empty basement and falling out of the world. The corridor and the room it
        // faces are one thing to keep or drop, so they are kept together.
        // Also spared: the room this pair's own exit corridor opens into, when it stands somewhere
        // other than beside the base tile. That corridor is the way onward, and a mouth opening onto
        // the empty basement is a way onward that drops you out of the world.
        // The occupied tiles themselves need no explicit sparing any more — they are centres, so
        // nextToRemove will not offer one up. Kept all the same: it costs a set lookup and it states
        // the rule at the point somebody reading the erase path will look for it.
        // Wider than the radius the add rule was given, once the budget is spent: PortalRoomTiling
        // #retireRadius. Without that band the two rules pass one tile back and forth forever in a
        // room whose budget is smaller than its window — a full stamp and a full erase every tick.
        Tile stale = tiling.nextToRemove(standingIn,
            PortalRoomTiling.retireRadius(radius, tiling.size(), budget),
            candidate -> !standingIn.contains(candidate)
                && !candidate.equals(structure.exitTile())
                && !PortalExitBindings.anyBoundTo(pairKey, candidate));
        if (stale != null) return eraseTile(level, dims, structure, stale, pairKey);

        return structure;
    }

    /** Shed copies from the outside in, several a tick — see {@link #ERASES_PER_TICK}. */
    private static PortalStructure drain(ServerLevel level, CarriageDims dims,
                                         PortalStructure structure, Set<Tile> standingIn, int pairKey) {
        PortalStructure current = structure;
        for (int i = 0; i < ERASES_PER_TICK; i++) {
            Tile farthest = current.tiling().farthestFrom(Tile.BASE,
                candidate -> !standingIn.contains(candidate));
            if (farthest == null) break;
            // A copy a player was in is captured before it goes (rememberTile). Its server-thread part
            // is a copy of the block palettes plus its block entities and entities: usually well under
            // a millisecond, about 10 for the largest room (saving is PortalRoomMemoryWriter's). That
            // is still enough to end the tick's draining rather than be paid four times over.
            boolean captures = PortalRoomMemory.isTileTouched(pairKey, farthest);
            current = eraseTile(level, dims, current, farthest, pairKey);
            if (captures) break;
        }
        return current;
    }

    // ---------- stamping ----------

    /**
     * Which liquids in the skin around a tile are to be left alone by the fluid plug: every one that
     * stands in a copy of this room. Copies abut, so the skin of the one being stamped runs through
     * the edge column of each copy beside it, and water an author put there is the room, not an
     * aquifer. Liquid beside an empty slot, under the floor or over the roof is still dammed.
     *
     * @param base the base room's origin, which the tile grid is measured from
     */
    // Package-private so it can be tested without a level.
    static java.util.function.Predicate<BlockPos> keepStandingCopies(PortalStructure structure, BlockPos base) {
        PortalRoomTiling tiling = structure.tiling();
        Vec3i size = structure.roomSize();
        return pos -> tiling.covers(base.getX(), base.getY(), base.getZ(), size,
            pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * Put a copy of the room at {@code tile} and settle the faces around it.
     *
     * <p>{@link PortalRoomMode#ENDLESS_OPEN} repeats the floor and the roof, in the authored room's
     * own blocks, and nothing else. It gets there by masking the tile's interior out of the
     * <b>write</b> mask, so the stamp never puts anything between the two planes — the clear mask is
     * untouched, so the interior is still emptied of the rock the copy landed in.</p>
     *
     * <p>It used to stamp the whole room and strip the interior back out afterwards, on the reasoning
     * that the clear was already paid for. It was not: the strip ran a plain {@code setBlock} over
     * live block entities, so every chest the stamp had just placed <i>and filled</i> spilled its
     * loot across the floor — once per tile, up to the whole window, re-firing as the window slid.
     * Not writing the interior costs a mask box and skips the placement, the loot roll and the break
     * together. See {@link PortalClear} for the same hazard, found earlier on the erase paths.</p>
     */
    private static PortalStructure stampTile(ServerLevel level, CarriageDims dims,
                                             PortalStructure structure, Tile tile, int pairKey) {
        PortalCopyTiming.begin();
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.tileOrigin(dims, layout, tile);
        Vec3i size = structure.roomSize();
        java.util.function.Predicate<BlockPos> keepFluid =
            keepStandingCopies(structure, structure.roomOrigin(dims, layout));

        // The mask the STAMP is made through, which is not the one the faces and the erase use: a
        // copy under ENDLESS_REPETITION owns the seal plane at its own wall, and stampMaskFor is what
        // hands it over. Everything else keeps the seals — see maskFor.
        PortalCorridorMask clearMask = stampMaskFor(structure, dims);
        // Resolved once, before the mask is chosen, because the two answers have to agree: the mask
        // only swallows the whole tile when there is genuinely a block to put back afterwards. A
        // name that no longer resolves — a mod uninstalled between two launches, a hand-edited tag —
        // falls through to stamping the room as it always did, rather than to a floorless tile.
        PortalRoomCopiesVariant single = singlePalette(structure);
        PortalRoomGround.Rows ground = structure.settings().groundRows(dims, size.getY());
        PortalCorridorMask writeMask =
            writeMaskFor(structure, clearMask, origin, size, !single.isEmpty(), ground);

        // A copy a player has already been in comes back as they left it, not from the template —
        // otherwise walking out of the window (or the carriage) and back re-lays every block they
        // mined and refills every chest. See PortalRoomMemory.
        long started = System.nanoTime();
        PortalRoomMemory.Recalled recalled = PortalTestSession.isTestStamp(pairKey) ? PortalRoomMemory.Recalled.NOTHING
            : PortalRoomMemory.recallTile(level, pairKey, tile, structure.roomName(), size);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.READ);
        if (recalled.snapshot() != null) {
            long stampStarted = System.nanoTime();
            // Not writeMask: under Single that swallows the whole tile, floor and roof included,
            // because the fresh path lays the two planes afterwards. A remembered copy carries its
            // own planes, as the player left them, so it is restored through the interior-only mask.
            PortalCarriageBuilder.stampTileFromBlob(level, origin, size, PortalRoomBlob.live(recalled.snapshot()),
                clearMask, restoreWriteMaskFor(structure, clearMask, origin, size, ground),
                keepFluid, pairKey, tile);
            relayFloorIfLost(level, structure, single, clearMask, origin, size, ground, tile, pairKey);
            PortalRoomMemory.markTileTouched(pairKey, tile);
            PortalRoomGravestones.countHeads(level, pairKey, tile, origin, size, structure.settings().marksGraves());
            PortalCopyTiming.mark(PortalCopyTiming.Phase.PASSES);
            long facesStarted = System.nanoTime();
            PortalStructure grown = structure.withTiling(structure.tiling().with(tile));
            refreshFacesAround(level, dims, grown, tile);
            PortalCopyTiming.mark(PortalCopyTiming.Phase.FACES);
            PortalCopyTiming.finish(PortalCopyTiming.Kind.RESTORED, structure.roomName(), pairKey, tile);
            long ended = System.nanoTime();
            // Server-thread time, split so a player's log can say whether their disk is what hurt.
            LOGGER.debug("[DungeonTrain] Portal pair {} copy {},{} restored as it was left in {} ms "
                    + "(check {}, read {}, stamp {}, faces {})",
                pairKey, tile.x(), tile.z(), PortalRoomMemory.ms(ended - started),
                PortalRoomMemory.ms(recalled.checkNanos()), PortalRoomMemory.ms(recalled.readNanos()),
                PortalRoomMemory.ms(facesStarted - stampStarted), PortalRoomMemory.ms(ended - facesStarted));
            return grown;
        }

        PortalCarriageBuilder.stampRoomAt(level, origin, dims, structure.roomName(), size,
            /*relight*/ true, clearMask, writeMask, structure.variantIndexFor(tile, pairKey),
            // The base tile's index, which every copy computes the same — what a cell that
            // overrides its room's Copies setting rolls from. See stampRoomAt.
            structure.variantIndexFor(PortalRoomTiling.Tile.BASE, pairKey),
            pairKey, tile,
            PortalRoomMobs.liveCount(level, PortalCarriageBuilder.footprintOf(level, structure, dims), pairKey),
            // The structure's own setting, not a fresh read of the variant: a portal already standing
            // keeps what it was built with, the same promise planStructure makes about the room.
            structure.settings().contents(), structure.settings().books(),
            keepFluid);

        // After the stamp, not instead of it: the stamp is what clears the rock this tile landed in,
        // and under Single its write half put nothing back. These two planes are the whole of what
        // an appended tile is in that case.
        PortalRoomSinglePlanes.write(level, origin, size, single, clearMask, /*relight*/ true,
            level.getSeed(), structure.variantIndexFor(tile, pairKey), ground);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.PASSES);

        // Nothing closes what the copy's own wall left open in a mouth's seal plane. Under Kept
        // (the default) the plane is that copy's end column, stamped as the author drew it — air
        // included. A repair step used to refill that air by the mouth's three-tier rule, which for
        // an open-sided room meant a wall of its floor block nobody drew; that is exactly the thing
        // Kept exists not to do. What stands beyond an authored opening when the next tile cannot
        // be stamped is basement rock, which is solid, and which the next tile replaces.

        PortalStructure grown = structure.withTiling(structure.tiling().with(tile));
        refreshFacesAround(level, dims, grown, tile);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.FACES);
        PortalCopyTiming.finish(PortalCopyTiming.Kind.FRESH, structure.roomName(), pairKey, tile);
        return grown;
    }

    /**
     * What this copy must not write into: whatever the clear mask already protects, plus — for
     * {@link PortalRoomMode#ENDLESS_OPEN} — every row of the tile but its ground and its ceiling.
     *
     * <p>Under {@link PortalRoomCopies.Kind#SINGLE} it is the <b>whole</b> tile instead, planes
     * included: those are written afterwards from one block, so the stamp has nothing to contribute
     * and laying the authored floor first would only be work to overwrite. {@code singlePlanes} is
     * passed in rather than read off the structure because the caller has already had to resolve the
     * block — a mask that swallowed a tile for a block that turned out not to exist would leave a
     * hole in the plain.</p>
     *
     * <p>Tested against {@code ENDLESS_OPEN} rather than {@code !tilesWholeRoom()}, which is also
     * true of {@link PortalRoomMode#BEDROCK} and is only unreachable for it because
     * {@link #tick} returns early for a mode that does not tile at all. That is a trap waiting for
     * the next mode to be added.</p>
     */
    // Package-private rather than private so it can be tested directly: it is pure, and it is the
    // whole of the ENDLESS_OPEN rule — getting it wrong either sprays loot again or fills the open
    // space with the rock the copy landed in.
    static PortalCorridorMask writeMaskFor(PortalStructure structure,
                                           PortalCorridorMask clearMask,
                                           BlockPos origin, Vec3i size,
                                           boolean singlePlanes, PortalRoomGround.Rows ground) {
        if (structure.mode() != PortalRoomMode.ENDLESS_OPEN) return clearMask;
        if (singlePlanes) {
            // The whole box, floor and roof included. Under Single the two planes are written
            // afterwards from one block (PortalRoomSinglePlanes), so there is nothing the stamp
            // should put anywhere in this tile — and masking the planes as well as the interior is
            // what keeps the authored floor from being laid down first and immediately overwritten.
            return clearMask.plus(new BoundingBox(
                origin.getX(), origin.getY(), origin.getZ(),
                origin.getX() + size.getX() - 1,
                origin.getY() + size.getY() - 1,
                origin.getZ() + size.getZ() - 1));
        }
        PortalCorridorMask above = clearMask.plus(new BoundingBox(
            origin.getX(), origin.getY() + ground.top() + 1, origin.getZ(),
            origin.getX() + size.getX() - 1,
            origin.getY() + size.getY() - 2,
            origin.getZ() + size.getZ() - 1));
        if (ground.bottom() == 0) return above;
        // A raised ground with open air under it: those rows are as empty as the ones above it.
        return above.plus(new BoundingBox(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX() - 1,
            origin.getY() + ground.bottom() - 1,
            origin.getZ() + size.getZ() - 1));
    }

    /**
     * The write mask a <b>remembered</b> copy is restored through: {@link #writeMaskFor} as though
     * the room did not repeat one block.
     *
     * <p>Under {@link PortalRoomCopies.Kind#SINGLE} the fresh-stamp mask covers the whole tile, since
     * the two planes are written afterwards from the palette. The restore never wrote them, so a
     * restored copy came back as an empty box the tiling counted as built: a ring of void round the
     * centre room for a player walking back to it (xMenskx, v0.2345.0). The saved copy already holds
     * its floor and roof, as the player left them; the interior stays masked, which is what keeps
     * restored chests from being placed and broken.</p>
     */
    static PortalCorridorMask restoreWriteMaskFor(PortalStructure structure,
                                                  PortalCorridorMask clearMask,
                                                  BlockPos origin, Vec3i size,
                                                  PortalRoomGround.Rows ground) {
        return writeMaskFor(structure, clearMask, origin, size, /*singlePlanes*/ false, ground);
    }

    /**
     * Lay a restored Single copy's planes again when its floor came back entirely empty.
     *
     * <p>Only a copy saved while the restore bug above stood can be like that: it was restored as an
     * empty box, then saved as one the next time it fell out of the window. A floor with some blocks
     * missing is a player's mining and is left as they left it.</p>
     */
    private static void relayFloorIfLost(ServerLevel level, PortalStructure structure,
                                         PortalRoomCopiesVariant single, PortalCorridorMask clearMask,
                                         BlockPos origin, Vec3i size, PortalRoomGround.Rows ground,
                                         Tile tile, int pairKey) {
        if (single.isEmpty() || single.isEmpty(PortalRoomCopiesVariant.Plane.FLOOR)) return;
        if (!floorIsEmpty(level, single, clearMask, origin, size, ground)) return;
        PortalRoomSinglePlanes.write(level, origin, size, single, clearMask, /*relight*/ true,
            level.getSeed(), structure.variantIndexFor(tile, pairKey), ground);
        LOGGER.debug("[DungeonTrain] Portal pair {} copy {},{} restored floorless — laid its floor again",
            pairKey, tile.x(), tile.z());
    }

    /** True when every floor cell of the tile outside the corridors is air. */
    private static boolean floorIsEmpty(ServerLevel level, PortalRoomCopiesVariant single,
                                        PortalCorridorMask clearMask, BlockPos origin, Vec3i size,
                                        PortalRoomGround.Rows ground) {
        int floorY = origin.getY() + ground.bottom();
        int floorTop = origin.getY() + PortalRoomSinglePlanes.floorTopRow(single, size, ground);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = origin.getX(); x < origin.getX() + size.getX(); x++) {
            for (int z = origin.getZ(); z < origin.getZ() + size.getZ(); z++) {
                for (int y = floorY; y <= floorTop; y++) {
                    pos.set(x, y, z);
                    if (clearMask.covers(pos)) continue;
                    if (!level.getBlockState(pos).isAir()) return false;
                }
            }
        }
        return true;
    }

    /**
     * The variant this structure's appended tiles are floored and roofed from, or empty when it does
     * not repeat one — or names one nothing answers to.
     *
     * <p>{@link PortalStructure#copies} rather than the raw setting, so a room whose walls were
     * changed away from Endless Open since it was authored stamps as Endless Open's neighbour would
     * rather than as a mode that cannot use the setting at all.</p>
     */
    private static PortalRoomCopiesVariant singlePalette(PortalStructure structure) {
        if (structure.mode() != PortalRoomMode.ENDLESS_OPEN) return PortalRoomCopiesVariant.empty();
        PortalRoomCopies copies = structure.copies();
        if (!copies.repeatsOneBlock()) return PortalRoomCopiesVariant.empty();
        return PortalRoomCopiesVariant.forRoom(structure.roomName(), copies);
    }

    /**
     * What this copy must not write into: the pair's corridors, when it sits on the row that runs
     * through them, plus every extra corridor standing anywhere.
     *
     * <p>This is what lets a twin be placed <b>once</b>, when its structure is built. The copy is
     * stamped around it rather than over it, so there is never anything to repair — no re-laying the
     * corridors each time a copy on that row appears, retires, or has a seam carved through it.</p>
     *
     * <p>The row test covers the pair alone. An extra corridor ({@link PortalRoomExits}) can stand on
     * any row at all, so its mask is added unconditionally — a room copy appearing beside one has to
     * be built around it exactly as the corridor row's is around the originals, or the stamp would
     * fill a working way back to the train with wall.</p>
     */
    /**
     * The mask a <b>copy's stamp</b> is made through: {@link #maskFor} without the seal planes, for a
     * room that repeats whole.
     *
     * <p>A seal plane stands one column outside the base room box, which is the wall plane of the copy
     * at tile {@code (±1, 0)}. Masked, that copy never writes the wall that touches the portal
     * carriage and the mouth's flattened mirror fill stands in for it — so the authored wall does not
     * repeat, and under {@link PortalRoomCopies.Kind#DYNAMIC} the wall a player sees is the base
     * room's roll. Released, the copy lays its own — air included, where the author drew air; nothing
     * refills that plane behind it.</p>
     *
     * <p><b>The author decides which.</b> {@link PortalRoomDoorWall} is the setting and it defaults to
     * {@link PortalRoomDoorWall#REPEATED}, so this returns the seal-less mask unless a room has asked
     * for {@link PortalRoomDoorWall#SEALED}. Read through {@code effectiveDoorWall}, which pins the
     * modes that cannot use the setting to Sealed whatever the default says.</p>
     *
     * <p><b>Only the seals, ever.</b> The corridor and plug boxes are never released whatever the
     * setting says — those hold the doorway.</p>
     */
    private static PortalCorridorMask stampMaskFor(PortalStructure structure, CarriageDims dims) {
        return PortalCarriageBuilder.allCorridorMask(
            structure, dims,
            // Masked only while the mouth's fill owns the plane. Kept hands it to the copy's own wall;
            // Open (Endless Open) hands it to the copy's floor and ceiling, or the floor would stop one
            // column short of the door.
            /*withSeals*/ structure.settings().effectiveDoorWall() == PortalRoomDoorWall.SEALED);
    }

    private static PortalCorridorMask maskFor(PortalStructure structure, CarriageDims dims,
                                              Tile tile) {
        // Every tile, not just the corridor row. That shortcut was right only while both corridors
        // stood on row zero; a pair that moved its exit (PortalRoomExits) can have it beside any tile
        // at all, and a copy stamped over it would fill the only way onward with wall.
        return PortalCarriageBuilder.allCorridorMask(structure, dims);
    }

    // ---------- erasing ----------

    /**
     * Clear {@code tile} back to air, then settle the faces its neighbours are now left with.
     *
     * <p><b>Its own box and not a block more.</b> A margin here would reach into whatever is next
     * door, and next door is another copy of the room — so it would take a column out of that
     * neighbour's <i>floor and ceiling</i> as well as its wall, leaving a one-block trench along the
     * seam that the repair below cannot fill (face work only ever touches the rows between the floor
     * and the ceiling, which is the whole point of it).</p>
     *
     * <p>Nothing outside a copy's own box needs clearing anyway. Everything the tiler writes lands
     * inside the box it belongs to, with one exception: a seam carve opens the near column of the
     * <i>neighbour's</i> wall as well as its own. That column belongs to the neighbour, and the
     * refresh below is what puts it back — exactly the rows the carve opened, so the damage and the
     * repair are the same shape.</p>
     */
    private static PortalStructure eraseTile(ServerLevel level, CarriageDims dims,
                                             PortalStructure structure, Tile tile, int pairKey) {
        PortalCopyTiming.begin();
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.tileOrigin(dims, layout, tile);
        Vec3i size = structure.roomSize();

        BoundingBox box = new BoundingBox(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX() - 1,
            origin.getY() + size.getY() - 1,
            origin.getZ() + size.getZ() - 1);

        // While its blocks are still there to read, and before the mob sweep: the next stamp of this
        // tile lays the copy as it was left (stampTile).
        String what = "copy " + tile.x() + "," + tile.z();
        PortalRoomMemory.ensureLoaded(level, origin, size, "portal pair " + pairKey + "'s " + what);
        PortalRoomMobs.sendStandingPetsHome(level, box, "a retiring " + what);
        PortalRoomMobs.Saved saved = rememberTile(level, dims, structure, tile, pairKey);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.SAVE);

        // Before the blocks go, and separately from PortalClear: `isLoose` spares mobs on purpose,
        // because a structure that RELOCATES should carry its occupants. A copy falling out of the
        // window is the other case — it should leave nothing behind. Without this the floor
        // disappears and the mobs stay, falling to the world floor, and since they are all
        // persistence-required that is a permanent leak rather than a passing mess.
        //
        // The whole volume, not only what this copy placed: a mob that had walked one tile over used
        // to be matched by no copy's reap at all. See PortalRoomMobs#sweepVolume.
        PortalRoomMobs.sweepVolume(level, box, pairKey, what, saved == null ? java.util.Set.of() : saved.ids());
        PortalCopyTiming.mark(PortalCopyTiming.Phase.SWEEP);

        PortalCorridorMask mask = maskFor(structure, dims, tile);
        PortalClear.clearBox(level, box, mask);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.CLEAR);

        PortalStructure shrunk = structure.withTiling(structure.tiling().without(tile));
        // The neighbours that were open onto this copy now face nothing, so they close again — which
        // is also what restores the column this copy's seam carve took out of each of them.
        for (int[] d : DIRECTIONS) {
            Tile neighbour = tile.offset(d[0], d[1]);
            if (shrunk.tiling().has(neighbour)) refreshFace(level, dims, shrunk, neighbour, -d[0], -d[1]);
        }
        PortalCopyTiming.mark(PortalCopyTiming.Phase.FACES);
        PortalCopyTiming.finish(PortalCopyTiming.Kind.ERASED, structure.roomName(), pairKey, tile);
        return shrunk;
    }

    /**
     * Capture copy {@code tile} into {@link PortalRoomMemory} when a player has stood in it, returning
     * the entities saved with it, or null when it was not captured. Not for an untouched copy (its template is what it still is). A copy
     * whose chunks have unloaded is loaded for the read: every caller erases the copy next, and
     * {@link PortalClear} loads the chunks to do that regardless — skipping the capture here only
     * meant the copy came back from its template (see {@link PortalRoomMemory} "Unloaded chunks").
     */
    public static PortalRoomMobs.Saved rememberTile(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                                    Tile tile, int pairKey) {
        if (Tile.BASE.equals(tile) || !PortalRoomMemory.isTileTouched(pairKey, tile)) return null;
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.tileOrigin(dims, layout, tile);
        Vec3i size = structure.roomSize();
        if (!PortalRoomMemory.ensureLoaded(level, origin, size,
                "portal pair " + pairKey + "'s copy " + tile.x() + "," + tile.z())) return null;
        long started = System.nanoTime();
        java.util.Set<java.util.UUID> ids =
            PortalRoomMemory.rememberTile(level, pairKey, tile, structure.roomName(), origin, size);
        if (ids == null) return null;
        // Server-thread time only. The writer logs what the save itself took.
        LOGGER.debug("[DungeonTrain] Portal pair {} copy {},{} remembered as it was left ({} ms)",
            pairKey, tile.x(), tile.z(), String.format("%.2f", (System.nanoTime() - started) / 1_000_000.0));
        return new PortalRoomMobs.Saved(tile, origin, size, ids, /*ownBoxOnly*/ true);
    }

    // ---------- faces ----------

    /**
     * Settle every face of {@code tile} and the facing side of each neighbour.
     *
     * <p>Called after a copy appears. Both sides are needed: the new copy's wall toward an existing
     * neighbour and that neighbour's wall toward it are two separate columns, and the seam is only
     * open when both are.</p>
     */
    public static void refreshFacesAround(ServerLevel level, CarriageDims dims,
                                          PortalStructure structure, Tile tile) {
        for (int[] d : DIRECTIONS) {
            refreshFace(level, dims, structure, tile, d[0], d[1]);
        }
    }

    /**
     * Open or close one face of one copy.
     *
     * <p>Every direction is treated the same, the corridor row included: {@link #eachFaceCell} drops
     * the cells a corridor owns, and along X from the base room that is the whole face — both the door
     * plane and the room's own column in front of it. What the player walks through there is the
     * door, laid once by {@code stampCorridors}, and none of the three operations below may touch
     * it.</p>
     */
    private static void refreshFace(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                    Tile tile, int dx, int dz) {
        boolean hasNeighbour = structure.tiling().has(tile.offset(dx, dz));
        switch (faceAction(structure, tile, dx, hasNeighbour)) {
            case CARVE -> carveSeam(level, dims, structure, tile, dx, dz);
            case CLOSE -> closeFace(level, dims, structure, tile, dx, dz);
            case OPEN -> openFace(level, dims, structure, tile, dx, dz);
            case NONE -> { }
        }
    }

    /** What {@link #refreshFace} does to one face. */
    // Package-private, as is the method that decides it: this is the whole of the face rule and it is
    // pure integer logic, so it is worth testing without a level standing up.
    enum FaceAction {
        /** Open the two wall columns between this copy and its neighbour. */
        CARVE,
        /** Wall off a face with nothing beyond it, from the room's own blocks. */
        CLOSE,
        /** Take the face away — {@link PortalRoomMode#ENDLESS_OPEN} only. */
        OPEN,
        /** Leave the face exactly as the stamp wrote it. */
        NONE
    }

    /**
     * Which of the three operations one face gets, or {@link FaceAction#NONE} for none of them.
     *
     * <p><b>{@link PortalRoomDoorWall#REPEATED} answers NONE for every face.</b> That setting says the
     * room's own walls are part of the tiling, and a wall that is part of the tiling is one the tiler
     * does not touch: the seam carve is what deletes the wall between two copies — which is what makes
     * an ordinary endless room read as one continuous hall — and closing is what fills an authored
     * opening at the outer edge.</p>
     *
     * <p><b>Why not "skip the carve, keep the close".</b> Closing only fills air whose mirror across
     * the room is a full block. In a room with matching openings on both facing walls — which is what
     * makes copies walkable at all — the mirror is air too, so it fills nothing and protects nothing.
     * Where the two walls differ it <i>does</i> fill, bricking up an authored opening on a face that
     * later gains a neighbour — and with the carve gone nothing would ever re-open it. It buys no
     * safety and loses the author's doorway for good, so the kept-walls answer is to leave the face
     * alone.</p>
     */
    static FaceAction faceAction(PortalStructure structure, Tile tile, int dx, boolean hasNeighbour) {
        if (structure.settings().effectiveDoorWall().repeats()) return FaceAction.NONE;
        if (hasNeighbour) return FaceAction.CARVE;
        if (structure.mode().closesOuterFaces() && !vacatedByAMovedExit(structure, tile, dx)) {
            return FaceAction.CLOSE;
        }
        return FaceAction.OPEN;
    }

    /**
     * True for the one face that must never be walled: the far end of the arrival room, on a pair that
     * has stood its exit somewhere else.
     *
     * <p>That face used to be the corridor's, and so was masked out of all of this. With the exit
     * moved it is ordinary room again — and the base tile is stamped before anything neighbours it, so
     * the very first face pass would find no neighbour and <b>wall it</b>, in the room's own blocks.
     * The seam carve reopens most of it a tick later when the next tile lands, but not all: a close
     * fills any air cell, while a carve only reopens cells that are open one step in on <i>both</i>
     * sides, so anything with authored geometry behind it stays bricked up for good. What a player
     * sees is a portal that sealed its own exit — the exact thing standing the exit elsewhere exists
     * to avoid.</p>
     *
     * <p>Left as the author wrote it instead. The room's own shell is still there; only the doorway
     * the corridor used to meet is open, and the next tile lands in a tick or two — the tiler fills
     * nearest-first and this is the nearest tile there is.</p>
     */
    private static boolean vacatedByAMovedExit(PortalStructure structure, Tile tile, int dx) {
        return dx > 0
            && Tile.BASE.equals(tile)
            && !Tile.BASE.equals(structure.exitTile());
    }

    /**
     * Open the two wall columns between {@code tile} and its neighbour, wherever both rooms are
     * already open one step further in.
     */
    private static void carveSeam(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                 Tile tile, int dx, int dz) {
        eachFaceCell(level, dims, structure, tile, dx, dz, /*interiorOnly*/ true, (wall, inner) -> {
            // Open the seam only where both rooms are already open one step further in, so the
            // passage that appears is the passage that exists on both sides.
            BlockPos innerFar = wall.offset(dx * 2, 0, dz * 2);
            if (!level.getBlockState(inner).isAir() || !level.getBlockState(innerFar).isAir()) return;
            // Through clearCell, not setBlock: an authored chest standing against a face would
            // otherwise spill its contents when the seam opens through it.
            PortalClear.clearCell(level, wall);
            // The far column belongs to the neighbour; eachFaceCell has already dropped every cell
            // whose far side is a corridor's, so writing it here needs no second guard.
            PortalClear.clearCell(level, wall.offset(dx, 0, dz));
        });
    }

    /**
     * Wall off a face that has nothing beyond it, filling only what the author left as air —
     * <b>in the room's own blocks</b>.
     *
     * <p>The fill used to be {@link PortalCarriageBuilder#POCKET_SHELL}, which is the built-in
     * room's palette and belongs to nothing else in an authored room. The boundary then read as
     * walls of polished blackstone brick added into somebody else's library. It is a boundary that
     * should not be visible as one: what closes the face is what the player would have seen had the
     * next copy been there.</p>
     *
     * <p>Which is knowable exactly, because every copy is the same room. Beyond the {@code +x} face
     * stands the next copy's {@code -x} wall, and that is block-for-block this copy's own
     * {@code -x} wall at the same height and the same lateral position — so each cell is filled from
     * its mirror across the room.</p>
     *
     * <p><b>A cell whose mirror is not a block is left alone.</b> Nothing is invented to stand in for
     * it. A room whose faces are open — {@code distantenemies} is a sculk floor, a sculk ceiling and
     * pillars, with no side walls anywhere, which is what lets you see the enemies it is named for —
     * has no wall at its boundary either, and that is right: any material picked for it is a column
     * of blocks the author never put there, standing in the middle of a space that is meant to read
     * as open. Where a room does have a wall, the mirror finds it and the wall carries on.</p>
     *
     * <p>The corridor mouth now follows the same rule rather than being exempt from it. It used to
     * keep its own ring of polished blackstone — {@code PortalCarriageBuilder.sealCorridorMouth},
     * laid once with the twin and masked out of the face work below — on the grounds that a way back
     * to the train may look like one. Fifty blocks of it per corridor, and an endless room scattering
     * corridors every few tiles, settled that: it is the same palette repeating out across a room it
     * has nothing to do with, only concentrated. Both boundaries are now built from the room.</p>
     *
     * <p>Which makes the seal plane a legal <b>source</b> for the fill here, not merely a masked
     * destination: the outer faces of the tiles at {@code (±1, 0)} mirror onto it, so they inherit
     * whatever the mouth was built from — the room's own wall, now, rather than blackstone.</p>
     */
    private static void closeFace(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                  Tile tile, int dx, int dz) {
        Vec3i size = structure.roomSize();
        int mirrorX = -dx * (size.getX() - 1);
        int mirrorZ = -dz * (size.getZ() - 1);
        eachFaceCell(level, dims, structure, tile, dx, dz, /*interiorOnly*/ false, (wall, inner) -> {
            if (!level.getBlockState(wall).isAir()) return;
            BlockPos mirror = wall.offset(mirrorX, 0, mirrorZ);
            BlockState mirrored = level.getBlockState(mirror);
            if (!usableAsFill(level, mirror, mirrored)) return;
            level.setBlock(wall, mirrored, Block.UPDATE_ALL);
        });
    }

    /**
     * True when {@code state} may be copied into a wall.
     *
     * <p>Three things are refused. <b>Air</b>, which would close nothing. <b>Anything carrying a
     * block entity</b> — copying a chest's state without its NBT plants empty chests along the
     * boundary, and it is the same hazard {@link PortalClear} and {@link #stampTile} are both
     * written around from the other direction. And <b>anything that is not a full block</b>: a
     * mirrored torch, stair or trapdoor keeps the facing it had on the far wall, so it would hang
     * off the boundary the wrong way round and leave a hole besides.</p>
     *
     * <p>Shared with {@code PortalCarriageBuilder.sealFillFor}, which fills a corridor's mouth from
     * the room's own blocks on the same terms. One test rather than two, so the two boundaries
     * cannot come to disagree about what may stand in a wall.</p>
     */
    static boolean usableAsFill(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.isAir()
            && !state.hasBlockEntity()
            && state.getFluidState().isEmpty()
            && state.isCollisionShapeFullBlock(level, pos);
    }

    /** Take a face away — {@link PortalRoomMode#ENDLESS_OPEN} only. */
    private static void openFace(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                 Tile tile, int dx, int dz) {
        eachFaceCell(level, dims, structure, tile, dx, dz, /*interiorOnly*/ true, (wall, inner) -> {
            // Same test as the seam carve, for the same reason: only where the room behind it is
            // already open, so an authored pillar standing against the wall is not hollowed out.
            if (!level.getBlockState(inner).isAir()) return;
            PortalClear.clearCell(level, wall);
        });
    }

    /** What {@link #eachFaceCell} hands to each of the three face operations. */
    @FunctionalInterface
    private interface FaceCell {
        /**
         * @param wall  the cell in this room's own wall on that side
         * @param inner the cell one step further into this room
         */
        void accept(BlockPos wall, BlockPos inner);
    }

    /**
     * Walk one face of one copy: the wall plane on side {@code (dx, dz)}, over the rows between the
     * floor and the ceiling.
     *
     * <p>{@code interiorOnly} drops the two extreme columns as well, which is what leaves a pillar
     * where four rooms meet — and, more usefully, what stops carving a seam and closing a face from
     * having to be ordered against each other, since they then never touch the same cell.</p>
     */
    private static void eachFaceCell(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                     Tile tile, int dx, int dz, boolean interiorOnly, FaceCell body) {
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.tileOrigin(dims, layout, tile);
        Vec3i size = structure.roomSize();
        // Masked here rather than in each of the three face operations, so none of them can forget:
        // a face along X from the base room runs straight into a door plane, and the door is placed
        // once and must survive. Two cells short of it, not one — see the facedBy check below.
        // Extra corridors are in the mask for the same reason and with the same force: a face closing
        // across one of their door planes would brick up a way out that a player can see.
        PortalCorridorMask mask = PortalCarriageBuilder.allCorridorMask(structure, dims);

        int x0 = origin.getX();
        int x1 = x0 + size.getX() - 1;
        int z0 = origin.getZ();
        int z1 = z0 + size.getZ() - 1;
        // Floor and ceiling are never touched: they are what a room stands on, and in Endless Open
        // they are the only thing that repeats.
        int yLow = origin.getY() + 1;
        int yHigh = origin.getY() + size.getY() - 2;
        // A raised Endless Open ground is floor too. Its row is mostly air behind the edge column
        // when the room's own floor is lower, so a face would otherwise cut the plain's edge away.
        PortalRoomGround.Rows ground = structure.settings().groundRows(dims, size.getY());

        int inset = interiorOnly ? 1 : 0;

        if (dz != 0) {
            int wallZ = dz > 0 ? z1 : z0;
            for (int x = x0 + inset; x <= x1 - inset; x++) {
                for (int y = yLow; y <= yHigh; y++) {
                    if (ground.contains(y - origin.getY())) continue;
                    BlockPos wall = new BlockPos(x, y, wallZ);
                    if (mask.covers(wall) || mask.facedBy(wall, 0, dz)) continue;
                    body.accept(wall, wall.offset(0, 0, -dz));
                }
            }
            return;
        }
        int wallX = dx > 0 ? x1 : x0;
        for (int z = z0 + inset; z <= z1 - inset; z++) {
            for (int y = yLow; y <= yHigh; y++) {
                if (ground.contains(y - origin.getY())) continue;
                BlockPos wall = new BlockPos(wallX, y, z);
                // The room's own end column is not masked — the mask stops at the door plane — but
                // the door is what stands in front of it, so it is the corridor's all the same.
                // Without this the base room's end plane is bricked up right across its doorway.
                if (mask.covers(wall) || mask.facedBy(wall, dx, 0)) continue;
                body.accept(wall, wall.offset(-dx, 0, 0));
            }
        }
    }

    // ---------- whether a copy may be built at all ----------

    /** Every other pair's claim, as {@link #canStamp} tests against it. */
    private static List<BoundingBox> claimsOf(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                              Collection<PortalStructure> neighbours) {
        List<BoundingBox> claims = new ArrayList<>(neighbours.size());
        for (PortalStructure other : neighbours) {
            if (other == structure) continue;
            claims.add(PortalCarriageBuilder.claimOf(level, other, dims));
        }
        return claims;
    }

    private static boolean canStamp(ServerLevel level, CarriageDims dims, PortalStructure structure,
                                    Tile tile, List<BoundingBox> otherClaims) {
        BoundingBox box = tileBox(dims, structure, tile);
        if (!chunksLoaded(level, box)) return false;
        // The whole area the copies would then span, not just this copy's own box. The fog is the
        // bounding rectangle of what stands, so a room that grew around another pair — refused only
        // in the one row the other pair sits in — had that pair inside its fog, walls open, in plain
        // sight (bug F09M6DEK). The other side's claim already spans its own copies (footprintOf reads
        // the tiled bounds), so whichever room grows second stops at the first.
        BoundingBox grown = grownTiledArea(dims, structure, tile);
        for (BoundingBox otherClaim : otherClaims) {
            if (growthConflicts(grown, otherClaim)) {
                long skipped = SKIPPED_OVERLAP_LOG.record().orElse(0L);
                if (skipped > 0) {
                    LOGGER.debug("[DungeonTrain] Portal room copies skipped — would reach another pair: {} in last {}s (latest at {})",
                        skipped, SKIPPED_OVERLAP_LOG.intervalSeconds(), tile);
                }
                return false;
            }
        }
        return true;
    }

    /**
     * The box the room's copies would span with {@code tile} added: the bounding rectangle of every
     * tile, one block of skin around it, one row under the floor and one over the top — measured the
     * way {@link PortalCarriageBuilder#footprintOf} measures the tiled part of a footprint.
     *
     * <p>No level: tiling modes never sweep a void halo, so for them the claim is the footprint, and
     * the corridors and base room were already cleared against every other pair when it was stamped.</p>
     */
    static BoundingBox grownTiledArea(CarriageDims dims, PortalStructure structure, Tile tile) {
        PortalStructure grown = structure.withTiling(structure.tiling().with(tile));
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, grown.kind());
        BlockPos roomOrigin = grown.roomOrigin(dims, layout);
        return new BoundingBox(
            grown.tiledMinX(dims, layout) - 1, roomOrigin.getY() - 1, grown.tiledMinZ(dims, layout) - 1,
            grown.tiledMaxX(dims, layout) + 1, roomOrigin.getY() + grown.roomSize().getY(),
            grown.tiledMaxZ(dims, layout) + 1);
    }

    /**
     * Whether a room grown to {@code grownArea} would reach another pair's claim.
     *
     * <p>{@link PortalCarriageBuilder#claimsConflict} rather than a plain intersect: neighbouring
     * lanes share one skin row, and that must not stop a room in the lane below from growing.</p>
     */
    static boolean growthConflicts(BoundingBox grownArea, BoundingBox otherClaim) {
        return PortalCarriageBuilder.claimsConflict(grownArea, otherClaim);
    }

    /** A copy's world box, with the block of margin its closed faces and skin occupy. */
    private static BoundingBox tileBox(CarriageDims dims, PortalStructure structure, Tile tile) {
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.tileOrigin(dims, layout, tile);
        Vec3i size = structure.roomSize();
        return new BoundingBox(
            origin.getX() - 1, origin.getY(), origin.getZ() - 1,
            origin.getX() + size.getX(), origin.getY() + size.getY(), origin.getZ() + size.getZ());
    }

    /**
     * True when every chunk column the copy would touch is already loaded.
     *
     * <p>Asked, never forced. Forcing here would be a {@code getChunk(FULL, true)} on the server tick
     * from inside the portal loop, which is the shape of the Sable worldgen deadlock — and the cost of
     * saying no is only that a copy does not appear, which the fog clamp already hides.</p>
     */
    // Package-private rather than private: PortalExitCopyTiler asks the same question of an extra
    // corridor's box, and the answer has to be the same one — a second implementation is a second
    // chance to force a load on the server tick.
    static boolean chunksLoaded(ServerLevel level, BoundingBox box) {
        int minChunkX = SectionPos.blockToSectionCoord(box.minX());
        int maxChunkX = SectionPos.blockToSectionCoord(box.maxX());
        int minChunkZ = SectionPos.blockToSectionCoord(box.minZ());
        int maxChunkZ = SectionPos.blockToSectionCoord(box.maxZ());
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                // Not hasChunk: that is true while the chunk is still generating. See ChunkColumnCache.
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }
}
