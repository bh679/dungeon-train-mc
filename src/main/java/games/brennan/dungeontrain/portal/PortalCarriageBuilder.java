package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.editor.MultiBlockVariants;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.ContainerContentsPlacement;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.PortalRoomContentsAllowStore;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.StageResolver;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsAllowList;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.train.TrainMembership;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.StagePlacementScope;
import games.brennan.dungeontrain.util.AsyncPerfLog;
import games.brennan.dungeontrain.util.DtLogging;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.Set;

/**
 * Stamps the portal corridor — both the carriage copy and its static twin.
 *
 * <p><b>Identical by construction.</b> One pure function, {@link #stateAt}, answers "what block
 * belongs at this carriage-local cell". The carriage stamp and the twin stamp both drive it over
 * the same box, so the two copies cannot disagree: there is a single definition of the geometry, not
 * two that have to be kept in sync by review.</p>
 *
 * <p><b>Light saturation, not distance.</b> The crossing zone's floor is sea lanterns. Minecraft
 * block light is the <i>maximum</i> over sources, so with the local value pinned near 15, light
 * leaking in from the adjacent carriage through the near doorway cannot change what the player
 * sees — the two copies read identically however bright the rest of the train is. This is what lets
 * a 9-block carriage do a job that needs 32 blocks in the free-standing version, where a closed door
 * is no help ({@code BlockBehaviour.getLightBlock} returns 1 for anything not solid-render).</p>
 *
 * <p><b>Baffles, for sight rather than light.</b> Staggered walls just inside each door break every
 * straight line between the crossing zone and either doorway, so the player can never see the far
 * end — which is the one place the two copies genuinely differ (the next carriage on one side, the
 * pocket area on the other).</p>
 *
 * <p>Plan view of the interior at floor level, for a default 9×7×7 carriage — {@code D} door,
 * {@code ▓} baffle, {@code ░} lantern floor (the crossing zone), {@code ·} plain floor:</p>
 * <pre>
 *        x:  0  1  2  3  4  5  6  7  8
 *   z=5      ·  ·  ░  ░  ░  ░  ░  ·  ·
 *   z=4      ·  ·  ░  ░  ░  ░  ░  ·  ·
 *   z=3      D  ▓  ░  ░  ░  ░  ░  ▓  D
 *   z=2      ·  ▓  ░  ░  ░  ░  ░  ▓  ·
 *   z=1      ·  ▓  ░  ░  ░  ░  ░  ▓  ·
 * </pre>
 * <p>The walk is a dog-leg: in at {@code z=3}, around to {@code z=4/5} past the first baffle, across
 * the crossing zone, and back to {@code z=3} to leave. No straight line runs from either doorway to
 * the midpoint, because both baffles interrupt the walkway centre.</p>
 * <p>Both baffles block the same side, so the corridor happens to be mirror-symmetric — a look
 * preference rather than a requirement, since a pair's carriage and twin are stamped from the same
 * source whatever their {@link PortalCarriageRole} and nothing is mirrored between them.</p>
 *
 * <p>Follows {@code CarriagePlacer.legacyPlaceAt}'s contract for code-generated carriage geometry:
 * {@code null} means "leave this cell", and writes go through the section-local fast path on the
 * spawn side (Sable relights the sub-level afterwards) or the light engine in an editor plot.</p>
 */
public final class PortalCarriageBuilder {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final org.slf4j.Logger PERF_LOGGER = org.slf4j.LoggerFactory.getLogger(DtLogging.PERF);

    /** Asks for a column {@link #footprintReady} is waiting on; restated each tick it still waits. */
    private static final TicketType<ChunkPos> STAMP_WAIT_TICKET =
        TicketType.create("dungeontrain_portal_stamp_wait", Comparator.comparingLong(ChunkPos::toLong), 60);

    /**
     * Size mismatches already reported, so the editor's size steppers do not fill a log.
     *
     * <p>Keyed on the room and both sizes, not on the room alone: a stepper walked from 11 to 13
     * one click at a time is three distinct mismatches worth seeing once each, while the same click
     * re-stamping the same plot over and over is one. Never cleared — the set is bounded by the
     * number of distinct sizes an author steps through in a session, and a mismatch that has been
     * said once has been said.</p>
     */
    private static final Set<String> REPORTED_SIZE_MISMATCHES = ConcurrentHashMap.newKeySet();

    /** Corridor shell — walls, floor, ceiling, door planes and baffles. */
    private static final BlockState SHELL = Blocks.STONE_BRICKS.defaultBlockState();
    /**
     * The stage placeholder the cart between a pair's corridors is built from — see
     * {@link #middleShell}.
     */
    private static final String MIDDLE_SHELL_PLACEHOLDER = "stage_stone_bricks";

    /** Crossing-zone floor. Light 15 at source, which is what makes external leakage irrelevant. */
    private static final BlockState CROSSING_LIGHT = Blocks.SEA_LANTERN.defaultBlockState();

    /**
     * The two blocks between a pair's two dummy doors, while the portal still works — see
     * {@link PortalCentreWall}.
     *
     * <p>Deliberately not the corridor's own {@link #SHELL}. This is the one cell of the wall a player
     * can meet head-on, and a plain plate rather than more masonry is what makes it legible when a
     * severed pair opens it into a walk-through.</p>
     */
    static final BlockState CENTRE_WALL_DOORWAY = Blocks.BLACK_CONCRETE.defaultBlockState();

    /** Pocket-area palette, beyond the twin's far door — deliberately shares nothing with the corridor. */
    static final BlockState POCKET_SHELL = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    static final BlockState POCKET_FLOOR = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
    private static final BlockState POCKET_LIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    /** Solid fill behind the twin's dummy door. */
    private static final BlockState PLUG = Blocks.DEEPSLATE.defaultBlockState();
    /**
     * {@link PortalRoomMode#BEDROCK}'s unbreakable rock: the skin one block outside the room
     * box and outside each corridor, and the plug behind each twin's outer door — see
     * {@link PortalRoomMode#sealsCorridors}.
     */
    private static final BlockState LOCK = Blocks.BEDROCK.defaultBlockState();

    /**
     * What {@code structure}'s shell is actually written in: the block its author picked, or
     * {@link #LOCK} where they picked nothing or named something this world does not have.
     *
     * <p>Air is the one id that is honoured rather than resolved through
     * {@link PortalRoomSinglePlanes#stateFor}, which deliberately reports air as "no block": there,
     * an unresolvable floor would drop a player out of the world, so falling back is the safe answer.
     * Here air is a value an author can only reach by emptying their hand on the row, and it means
     * exactly what it says — no shell at all. See {@link PortalRoomLock}.</p>
     */
    static BlockState lockStateFor(PortalStructure structure) {
        PortalRoomLock lock = structure.lock();
        if (lock.isAir()) return Blocks.AIR.defaultBlockState();
        return PortalRoomSinglePlanes.stateFor(lock.blockId()).orElse(LOCK);
    }
    /** What a liquid found against a room's outside wall is replaced with — the rock it is cut into. */
    private static final BlockState FLUID_PLUG = Blocks.DEEPSLATE.defaultBlockState();

    private static final int PLUG_DEPTH = 3;

    /** Ceiling lights sit this far in from the room's interior edges, repeating every {@link #LIGHT_SPACING}. */
    private static final int LIGHT_INSET = 2;
    private static final int LIGHT_SPACING = 6;

    /**
     * The carriage variant a {@link PortalCorridorKind#LONG} corridor is authored as:
     * {@code user/templates/portal.nbt}.
     */
    private static final CarriageVariant PORTAL_VARIANT = CarriageVariant.custom("portal");

    /**
     * The carriage variant a {@link PortalCorridorKind#SHORT} corridor is authored as:
     * {@code user/templates/portal_short.nbt}.
     *
     * <p><b>A second variant rather than a second size of the first.</b> A template is stored and
     * validated against one box ({@code CarriagePlacer.sizeMatches}), and the two kinds are different
     * boxes — 13×7×7 against 9×7×7 at the default dims. One id could only ever describe one of
     * them, and the other would be silently rejected on size and fall back to the built-in
     * geometry.</p>
     */
    private static final CarriageVariant PORTAL_SHORT_VARIANT = CarriageVariant.custom("portal_short");

    /**
     * The carriage variant the cart between the two corridors is authored as:
     * {@code user/templates/portal_middle.nbt}.
     */
    private static final CarriageVariant MIDDLE_VARIANT = CarriageVariant.custom("portal_middle");

    /**
     * The contents authored for the inside of a corridor: {@code contents/portal.nbt}.
     *
     * <p>Interior-sized against the <b>corridor's</b> box rather than a carriage's, so 11×5×5 at the
     * default dims — see {@link CarriageContentsPlacer#contentsDims}. Weighted 0 in
     * {@code contents/weights.json} so it never enters an ordinary carriage's random pick: it is the
     * corridor's own furnishing, and its interior would not fit a carriage in any case.</p>
     */
    private static final CarriageContents PORTAL_CONTENTS = CarriageContents.custom("portal");

    /**
     * The contents authored for the inside of a {@link PortalCorridorKind#SHORT} corridor:
     * {@code contents/portal_short.nbt}. Interior-sized against a carriage rather than the longer
     * corridor box, and weighted 0 in {@code contents/weights.json} for the same reason
     * {@link #PORTAL_CONTENTS} is.
     */
    private static final CarriageContents PORTAL_SHORT_CONTENTS = CarriageContents.custom("portal_short");

    private PortalCarriageBuilder() {}

    /** The contents variant authored for the inside of a corridor of this kind. */
    public static CarriageContents portalContents(PortalCorridorKind kind) {
        return kind == PortalCorridorKind.SHORT ? PORTAL_SHORT_CONTENTS : PORTAL_CONTENTS;
    }

    /** The carriage variant a corridor of this kind is authored as. */
    public static CarriageVariant portalVariant(PortalCorridorKind kind) {
        return kind == PortalCorridorKind.SHORT ? PORTAL_SHORT_VARIANT : PORTAL_VARIANT;
    }

    /** Both corridor variants, in {@link PortalCorridorKind} order — the pool the kind is drawn from. */
    public static List<CarriageVariant> corridorVariants() {
        return List.of(PORTAL_VARIANT, PORTAL_SHORT_VARIANT);
    }

    /**
     * True if {@code variant} is any part of a portal — either corridor, or the cart between.
     *
     * <p>What keeps the portal templates out of the ordinary carriage pool
     * ({@code CarriagePlacer.variantForIndex}). It used to be a weight of 0 in
     * {@code templates/weights.json}, which had two holes: {@code LOOPING} mode ignores weights
     * outright and cycles every registered variant, and the weights are now what the two corridor
     * kinds are drawn <i>against</i> ({@link PortalCarriageSelection#corridorKindFor}), so they can
     * no longer be 0. A portal carriage is decided by
     * {@link PortalCarriageSelection#isPortalCarriage} and by nothing else.</p>
     */
    public static boolean isPortalVariant(CarriageVariant variant) {
        return variant != null
            && (variant.equals(PORTAL_VARIANT)
             || variant.equals(PORTAL_SHORT_VARIANT)
             || variant.equals(MIDDLE_VARIANT));
    }

    public static CarriageVariant middleVariant() {
        return MIDDLE_VARIANT;
    }

    /**
     * The volume this structure's two corridors own — see {@link PortalCorridorMask}. Built here
     * because {@code PLUG_DEPTH} is this class's business and nothing else should be guessing it.
     *
     * <p>The pair's own corridors only. An endless room's <b>extra</b> corridors are
     * {@link #exitCopyMask}'s business, and the two are unioned at the call site rather than here so
     * that a caller which genuinely means "the base pair" — the erase of a structure that has already
     * drained, say — is not quietly handed a mask that spares copies which are no longer there.</p>
     */
    public static PortalCorridorMask corridorMask(PortalStructure structure, CarriageDims dims) {
        return corridorMask(structure, dims, /*withSeals*/ true);
    }

    /**
     * As {@link #corridorMask(PortalStructure, CarriageDims)}, with the two mouths' seal planes
     * optional — see
     * {@link PortalCorridorMask#forStructure(PortalStructure, CarriageDims, PortalCarriageLayout, int, boolean)}.
     */
    public static PortalCorridorMask corridorMask(PortalStructure structure, CarriageDims dims,
                                                  boolean withSeals) {
        return PortalCorridorMask.forStructure(
            structure, dims, layoutFor(dims, structure.kind()), PLUG_DEPTH, withSeals);
    }

    /**
     * How far a plug reaches past its corridor.
     *
     * <p>Exposed rather than duplicated: {@link PortalExitCopyTiler} has to size a copy's erase to
     * exactly what {@link #stampCorridorHalf} wrote, and a second copy of this number is a second
     * chance for the two to disagree — which shows up as a ring of plug blocks left standing where a
     * corridor used to be.</p>
     */
    public static int plugDepth() {
        return PLUG_DEPTH;
    }

    /**
     * The volume this structure's <b>extra</b> corridors own — one
     * {@link PortalCorridorMask#forCorridor} per standing {@link PortalExitSites.Site}, unioned.
     *
     * <p>Every write the endless tiling makes has to skip these for exactly the reason it skips the
     * base pair's ({@link PortalCorridorMask}'s javadoc): a copy is laid <b>once</b>, and every room
     * copy stamped afterwards is built around it rather than over it and repaired. The difference is
     * only that this set changes over a visit — a copy appears with its anchor tile and retires long
     * after it — so it is read fresh from the structure each time rather than fixed at build.</p>
     */
    public static PortalCorridorMask exitCopyMask(PortalStructure structure, CarriageDims dims) {
        return exitCopyMask(structure, dims, /*withSeals*/ true);
    }

    /** As {@link #exitCopyMask(PortalStructure, CarriageDims)}, with the seal planes optional. */
    public static PortalCorridorMask exitCopyMask(PortalStructure structure, CarriageDims dims,
                                                  boolean withSeals) {
        PortalExitCopies copies = structure.exitCopies();
        if (copies.isEmpty()) return PortalCorridorMask.NONE;
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());
        PortalCorridorMask mask = PortalCorridorMask.NONE;
        for (PortalExitSites.Site site : copies.sites()) {
            mask = mask.plus(PortalCorridorMask.forCorridor(
                structure.shadowAt(site.tile()), dims, layout, PLUG_DEPTH, site.role(), withSeals));
        }
        return mask;
    }

    /** Everything any corridor of this structure owns: the base pair and every standing copy. */
    public static PortalCorridorMask allCorridorMask(PortalStructure structure, CarriageDims dims) {
        return allCorridorMask(structure, dims, /*withSeals*/ true);
    }

    /**
     * As {@link #allCorridorMask(PortalStructure, CarriageDims)}, with every mouth's seal plane
     * optional.
     *
     * <p>Only one caller passes {@code false}: the stamp of a room copy under
     * {@link PortalRoomMode#ENDLESS_REPETITION}, whose own wall plane <i>is</i> a seal plane. Every
     * other path — the face work, the erase, the corridor stamps — keeps them, because a seal is the
     * only thing between an unbuilt tile and the basement.</p>
     */
    public static PortalCorridorMask allCorridorMask(PortalStructure structure, CarriageDims dims,
                                                     boolean withSeals) {
        return corridorMask(structure, dims, withSeals)
            .plus(exitCopyMask(structure, dims, withSeals));
    }

    /**
     * The layout for a world's carriage dims.
     *
     * <p>Note the <b>length is the corridor's, not the carriage's</b> — see
     * {@link PortalCorridorSize}. Everything downstream of the layout (the midpoint the swap fires
     * on, the far door, the far baffle, the crossing zone, the containment bounds) is derived from
     * that number, so this one substitution is what makes the corridor longer than its slot
     * everywhere at once.</p>
     */
    public static PortalCarriageLayout layoutFor(CarriageDims dims, PortalCorridorKind kind) {
        return new PortalCarriageLayout(
            PortalCorridorSize.corridorLength(dims, kind), dims.height(), dims.width());
    }

    /** The box a corridor's blocks occupy — {@code dims} with the corridor's own length. */
    public static CarriageDims corridorDims(CarriageDims dims, PortalCorridorKind kind) {
        return PortalCorridorSize.corridorDims(dims, kind);
    }

    /**
     * Put a portal corridor at {@code origin}: the authored {@code portal} template when one exists,
     * the built-in geometry when it does not.
     *
     * <p><b>Every corridor in the system goes through here</b> — the carriage and both twins alike.
     * That is what keeps a carriage and its twin identical whichever source is live, and it is why
     * editing the template changes both halves of a crossing rather than one.</p>
     *
     * @param relight {@code true} for blocks nothing lifts into a Sable sub-level (a twin standing in
     *                the world, or an editor plot); {@code false} on the spawn path
     */
    public static void stampCorridorFrom(ServerLevel level, BlockPos origin, CarriageDims dims,
                                         PortalCorridorKind kind, boolean relight) {
        stampCorridorFrom(level, origin, dims, kind, relight, /*withContents*/ false);
    }

    /**
     * As above, optionally laying the authored {@code portal} contents into the corridor's interior
     * on top of the shell.
     *
     * <p><b>{@code withContents} is about the editor, not about lighting.</b> The two live paths —
     * the carriage copy and its twin — pass {@code true}, so both halves of a crossing get the same
     * furnishing from the same call and stay identical by construction. The <i>carriage editor's</i>
     * plot passes {@code false}: that plot is captured back into {@code portal.nbt} on save, and
     * stamping the contents into it would bake them into the shell template, which then stamps them
     * again underneath the contents pass. The contents have their own plot to be authored in.</p>
     */
    /**
     * The {@code pairKey} for a corridor that belongs to no pair — the editor plot, which stamps the
     * shell with {@code withContents = false} and so never rolls anything.
     */
    public static final int NO_PAIR = Integer.MIN_VALUE;

    /** {@link #stampCorridorFrom} for a corridor with no pair; only valid without contents. */
    public static void stampCorridorFrom(ServerLevel level, BlockPos origin, CarriageDims dims,
                                         PortalCorridorKind kind, boolean relight,
                                         boolean withContents) {
        if (withContents) {
            throw new IllegalArgumentException("corridor contents need a pairKey to roll against");
        }
        // ENTRY is arbitrary and never read: NO_PAIR turns both rolling passes off outright.
        stampCorridorFrom(level, origin, dims, kind, relight, false, NO_PAIR, PortalCarriageRole.ENTRY);
    }

    public static void stampCorridorFrom(ServerLevel level, BlockPos origin, CarriageDims dims,
                                         PortalCorridorKind kind, boolean relight,
                                         boolean withContents, int pairKey,
                                         PortalCarriageRole role) {
        // Looked up against the CORRIDOR's dims, not the world's carriage dims: a LONG corridor's
        // template is longer than every other carriage template (PortalCorridorSize), and
        // CarriagePlacer's size gate would reject it against the wrong figure and silently drop to
        // the built-in. A SHORT corridor's box happens to equal a carriage's, which is exactly why
        // the two kinds cannot share one variant id.
        Optional<StructureTemplate> stored = CarriageTemplateStore.get(
            level, portalVariant(kind), PortalCorridorSize.corridorDims(dims, kind));
        if (stored.isPresent()) {
            CarriagePlacer.stampTemplateAt(level, origin, stored.get(), relight);
        } else {
            stampBuiltIn(level, origin, dims, kind, relight);
        }
        applyCorridorVariants(level, origin, dims, kind, pairKey, role);
        if (withContents) stampCorridorContents(level, origin, dims, kind, pairKey, role);
    }

    /**
     * Roll the corridor shell's own authored block variants over the stamp that just landed.
     *
     * <p><b>Rolled against {@code (trainSeed, corridorIndex)} — the same frame as any other
     * carriage.</b> The variant picker keys on {@code (seed, index, lockId)}, and a crossing is a
     * carriage and a twin that never see each other, so the key has to be something both stamp sites
     * derive identically with no state passing between them. {@link PortalCarriageRole#corridorIndexOf}
     * is exactly that: a pure function of the pair's anchor and the corridor's role, and every site
     * that stamps a corridor knows its role. The seed is the train's own
     * ({@link PortalCarriageSelection#generationSeed}), not the raw {@code level.getSeed()} — see
     * {@link #stampCorridorContents}, which rolls in the same frame for the same reasons.</p>
     *
     * <p>Skipped for {@link #NO_PAIR} — the editor plot has no pair to roll against, and showing
     * the author a resolved roll instead of the master blocks would misrepresent what they are
     * editing (the plot is captured back into {@code portal.nbt} on save).</p>
     *
     * <p>Handed the WORLD's carriage dims, not the corridor's. The sidecar does have to be looked
     * up at the corridor box — it is longer than a carriage and the size gate would drop every
     * entry past the carriage's own length — but {@code CarriagePlacer.variantDims} already grows
     * the portal variant's dims on the way in, and {@link PortalCorridorSize#corridorDims} is not
     * idempotent (it adds the overrun each time). Passing an already-grown box would stretch it a
     * second time and miss the template.</p>
     */
    private static void applyCorridorVariants(ServerLevel level, BlockPos origin, CarriageDims dims,
                                              PortalCorridorKind kind, int pairKey,
                                              PortalCarriageRole role) {
        if (pairKey == NO_PAIR) return;
        CarriagePlacer.applyVariantBlocks(level, origin, portalVariant(kind), dims,
            PortalCarriageSelection.generationSeed(level),
            PortalCarriageRole.corridorIndexOf(pairKey, role));
    }

    /**
     * Lay the {@code portal} contents into a corridor's interior.
     *
     * <p><b>Blocks only.</b> {@code CarriageContentsPlacer} can also spawn the template's entities and
     * roll its loot, and neither belongs here: a corridor has to read identically to its twin, and a
     * mob that wandered or a chest that was opened would differ between the copies the moment anyone
     * touched it.</p>
     *
     * <p>The world's carriage dims go in, not the corridor's — the placer resolves the corridor box
     * itself from the contents id ({@link CarriageContentsPlacer#contentsDims}), and handing it an
     * already-resolved box would grow it a second time.</p>
     *
     * <p><b>Rolled against {@code (trainSeed, corridorIndex)} — pure, not constant.</b> The roll key
     * drives both the contents sidecar's per-cell variant picks and every container's item roll
     * ({@code CarriageContentsPlacer.applyVariantBlocks} / {@code applyContentPools}), and a
     * corridor's blocks have to match its twin exactly, so the two independent stamps must resolve
     * the same way. That used to be guaranteed by hardcoding the key to {@code (0L, 0)} — which
     * bought twin agreement at the price of making every corridor in every world hold identical
     * loot, and pinning it to {@code DifficultyProgression.positionTier(0)} forever.</p>
     *
     * <p>Purity is what the crossing needs, not constancy. A player is only ever mapped between a
     * carriage and the twin of the <b>same</b> role, so the key only has to agree across one role's
     * copies — the on-train carriage ({@link #stampCarriage}), the twin underground and every exit
     * copy ({@link #stampCorridorHalf}). All of them know their role, so
     * {@link PortalCarriageRole#corridorIndexOf} lands the same answer at each with nothing passing
     * between them, while a portal's entry and exit corridors are free to furnish differently and
     * different portals differ from one another.</p>
     *
     * <p><b>The train's seed, not the world's.</b> {@link PortalCarriageSelection#generationSeed} is
     * the persisted per-world seed the rest of DT's generation draws from, and is exactly what an
     * ordinary carriage's contents roll against ({@code CarriageGenerationConfig.seed}). A corridor
     * is a carriage; rolling it in the same frame is the point.</p>
     *
     * <p>The index is a <em>real</em> carriage index, which is also what restores the difficulty
     * frame: portal loot tiers up with distance down the train the way an ordinary carriage's does,
     * where the old constant {@code 0} pinned it to the start of the line forever.
     * {@link #applyRoomVariants} passes a real index as its {@code diffIndex} for the same reason.</p>
     */
    private static void stampCorridorContents(ServerLevel level, BlockPos origin, CarriageDims dims,
                                              PortalCorridorKind kind, int pairKey,
                                              PortalCarriageRole role) {
        // The pair's rolled sub-variant, not the literal `portal` template: the contents carry a
        // group sidecar, and naming the parent here is what used to make every corridor in every
        // world identical. PortalCorridorContents holds the draw so this pair's carriage and its
        // twin cannot disagree; the key below governs the per-cell picks WITHIN the chosen template.
        CarriageContents contents = PortalCorridorContents.forPair(level, kind, pairKey);
        CarriageContentsPlacer.placeBlocksOnly(
            level, origin, contents, dims,
            PortalCarriageSelection.generationSeed(level),
            PortalCarriageRole.corridorIndexOf(pairKey, role));
    }

    /**
     * What belongs at carriage-local {@code (dx, dy, dz)}, or {@code null} for "leave this cell"
     * — the same convention {@code CarriagePlacer.stateAt} uses for legacy carriage geometry.
     *
     * <p>This is the single definition of the corridor's shape. Both copies are stamped from it,
     * which is what makes them identical by construction rather than by inspection.</p>
     */
    public static BlockState stateAt(PortalCarriageLayout layout, int dx, int dy, int dz) {
        if (dy == layout.floorY() && layout.isCrossingZone(dx)
            && dz >= layout.interiorMinZ() && dz <= layout.interiorMaxZ()) {
            return CROSSING_LIGHT;
        }

        // The exterior surface — floor, ceiling, side walls, and the solid part of each end plane.
        // Defined on the layout because PortalSever has to ask the same question of a broken block,
        // and two copies of this test would be free to disagree about what "outside" means.
        if (layout.isShellCell(dx, dy, dz)) return SHELL;

        // What survives of an end plane once the shell has taken it is the doorway column itself.
        if (dx == layout.nearDoorX() || dx == layout.farDoorX()) {
            return doorState(dy == layout.floorY() + 1);
        }

        // Baffles: both on the same side, so no straight line survives from either doorway to the
        // crossing zone AND the corridor is mirror-symmetric — an entry and an exit carriage stamp
        // identical blocks, differing only in which half the swap rule treats as the train side.
        if ((dx == layout.nearBaffleX() || dx == layout.farBaffleX()) && dz <= layout.baffleZ()) {
            return SHELL;
        }

        return null;
    }

    /**
     * The door a corridor's end plane hangs, lower or upper half.
     *
     * <p>Public so the editor's door ghosts can draw the <b>same</b> door this places rather than a
     * lookalike — {@code EditorDoorGhostRenderer} renders this very state translucently. A second
     * definition on the client would be free to drift in facing, hinge or wood.</p>
     */
    public static BlockState doorState(boolean lower) {
        return Blocks.OAK_DOOR.defaultBlockState()
            .setValue(DoorBlock.FACING, Direction.EAST)
            .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
            .setValue(DoorBlock.OPEN, false)
            .setValue(DoorBlock.POWERED, false)
            .setValue(DoorBlock.HALF, lower ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
    }

    /**
     * Stamp the corridor as a carriage at {@code origin} (minimum corner), returning the filled
     * positions for {@code ShipAssembler.assembleToShip} — same contract as
     * {@code CarriagePlacer.legacyPlaceAt}.
     *
     * @param relight {@code true} in an editor plot, which is never lifted into a sub-level;
     *                {@code false} on the spawn path, where Sable relights the plot afterwards
     * @param role    which end of the pair this carriage is — the twin that mirrors it is stamped
     *                with the same one, which is what makes the two roll identically
     *                ({@link PortalCarriageRole#corridorIndexOf})
     */
    public static Set<BlockPos> stampCarriage(ServerLevel level, BlockPos origin, CarriageDims dims,
                                              PortalCorridorKind kind, boolean relight, int pairKey,
                                              PortalCarriageRole role) {
        stampCorridorFrom(level, origin, dims, kind, relight, /*withContents*/ true, pairKey, role);
        return Set.of();   // the caller re-reads the footprint via CarriagePlacer.finishPlace
    }

    /**
     * Put the cart that sits between a portal's two corridors at {@code origin}: the authored
     * {@code portal_middle} template when one exists, the built-in geometry when it does not.
     *
     * <p><b>Nobody can walk into this carriage.</b> Going forward, the entry corridor swaps you into
     * the twin before you reach its far door; coming back, the exit corridor's near half swaps you
     * out before you reach it. So it is sealed space by construction — which is exactly why it is a
     * template rather than a rolled variant. Under the old spacing the carriages in this gap were
     * ordinary ones, each rolling a variant and taking parts, contents, loot and mobs that no player
     * would ever see. One authored carriage says what it is.</p>
     *
     * <p><b>Under {@link PortalCorridorKind#LONG}, almost all of it belongs to the corridors.</b>
     * Each corridor overruns {@link PortalCorridorSize#overrun} blocks into this slot, leaving only
     * {@link PortalCorridorSize#centreWallWidth} columns at the exact centre of the group. Those are
     * stamped as a plain solid wall and the rest is left alone — deliberately <b>not</b> written,
     * rather than written and overwritten, because the two corridors are stamped either side of this
     * one (slots 0 and 2) and a full-slot stamp here would erase whichever of them went down first.
     * Skipping makes the result the same in any placement order.</p>
     *
     * <p><b>Under {@link PortalCorridorKind#SHORT} the cart survives whole</b>, so the authored
     * {@code portal_middle} template is what stands here — a real carriage-shaped space to describe,
     * which is what that template was for. (The same branch is taken under {@code LONG} at carriage
     * lengths long enough to hit
     * {@link games.brennan.dungeontrain.train.CarriageDims#MAX_LENGTH}, where the overrun is likewise
     * clamped to zero.)</p>
     *
     * <p><b>A severed pair is stamped open, whichever branch runs.</b> The doorway column is left as
     * air when this group's portal has been broken, which turns three carriages of dead end into an
     * ordinary walk-through — see {@link PortalCentreWall}. Read from {@link PortalRegistry} at stamp
     * time rather than remembered, because a corridor's blocks are re-stamped every time the rolling
     * window brings the group round again, and the severing outlives all of them.</p>
     *
     * @param carriageIndex the cart's own index along the track, which resolves the pair whose
     *                      severed state decides whether the wall is opened
     */
    public static Set<BlockPos> stampMiddle(ServerLevel level, BlockPos origin, CarriageDims dims,
                                            PortalCorridorKind kind, boolean relight,
                                            int carriageIndex) {
        boolean severed = isPairSevered(level, carriageIndex);
        if (PortalCorridorSize.overrun(dims, kind) > 0) {
            return stampCentreWall(level, origin, dims, kind, relight, severed);
        }

        Set<BlockPos> placed;
        Optional<StructureTemplate> stored = CarriageTemplateStore.get(level, MIDDLE_VARIANT, dims);
        if (stored.isPresent()) {
            CarriagePlacer.stampTemplateAt(level, origin, stored.get(), relight);
            placed = Set.of();
        } else {
            placed = stampMiddleBuiltIn(level, origin, dims, relight);
        }
        if (!severed) {
            // The cells directly behind each dummy door are the plate, not the cart's masonry —
            // the same black concrete the LONG branch's centre wall carries, so the seam reads the
            // same whichever corridor kind the pair rolled. Written over an authored template too.
            return writeDoorwayCells(level, origin, dims, kind, relight, placed,
                CENTRE_WALL_DOORWAY, dx -> dx == 0 || dx == dims.length() - 1);
        }
        // The whole-cart branch writes a SEALED carriage, so unlike stampCentreWall it has no
        // doorway column of its own to leave open — the opening has to be cut back out afterwards.
        // Without this a severed SHORT pair is three carriages of dead end, which is precisely the
        // outcome PortalCentreWall exists to prevent; the branch was previously unreachable outside
        // MAX_LENGTH carriages, so the gap never showed.
        return writeDoorwayCells(level, origin, dims, kind, relight, placed,
            Blocks.AIR.defaultBlockState(), dx -> true);
    }

    /**
     * Write {@code state} into {@link PortalCentreWall}'s doorway column of an already-stamped
     * cart, at the cells whose X {@code includeX} accepts — air to open it for a severed pair, the
     * black concrete plate to seal the end planes of a working one.
     *
     * <p>Returns a new set rather than adding to the one it was handed: the caller's may be
     * immutable ({@code Set.of()} on the template branch), and the placed-position set is a value
     * the footprint sweep reads, not a buffer to accumulate into.</p>
     */
    private static Set<BlockPos> writeDoorwayCells(ServerLevel level, BlockPos origin,
                                                   CarriageDims dims, PortalCorridorKind kind,
                                                   boolean relight, Set<BlockPos> placed,
                                                   BlockState state, IntPredicate includeX) {
        Set<BlockPos> out = new HashSet<>(placed);
        for (int[] cell : PortalCentreWall.doorwayCells(dims, kind)) {
            if (!includeX.test(cell[0])) continue;
            BlockPos pos = origin.offset(cell[0], cell[1], cell[2]);
            if (relight) {
                level.setBlock(pos, state, Block.UPDATE_ALL);
            } else if (state.isAir()) {
                SilentBlockOps.clearBlockSilent(level, pos);
            } else {
                SilentBlockOps.setBlockSectionLocal(level, pos, state);
            }
            out.add(pos.immutable());
        }
        return out;
    }

    /**
     * What the cart between a pair's corridors is built from: the stage's stone bricks.
     *
     * <p>Resolved through {@link StagePlacementScope}, which the spawn path holds open for this
     * carriage's stage — so the cart follows the stage palette (deepslate bricks, nether bricks, …)
     * like every templated carriage, and falls to the default palette's plain stone bricks when no
     * stage claims it. Outside any scope — the editor's {@code portal_middle} plot — the placeholder
     * itself is placed, which is what an authored template should capture.</p>
     */
    private static BlockState middleShell() {
        BlockState placeholder = StagePlaceholderBlocks.defaultState(MIDDLE_SHELL_PLACEHOLDER);
        if (placeholder == null) return SHELL;
        return StagePlacementScope.resolve(placeholder);
    }

    /**
     * True if the pair this carriage belongs to has had its portal severed.
     *
     * <p>Asked of the group's anchor, which is the pair's own key and the one frame
     * {@link PortalSever} records a severing in — however the break was made, and at whichever end
     * of the pair.</p>
     */
    private static boolean isPairSevered(ServerLevel level, int carriageIndex) {
        int pairKey = PortalCarriageRole.entryIndexOf(carriageIndex, DungeonTrainConfig.getGroupSize());
        return PortalRegistry.get(level).isPairSevered(pairKey);
    }

    /**
     * The wall left standing between two corridors that have grown into this slot from both ends:
     * {@link PortalCorridorSize#centreWallWidth} solid columns at the centre of the group.
     *
     * <p>Solid rather than a hollow shell. A hollow one would be a sealed pocket of air nobody can
     * ever reach, which is the waste that lengthening the corridors exists to remove; and at the
     * default carriage length the wall is a single column, where "hollow" has no meaning anyway.</p>
     *
     * <p>Solid <i>except</i> the doorway column between the two dummy doors, which is black concrete
     * while the portal works and air once it has been severed — {@link PortalCentreWall} has the whole
     * of that rule and the reasons for it.</p>
     */
    private static Set<BlockPos> stampCentreWall(ServerLevel level, BlockPos origin,
                                                 CarriageDims dims, PortalCorridorKind kind,
                                                 boolean relight, boolean severed) {
        Set<BlockPos> placed = new HashSet<>();
        BlockState shell = middleShell();
        int from = PortalCentreWall.minX(dims, kind);
        int to = PortalCentreWall.maxXExclusive(dims, kind);

        for (int dx = from; dx < to; dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    BlockState state = shell;
                    if (PortalCentreWall.isDoorwayColumn(dims, kind, dx, dy, dz)) {
                        state = severed ? Blocks.AIR.defaultBlockState() : CENTRE_WALL_DOORWAY;
                    }

                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (relight) {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                    } else {
                        SilentBlockOps.setBlockSectionLocal(level, pos, state);
                    }
                    // Air included: the cell is part of this cart's footprint either way, and a
                    // position left out of the set is one ShipAssembler does not lift into the
                    // group's sub-level. See CarriagePlacer.finishPlace.
                    placed.add(pos.immutable());
                }
            }
        }
        return placed;
    }

    /**
     * The built-in cart geometry: a sealed shell with a hollow interior.
     *
     * <p>Sealed because that is the truth about the space — there is no way in, and a doorway would
     * suggest otherwise. Hollow rather than solid because the editor opens this plot to author the
     * real one in, and there has to be somewhere to stand.</p>
     */
    private static Set<BlockPos> stampMiddleBuiltIn(ServerLevel level, BlockPos origin,
                                                    CarriageDims dims, boolean relight) {
        Set<BlockPos> placed = new HashSet<>();
        BlockState shellState = middleShell();

        for (int dx = 0; dx < dims.length(); dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    boolean shell = dx == 0 || dx == dims.length() - 1
                        || dy == 0 || dy == dims.height() - 1
                        || dz == 0 || dz == dims.width() - 1;
                    if (!shell) continue;

                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (relight) {
                        level.setBlock(pos, shellState, Block.UPDATE_ALL);
                    } else {
                        SilentBlockOps.setBlockSectionLocal(level, pos, shellState);
                    }
                    placed.add(pos.immutable());
                }
            }
        }
        return placed;
    }

    /**
     * Stamp the built-in geometry into the world so it can be captured as a template — deliberately
     * the built-in and not {@link #stampCorridorFrom}, so re-running the capture always writes out
     * the original corridor rather than a copy of whatever is already saved.
     */
    public static void stampBuiltInForCapture(ServerLevel level, BlockPos origin, CarriageDims dims,
                                              PortalCorridorKind kind) {
        clearBox(level, origin, dims, kind);
        stampBuiltIn(level, origin, dims, kind, /*relight*/ true);
    }

    /**
     * Clear a corridor's box to air, dropping nothing.
     *
     * <p>A restart forgets which structures stand, so a corridor is routinely cleared while its last
     * copy is still there. Taking that copy out through plain {@code setBlock} popped its doors, plates
     * and torches off as items and spilled its containers, once per restart.</p>
     */
    public static void clearBox(ServerLevel level, BlockPos origin, CarriageDims dims,
                                PortalCorridorKind kind) {
        PortalClear.clearBoxRelit(level, corridorBox(origin, dims, kind), PortalCorridorMask.NONE);
    }

    /** Every cell of the corridor at {@code origin}: {@link PortalCorridorSize#corridorLength} along X. */
    static BoundingBox corridorBox(BlockPos origin, CarriageDims dims, PortalCorridorKind kind) {
        return BoundingBox.fromCorners(origin, origin.offset(
            PortalCorridorSize.corridorLength(dims, kind) - 1, dims.height() - 1, dims.width() - 1));
    }

    /** The built-in corridor geometry, used when no {@code portal} template has been authored yet. */
    private static Set<BlockPos> stampBuiltIn(ServerLevel level, BlockPos origin, CarriageDims dims,
                                              PortalCorridorKind kind, boolean relight) {
        PortalCarriageLayout layout = layoutFor(dims, kind);
        Set<BlockPos> placed = new HashSet<>();

        for (int dx = 0; dx < layout.length(); dx++) {
            for (int dz = 0; dz < dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    BlockState state = stateAt(layout, dx, dy, dz);
                    if (state == null) continue;

                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (relight) {
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                    } else {
                        SilentBlockOps.setBlockSectionLocal(level, pos, state);
                    }
                    placed.add(pos.immutable());
                }
            }
        }
        return placed;
    }

    /**
     * Stamp the static twin at {@code origin}: the same corridor, plus the surroundings the carriage
     * gets from the train — a plug behind its dummy near door and the pocket area beyond its real
     * far door.
     *
     * <p>Unlike the carriage, this lands in existing terrain, so the box is cleared to air first and
     * written through the light engine — nothing lifts these blocks into a sub-level to relight
     * them.</p>
     */
    public static void stampTwin(ServerLevel level, BlockPos origin, CarriageDims dims,
                                 PortalCorridorKind kind, int pairKey, PortalCarriageRole role) {
        // Clear first: unlike a carriage, a twin lands in open air rather than a pre-cleared volume,
        // and a template stamp only writes its own cells — anything already standing there would
        // show through and break the match with the carriage.
        clearBox(level, origin, dims, kind);
        stampCorridorFrom(level, origin, dims, kind, /*relight*/ true, /*withContents*/ true,
            pairKey, role);
    }

    /**
     * Decide what a pair's structure is before building it: which room variant it rolls, how big
     * that room turns out to be, and what it does at its walls.
     *
     * <p>The name is a pure function of the world seed, the pair's key and {@code gateCtx}, so a pair
     * keeps the same room for as long as it stands where it was planned. It is <b>not</b> pure in the
     * seed and key alone any more: {@code gateCtx} carries the Diff-Level and dimension of the entry
     * carriage, which move with the train. Callers that re-stamp an existing pair further down the
     * track must therefore <b>relocate</b> it ({@link PortalStructure#movedTo}) rather than call this
     * again — re-planning at the new position could roll a different room out from under a player.
     * A {@code null} {@code gateCtx} skips gating entirely (editor previews / tests). The size is read
     * off the authored template, or the built-in room's when nothing has been authored.</p>
     *
     * <p><b>Answers {@code null} when the pair cannot be planned yet</b> — only a
     * {@link PortalRoomMode#CHUNK_DIMENSION} room whose terrain is still being sampled, which this
     * call has just asked for. The caller leaves the pair without a twin for that tick and asks
     * again; a portal carriage with no twin is an ordinary-looking carriage that does not cross,
     * which is already what a pair that does not fit its lane does.</p>
     *
     * <p>The {@link PortalRoomSettings settings} are read here and then carried on the record rather
     * than looked up per tick, so an author saving a different mode while somebody is standing in the
     * room cannot change the walls around them mid-visit. The pair's
     * {@link PortalCorridorKind corridor kind} is drawn here for exactly the same reason, and it is
     * the stronger case of the two: the kind decides how far apart the twins stand, so a pair that
     * re-drew it mid-visit would move the exit frame out from under a player walking back.</p>
     */
    /**
     * {@code settings} enclosed as the frame that will dress the room says: sealed, Void or World
     * Border ({@link games.brennan.dungeontrain.portal.chunkframe.ChunkFrameDimension}). Decided when
     * the pair is planned, with the mode, so the skin or sweep, the lane claim, the fog and the border
     * all follow from it as they do for any other room. One-chunk boxes only: that is all a frame
     * dresses. Shared by play and Test the Carriage.
     */
    public static PortalRoomSettings framedEnclosure(ServerLevel level, String roomName, int pairKey,
                                                     net.minecraft.core.Vec3i size, PortalRoomSettings settings) {
        return framedEnclosure(level, roomName, pairKey, size, settings, null);
    }

    /** {@link #framedEnclosure} with the frame picked among those whose spawn gate admits {@code gateCtx}. */
    public static PortalRoomSettings framedEnclosure(ServerLevel level, String roomName, int pairKey,
                                                     net.minecraft.core.Vec3i size, PortalRoomSettings settings,
                                                     games.brennan.dungeontrain.template.GateContext gateCtx) {
        if (!settings.mode().generatesTerrain()
                || !games.brennan.dungeontrain.portal.chunkframe.ChunkFrame.validSize(
                    games.brennan.dungeontrain.portal.chunkframe.ChunkFrame.sizeFor(size))) {
            return settings;
        }
        games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMeta meta =
            games.brennan.dungeontrain.portal.chunkframe.ChunkFramePlacer
                .planFor(level, roomName, pairKey, gateCtx).meta();
        PortalRoomMode framed = meta.dimension().roomMode(settings.mode());
        if (framed == settings.mode()) return settings;
        LOGGER.info("[DungeonTrain] Chunk frame encloses pair {} ({}) as {}{}", pairKey, roomName, framed.id(),
            framed.laysGroundPlain() ? ", doors " + meta.doorDistance() + " out on its plain"
                : framed.laysPlankBridge() ? ", doors " + meta.doorDistance() + " out over plank bridges" : "");
        PortalRoomSettings enclosed = settings.withMode(framed);
        // A Plank bridge chunk keeps the door heights the fit will give it, on the sampled ground as
        // in any chunk room; only the distance out to its doors comes from the frame.
        if (framed.laysPlankBridge()) return enclosed.withDoorDistance(new PortalRoomDoorDistance(meta.doorDistance()));
        if (!framed.laysGroundPlain()) return enclosed;
        // An Endless open chunk stands on its plain: both doorways open level with the plain — the
        // box's bottom row, which a door height of zero is — rather than on the sampled surface the
        // door fit found, and each stands the frame's distance out along it.
        return enclosed
            .withDoorHeightOffset(PortalRoomDoorHeightOffset.DEFAULT)
            .withExitDoorHeightOffset(PortalRoomDoorHeightOffset.DEFAULT)
            .withDoorDistance(new PortalRoomDoorDistance(meta.doorDistance()));
    }

    /**
     * The seeded part of a pair's room roll: the weighted pick (or the visit-ruled one it already
     * stood), adjusted for how often a library of the rider's own books may answer. Everything
     * {@link #planStructure} rolls before the author-room split, which is the one part that commits
     * anything (locks and a remembered pick) and so stays there.
     *
     * <p>Shared with {@link PortalChunkPrefetch}, which asks for a chunk dimension's terrain once a
     * player is within confirm range, long before planning: one function, so the room it samples for
     * is the room planning rolls from the same inputs. When the inputs move in between (another rider
     * now nearest, a gate crossed), planning still rolls afresh and the sampler re-samples for the
     * room it lands on.</p>
     *
     * @param pickAt the draw at any key, as {@link PortalAuthorRooms#plan} and the own-books redraw read it
     */
    public record RoomRoll(PortalOwnShelves.Outcome picked, java.util.function.LongFunction<String> pickAt) {}

    /** See {@link RoomRoll}. Side-effect free. */
    public static RoomRoll rollRoom(ServerLevel level, int pairKey,
                                    games.brennan.dungeontrain.template.GateContext gateCtx,
                                    boolean ownShelfBoost,
                                    PortalRoomParty party) {
        long seed = level.getSeed();
        // A group with visit rules (ordered steps, seen again, weight after the Xth visit) draws for
        // everyone the room is rolled for; every other group ignores the view and draws by weight
        // as it always has.
        java.util.function.ToIntFunction<String> visits = PortalRoomVisits.viewFor(party, pairKey);
        // A visit-ruled roll does not survive a restart (it read the rider's visits), so a pair that
        // already stood one reads its room back rather than rolling again.
        String recalled = games.brennan.dungeontrain.world.DungeonTrainWorldData.get(level).visitRuledPick(pairKey);
        // A room deleted since stands nowhere; the pair rolls afresh.
        String remembered = recalled != null && TrackVariantRegistry.contains(TrackKind.PORTAL_ROOM, recalled)
            ? recalled : null;
        return rollRoomFrom(seed, pairKey, remembered,
            index -> TrackVariantRegistry.pickName(TrackKind.PORTAL_ROOM, seed, index, gateCtx, null, visits),
            () -> TrackVariantRegistry.leafOdds(TrackKind.PORTAL_ROOM, gateCtx),
            PortalAuthorRooms::lotteryBooks,
            DungeonTrainConfig.getOwnLibraryChanceScale(ownShelfBoost));
    }

    /**
     * {@link #rollRoom} once its inputs have been read off the level and the rider: pure, and so
     * the same answer for the same inputs every time it is asked, which is what lets the terrain be
     * sampled ahead of planning.
     *
     * @param remembered the visit-ruled room this pair already stood, or null
     * @param draw       the seeded weighted pick at any key
     */
    static RoomRoll rollRoomFrom(long seed, int pairKey, String remembered,
                                 java.util.function.LongFunction<String> draw,
                                 java.util.function.Supplier<java.util.Map<String, Double>> leafOdds,
                                 java.util.function.Function<String, PortalRoomBooks> booksOf,
                                 double ownLibraryScale) {
        java.util.function.LongFunction<String> pickAt = index -> remembered != null && index == pairKey
            ? remembered
            : draw.apply(index);
        // The seeded pick, then how often it may answer "a library of the rider's own books" — the
        // one outcome whose weight depends on the run rather than on the room weights alone. See
        // PortalOwnShelves; at a scale of 1 this is the pick and nothing else. An author room's
        // share is its parent's split, so that is the Books the lottery reads for one.
        PortalOwnShelves.Outcome picked = PortalOwnShelves.adjust(seed, pairKey,
            pickAt.apply(pairKey), leafOdds, booksOf, pickAt, ownLibraryScale);
        return new RoomRoll(picked, pickAt);
    }

    public static PortalStructure planStructure(ServerLevel level, CarriageDims dims,
                                                BlockPos entryOrigin, int pairKey,
                                                PortalTwinRegion region,
                                                games.brennan.dungeontrain.template.GateContext gateCtx,
                                                boolean ownShelfBoost,
                                                PortalRoomParty party) {
        RoomRoll roll = rollRoom(level, pairKey, gateCtx, ownShelfBoost, party);
        PortalOwnShelves.Outcome picked = roll.picked();
        java.util.function.LongFunction<String> pickAt = roll.pickAt();
        // Landing on an author room is one outcome; which of them stands is decided by the parent's
        // split and what fits it. See PortalAuthorRooms.
        PortalAuthorRooms.Planned authorRoom = PortalAuthorRooms.plan(
            level, pairKey, picked.roomName(), picked.pinnedToSelf(), gateCtx,
            party.lead(), party.kidSafe(), pickAt);
        String roomName = authorRoom != null ? authorRoom.roomName() : picked.roomName();
        PortalRoomSettings settings = authorRoom != null ? authorRoom.settings() : PortalRoomSettings.of(roomName);
        if (authorRoom == null && picked.pinnedToSelf()) {
            settings = settings.withBooks(PortalOwnShelves.selfOnly(settings.books()));
        }
        PortalCorridorKind kind = PortalCarriageSelection.corridorKindFor(level, pairKey);
        Vec3i size = heldInRegion(region, PortalRoomTemplateStore.sizeOf(level, roomName, dims));

        // A generated room's doorways stand on the ground its own sample landed, so the sample has
        // to be in hand before the pair is planned at all: the two offsets place the room's box and
        // both corridor lanes. Sampling runs on a worker and takes tens of milliseconds, so this
        // asks for it and says no; the caller leaves the pair without a twin and tries again next
        // tick, by which time it is almost always in hand. See PortalChunkDoors.
        if (settings.mode().generatesTerrain()) {
            PortalChunkSlice slice = PortalChunkTerrain.slice(level, pairKey, roomName);
            // No ground anywhere it looked, and none coming: the room stands as its template, whose
            // authored door heights already fit its own floor. Waiting on would leave the carriage
            // leading nowhere for good.
            if (slice == null && !PortalChunkTerrain.failed(pairKey, roomName)) return null;
            settings = framedEnclosure(level, roomName, pairKey, size, settings, gateCtx);
            // An Endless open chunk's doors stand on its plain, not on the sampled ground.
            if (slice != null && !settings.mode().laysGroundPlain()) {
                settings = PortalChunkDoors.fit(settings, slice, dims, layoutFor(dims, kind), size);
            }
        }

        // Where this pair stands its exit, decided here with everything else about the pair and then
        // carried on the record — the same promise the mode and the room name make. Re-deciding it
        // per tick, or per re-stamp, would move a player's way out from under them.
        PortalRoomTiling.Tile exitTile = PortalExitSites.relocatedExitTile(
            settings.effectiveExits(),
            PortalExitSites.seedFor(level.getSeed(), pairKey, roomName),
            PortalRoomTiling.MAX_RADIUS);
        // Whether another world's copy of this room stands in for the template is NOT decided here:
        // a plan can be abandoned before it is stamped (a lane that does not fit, a twin still
        // mirroring), and a lease drawn for a plan that never lands is a copy locked away from every
        // other world for an hour. See withDriftedCopy, called by the caller at stamp time.
        return new PortalStructure(entryOrigin, roomName, size, settings,
            PortalRoomTiling.base(), PortalExitCopies.NONE, exitTile, kind);
    }

    /**
     * {@code structure} with another world's copy of its room standing in for the template, when
     * the pair drifts and the pool has one — or {@code structure} unchanged.
     *
     * <p>Called once, immediately before the first stamp of a plan, with the pair's recorded
     * {@code stageId} (the same one the stamp resolves placeholders for and the registry files the
     * room under). Never on a relocation: the record already carries the room as it stands. A copy
     * is drawn only for a stamp that is about to happen, so a plan abandoned on the way to the
     * stamp never leaks a lease.</p>
     */
    public static PortalStructure withDriftedCopy(ServerLevel level, PortalStructure structure,
                                                  int pairKey, String stageId) {
        if (structure.stampsFromBlob()) return structure;
        LOGGER.info("[DungeonTrain] drifting room pair={} '{}' — deciding at first stamp (stage {})",
            pairKey, structure.roomName(), stageId == null ? "<none>" : stageId);
        PortalRoomBlob blob = PortalRoomDriftPlanner.leaseFor(level, pairKey, structure.roomName(),
            structure.settings(), structure.roomSize(), stageId);
        return blob == null ? structure : structure.withBlob(blob);
    }

    /**
     * {@code size} with its height held down to what {@code region} can stand up.
     *
     * <p>A template's size is validated as a <b>floor</b> — {@code TrackKind.freeSizeAboveFloor} —
     * so nothing upstream stops a room being authored taller than the world it is loaded into can
     * hold, and an unheld one would fail {@code ensureStructure}'s fit check and leave the pair with
     * no twin at all: a portal carriage that looks ordinary and never crosses. Held here instead, it
     * stamps as tall as the region allows and the crossing works.</p>
     *
     * <p>Against the region the pair is actually being stamped into rather than the basement, since
     * the two are not the same size: an attic over the upside-down band's bedrock lid is usually the
     * roomier of the two, and holding an in-band room down to the basement's budget would shorten it
     * for no reason. See {@link PortalTwinSpace}.</p>
     *
     * <p>Public because the editor's {@code /dungeontrain portal test} stands a structure up outside
     * the pair machinery entirely, and a test that showed a room taller than play would ever stamp
     * would be testing something no player can reach. Same call, same held size.</p>
     *
     * <p>Held on the way onto the record, not at stamp time, so {@code eraseTwin} reads back the
     * same box that was written.</p>
     */
    public static Vec3i heldInRegion(PortalTwinRegion region, Vec3i size) {
        int ceiling = PortalTwinLanes.maxStructureHeight(region.base(), region.ceiling());
        return size.getY() <= ceiling
            ? size
            : new Vec3i(size.getX(), ceiling, size.getZ());
    }

    /**
     * Stamp a whole pair structure:
     *
     * <pre>
     *   [plug] [entry twin] [room] [exit twin] [plug]
     * </pre>
     *
     * <p>Each twin's dead side is plugged: the entry twin's near door has nothing behind it (its
     * near half maps to the entry carriage), and the exit twin's far door likewise (its far half
     * maps to the exit carriage). The room opens onto both corridors, so a player walks in from the
     * train through one and out to the train through the other without turning round.</p>
     *
     * <p><b>Rooms first, corridors last.</b> The room is stamped, the mode gets to act on it, and only
     * then do the two twins go down — so whatever the room did, a corridor's blocks are written over
     * the top of it and end up identical to the carriage they mirror. That ordering used to be the
     * other way round, on the reasoning that the base room's box stops one block short of each door
     * plane and so could never reach them. True for the base room; not true once the endless modes
     * started putting copies of it along the corridor row, which land exactly where a twin goes. Now
     * the room clears that space and the corridor is placed into it — once. Copies stamped later are
     * masked off that volume rather than overwriting and being repaired; see
     * {@link PortalCorridorMask}.</p>
     */
    public static void stampPairStructure(ServerLevel level, PortalStructure structure,
                                          CarriageDims dims, int pairKey) {
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        Vec3i roomSize = structure.roomSize();
        long startedAt = System.nanoTime();
        PortalChunkStampTrim.Plan laid = null;
        long clearNanos = 0L;
        long templateNanos = 0L;

        if (structure.stampsFromBlob()) {
            // A drifted copy, or this world's own room carried across a relocation: laid as
            // captured, with none of the passes that would re-roll what somebody built.
            stampRoomFromBlob(level, roomOrigin, roomSize, structure.blob(), pairKey);
            PortalRoomGravestones.countHeads(level, pairKey, PortalRoomTiling.Tile.BASE, roomOrigin, roomSize,
                structure.settings().marksGraves());
        } else {
            // A generated room's template is plain rows of ground and air that its pour mostly writes
            // over, so it is laid straight into the sections rather than stamped. See PortalChunkStampTrim.
            laid = structure.mode().generatesTerrain()
                ? PortalChunkStampTrim.plan(roomOrigin, roomSize,
                    PortalRoomTemplateStore.get(level, structure.roomName(), dims).orElse(null))
                : null;
            PortalCopyTiming.begin();
            stampRoomAt(level, roomOrigin, dims, structure.roomName(), roomSize, laid,
                structure.variantIndexFor(PortalRoomTiling.Tile.BASE, pairKey),
                structure.variantIndexFor(PortalRoomTiling.Tile.BASE, pairKey), pairKey,
                PortalRoomTiling.Tile.BASE,
                PortalRoomMobs.liveCount(level, footprintOf(level, structure, dims), pairKey),
                structure.settings().contents(), structure.settings().books(),
                // The base room lands in solid rock with no copy beside it yet, so every liquid in its
                // skin is an aquifer; the copies the tiler adds later are what spare their neighbours.
                PLUG_EVERY_FLUID);
            PortalCopyTiming.end();
            clearNanos = PortalCopyTiming.phaseNanos(PortalCopyTiming.Phase.CLEAR);
            templateNanos = PortalCopyTiming.phaseNanos(PortalCopyTiming.Phase.TEMPLATE);
        }

        // Before the corridors, so each mode acts on the room as it actually turned out rather than
        // as it was asked for. It does not follow that the corridors repair whatever a mode wrote at
        // a door plane — they are stamped over their own volume only, and never over the room's end
        // column one block inside it, which is why nothing may write there in the first place; see
        // PortalCorridorMask#facedBy. Bedrock wraps the room here and its two corridors once
        // they are down, which is the other half of the same shell; the endless modes settle its own
        // side walls, which for Endless Open means taking them away so there is somewhere to walk
        // out to. Void writes nothing around the room at all and sweeps the space instead.
        long roomAt = System.nanoTime();
        // A generated room's shell goes into the sections rather than through setBlock, all but the
        // cells beside a corridor. See PortalQuietFill.
        List<BoundingBox> quiet = quietAround(structure, dims);
        if (structure.mode().sealsRoomBox()) {
            bedrockSkin(level, roomOrigin, roomSize, lockStateFor(structure), quiet);
        } else if (structure.mode().clearsSurroundings()) {
            clearVoidAround(level, structure, dims);
            // A chunk of terrain enclosed as Void or World Border has no skin, and its sea or lava
            // runs right up to the box's faces. Fluid must never leave it — not even after a restart,
            // when the fluid barrier no longer knows the room is there — so it gets a skin that only
            // fluid notices: invisible, walk-through, and refusing every fluid (ForcedAirBlock).
            BlockState guard = fluidGuardFor(structure.mode());
            if (guard != null) bedrockSkin(level, roomOrigin, roomSize, guard, quiet);
            // The skin leaves its two X faces to the corridor mouths' seal rings, which close them
            // when the corridors stand against the room. Corridors a door gap out leave those faces
            // open onto the plain, so the guard closes them itself.
            if (guard != null && structure.doorGap() > 0) guardEndFaces(level, roomOrigin, roomSize, guard, quiet);
        } else if (structure.mode().tiles()) {
            PortalRoomTiler.refreshFacesAround(level, dims, structure, PortalRoomTiling.Tile.BASE);
        }

        long skinAt = System.nanoTime();
        stampCorridors(level, structure, dims, pairKey);
        // After the corridors, so the plain is laid around them rather than under a twin's floor.
        PortalGroundPlain.lay(level, structure, dims, pairKey);
        // After the skin's fluid guard too, whose face cell under each doorway the bridge's last
        // plank replaces.
        PortalPlankBridge.lay(level, structure, dims, pairKey);

        // After the corridors, unlike the room's own skin, and necessarily so: this shell sits one
        // block outside a corridor rather than around the room, and stampCorridors clears and
        // re-stamps that corridor's box on its way past. Writing it first would be writing it into
        // a volume that is about to be swept.
        if (structure.mode().sealsCorridors()) {
            BlockState lock = lockStateFor(structure);
            bedrockSkinCorridor(level, structure.origin(), dims, layout, PortalCarriageRole.ENTRY,
                roomOrigin, roomSize, lock, quiet);
            bedrockSkinCorridor(level, structure.exitOrigin(dims), dims, layout,
                PortalCarriageRole.EXIT, roomOrigin, roomSize, lock, quiet);
        }

        long corridorsAt = System.nanoTime();

        // A generated room's terrain, then its frame, which dresses the skin, the mouth seals and the
        // corridor rings just laid (see ChunkFramePlacer). Poured over the next few ticks, so the
        // frame comes after the terrain's last row. Not over a captured room: the blob already holds
        // the terrain as it was left, and re-laying the sample would put back every ore a player mined
        // out of it. It and a room with no sample only want the frame, which they get now.
        boolean poured = structure.mode().generatesTerrain() && !structure.stampsFromBlob()
            && PortalChunkDimension.beginPour(level, structure, pairKey);
        if (structure.mode().generatesTerrain() && !poured) {
            PortalChunkDimension.frame(level, structure, dims, pairKey);
        }

        long endedAt = System.nanoTime();
        AsyncPerfLog.debug(PERF_LOGGER, "[portal.stamp] pair={} room={} mode={} roomMs={} (clearMs={} templateMs={}) skinMs={} corridorsMs={} restMs={} totalMs={} poured={} laid={}",
            pairKey, structure.roomName(), structure.mode().name(), stampMillis(roomAt - startedAt),
            stampMillis(clearNanos), stampMillis(templateNanos), stampMillis(skinAt - roomAt),
            stampMillis(corridorsAt - skinAt), stampMillis(endedAt - corridorsAt), stampMillis(endedAt - startedAt), poured,
            laid != null);
    }

    /**
     * For a room that generates terrain, the cells its quiet shell writes must still write loudly:
     * its corridors and plugs, grown by one ({@link PortalQuietFill}). Null for every other room,
     * whose shell is written as it always was.
     */
    private static List<BoundingBox> quietAround(PortalStructure structure, CarriageDims dims) {
        if (!structure.mode().generatesTerrain()) return null;
        return PortalQuietFill.grown(corridorMask(structure, dims, /*withSeals*/ false));
    }

    private static String stampMillis(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }

    /**
     * The stage every stamp of pair {@code pairKey} resolves its stage placeholder blocks through —
     * the base pair, each room tile copy and each extra exit corridor alike — so a copy is
     * block-identical to the original it stands in for.
     *
     * <p><b>The carriage's own recorded stage, not a re-derived one.</b> {@code pairKey} is the entry
     * carriage index, and {@link PortalRegistry#stampedStageOf} holds the stage that carriage's
     * placeholders actually resolved through when it was placed. Re-deriving it here from
     * {@link GateContext#forCarriage} gave a different answer: the carriage was gated on the group's
     * real placed world-X, the formula on a static {@code pIdx × length} one, and the two drift
     * apart along the run — a warped-wood corridor in the Nether stretch got an oak twin. All three
     * carriages of a portal group share a stage, so the entry's record answers for the pair.</p>
     *
     * <p>Falls back to the formula only where nothing was recorded — worlds saved before the record
     * existed, and groups that proved themselves from their own blocks. {@code null} (the default
     * palette) for the test rig, matching what its base stamp uses: {@code PortalTestSession#PAIR_KEY}
     * is a legal carriage index, and resolving copies through carriage 0's real stage would put
     * different blocks in a copy than in the room it copies.</p>
     */
    public static String stageIdFor(ServerLevel level, int pairKey, CarriageDims dims) {
        if (PortalTestSession.isTestStamp(pairKey)) {
            // The default palette, unless the author picked a stage, level or band for the test.
            // Outside a command scope (the tiler growing the room on later ticks) the settings the
            // test was stamped with stand in.
            games.brennan.dungeontrain.template.TestGate gate = games.brennan.dungeontrain.template.TestGate.current();
            return (gate != null ? gate : games.brennan.dungeontrain.editor.TestOverrides.portalStamp()).stageOr(null);
        }
        Optional<String> recorded = PortalRegistry.get(level).stampedStageOf(pairKey);
        if (recorded.isPresent()) return recorded.get().isEmpty() ? null : recorded.get();
        return StageResolver.stageIdFor(GateContext.forCarriage(level, pairKey, dims.length()));
    }

    /**
     * Give a pair with no recorded stage one, from where its entry carriage stands <b>now</b> —
     * before its base pair is stamped, so the tiles and exit copies laid afterwards read the same
     * answer the base did rather than each re-deriving one.
     *
     * <p>Only the carriages stamped before the stage was recorded get here (a world saved under an
     * older build, or a group that proved itself from its own blocks). Their placement-time world-X
     * is unknowable, and the live X is the nearest thing to it — the carriage was placed a short way
     * ahead of where it is, in the same band far more often than not — where the static
     * {@code pIdx} formula is wrong by whole bands. A no-op for the test rig and for any pair that
     * already has a record.</p>
     */
    public static void recordStageIfUnknown(ServerLevel level, int pairKey, CarriageDims dims,
                                            int entryCarriageWorldX) {
        if (PortalTestSession.isTestStamp(pairKey)) return;
        PortalRegistry registry = PortalRegistry.get(level);
        if (registry.stampedStageOf(pairKey).isPresent()) return;
        String stageId = StageResolver.stageIdFor(
            GateContext.forCarriageAtWorldX(level, entryCarriageWorldX, pairKey, dims.length()));
        registry.noteStamped(pairKey, true, stageId);
        LOGGER.info("[DungeonTrain] Portal pair {} had no recorded stage — recorded '{}' from its "
            + "entry carriage's current X {} (stamped before the stage was recorded).",
            pairKey, stageId == null ? "<default>" : stageId, entryCarriageWorldX);
    }

    /**
     * Lay both twin corridors into whatever is currently standing: the corridors themselves, the seal
     * ring around each mouth, and the plug beyond each outer door.
     *
     * <p><b>Once per structure, and last.</b> A twin has to be block-identical to the carriage it
     * mirrors or the crossing shows a seam. Placing it after the room settles that against the base
     * room; keeping it placed is {@link PortalCorridorMask}'s job — every later write from the endless
     * tiling skips the volume the corridors own, so there is nothing to repair and this never runs
     * again for the life of the structure.</p>
     *
     * <p>Each twin's dead side is plugged: the entry twin's near door has nothing behind it (its near
     * half maps to the entry carriage), and the exit twin's far door likewise.</p>
     */
    public static void stampCorridors(ServerLevel level, PortalStructure structure,
                                      CarriageDims dims, int pairKey) {
        // Each half off its own coordinate frame — see PortalCorridorMask#forStructure. The entry
        // always stands beside the base room; the exit stands beside whichever tile this pair put it
        // at, and needs that tile's room for its seal ring.
        stampCorridorHalf(level, structure, structure, dims, pairKey, PortalCarriageRole.ENTRY);
        stampCorridorHalf(level, structure.exitShadow(), structure, dims, pairKey,
            PortalCarriageRole.EXIT);
    }

    /**
     * Lay one end of a pair: the corridor, the seal ring around its mouth, and the plug beyond its
     * dead outer door.
     *
     * <p>Split out of {@link #stampCorridors} because an endless room's <b>extra</b> corridors are
     * single corridors rather than pairs — an {@link PortalExitSites.Site} carries one role — and a
     * copy is nothing but this same call on the structure translated onto its anchor tile
     * ({@link PortalStructure#shadowAt}). Everything a copy needs is therefore written by the code
     * that writes the original, which is what keeps a copy block-identical to the carriage it will
     * hand a player back to. See {@link #stampExitCopy}.</p>
     *
     * <p>Both halves take the pair's key <b>and their own role</b>, which together give the corridor's
     * real carriage index ({@link PortalCarriageRole#corridorIndexOf}) — the key its block variants
     * and its contents roll against. Copies included: an exit copy carries the exit role, so it rolls
     * identically to the exit carriage it hands a player back to, and the crossing shows no seam
     * whichever one a player walks through. The two <i>ends</i> of a pair are deliberately free to
     * differ; nothing ever maps a player from one role's corridor into the other's.</p>
     *
     * <p>{@code base} is the pair's own structure, of which {@code structure} may be a
     * {@link PortalStructure#shadowAt shadow} — the same object for an entry, a translated one for a
     * moved exit or a copy. It is only ever read from: the seal ring copies the room's own wall out
     * of the base room, which is the one copy of the room guaranteed to be standing when a corridor
     * is laid. See {@link #sealFillSource}.</p>
     */
    public static void stampCorridorHalf(ServerLevel level, PortalStructure structure,
                                         PortalStructure base, CarriageDims dims, int pairKey,
                                         PortalCarriageRole role) {
        stampCorridorHalf(level, structure, base, dims, pairKey, role, base);
    }

    /**
     * As {@link #stampCorridorHalf(ServerLevel, PortalStructure, PortalStructure, CarriageDims, int,
     * PortalCarriageRole)}, naming which room the seal ring copies its blocks from.
     *
     * <p>Ordinarily the <b>base</b> room, for the reason {@link #sealFillSource} documents: a shadow's
     * room is not always standing when its corridor is laid, and reading beside one that is not there
     * copies raw basement rock.</p>
     *
     * <p>An <b>extra corridor</b> ({@link #stampExitCopy}) is the case where it is: a site is anchored
     * at a tile that is standing by construction, and the seal plane it writes is that copy's own wall
     * plane. Sourcing it from the base room there paints one copy's mouth with another copy's wall —
     * visible under {@link PortalRoomCopies.Kind#DYNAMIC}, where every copy rolls its own, and in any
     * room whose two ends differ.</p>
     */
    public static void stampCorridorHalf(ServerLevel level, PortalStructure structure,
                                         PortalStructure base, CarriageDims dims, int pairKey,
                                         PortalCarriageRole role, PortalStructure sealSource) {
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        Vec3i roomSize = structure.roomSize();
        boolean entry = role == PortalCarriageRole.ENTRY;
        BlockPos corridorOrigin = entry ? structure.origin() : structure.exitOrigin(dims);

        stampTwin(level, corridorOrigin, dims, structure.kind(), pairKey, role);

        // Seal the ring around the corridor mouth. The room's shell is wider and taller than a
        // corridor, so everything it does not already cover at the door plane has to be walled off,
        // leaving that plane — and the door hanging in it — untouched. The mouth is the far end of an
        // entry corridor and the near end of an exit one.
        int sealX = PortalCorridorMask.sealPlaneX(corridorOrigin, layout, role);
        // A corridor a door gap out stands alone on an open plain: its mouth faces open floor, not
        // the room's face, so there is no cross-section around it to wall off.
        // A Void or World Border room set to Open leaves the plane as the void it stands in: the
        // corridor hangs there with only its own door (PortalRoomDoorWall#OPEN).
        boolean openMouth = base.settings().effectiveDoorWall() == PortalRoomDoorWall.OPEN;
        if (structure.doorGap() == 0 && !openMouth) sealCorridorMouth(level, sealX, corridorOrigin, dims, roomOrigin, roomSize,
            sealSource.roomOrigin(dims, layout), role,
            /*wallOnly*/ base.settings().effectiveDoorWall().repeats(),
            // A chunk dimension has no floor row of its own to fall back on — its bottom row is
            // sampled terrain — so an open cell of its end column seals with its lock skin, the sky
            // the whole chunk stands in, rather than with a slab of stone across open air.
            // Under a frame's Void or World Border there is no skin to match: those cells take the
            // fluid guard, open to walk through but closed to the room's water.
            base.mode().generatesTerrain()
                ? (base.mode().sealsRoomBox() ? lockStateFor(base) : fluidGuardOrAir(base.mode()))
                : null,
            // A generated room's seal plane goes into the sections, all but the cells beside the
            // corridor, whose blocks still get their shape updates. See PortalQuietFill.
            quietAround(base, dims));

        // Dead space behind the door that leads nowhere, at the other end. Unbreakable under Bedrock
        // Lock: the room's own skin stops at its ±X ends, so the plugs are what closes off the two
        // corridors standing off them. Read off `base` rather than `structure` — the mode is the
        // same on a shadow, but the pair's own structure is the thing that has one.
        BlockPos plugFrom = entry
            ? corridorOrigin.offset(-PLUG_DEPTH, 0, 0)
            : corridorOrigin.offset(layout.length(), 0, 0);
        plugBeyond(level, plugFrom, PLUG_DEPTH, dims,
            base.mode().sealsCorridors() ? lockStateFor(base) : PLUG);
    }

    /**
     * Lay one of an endless room's extra corridors — the way back to the train that
     * {@link PortalRoomExits} scatters through the tiling.
     *
     * <p>Nothing here is new geometry. The site's anchor tile names a copy of the room, the shadow
     * structure puts the pair's own layout onto that copy, and one half of it is stamped: an
     * {@link PortalCarriageRole#ENTRY} site lays the corridor on the low-X side of the tile, an
     * {@link PortalCarriageRole#EXIT} site the one on the high-X side, each with the seal ring and
     * plug the original has. That is what makes a copy indistinguishable from the original both to
     * look at and to walk through — and it is why {@link PortalExitTransit} can hand a player back to
     * the train from one with nothing but a change of origin.</p>
     */
    public static void stampExitCopy(ServerLevel level, PortalStructure structure, CarriageDims dims,
                                     int pairKey, PortalExitSites.Site site) {
        PortalStructure shadow = structure.shadowAt(site.tile());
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());

        // Sweep the volume through PortalClear FIRST, block entity by block entity.
        //
        // A copy is laid into a room that is already standing and may be furnished — the shipped
        // `book` and `library_dimension` rooms are shelves and lecterns and chests — and the writes
        // below are ordinary setBlocks. Breaking a container that way DROPS ITS CONTENTS, so laying
        // one copy through a library left a heap of books on the floor. PortalClear evicts the block
        // entity instead of breaking it, which is the same reason the seam carve goes through
        // clearCell rather than setBlock.
        //
        // Each of the mask's three boxes, never their bounding box: that would take the room's floor
        // out of the aisles either side of the corridor, which is exactly the bug PortalCorridorMask
        // was narrowed to fix.
        for (BoundingBox box : PortalCorridorMask
                .forCorridor(shadow, dims, layout, PLUG_DEPTH, site.role()).boxes()) {
            PortalClear.clearBox(level, box, PortalCorridorMask.NONE);
        }

        // Sealed against the shadow's own room rather than the base one when the author asked for the
        // copies to carry their own wall: this site is anchored at a tile that is standing, and the
        // plane the seal fills is that copy's wall. Under the default the mouth seals as it always
        // did, off the base room, so nothing an existing world is standing in changes.
        PortalStructure sealSource = structure.settings().effectiveDoorWall().repeats()
            ? shadow
            : structure;
        stampCorridorHalf(level, shadow, structure, dims, pairKey, site.role(), sealSource);
    }

    /**
     * Lowest Y a structure may write to: one row under its floor, but never the world's own bottom
     * layer.
     *
     * <p>Shared by the skin that writes there and the {@link #eraseTwin} sweep that clears it, so the
     * two cannot disagree — a structure must never leave behind a block its own erase will not
     * reach. The clamp matters because {@link PortalTwinLanes#FLOOR_MARGIN} puts the lowest lane's
     * floor one block above {@code getMinBuildHeight()}, and nothing can be placed below that: the
     * skin would silently drop its bottom row while the erase swept a row that never existed.</p>
     */
    static int lowestWritableY(int worldMinY, int structureFloorY) {
        return Math.max(worldMinY + 1, structureFloorY - 1);
    }

    /**
     * Highest Y a structure may write to: one row over its ceiling, but never past the world's top.
     *
     * <p>The mirror image of {@link #lowestWritableY}, and it exists for the same reason. A structure
     * in the <b>attic</b> — the sealed space over the upside-down band's inverted bedrock lid, see
     * {@link PortalTwinSpace} — has the build ceiling above it where a basement structure has the
     * bedrock below, and {@code setBlock} out of range is a silent no-op: the skin would quietly drop
     * its lid while {@link PortalClear} (which already clamps at {@code getMaxBuildHeight() - 1})
     * swept a row that never existed. The fit gate keeps a margin that should make this unreachable;
     * this is what makes "should" not matter.</p>
     */
    static int highestWritableY(int worldMaxY, int structureCeilingY) {
        return Math.min(worldMaxY - 1, structureCeilingY + 1);
    }

    /**
     * Wrap a room in one block of {@code lock} — the block its author picked, bedrock unless they
     * said otherwise ({@link PortalRoomLock}).
     *
     * <p><b>Outside the box, not instead of it.</b> The skin sits one block beyond each face, so an
     * authored room still looks like whatever its author built; the bedrock is only ever met by
     * somebody digging through that. A room whose own shell was replaced with bedrock would read as
     * a vault regardless of what was authored, which is a different feature.</p>
     *
     * <p><b>Four faces here; the other two are further out.</b> The room's ±X ends are the two
     * corridors' door planes — the way back to the train, and the one part of a twin that is
     * block-identical to its carriage. Skinning them at the box would wall the player in, and the
     * column just outside is the seal plane, which is the room's own wall carried on
     * ({@link #sealFillFor}) and in view from inside a room with open sides. So this covers the
     * sides, the ceiling and the floor, and the ends are capped one column further out still by
     * {@link #roomEndCapBoxes}, where only the basement can see them. The two shells meet at the
     * corner to enclose the whole structure.
     *
     * <p><b>One column further out in ±X than the room, and that is what makes them meet.</b> The
     * column just outside each room end is the seal plane {@link #sealCorridorMouth} writes: solid
     * from the corridor's own walls out to the room's outer face and up to its ceiling, and made of
     * ordinary room wall. A skin that stopped at the room box would leave it as a ring of mineable
     * rock with the basement on the other side — the one gap between the room's shell and a
     * corridor's. Every cell the extra column adds lies <i>outside</i> that seal fill's
     * cross-section, so nothing authored is overwritten and none of it is in view from inside the
     * room. The corridor's own ring stops one column short of the same plane for the mirror-image
     * reason: bedrock there would frame the doorway.</p>
     */
    /**
     * The skin a room that generates terrain but is not sealed gets so its fluids stay in: Forced
     * Air, which looks and walks like air but no fluid can enter. Null for every other mode — a sealed
     * room has its lock, and an authored Void room is its author's to make watertight.
     */
    static BlockState fluidGuardFor(PortalRoomMode mode) {
        if (mode == null || !mode.generatesTerrain() || mode.sealsRoomBox()) return null;
        if (!games.brennan.dungeontrain.registry.ModBlocks.FORCED_AIR.isBound()) return null;
        return games.brennan.dungeontrain.registry.ModBlocks.FORCED_AIR.get().defaultBlockState();
    }

    private static BlockState fluidGuardOrAir(PortalRoomMode mode) {
        BlockState guard = fluidGuardFor(mode);
        return guard != null ? guard : Blocks.AIR.defaultBlockState();
    }

    /** {@code guard} across the room's whole cross-section one block past each X face. */
    private static void guardEndFaces(ServerLevel level, BlockPos roomOrigin, Vec3i size, BlockState guard,
                                      List<BoundingBox> quiet) {
        int floorY = roomOrigin.getY();
        int ceilingY = floorY + size.getY() - 1;
        int z0 = roomOrigin.getZ();
        int z1 = z0 + size.getZ() - 1;
        for (int x : new int[] {roomOrigin.getX() - 1, roomOrigin.getX() + size.getX()}) {
            PortalQuietFill.fill(level, new BoundingBox(x, floorY, z0, x, ceilingY, z1), guard,
                quiet == null ? List.of() : quiet);
        }
    }

    private static void bedrockSkin(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                    BlockState lock, List<BoundingBox> quiet) {
        int x0 = roomOrigin.getX() - 1;
        int x1 = roomOrigin.getX() + size.getX();
        int z0 = roomOrigin.getZ();
        int z1 = z0 + size.getZ() - 1;
        int floorY = roomOrigin.getY();
        int ceilingY = floorY + size.getY() - 1;
        int belowY = lowestWritableY(level.getMinBuildHeight(), floorY);
        int aboveY = highestWritableY(level.getMaxBuildHeight(), ceilingY);

        if (quiet != null && PortalQuietFill.quietSafe(lock)) {
            // The same planes as below, written into the sections.
            PortalQuietFill.fill(level, new BoundingBox(x0, belowY, z0 - 1, x1, aboveY, z0 - 1), lock, quiet);
            PortalQuietFill.fill(level, new BoundingBox(x0, belowY, z1 + 1, x1, aboveY, z1 + 1), lock, quiet);
            PortalQuietFill.fill(level, new BoundingBox(x0, aboveY, z0 - 1, x1, aboveY, z1 + 1), lock, quiet);
            if (belowY < floorY) {
                PortalQuietFill.fill(level, new BoundingBox(x0, belowY, z0 - 1, x1, belowY, z1 + 1), lock, quiet);
            }
            return;
        }

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        // Sides, running the full height of the skin so its corners meet the top and bottom planes.
        for (int x = x0; x <= x1; x++) {
            for (int y = belowY; y <= aboveY; y++) {
                level.setBlock(pos.set(x, y, z0 - 1), lock, Block.UPDATE_ALL);
                level.setBlock(pos.set(x, y, z1 + 1), lock, Block.UPDATE_ALL);
            }
        }

        // Ceiling and floor, out to the sides so nothing can be tunnelled around a corner.
        for (int x = x0; x <= x1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                level.setBlock(pos.set(x, aboveY, z), lock, Block.UPDATE_ALL);
                // Only when there is genuinely a row below the floor to write — in the lowest lane
                // there is not, and the world's own bedrock is already doing the job.
                if (belowY < floorY) level.setBlock(pos.set(x, belowY, z), lock, Block.UPDATE_ALL);
            }
        }
    }

    /**
     * Wrap one corridor and its plug in bedrock, and cap the room end it stands against — the half of
     * {@link PortalRoomMode#BEDROCK}'s shell that is not the room box, laid once the corridor is
     * standing.
     *
     * <p>The room's skin covers the room's four long faces; this covers what hangs off the other two.
     * Without the corridor ring a player walks out of a sealed room into a corridor of ordinary stone
     * brick and mines through the wall sideways; without the end cap the room's ±X faces are left
     * showing their seal plane to the basement, which is ordinary rock too.</p>
     *
     * <p><b>Outside the corridor, and so outside the carriage it mirrors.</b> The corridor's own
     * geometry is shared with the carriage on the train and cannot move by a block; every cell
     * written here is one block beyond it, so the two copies stay identical and a player inside sees
     * exactly what they saw before.</p>
     */
    private static void bedrockSkinCorridor(ServerLevel level, BlockPos corridorOrigin,
                                            CarriageDims dims, PortalCarriageLayout layout,
                                            PortalCarriageRole role, BlockPos roomOrigin,
                                            Vec3i roomSize, BlockState lock, List<BoundingBox> quiet) {
        int worldMinY = level.getMinBuildHeight();
        int worldMaxY = level.getMaxBuildHeight();
        fill(level, corridorLockBoxes(
            corridorOrigin, dims, layout.length(), role, worldMinY, worldMaxY), lock, quiet);
        fill(level, roomEndCapBoxes(
            corridorOrigin, dims, role, roomOrigin, roomSize, worldMinY, worldMaxY), lock, quiet);
    }

    /**
     * Write {@code lock} into every cell of every box: into the sections when {@code quiet} is given
     * and the block allows it ({@link PortalQuietFill}), through {@code setBlock} otherwise.
     */
    private static void fill(ServerLevel level, List<BoundingBox> boxes, BlockState lock,
                             List<BoundingBox> quiet) {
        if (quiet != null && PortalQuietFill.quietSafe(lock)) {
            for (BoundingBox box : boxes) PortalQuietFill.fill(level, box, lock, quiet);
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (BoundingBox box : boxes) {
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        level.setBlock(pos.set(x, y, z), lock, Block.UPDATE_ALL);
                    }
                }
            }
        }
    }

    /**
     * The room's own ±X face, skinned: a bedrock plane across the room's cross-section with the
     * corridor passing through it, standing one column beyond the seal plane.
     *
     * <p><b>Why this is not the seal plane itself.</b> {@link #sealCorridorMouth} fills the column
     * immediately outside the room in the <i>room's own blocks</i>, precisely so the boundary stops
     * being visible as one — for a room with open sides it is the end wall the player sees. Bedrock
     * written there would put a bedrock wall inside somebody's authored room. So the cap goes one
     * column further out, where nothing can see it but the basement, and the seal plane keeps its
     * authored look with unbreakable rock immediately behind it.</p>
     *
     * <p><b>A frame, not a plane.</b> The corridor runs through this column, and its blocks are the
     * ones shared with the carriage — so the cap is the cross-section <i>minus</i> the corridor box,
     * as up to four disjoint slabs. Carving it geometrically rather than testing each cell is the
     * same choice {@link #voidSlabs} makes, and for the same reason: the corridor cannot be reached
     * however its layout changes.</p>
     *
     * <p>Sized to the room grown by one block on each axis, so its edges land exactly on
     * {@link #bedrockSkin}'s side walls and its floor and ceiling planes — the two shells meet at the
     * corner rather than leaving a slot along it. The column it stands in is the last one
     * {@link #corridorLockBoxes} rings, so the corridor's own shell meets it too.</p>
     */
    static List<BoundingBox> roomEndCapBoxes(BlockPos corridorOrigin, CarriageDims dims,
                                             PortalCarriageRole role, BlockPos roomOrigin,
                                             Vec3i roomSize, int worldMinY, int worldMaxY) {
        boolean entry = role == PortalCarriageRole.ENTRY;
        // One column beyond the seal plane, which itself is one column beyond the room box.
        int planeX = entry ? roomOrigin.getX() - 2 : roomOrigin.getX() + roomSize.getX() + 1;

        int zLo = roomOrigin.getZ() - 1;
        int zHi = roomOrigin.getZ() + roomSize.getZ();
        int floorY = corridorOrigin.getY();
        int belowY = lowestWritableY(worldMinY, floorY);
        int aboveY = highestWritableY(worldMaxY, roomOrigin.getY() + roomSize.getY() - 1);

        // The hole: the corridor's own box in this column.
        int holeZLo = corridorOrigin.getZ();
        int holeZHi = corridorOrigin.getZ() + dims.width() - 1;
        int holeYHi = floorY + dims.height() - 1;

        List<BoundingBox> boxes = new ArrayList<>(4);
        // Under and over the corridor, full width, so the corners belong to them. The row over it
        // exists only where the world does — a structure standing outside the build range has its
        // whole cap clamped away, and asking for it as a box would invert the bounds and throw. Same
        // guard, and the same reasoning, as corridorLockBoxes.
        if (belowY < floorY) boxes.add(new BoundingBox(planeX, belowY, zLo, planeX, floorY - 1, zHi));
        if (holeYHi < aboveY) boxes.add(new BoundingBox(planeX, holeYHi + 1, zLo, planeX, aboveY, zHi));
        // Either side of it, only as tall as the corridor.
        boxes.add(new BoundingBox(planeX, floorY, zLo, planeX, holeYHi, holeZLo - 1));
        boxes.add(new BoundingBox(planeX, floorY, holeZHi + 1, planeX, holeYHi, zHi));
        return boxes;
    }

    /**
     * The slabs {@link #bedrockSkinCorridor} fills: the two side walls, the roof and — where there
     * is a row to write — the floor, each one block outside the corridor box, run the length of the
     * corridor and its plug.
     *
     * <p><b>Never the seal plane.</b> The X span stops one column short of the corridor's mouth,
     * which is the column {@link #sealCorridorMouth} fills across the room's cross-section in the
     * room's own blocks. Bedrock there would show inside the room. The column the span does end on is
     * the one {@link #roomEndCapBoxes} caps the room's face in, so the ring meets the cap and the
     * seal plane keeps unbreakable rock immediately behind it either way.</p>
     *
     * <p><b>Nothing beyond the plug, either.</b> The dead end is already three blocks of {@link #LOCK}
     * under this mode ({@link PortalRoomMode#sealsCorridors}), so a cap there would be bedrock
     * against bedrock — and it would fall outside {@link #footprintOf}, which reaches exactly one
     * plug depth past the corridor. Everything here is inside that box, so the erase sweep reaches
     * every block written.</p>
     *
     * <p>Pure integer geometry with no level, so the covering can be unit-tested: no slab touches the
     * corridor's own box or the seal plane, and together they close all four lateral sides.</p>
     */
    static List<BoundingBox> corridorLockBoxes(BlockPos corridorOrigin, CarriageDims dims,
                                               int length, PortalCarriageRole role, int worldMinY, int worldMaxY) {
        int oz = corridorOrigin.getZ();
        int floorY = corridorOrigin.getY();
        int belowY = lowestWritableY(worldMinY, floorY);
        int aboveY = highestWritableY(worldMaxY, floorY + dims.height() - 1);
        int zLo = oz - 1;
        int zHi = oz + dims.width();

        // The mouth is the far end of an entry corridor and the near end of an exit one — the same
        // rule stampCorridorHalf plugs the other end by. The span runs from the plug's outer face to
        // the column before the mouth.
        boolean entry = role == PortalCarriageRole.ENTRY;
        int xLo = entry ? corridorOrigin.getX() - PLUG_DEPTH : corridorOrigin.getX() + 1;
        int xHi = entry
            ? corridorOrigin.getX() + length - 2
            : corridorOrigin.getX() + length - 1 + PLUG_DEPTH;

        List<BoundingBox> boxes = new ArrayList<>(4);
        // Nothing of this corridor is inside the world, so there is nothing to skin. Only reachable
        // from a structure placed outside the build range, which the lane maths now prevents
        // (PortalStructure#corridorLift) — this is what keeps such a placement a missing shell
        // rather than an inverted BoundingBox, which throws out of the command that asked for it.
        if (aboveY < belowY) return boxes;

        // Sides, the full height of the shell so their corners meet the roof and floor planes.
        boxes.add(new BoundingBox(xLo, belowY, zLo, xHi, aboveY, zLo));
        boxes.add(new BoundingBox(xLo, belowY, zHi, xHi, aboveY, zHi));
        // Roof, and the floor only where there is genuinely a row below to write — in the lowest
        // lane there is not, and the world's own bedrock is already doing the job.
        boxes.add(new BoundingBox(xLo, aboveY, zLo, xHi, aboveY, zHi));
        if (belowY < floorY) boxes.add(new BoundingBox(xLo, belowY, zLo, xHi, belowY, zHi));
        return boxes;
    }

    /**
     * The box a {@link PortalRoomMode#VOID} room's emptiness fills: the room grown by
     * {@link PortalRoomLayout#VOID_CLEARANCE} on both horizontal axes, never smaller than the
     * structure standing in it.
     *
     * <p><b>The fog is derived from the same clearance, not from this box.</b>
     * {@code PortalCarriageEvents} pads the room's own bounds by {@link PortalStructure#fogPad},
     * which is {@link PortalRoomLayout#VOID_CLEARANCE} — the one figure both sides read, so the space
     * swept and the space fogged cannot drift apart. Where they differ at all it is because this box
     * is additionally held open to the structure's footprint, which only makes the swept space the
     * larger of the two: the fog never claims ground that was not cleared.</p>
     *
     * <p>The union with the footprint is not defensive tidiness. A world with long carriages has
     * corridors and plugs reaching further from the room than the clearance does, and a halo that
     * stopped short of them would leave the structure poking out of its own void — and, because the
     * fog reads this box too, would un-fog somebody standing in a corridor.</p>
     *
     * <p>See {@link PortalRoomLayout#VOID_CLEARANCE} for why the clearance has no vertical term at
     * all. What it does have is a <b>floor</b>: the sweep starts at the structure's own floor row and
     * leaves everything below it, one row shallower than {@link #footprintOf}. Two reasons, and the
     * second is the one that matters. It gives the emptiness something to stand on, so walking out of
     * a Void room is a one-block step down rather than a fall. And in a Compatible Terrain
     * world — no basement, {@link PortalTwinLanes#FLOOR_MARGIN} putting the lowest lane two rows off
     * the build floor — the row {@code footprintOf} reaches is inside the world's <i>own</i> bedrock
     * layer, and sweeping a hundred-block disc of it would open the bottom of the world.</p>
     */
    static BoundingBox voidHaloOf(ServerLevel level, PortalStructure structure,
                                  CarriageDims dims) {
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        Vec3i roomSize = structure.roomSize();
        BoundingBox footprint = footprintOf(level, structure, dims);
        int c = PortalRoomLayout.VOID_CLEARANCE;

        return new BoundingBox(
            Math.min(footprint.minX(), roomOrigin.getX() - c),
            structure.origin().getY(),
            Math.min(footprint.minZ(), roomOrigin.getZ() - c),
            Math.max(footprint.maxX(), roomOrigin.getX() + roomSize.getX() - 1 + c),
            footprint.maxY(),
            Math.max(footprint.maxZ(), roomOrigin.getZ() + roomSize.getZ() - 1 + c));
    }

    /**
     * Everything a structure owns for the purpose of <b>not being stamped over by another pair</b>:
     * its {@link #footprintOf footprint}, and for a room that {@link PortalRoomMode#clearsSurroundings
     * clears its surroundings} the swept void around it as well.
     *
     * <p>A Void room's void is part of what the player sees, so another pair standing in it
     * is visible damage — an old Bedrock room left in there reads as bedrock where the void
     * should be. That is why the void counts here even though {@link #footprintOf} deliberately
     * leaves it out (see {@link #clearVoidAround} for why the erase and the tiler must not see it).</p>
     */
    public static BoundingBox claimOf(ServerLevel level, PortalStructure structure,
                                      CarriageDims dims) {
        BoundingBox footprint = footprintOf(level, structure, dims);
        if (!structure.mode().clearsSurroundings()) return footprint;
        return claimWithHalo(footprint, voidHaloOf(level, structure, dims));
    }

    /**
     * The footprint grown horizontally to the halo. The halo's own Y band starts at the structure's
     * floor rather than the row beneath it, so the footprint's Y range is kept: that is the box two
     * structures actually conflict over. Pure geometry, so it unit-tests without a level.
     */
    /**
     * Whether two {@link #claimOf claims} are in each other's way.
     *
     * <p><b>Not a plain intersect.</b> A footprint reaches one row past its structure's top, and that
     * row is the next lane's under-floor skin row — the lanes are spaced to share it
     * ({@link PortalTwinLanes#laneHeight}). Two pairs in neighbouring lanes therefore always touch on
     * that one row, and treating it as a collision would have every stamp waiting on the pair in the
     * lane above. Dropping each claim's top row leaves exactly the overlap that matters.</p>
     */
    public static boolean claimsConflict(BoundingBox a, BoundingBox b) {
        return a.minX() <= b.maxX() && a.maxX() >= b.minX()
            && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ()
            && a.minY() <= b.maxY() - 1 && a.maxY() - 1 >= b.minY();
    }

    static BoundingBox claimWithHalo(BoundingBox footprint, BoundingBox halo) {
        return new BoundingBox(
            Math.min(footprint.minX(), halo.minX()), footprint.minY(),
            Math.min(footprint.minZ(), halo.minZ()),
            Math.max(footprint.maxX(), halo.maxX()), Math.max(footprint.maxY(), halo.maxY()),
            Math.max(footprint.maxZ(), halo.maxZ()));
    }

    /**
     * {@code halo} minus {@code footprint}, as up to four disjoint slabs — everything a Void
     * room clears, and nothing the structure owns.
     *
     * <p><b>Slabs rather than one box and a mask.</b> The corridors, their doors, the seal rings and
     * the plugs all have to survive, and a mask is a predicate that has to be right; carving the
     * structure's own box out of the halo geometrically means the clear cannot reach them however the
     * corridor layout changes. It is also the cheaper shape: the volume the structure occupies is
     * never walked at all.</p>
     *
     * <p>The carve is horizontal, and every slab takes the <b>halo's</b> Y band. The halo is the
     * shallower of the two boxes — it spares the row under the floor that {@link #footprintOf}
     * claims — so a slab can never reach below what was asked for, and no slab intersects the
     * footprint at any height because none of them overlaps it in X or Z to begin with.</p>
     *
     * <p>Pure integer geometry with no level, so the covering can be unit-tested: the slabs are
     * pairwise disjoint, none intersects the footprint, and together they cover every cell of the halo
     * that the footprint does not.</p>
     */
    static List<BoundingBox> voidSlabs(BoundingBox halo, BoundingBox footprint) {
        List<BoundingBox> slabs = new ArrayList<>(4);
        int y0 = halo.minY();
        int y1 = halo.maxY();

        // The two X ends run the halo's full Z, so the corners belong to them and not to the Z sides.
        if (footprint.minX() > halo.minX()) {
            slabs.add(new BoundingBox(halo.minX(), y0, halo.minZ(),
                footprint.minX() - 1, y1, halo.maxZ()));
        }
        if (footprint.maxX() < halo.maxX()) {
            slabs.add(new BoundingBox(footprint.maxX() + 1, y0, halo.minZ(),
                halo.maxX(), y1, halo.maxZ()));
        }
        // The Z sides are therefore only as wide as the footprint.
        if (footprint.minZ() > halo.minZ()) {
            slabs.add(new BoundingBox(footprint.minX(), y0, halo.minZ(),
                footprint.maxX(), y1, footprint.minZ() - 1));
        }
        if (footprint.maxZ() < halo.maxZ()) {
            slabs.add(new BoundingBox(footprint.minX(), y0, footprint.maxZ() + 1,
                footprint.maxX(), y1, halo.maxZ()));
        }
        return slabs;
    }

    /**
     * Empty the space around a {@link PortalRoomMode#VOID} room — its answer to
     * {@link #bedrockSkin}.
     *
     * <p><b>Usually free.</b> Twins stand in the basement under the world's bedrock, which generation
     * never reaches, so in an ordinary Dungeon Train world every section this touches is already air
     * and {@link PortalClear#clearBox} skips it wholesale on {@code hasOnlyAir}. What it costs is a
     * few hundred section probes. The world that pays for real is Compatible Terrain, where there is
     * no basement and the twin is cut into rock — which is exactly the world the mode would otherwise
     * be a lie in.</p>
     *
     * <p><b>The clearance is not part of {@link #footprintOf}, on purpose.</b> Claiming it there would
     * make {@code eraseTwin} sweep a hundred-block box every time the train drifts far enough to
     * re-stamp, and make every pair collide with every other pair for tiling purposes. What is left
     * behind when a structure moves is air, in a basement nothing can reach — so there is nothing to
     * clean up. The one consequence worth knowing is that another pair's room may later be stamped
     * inside a void this one swept; that is no worse than the two structures being neighbours
     * anywhere else, which the Y lanes already make rare.</p>
     *
     * <p><b>Never waits for a column.</b> The halo reaches 50 blocks past the room, often into chunks
     * still generating, and reading one blocks the server until it is done. Nothing is stamped in the
     * halo, so a column that is not ready is cleared when it is; a client is not sent a chunk before it
     * is ready, so at most it sees the rock for a tick.</p>
     */
    private static void clearVoidAround(ServerLevel level, PortalStructure structure,
                                        CarriageDims dims) {
        BoundingBox halo = voidHaloOf(level, structure, dims);
        BoundingBox footprint = footprintOf(level, structure, dims);
        // An Endless open plain's row is spared: PortalGroundPlain lays every cell of it, and a clear
        // deferred to a column that loads later must not take its grass back out.
        BoundingBox plainRow = PortalGroundPlain.rowFor(level, structure, dims);
        PortalCorridorMask spare = plainRow == null ? PortalCorridorMask.NONE
            : PortalCorridorMask.NONE.plus(plainRow);
        for (BoundingBox slab : voidSlabs(halo, footprint)) {
            PortalClear.clearBoxDeferring(level, slab, spare);
        }
    }

    /**
     * Whether every chunk column of a structure's footprint has finished generating, asked before it
     * is stamped so the stamp cannot block the server on one. Asks for the missing ones as it goes: the
     * blocking read this replaces was also what got a column nobody held loaded at all. The ticket is
     * timed, so it lapses by itself once the caller stops asking.
     */
    public static boolean footprintReady(ServerLevel level, PortalStructure structure, CarriageDims dims) {
        BoundingBox footprint = footprintOf(level, structure, dims);
        boolean ready = true;
        for (int cx = footprint.minX() >> 4; cx <= footprint.maxX() >> 4; cx++) {
            for (int cz = footprint.minZ() >> 4; cz <= footprint.maxZ() >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) != null) continue;
                ChunkPos pos = new ChunkPos(cx, cz);
                level.getChunkSource().addRegionTicket(STAMP_WAIT_TICKET, pos, 0, pos);
                ready = false;
            }
        }
        return ready;
    }

    /**
     * Clear a twin back to air — corridor, plug, pocket and any standing room copies alike.
     *
     * <p>Called when a twin is superseded because the train has rolled away from it. Without it the
     * train would trail a line of abandoned corridors hanging in the sky, one for every time a
     * portal carriage drifted out of range.</p>
     *
     * <p><b>The tiled terms are a backstop, not the usual path.</b> A structure is drained back to
     * its base tile before it is allowed to be re-stamped ({@code PortalCarriageEvents} refuses while
     * copies are still standing, retiring them a few per tick instead), so in the ordinary case
     * {@code tiledMinX..tiledMaxZ} are just the base room's own bounds and this sweeps what it always
     * did. They are read anyway so that correctness does not depend on the drain having finished —
     * only the cost does.</p>
     */
    public static void eraseTwin(ServerLevel level, PortalStructure structure, CarriageDims dims) {
        PortalClear.clearBox(level, footprintOf(level, structure, dims), PortalCorridorMask.NONE);
        games.brennan.dungeontrain.world.PortalEdgeRoomData.get(level).remove(structure.origin());
        // An Endless open plain runs out to the fog, well past the footprint.
        PortalGroundPlain.erase(level, structure, dims);
    }

    /**
     * Every block a structure currently occupies: both corridors, both plugs, the room between them,
     * every standing copy of that room, and the block of margin their closed faces and Bedrock's
     * skin sit in.
     *
     * <p><b>One definition, read by both sides.</b> {@link #eraseTwin} sweeps exactly this, and
     * {@code PortalRoomTiler} tests candidate copies against it so no two pairs stamp into each
     * other. A structure that wrote outside its own footprint would leave blocks its erase never
     * reaches; one that claimed more than it wrote would refuse copies for no reason. Deriving both
     * from here is what stops the two drifting apart.</p>
     *
     * <p>Measured off the structure record rather than constants: the pair may have rolled a longer
     * room than the built-in one, and erasing the built-in span would leave its tail hanging at the
     * world floor.</p>
     */
    public static BoundingBox footprintOf(ServerLevel level, PortalStructure structure,
                                          CarriageDims dims) {
        PortalCarriageLayout layout = layoutFor(dims, structure.kind());
        BlockPos origin = structure.origin();
        BlockPos roomOrigin = structure.roomOrigin(dims, layout);
        Vec3i roomSize = structure.roomSize();

        int minX = Math.min(origin.getX() - PLUG_DEPTH, structure.tiledMinX(dims, layout) - 1);
        // Both corridors, the room between them, and the plug past the far end.
        int maxX = Math.max(origin.getX() + structure.spanX(dims) + PLUG_DEPTH,
            structure.tiledMaxX(dims, layout) + 1);
        int minZ = Math.min(Math.min(origin.getZ() - 1, roomOrigin.getZ() - 1),
            structure.tiledMinZ(dims, layout) - 1);
        int maxZ = Math.max(Math.max(origin.getZ() + dims.width(), roomOrigin.getZ() + roomSize.getZ()),
            structure.tiledMaxZ(dims, layout) + 1);

        // Every corridor this structure owns, wherever it stands. An extra corridor outlives the tile
        // it is anchored to (PortalExitCopies), and the pair's own exit can be beside another tile
        // entirely (PortalStructure#exitTile) — so neither is bounded by the tiled rectangle or by
        // the contiguous span the terms above assume. Something outside the footprint is something
        // the erase never reaches and another pair may stamp into. Read off the same masks that place
        // them, so the two cannot disagree about where they are.
        BoundingBox corridors = allCorridorMask(structure, dims).bounds();
        if (corridors != null) {
            minX = Math.min(minX, corridors.minX() - PLUG_DEPTH);
            maxX = Math.max(maxX, corridors.maxX() + PLUG_DEPTH);
            minZ = Math.min(minZ, corridors.minZ() - 1);
            maxZ = Math.max(maxZ, corridors.maxZ() + 1);
        }

        // One row below the floor as well as one past the top: Bedrock skins both.
        //
        // Measured from the ROOM's own floor, not the corridor lane's. They are the same row only
        // when the door sits at the room's floor; a door-height offset drops the room's floor below
        // the lane, and an exit door placed apart from its entry door drops one corridor below the
        // other. A footprint that started at the lane would leave those rows outside the box — blocks
        // this structure wrote that its own erase never reaches, and that another pair may stamp
        // into. Held to the corridors' own bounds for the same reason the X/Z terms above are.
        int structureFloorY = Math.min(origin.getY(), roomOrigin.getY());
        int structureTopY = Math.max(origin.getY() + dims.height(),
            roomOrigin.getY() + roomSize.getY());
        if (corridors != null) {
            structureFloorY = Math.min(structureFloorY, corridors.minY());
            structureTopY = Math.max(structureTopY, corridors.maxY() + 1);
        }
        int minY = lowestWritableY(level.getMinBuildHeight(), structureFloorY);
        // Never below the clamp: a structure standing entirely outside the build range has a top
        // under the floor the clamp holds, and a box is asked for here by callers that only want to
        // sweep it. Degenerate is a box nothing is in; inverted is an exception thrown at whoever
        // asked. Same guard as corridorLockBoxes.
        int maxY = Math.max(minY, structureTopY);

        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Solid rock filling {@code depth} blocks from {@code from} along +X, across the corridor's
     * cross-section — the dead space behind a twin's door that leads nowhere, so nothing is reachable
     * or visible through it if it is ever forced open.
     *
     * <p>{@code fill} is the caller's, because "not reachable" is a stronger claim for some rooms
     * than others: a {@link PortalRoomMode#BEDROCK} room plugs with {@link #LOCK}, which is the
     * end cap of the shell {@link #bedrockSkinCorridor} runs down the corridor's sides, every other
     * mode with ordinary {@link #PLUG} rock.</p>
     */
    private static void plugBeyond(ServerLevel level, BlockPos from, int depth, CarriageDims dims,
                                   BlockState fill) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < depth; dx++) {
            for (int dz = -1; dz <= dims.width(); dz++) {
                for (int dy = 0; dy < dims.height(); dy++) {
                    pos.set(from.getX() + dx, from.getY() + dy, from.getZ() + dz);
                    level.setBlock(pos, fill, Block.UPDATE_ALL);
                }
            }
        }
    }

    /**
     * The pocket room between the two twins — a space in a palette nothing in the corridors shares,
     * so stepping out of either one reads unmistakably as arriving somewhere else.
     *
     * <p>Open at <b>both</b> ends: the entry twin's far door feeds it and the exit twin's near door
     * leads out of it, which is what lets a player cross the room and rejoin the train facing the
     * same way they set off.</p>
     *
     * <p>The authored {@code portal_room} template when one exists at exactly {@code size}, the
     * built-in geometry when it does not — the same arrangement {@link #stampCorridorFrom} has, and
     * what gives the editor a non-empty plot to author the first real room in. {@code size} is
     * passed rather than re-derived so the caller's seal ring and erase box cannot disagree with
     * what was actually stamped.</p>
     *
     * <p>Takes an explicit origin, so putting a second room alongside this one is another call at
     * {@code roomOrigin.offset(0, 0, ±size.getZ())} rather than a rewrite.</p>
     */
    public static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                   String roomName, Vec3i size, boolean relight) {
        stampRoomAt(level, roomOrigin, dims, roomName, size, relight, PortalCorridorMask.NONE);
    }

    /**
     * {@link #stampRoomAt} plus the room's authored block-variant sidecar, rolled at
     * {@code variantIndex}.
     *
     * <p><b>Portal rooms could always author variants and never actually got them.</b> The editor has
     * been saving a {@code .variants.json} beside every room, and nothing on the world side ever read
     * it — the template was stamped raw, so per-cell variant picks, container-contents pools and
     * linked loot prefabs all sat dead on disk. This is the read, done the same way
     * {@code TunnelPlacer} does it for tunnels.</p>
     *
     * <p>{@code variantIndex} is what makes one pair's room differ from another pair's, and what makes
     * one copy of a room differ from another under {@link PortalRoomCopies.Kind#DYNAMIC} and identical
     * under {@link PortalRoomCopies.Kind#EXACT} — see {@code PortalStructure.variantIndexFor}.</p>
     *
     * <p>{@code exactIndex} is the <b>base tile's</b> index — the one number every copy of this room
     * computes identically, whatever the room's Copies setting is. A cell that overrides its room
     * ({@code VariantCopyRoll}) rolls from it rather than from {@code variantIndex}: under Dynamic
     * the room's index has the tile mixed into it irreversibly, so "the same roll in every copy"
     * cannot be recovered from it and has to be handed in.</p>
     */
    /**
     * {@link #stampRoomAt} with the two jobs a mask does held apart.
     *
     * <p>{@code clearMask} is what must be left <b>standing</b>; {@code writeMask} is what must be
     * left <b>empty</b>. They are the same mask everywhere but an
     * {@link PortalRoomMode#ENDLESS_OPEN} tile, which adds its own interior to the write mask so the
     * stamp lays a floor and a roof and nothing between them.</p>
     *
     * <p>They cannot be one mask. A room lands in solid rock at the world floor, so the interior has
     * to be cleared to air even when nothing is stamped into it — widening the clear mask instead
     * would leave deepslate standing where the open space belongs. The clear stays corridor-only and
     * only the writes are suppressed.</p>
     *
     * <p>This replaces stamping the whole room and then stripping the interior back out. That order
     * placed every chest and rolled its loot pool before breaking it a moment later, and the break
     * ran through a plain {@code setBlock} over a live block entity — so each copy sprayed its
     * contents across the floor. See {@link PortalClear} for the same hazard, found earlier.</p>
     */
    /**
     * The base room of a pair: {@code laid}, when there is one, puts the template down straight into
     * the chunk sections ({@link PortalChunkStampTrim}); otherwise it is stamped through the light
     * engine with no masks. The passes after it are the same either way.
     */
    private static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                    String roomName, Vec3i size, PortalChunkStampTrim.Plan laid,
                                    int variantIndex, int exactIndex, int pairKey,
                                    PortalRoomTiling.Tile tile,
                                    int liveMobCount, PortalRoomContents contents,
                                    PortalRoomBooks books,
                                    java.util.function.Predicate<BlockPos> keepFluid) {
        if (laid == null) {
            stampRoomAt(level, roomOrigin, dims, roomName, size, /*relight*/ true,
                PortalCorridorMask.NONE, PortalCorridorMask.NONE, variantIndex, exactIndex, pairKey, tile,
                liveMobCount, contents, books, keepFluid);
            return;
        }
        CarriageStampGuard.run(() -> {
            // What stampRoomAtGuarded does, in its order: the box, the intruders, the skin's liquids.
            PortalChunkStampTrim.lay(level, laid, roomOrigin.getY());
            clearIntruders(level, roomOrigin, size, nextDoor(keepFluid));
            plugFluidsAround(level, roomOrigin, size, keepFluid);
            PortalCopyTiming.mark(PortalCopyTiming.Phase.CLEAR);
            applyRoomPasses(level, roomOrigin, roomName, size, PortalCorridorMask.NONE, variantIndex,
                exactIndex, pairKey, tile, liveMobCount, contents, books, /*petsBefore*/ null);
        });
    }

    public static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                   String roomName, Vec3i size, boolean relight,
                                   PortalCorridorMask clearMask, PortalCorridorMask writeMask,
                                   int variantIndex, int exactIndex, int pairKey,
                                   PortalRoomTiling.Tile tile,
                                   int liveMobCount, PortalRoomContents contents,
                                   PortalRoomBooks books,
                                   java.util.function.Predicate<BlockPos> keepFluid) {
        // The contents and variant passes below cascade over the crops the stamp just laid, so the
        // guard spans them too, not just the stamp.
        CarriageStampGuard.run(() -> stampRoomAtWithPasses(level, roomOrigin, dims, roomName, size,
            relight, clearMask, writeMask, variantIndex, exactIndex, pairKey, tile, liveMobCount,
            contents, books, keepFluid));
    }

    private static void stampRoomAtWithPasses(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                              String roomName, Vec3i size, boolean relight,
                                              PortalCorridorMask clearMask, PortalCorridorMask writeMask,
                                              int variantIndex, int exactIndex, int pairKey,
                                              PortalRoomTiling.Tile tile,
                                              int liveMobCount, PortalRoomContents contents,
                                              PortalRoomBooks books,
                                              java.util.function.Predicate<BlockPos> keepFluid) {
        java.util.Set<java.util.UUID> petsBefore = PortalRoomMobs.petsIn(level, roomOrigin, size);
        stampRoomAt(level, roomOrigin, dims, roomName, size, relight, clearMask, writeMask, keepFluid);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.TEMPLATE);
        applyRoomPasses(level, roomOrigin, roomName, size, writeMask, variantIndex, exactIndex, pairKey,
            tile, liveMobCount, contents, books, petsBefore);
    }

    /** Everything a template room gets after its blocks are down: decor, contents, pools, variants, books. */
    private static void applyRoomPasses(ServerLevel level, BlockPos roomOrigin, String roomName, Vec3i size,
                                        PortalCorridorMask writeMask, int variantIndex, int exactIndex,
                                        int pairKey, PortalRoomTiling.Tile tile, int liveMobCount,
                                        PortalRoomContents contents, PortalRoomBooks books,
                                        @org.jetbrains.annotations.Nullable java.util.Set<java.util.UUID> petsBefore) {
        // Claim the pictures that stamp just hung, before anything else can walk in and be mistaken
        // for one. A dimensional carriage REPEATS — the tiling window is 121 copies and it has no
        // memory, so walking back over ground you left re-stamps it — and an item frame is a
        // persistent entity, so spawning per stamp with nothing taking them away again is not a burst
        // but a leak. The mark is what {@link PortalRoomMobs#reapTile} scopes a retiring copy's reap
        // by, and what {@code clearIntruders} spares on the next stamp; it is the same invariant a
        // room's authored mobs live under, and for the same reason.
        PortalRoomMobs.markDecor(level, roomOrigin, size, pairKey, tile, liveMobCount, petsBefore);
        // Contents first, the room's own authored cells second. Where the two overlap the author's
        // explicit entry is the one that should stand — and applyRoomVariants evicts a live block
        // entity before it writes, so a chest this pass just filled cannot spill when it does.
        applyRoomContents(level, roomOrigin, size, roomName, writeMask, variantIndex, pairKey, contents);
        // The template's own containers, which nothing else rolls — before the variant pass, so an
        // authored variant cell still has the last word over its chest.
        PortalRoomPools.apply(level, roomOrigin, roomName, size, writeMask, variantIndex, pairKey);
        applyRoomVariants(level, roomOrigin, roomName, size, writeMask, variantIndex, exactIndex,
            pairKey, tile, liveMobCount);
        // The room's photo frames, after the variant pass so a variant cell's frame counts too: the arrival room spends real finds, its copies show pool
        // picks so the sliding window does not drain the pool. Same seed mix as applyRoomContents.
        games.brennan.dungeontrain.compat.photo.RandomFramePhotos.resolveInRoom(level, roomOrigin, size,
            level.getSeed() ^ (variantIndex * CONTENTS_GOLDEN_GAMMA), pairKey, writeMask,
            PortalRoomTiling.Tile.BASE.equals(tile));
        // Gear baked into the room's storage is a new find, not an old one. Before the fingerprint, which
        // hashes the items' data: marking after it would make every baked chest look touched. No carriage
        // index — a room has no ProvenanceScope, so it reads as gear rolled here does.
        games.brennan.dungeontrain.provenance.BakedGear.markStorage(level, roomOrigin, size,
            java.util.OptionalInt.empty());
        // Template-baked chest contents were never rolled: fingerprint them as stamped (difficulty swap).
        games.brennan.dungeontrain.event.DifficultyWorldLootEvents.fingerprintRoom(level, roomOrigin, size);
        // Last, and only a registration: the shelves are stocked by PortalRoomLibrarian on a later
        // tick, because the relay has not said who has written what by the time a room is stamped.
        PortalRoomLibrarian.register(pairKey, roomOrigin, size, books);
        PortalRoomGravestones.register(level, pairKey, tile, roomOrigin, size,
            PortalRoomSettings.of(roomName).marksGraves());
    }

    /**
     * Furnish a room from the ordinary contents pool, when its author asked for it.
     *
     * <p><b>Off unless asked.</b> {@link PortalRoomContents#OFF} is the default and returns before
     * rolling anything, so a room authored before this existed stamps exactly as it did.</p>
     *
     * <h2>What the roll is a function of</h2>
     * <p>The world seed and {@code variantIndex} go into the <b>seed</b>; {@code pairKey} is passed
     * as the carriage index. That split is deliberate and does two jobs at once:</p>
     * <ul>
     *   <li>{@code pairKey} is a real carriage index — the entry corridor's — so
     *       {@code DifficultyProgression.positionTier} inside the contents pass reads the portal's
     *       actual position on the train, and the furnishing is themed to the stage the player is
     *       in rather than to a hash.</li>
     *   <li>{@code variantIndex} carries the pair and copy identity
     *       ({@code PortalStructure.variantIndexFor}), so one portal's furnishing differs from the
     *       next's, Exact copies within a room share it and Dynamic copies each get their own — for
     *       free, and always agreeing with the block variants rolled from the same number.</li>
     * </ul>
     *
     * <p><b>Pure, not memoised</b>, exactly like the room's variant pass: a copy that retires and is
     * re-stamped as the tiling window slides — or a whole structure re-stamped after the train drifts
     * — reproduces the room the player left, rather than refilling its chests. That property is the
     * reason the roll may not depend on anything but position.</p>
     *
     * <p><b>Ungated</b> ({@code gateCtx} null), for the same reason {@link PortalCorridorContents} is:
     * the stamp runs from the portal tick handler and there is no spawn context to test a template's
     * gate against. Contents with a min/max Diff-Level or phase gate are drawn here as if ungated.</p>
     */
    private static void applyRoomContents(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                          String roomName, PortalCorridorMask writeMask,
                                          int variantIndex, int pairKey,
                                          PortalRoomContents contents) {
        PortalRoomContents setting = contents == null ? PortalRoomContents.DEFAULT : contents;
        if (!setting.furnishes()) return;

        Vec3i interior = new Vec3i(size.getX() - 2, size.getY() - 2, size.getZ() - 2);
        if (interior.getX() <= 0 || interior.getY() <= 0 || interior.getZ() <= 0) return;
        BlockPos interiorOrigin = roomOrigin.offset(1, 1, 1);

        // What this room is allowed to draw. Absent sidecar = every template at its own default (on,
        // bar new opt-in ones), which is what a furnished room did before authors could steer it.
        CarriageContentsAllowList allow = PortalRoomContentsAllowStore.getOrEmpty(roomName);
        // An all-excluded list means an empty room, not the built-in default. CarriageContentsRegistry
        // .pick would fall back to DEFAULT here — right for a carriage, which must never spawn
        // hollow; wrong for a room whose author turned every template off on purpose.
        if (!CarriageContentsRegistry.anyAllowed(allow)) {
            LOGGER.info("[DungeonTrain] Portal room '{}' excludes every contents template — "
                + "left unfurnished.", roomName);
            return;
        }

        long worldSeed = level.getSeed();
        long rollSeed = worldSeed ^ (variantIndex * CONTENTS_GOLDEN_GAMMA);
        CarriageContents picked = CarriageContentsRegistry.pick(
            rollSeed, pairKey, allow, /*gateCtx*/ null);

        Optional<StructureTemplate> template =
            games.brennan.dungeontrain.editor.CarriageContentsStore.getFitting(level, picked, interior);
        if (template.isEmpty()) return;

        Vec3i box = template.get().getSize();
        List<BlockPos> anchors = setting.anchorsIn(interior, box);
        if (anchors.isEmpty()) {
            LOGGER.info("[DungeonTrain] Portal room contents '{}' ({}x{}x{}) do not qualify for a "
                + "{}x{}x{} interior under {} — room left unfurnished.",
                picked.id(), box.getX(), box.getY(), box.getZ(),
                interior.getX(), interior.getY(), interior.getZ(), setting.id());
            return;
        }

        for (BlockPos anchor : anchors) {
            CarriageContentsPlacer.placeBlocksAt(level, interiorOrigin.offset(anchor), picked, box,
                rollSeed, pairKey, writeMask);
        }
    }

    /**
     * The mix {@link #applyRoomContents} folds the copy identity into its seed with — the same
     * constant {@link PortalCorridorContents} uses, so neighbouring rooms separate rather than
     * walking in step.
     */
    private static final long CONTENTS_GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    /**
     * Roll and place the room's per-cell variant picks over a stamp that has already landed.
     *
     * <p>Mirrors {@code TunnelPlacer}'s sidecar pass: resolve each authored cell, drop the ones the
     * corridor mask owns, blank the explicit "empty" placeholder, and put everything else down
     * through {@code ContainerContentsPlacement} so chests roll their pool and signs keep their
     * authored NBT.</p>
     *
     * <p>Mob entries go through {@link PortalRoomMobs}, which spawns them and — just as importantly —
     * takes them away when the copy they are standing in retires. They used to be dropped with a
     * warning, on the grounds that a portal room repeats and a mob entry spawning per copy would be a
     * spawner with a hundred outlets. That was true of spawning alone; it is the paired reap that
     * makes it safe, not the spawn being clever.</p>
     *
     * <p><b>Two frames, held apart.</b> A chest's contents are rolled against {@code variantIndex} —
     * the pair-and-copy identity ({@code PortalStructure.variantIndexFor}), which is what makes one
     * portal's loot differ from the next's and an Exact copy agree with its siblings. Its difficulty
     * is read from {@code pairKey}, the entry corridor's real carriage index, the same frame
     * {@link #applyRoomContents} and {@link PortalRoomMobs} already roll in. {@code variantIndex} is
     * an {@code Objects.hash} and not a position at all, so feeding it to the difficulty frame — as
     * this pass did — asked {@code DifficultyProgression.positionTier} for the tier "a few tens of
     * millions of carriages out" and handed every room chest AIS stats to match. Same trap, same
     * fix, as the tunnel-chest world-X frame: see {@code TunnelPlacer.diffIndexForTile}.</p>
     */
    private static void applyRoomVariants(ServerLevel level, BlockPos roomOrigin, String roomName,
                                          Vec3i size, PortalCorridorMask mask, int variantIndex,
                                          int exactIndex, int pairKey, PortalRoomTiling.Tile tile,
                                          int liveMobCount) {
        VariantDoc sidecar = TrackVariantBlocks.loadFor(TrackKind.PORTAL_ROOM, roomName, size);
        if (sidecar.isEmpty()) return;

        long worldSeed = level.getSeed();
        // Must be the key the EDITOR saved the pool under, or the authored contents are looked up in
        // a file that does not exist and every chest in the room rolls nothing. ContainerContentsStore
        // takes "track:<kind>:<name>" and sanitises the colons into a filename, so a portal room's
        // pool lives at containers/track_portal_room_<name>.contents.json.
        String plotKey = ContainerContentsStore.trackPlotKey(TrackKind.PORTAL_ROOM, roomName);
        // Counted once for the whole stamp rather than per cell: it is an entity query over the
        // structure, and the cap only has to be approximately right — it is a backstop against a
        // badly-weighted room, not an exact quota.
        int live = liveMobCount;
        // The arrival room, as opposed to one of the copies the tiler appends around it. It is
        // what a cell's VariantCopyScope is asked about, and the one thing about this stamp the
        // scope can distinguish.
        boolean baseTile = PortalRoomTiling.Tile.BASE.equals(tile);
        // The room's difficulty, read from pairKey (the entry corridor's real carriage index), the
        // same frame its loot and PortalRoomMobs use. Mob entries whose authored band excludes it
        // are dropped before the roll, as an ordinary carriage's are; rolling untiered let a room's
        // late-game eggs (an elder guardian set to min 50) spawn from the very first level.
        // Position + config only, so twin and exit copies still roll identically.
        final int diffTier = games.brennan.dungeontrain.difficulty.DifficultyProgression.positionTier(pairKey);
        java.util.function.Predicate<BlockPos> within = games.brennan.dungeontrain.editor.GrowthPass
            .inside(roomOrigin, size.getX(), size.getY(), size.getZ()).and(pos -> !mask.covers(pos));
        // Connect styles (fence / wall / pane Auto or Lock) resolve when this scope closes, once the
        // whole room is in, so Auto joins to the room's real neighbours.
        try (games.brennan.dungeontrain.editor.ConnectPass.Scope connected = games.brennan.dungeontrain.editor.ConnectPass.open();
             games.brennan.dungeontrain.editor.GrowthPass.Scope grown = games.brennan.dungeontrain.editor.GrowthPass.open();
             games.brennan.dungeontrain.editor.VariantConditions.Scope conds = games.brennan.dungeontrain.editor.VariantConditions.open(
                 games.brennan.dungeontrain.editor.VariantConditions.stamped(level, roomOrigin::offset, size))) {
            for (CarriageVariantBlocks.Entry entry : sidecar.entries()) {
                BlockPos local = entry.localPos();
                BlockPos world = roomOrigin.offset(local);
                if (mask.covers(world)) continue;
                // Which index this cell rolls at: the room's own (follow it), the base tile's (one
                // roll every copy shares, whatever the room does), or the base tile's mixed with this
                // copy's place on the grid (a fresh roll per copy, whatever the room does).
                int cellIndex = switch (sidecar.copyRollAt(local)) {
                    case DEFAULT -> variantIndex;
                    case EXACT -> exactIndex;
                    case VARY -> perCopyIndex(exactIndex, tile);
                };
                // Scoped out of this tile: an empty pick, written as air by the branch below. NOT
                // left to the template: a variant cell's template block is whichever entry the
                // editor preview was cycling through when the room was saved (VariantCopyScope's
                // javadoc), so "untouched" put a random entry — often a stage block — in every
                // copy. The roll is skipped, so the cell draws nothing from the seed here.
                VariantState picked = sidecar.copyScopeAt(local).pickFor(baseTile,
                    () -> sidecar.resolve(local, worldSeed, cellIndex, diffTier));
                if (picked == null) {
                    // Every candidate was a mob out of band at this difficulty: the cell stays empty
                    // rather than keeping the template block (an editor-preview pick, often the egg's
                    // placeholder). Same as StairsPlatformStamp: a cell that is empty untiered too
                    // is left alone, as before.
                    if (sidecar.resolve(local, worldSeed, cellIndex) != null) {
                        SilentBlockOps.setBlockSilentNoCascade(level, world, Blocks.AIR.defaultBlockState(), null);
                    }
                    continue;
                }
                // Every write below goes through the entry's authored facing / half / toggle, as the
                // carriage stamp does — writing the captured state alone ignored the menu's T/B pick.
                final int lockId = sidecar.lockIdAt(local);
                final int rollIndex = cellIndex;
                if (picked.isMob()) {
                    // The cell itself still has to go: a mob entry carries an empty-placeholder sentinel as
                    // its state so every block applier blanks it without a special case. A fish in a
                    // pond is the exception: its cell stays water (WaterMobCell).
                    //
                    // No-cascade: this cell usually does become air, and an UPDATE_ALL air write breaks
                    // whatever was standing on it with drops — see the eviction note further down. An
                    // authored block left unsupported here simply stays put, which is the right trade for
                    // a room the author built.
                    SilentBlockOps.setBlockSilentNoCascade(level, world,
                        games.brennan.dungeontrain.editor.WaterMobCell.stateFor(level, world, picked), null);
                    if (PortalRoomMobs.spawn(level, world, picked, pairKey, tile, worldSeed, live)) {
                        live++;
                    }
                    continue;
                }
                if (CarriageVariantBlocks.isEmptyPlaceholder(picked.state())
                        || games.brennan.dungeontrain.editor.MultiBlockFootprint.cellFootprint(entry.states()) != null) {
                    // A two-space cell (door / bed / tall plant) writes both of its spaces; an empty
                    // pick clears them. Same no-cascade + eviction rules as the single write below.
                    for (MultiBlockVariants.Write w : MultiBlockVariants.expand(entry.states(), sidecar.spanAt(local), picked, local,
                            worldSeed, cellIndex, v -> games.brennan.dungeontrain.editor.RotationApplier.apply(
                                games.brennan.dungeontrain.train.StagePlacementScope.resolve(v.state()), v,
                                local, worldSeed, rollIndex, lockId, sidecar.rotationLockIdAt(local)))) {
                        BlockPos wWorld = roomOrigin.offset(w.localPos());
                        if (!wWorld.equals(world) && mask.covers(wWorld)) continue;
                        if (w.isAir()) {
                            // No-cascade, for the same reason as the mob branch above.
                            SilentBlockOps.setBlockSilentNoCascade(level, wWorld, Blocks.AIR.defaultBlockState(), null);
                            continue;
                        }
                        SilentBlockOps.evictBlockEntity(level.getChunkAt(wWorld), wWorld);
                        BlockState placedState = w.state();
                        ContainerContentsPlacement.place(level, wWorld,
                            placedState, w.entry().blockEntityNbt(),
                            plotKey, w.localPos(), worldSeed, cellIndex, /*diffIndex*/ pairKey,
                            w.entry().linkedLootPrefabId());
                        games.brennan.dungeontrain.editor.GrowthPass.note(level, wWorld, w.entry(), placedState,
                            w.localPos(), worldSeed, cellIndex, within);
                        games.brennan.dungeontrain.editor.ConnectPass.note(level, wWorld, w.entry(), placedState);
                    }
                    continue;
                }
                // The contents pass may have put a filled chest in this cell a moment ago. Writing over a
                // live block entity runs its onRemove and sprays the loot across the floor — the same
                // hazard PortalClear and PortalRoomTiler.stampTile were both written for. Evict first.
                //
                // The eviction, and NOT a clear to air. This used to call PortalClear.clearCell, which
                // writes AIR with UPDATE_ALL; markAndNotifyBlock strips UPDATE_SUPPRESS_DROPS out of the
                // cascade subflags, so every block standing on a cell — and this walks the whole floor —
                // went through Block.updateOrDestroy -> destroyBlock(dropBlock = true) and BROKE, dropping
                // as an item. singlepillar's eight pressure plates did exactly that on every stamp: knocked
                // off by their own floor cells, then put back by their own entries further down the sidecar,
                // so the room ended up holding the plates AND eight plate items. Never letting the cell
                // become air is the fix; the write below replaces it in one step.
                //
                // evictBlockEntity rather than leaving it to setBlockSilent's removeBlockEntity: this one
                // promotes a PENDING block entity to live before dropping it, which is the whole point of
                // the eviction here — a freshly stamped chest's NBT has not been promoted yet.
                SilentBlockOps.evictBlockEntity(level.getChunkAt(world), world);
                // The same index the block was picked at, so a flagged chest's contents vary with the
                // block rather than the block changing over identical loot. Still the pair-and-copy
                // frame, never the difficulty one — pairKey stays that, see the javadoc above.
                BlockState placedState = games.brennan.dungeontrain.editor.RotationApplier.apply(
                    games.brennan.dungeontrain.train.StagePlacementScope.resolve(picked.state()), picked,
                    local, worldSeed, cellIndex, lockId, sidecar.rotationLockIdAt(local));
                ContainerContentsPlacement.place(level, world,
                    placedState, picked.blockEntityNbt(),
                    plotKey, local, worldSeed, cellIndex, /*diffIndex*/ pairKey,
                    picked.linkedLootPrefabId());
                games.brennan.dungeontrain.editor.GrowthPass.note(level, world, picked, placedState,
                    local, worldSeed, cellIndex, within);
                games.brennan.dungeontrain.editor.ConnectPass.note(level, world, picked, placedState);
            }
        }
    }

    /**
     * The variant index a per-copy cell rolls at: the room's index mixed with the copy's place on
     * the tiling grid.
     *
     * <p>Deliberately the same mix ({@link PortalCopySeed}) {@code PortalStructure.variantIndexFor} uses for a
     * {@link PortalRoomCopies.Kind#DYNAMIC} room — a flagged cell is asking for exactly what
     * Dynamic gives every cell, so it should be given it by the same mix rather than by a second
     * one that happens to also vary. It stays a pure function of <i>where</i>: the pair's key and a
     * grid cell, never the stamp. So a copy that retires as the window slides and is stamped again
     * comes back with the block the player left, which is the promise the whole tiling path is
     * written around.</p>
     */
    private static int perCopyIndex(int variantIndex, PortalRoomTiling.Tile tile) {
        return PortalCopySeed.indexFor(variantIndex, tile);
    }

    /**
     * {@link #stampRoomAt} that leaves every cell {@code mask} covers alone.
     *
     * <p>How a copy of the room on the corridor row is stamped around the twins instead of over them
     * — which is what lets a twin be placed once and never touched again. See
     * {@link PortalCorridorMask}.</p>
     */
    public static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                   String roomName, Vec3i size, boolean relight,
                                   PortalCorridorMask mask) {
        stampRoomAt(level, roomOrigin, dims, roomName, size, relight, mask, mask);
    }

    /** {@link #stampRoomAt} with the clear mask and the write mask held apart. */
    public static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                   String roomName, Vec3i size, boolean relight,
                                   PortalCorridorMask clearMask, PortalCorridorMask writeMask) {
        stampRoomAt(level, roomOrigin, dims, roomName, size, relight, clearMask, writeMask,
            PLUG_EVERY_FLUID);
    }

    /** {@link #plugFluidsAround}'s default: nothing in the skin is DT's own, so every liquid is dammed. */
    private static final java.util.function.Predicate<BlockPos> PLUG_EVERY_FLUID = pos -> false;

    /**
     * {@link #stampRoomAt} with a say over which liquids in the skin are left standing.
     *
     * <p>{@code keepFluid} is the tiler's: copies abut, so the skin of the tile being stamped runs
     * through the edge column of the tile already standing beside it. Plugging that neighbour's water
     * turns its edge into deepslate, along every boundary. The tiler knows which copies stand and
     * asks for their cells to be spared; everything else is dammed as before.</p>
     */
    public static void stampRoomAt(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                   String roomName, Vec3i size, boolean relight,
                                   PortalCorridorMask clearMask, PortalCorridorMask writeMask,
                                   java.util.function.Predicate<BlockPos> keepFluid) {
        // Under the stamp guard so a crop the room carries survives its own construction — the room
        // is dark until the light engine next runs. CropBlockCarriageSurviveMixin covers twin space by
        // position anyway; this is what covers a Compatible Terrain room, which stands in the rock.
        CarriageStampGuard.run(() -> stampRoomAtGuarded(
            level, roomOrigin, dims, roomName, size, relight, clearMask, writeMask, keepFluid));
    }

    private static void stampRoomAtGuarded(ServerLevel level, BlockPos roomOrigin, CarriageDims dims,
                                           String roomName, Vec3i size, boolean relight,
                                           PortalCorridorMask clearMask, PortalCorridorMask writeMask,
                                           java.util.function.Predicate<BlockPos> keepFluid) {
        // Clear first, for the same reason a twin does: the room lands in solid rock at the world
        // floor, and a template stamp only writes its own cells — anything the author left as
        // STRUCTURE_VOID would otherwise show deepslate through the wall. This is the CLEAR mask
        // deliberately: an ENDLESS_OPEN tile still needs its interior emptied, it just does not
        // want anything put back into it.
        clearRoomBox(level, roomOrigin, size, clearMask, relight);
        Predicate<Entity> nextDoor = nextDoor(keepFluid);
        clearIntruders(level, roomOrigin, size, nextDoor);
        plugFluidsAround(level, roomOrigin, size, keepFluid);
        PortalCopyTiming.mark(PortalCopyTiming.Phase.CLEAR);

        Optional<StructureTemplate> stored = PortalRoomTemplateStore.get(level, roomName, dims);
        if (stored.isEmpty()) {
            stampRoomBuiltIn(level, roomOrigin, size, relight, writeMask);
            return;
        }

        if (stored.get().getSize().equals(size)) {
            CarriagePlacer.stampTemplateAt(level, roomOrigin, stored.get(),
                writeMask.isEmpty() ? null : writeMask.asProcessor(), relight, /*decorBox*/ null,
                TemplateDecor.Rule.ROOM, nextDoor);
            return;
        }

        // The saved room is a different size from the box being stamped — which is what a resize
        // looks like, before the author has saved again at the new size. Keep what they built.
        //
        // The built-in room goes down first so the new box has a complete shell whatever it grew
        // into, and the saved room is then laid over it, clipped to the box so shrinking cannot
        // spill blocks into the plot next door. What the author made survives wherever it still
        // fits, and only genuinely new space comes back as the built-in room. Replacing the whole
        // thing with the built-in room — which is what used to happen — threw the work away on
        // every stepper click.
        //
        // Logged because everywhere OUTSIDE the editor's resize this branch is a bug: the caller
        // sized the box from something other than the template it is about to stamp, and the room a
        // player walks into loses an edge to the clip (or gains a built-in one). It used to happen
        // silently — /dungeontrain portal test sized its box off the PortalRoomSizes cache and
        // stamped the same room at two different sizes minutes apart, which took reading a session
        // log to spot.
        warnSizeMismatch(roomName, size, stored.get().getSize());
        stampRoomBuiltIn(level, roomOrigin, size, relight, writeMask);
        CarriagePlacer.stampTemplateAt(level, roomOrigin, stored.get(),
            clipTo(roomOrigin, size, writeMask), relight, boxOf(roomOrigin, size), TemplateDecor.Rule.ROOM,
            nextDoor);
    }

    /**
     * Stamp a room from a captured snapshot — a drifted copy from the relay, or this world's own
     * room carried across a relocation — verbatim.
     *
     * <p>The raw stamp and nothing after it. {@code applyRoomContents}, {@code applyRoomVariants}
     * and the librarian's registration all re-roll or refill what the author placed, and what stands
     * in a drifted room is what its last visitor left: their chests, their signs, their walls. The
     * blob's entities come back through the template's own decor pass, under the rule any room stamp
     * uses ({@code TemplateDecor.Rule.ROOM}): pictures, mobs, minecarts, boats and cushions. A saved tribute
     * room hands its blob over without boats ({@code TributeRoomBlob#toPortalRoomBlob}).
     * {@link PortalRoomMobs#markDecor} then claims them so a retiring copy's reap scopes them,
     * exactly as a template stamp does.</p>
     *
     * <p>Clears, sweeps intruders and plugs the skin's liquids first, as every room stamp does: a
     * snapshot only writes its own cells, and the box lands in rock.</p>
     */
    public static void stampRoomFromBlob(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                         PortalRoomBlob blob, int pairKey) {
        CarriageStampGuard.run(() -> {
            clearRoomBox(level, roomOrigin, size, PortalCorridorMask.NONE, /*relight*/ true);
            clearIntruders(level, roomOrigin, size, entity -> false);
            plugFluidsAround(level, roomOrigin, size, PLUG_EVERY_FLUID);
            java.util.Set<java.util.UUID> petsBefore =
                blob.fromElsewhere() ? PortalRoomMobs.petsIn(level, roomOrigin, size) : null;
            StructureTemplate template = games.brennan.dungeontrain.train.CarriageSnapshotTemplate.toTemplate(
                blob.snapshot(), level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                TemplateDecor.Rule.ROOM);
            if (!template.getSize().equals(size)) {
                // Should not happen — the planner refuses a mismatched lease — but a clipped stamp is
                // a room with a wall missing, and the built-in shell underneath is what keeps a player
                // sealed in whatever the blob turned out to be.
                warnSizeMismatch("<drifted>", size, template.getSize());
                stampRoomBuiltIn(level, roomOrigin, size, /*relight*/ true, PortalCorridorMask.NONE);
                CarriagePlacer.stampTemplateAt(level, roomOrigin, template,
                    clipTo(roomOrigin, size, PortalCorridorMask.NONE), /*relight*/ true,
                    boxOf(roomOrigin, size), TemplateDecor.Rule.ROOM);
            } else {
                CarriagePlacer.stampTemplateAt(level, roomOrigin, template, null, /*relight*/ true,
                    TemplateDecor.Rule.ROOM);
            }
            PortalRoomMobs.markDecor(level, roomOrigin, size, pairKey, PortalRoomTiling.Tile.BASE, 0, petsBefore);
            resolveRestoredFrames(level, roomOrigin, size, pairKey, PortalRoomTiling.Tile.BASE,
                PortalCorridorMask.NONE);
        });
    }

    /**
     * Roll {@code roomName}'s authored block variants over a room just laid by {@link #stampRoomFromBlob}
     * from that template untouched: a player's tribute room, the one time it starts.
     */
    public static void rollRoomVariants(ServerLevel level, BlockPos roomOrigin, String roomName, Vec3i size,
                                        int variantIndex, int pairKey) {
        CarriageStampGuard.run(() -> applyRoomVariants(level, roomOrigin, roomName, size, PortalCorridorMask.NONE,
            variantIndex, variantIndex, pairKey, PortalRoomTiling.Tile.BASE, 0));
    }

    /**
     * A snapshot saved before rooms resolved their frames still holds the placeholder. Swap any left
     * for a pool pick, never spending: a restore is a re-visit, not a new find. Real photos stay.
     */
    private static void resolveRestoredFrames(ServerLevel level, BlockPos origin, Vec3i size, int pairKey,
                                              PortalRoomTiling.Tile tile, PortalCorridorMask mask) {
        long seed = level.getSeed() ^ ((long) tile.x() * CONTENTS_GOLDEN_GAMMA) ^ ((long) tile.z() << 32);
        games.brennan.dungeontrain.compat.photo.RandomFramePhotos.resolveInRoom(level, origin, size, seed,
            pairKey, mask, /*spend*/ false);
    }

    /**
     * Lay copy {@code tile} of a tiled room back as a player left it ({@link PortalRoomMemory}).
     *
     * <p>{@link #stampRoomFromBlob} for a copy, made through the copy's own masks: a copy on the
     * corridor row stands around the twin corridors, and the snapshot captured their cells too, so an
     * unclipped stamp would lay a stale corridor over the live one. Like that path it rolls no loot
     * and no new mobs — what stands in the copy, boats included, is what its last visitor left.</p>
     */
    public static void stampTileFromBlob(ServerLevel level, BlockPos origin, Vec3i size,
                                         PortalRoomBlob blob, PortalCorridorMask clearMask,
                                         PortalCorridorMask writeMask,
                                         java.util.function.Predicate<BlockPos> keepFluid,
                                         int pairKey, PortalRoomTiling.Tile tile) {
        CarriageStampGuard.run(() -> {
            clearRoomBox(level, origin, size, clearMask, /*relight*/ true);
            Predicate<Entity> nextDoor = nextDoor(keepFluid);
            clearIntruders(level, origin, size, nextDoor);
            plugFluidsAround(level, origin, size, keepFluid);
            PortalCopyTiming.mark(PortalCopyTiming.Phase.CLEAR);
            StructureTemplate template = games.brennan.dungeontrain.train.CarriageSnapshotTemplate.toTemplate(
                blob.snapshot(), level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),
                TemplateDecor.Rule.ROOM);
            if (!template.getSize().equals(size)) {
                warnSizeMismatch("<remembered copy>", size, template.getSize());
            }
            CarriagePlacer.stampTemplateAt(level, origin, template, clipTo(origin, size, writeMask),
                /*relight*/ true, boxOf(origin, size), TemplateDecor.Rule.ROOM, nextDoor);
            PortalCopyTiming.mark(PortalCopyTiming.Phase.TEMPLATE);
            PortalRoomMobs.markDecor(level, origin, size, pairKey, tile, 0, null);
            resolveRestoredFrames(level, origin, size, pairKey, tile, writeMask);
        });
    }

    /**
     * Stamp a box from a template the caller already holds, rather than from the one on disk.
     *
     * <p>What the editor's resize uses. {@link #stampRoomAt} re-reads the <b>saved</b> room, which is
     * right when a copy is being laid on the corridor row but wrong on a stepper click: everything
     * the author had built since their last save would be replaced by the last thing they saved. The
     * caller captures the plot as it currently stands and hands it here instead, so a resize carries
     * the live room across and nothing on disk is consulted or written.</p>
     *
     * <p>{@code shift} is where the old box's contents land in the new one — non-zero when the resize
     * moved the {@code MIN} face, which grows the room outwards rather than always off the far end.
     * The built-in shell goes down first so whatever the box grew into has walls, and the live room
     * is laid over it clipped to the box, exactly as the saved-template resize path does.</p>
     */
    public static void stampRoomFromLive(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                         StructureTemplate live, Vec3i shift, boolean relight) {
        stampRoomFromLive(level, roomOrigin, size, live, shift, relight, PortalCorridorMask.NONE);
    }

    /**
     * {@link #stampRoomFromLive} leaving every cell {@code blank} covers as air.
     *
     * <p>What a <b>grow</b> passes: the row the step just added. The box is still cleared in full —
     * {@code blank} is the built-in shell's write mask only — so the new row ends up empty rather
     * than floored, walled and lit. Guessing a shell into it is guessing at the author's build; the
     * one thing that may legitimately appear there is a row an earlier shrink filed, which
     * {@code PortalRoomResizeSlabs.restore} paints back afterwards.</p>
     *
     * <p>The live room is masked too, though it has nothing to say about that row in practice: a
     * capture of the old box, shifted, never reaches the row the resize added. Masked anyway so the
     * blank means "nothing writes here" rather than "nothing happens to write here".</p>
     */
    public static void stampRoomFromLive(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                         StructureTemplate live, Vec3i shift, boolean relight,
                                         PortalCorridorMask blank) {
        // Guarded for the same reason as stampRoomAt.
        CarriageStampGuard.run(() -> {
            clearRoomBox(level, roomOrigin, size, PortalCorridorMask.NONE, relight);
            clearIntruders(level, roomOrigin, size, entity -> false);
            plugFluidsAround(level, roomOrigin, size, PLUG_EVERY_FLUID);

            stampRoomBuiltIn(level, roomOrigin, size, relight, blank);
            CarriagePlacer.stampTemplateAt(level, roomOrigin.offset(shift), live,
                clipTo(roomOrigin, size, blank), relight, boxOf(roomOrigin, size), TemplateDecor.Rule.ROOM);
        });
    }

    /**
     * A processor that drops any cell outside {@code roomOrigin + size}, and any cell {@code mask}
     * covers.
     *
     * <p>Only the resize path needs it: a template saved at one size being stamped into another has
     * to be cut off at the new box's edge. Same {@code null}-returning contract
     * {@link PortalCorridorMask} uses, so a dropped cell is left alone rather than written as air.</p>
     */
    /** The room's box, as the inclusive {@link BoundingBox} both the block clip and the decor clip use. */
    private static BoundingBox boxOf(BlockPos roomOrigin, Vec3i size) {
        return new BoundingBox(
            roomOrigin.getX(), roomOrigin.getY(), roomOrigin.getZ(),
            roomOrigin.getX() + size.getX() - 1,
            roomOrigin.getY() + size.getY() - 1,
            roomOrigin.getZ() + size.getZ() - 1);
    }

    private static StructureProcessor clipTo(BlockPos roomOrigin, Vec3i size,
                                             PortalCorridorMask mask) {
        BoundingBox box = new BoundingBox(
            roomOrigin.getX(), roomOrigin.getY(), roomOrigin.getZ(),
            roomOrigin.getX() + size.getX() - 1,
            roomOrigin.getY() + size.getY() - 1,
            roomOrigin.getZ() + size.getZ() - 1);
        return new StructureProcessor() {
            @Override
            public StructureTemplate.StructureBlockInfo processBlock(
                LevelReader level, BlockPos origin, BlockPos pivot,
                StructureTemplate.StructureBlockInfo source,
                StructureTemplate.StructureBlockInfo target,
                StructurePlaceSettings settings
            ) {
                if (!box.isInside(target.pos())) return null;
                return mask.covers(target.pos()) ? null : target;
            }

            @Override
            protected StructureProcessorType<?> getType() {
                return CLIP_TYPE;
            }
        };
    }

    /** Runtime-only, never serialised — same sentinel shape the parts filter uses. */
    private static final StructureProcessorType<StructureProcessor> CLIP_TYPE =
        () -> com.mojang.serialization.MapCodec.unit(
            clipTo(BlockPos.ZERO, Vec3i.ZERO, PortalCorridorMask.NONE));

    /**
     * Discard whatever was standing in the volume a room is about to occupy.
     *
     * <p>A room is carved out of the rock at the world floor, so anything found in it arrived by
     * spawning there — a mob in a cave the box happens to cross, an item that fell down a ravine —
     * and none of it is what the author built. Players are never discarded.</p>
     *
     * <p>Safe against the mobs a player deliberately leads in, because this only ever runs on a
     * volume that is about to be cleared to air anyway: a fresh structure, or a copy being stamped
     * into solid rock. A copy that already has somebody's villager standing in it is never
     * re-stamped — {@code PortalRoomTiler} refuses to retire a copy anybody is in, and a structure
     * with a player inside is pinned against re-stamping altogether.</p>
     *
     * <p><b>What DT itself placed is spared</b>, by the same contents tag the train's runway sweep
     * reads. Without that this would delete the room's own authored mobs on the next stamp of the
     * copy they stand in, which — since a copy is re-stamped every time the window slides back over
     * it — is most of them, most of the time. "Whatever was standing here" has to mean whatever
     * arrived on its own.</p>
     *
     * @param nextDoor what to leave although it overlaps the box: {@link #nextDoor}
     */
    private static void clearIntruders(ServerLevel level, BlockPos origin, Vec3i size, Predicate<Entity> nextDoor) {
        AABB box = new AABB(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX(), origin.getY() + size.getY(), origin.getZ() + size.getZ());
        for (Entity entity : level.getEntities((Entity) null, box,
                e -> !(e instanceof Player) && !TrainMembership.isOnTrain(e)
                    && !PortalRoomMobs.goesWithPlayer(e)
                    && !nextDoor.test(e))) {
            entity.discard();
        }
    }

    /**
     * What belongs to a copy already standing beside the one being laid, mobs and boats alike: they
     * overlap its box from across the seam, but what they stand in is the neighbour, which will
     * not be laid again to put them back.
     *
     * @param standingCopy the tiler's test for a cell of a copy that stands ({@code keepFluid})
     */
    private static Predicate<Entity> nextDoor(Predicate<BlockPos> standingCopy) {
        return entity -> TemplateDecor.carried(entity, TemplateDecor.Rule.ROOM)
            && standingCopy.test(entity.getRootVehicle().blockPosition());
    }

    /**
     * Replace any liquid in the one-block skin around a room with the rock it is cut into.
     *
     * <p>Clearing the box to air is not enough on its own: the world floor has aquifers and lava
     * down there, and a room carved beside one has its wall become the dam holding it back. The
     * moment anything opens that wall — an Endless Open face, a seam carved between copies, a player
     * with a pickaxe — it floods. Turning the fluid immediately outside the box into stone plugs it
     * at the source instead, which is bounded work and holds however the room is opened up later.</p>
     *
     * <p>A skin cell {@code keep} accepts is left alone — the tiler's way of saying a liquid there is
     * a neighbouring copy's own water, not an aquifer. See the {@code keepFluid} overload of
     * {@link #stampRoomAt}.</p>
     */
    private static void plugFluidsAround(ServerLevel level, BlockPos origin, Vec3i size,
                                         java.util.function.Predicate<BlockPos> keep) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= size.getX(); dx++) {
            for (int dy = -1; dy <= size.getY(); dy++) {
                for (int dz = -1; dz <= size.getZ(); dz++) {
                    boolean skin = dx == -1 || dx == size.getX()
                        || dy == -1 || dy == size.getY()
                        || dz == -1 || dz == size.getZ();
                    if (!skin) continue;
                    pos.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (level.getFluidState(pos).isEmpty()) continue;
                    if (keep.test(pos)) continue;
                    level.setBlock(pos, FLUID_PLUG, Block.UPDATE_ALL);
                }
            }
        }
    }

    /** Clear a room-sized box to air, leaving whatever {@code mask} covers untouched. */
    /**
     * Empty the room's box before it is stamped.
     *
     * <p>{@code relight} follows the stamp's own flag rather than being decided here: a twin in the
     * basement is under the bedrock where nothing sees the light, but an editor plot stands under
     * open sky, and a cell cleared there has to stop occluding skylight. See {@link PortalClear}.</p>
     */
    private static void clearRoomBox(ServerLevel level, BlockPos origin, Vec3i size,
                                     PortalCorridorMask mask, boolean relight) {
        BoundingBox box = new BoundingBox(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX() - 1,
            origin.getY() + size.getY() - 1,
            origin.getZ() + size.getZ() - 1);
        if (relight) {
            PortalClear.clearBoxRelit(level, box, mask);
        } else {
            PortalClear.clearBox(level, box, mask);
        }
    }

    /**
     * The built-in room: a shell of floor, ceiling and two side walls with ceiling lights, in a
     * palette nothing in the corridors shares.
     *
     * <p>Neither end plane is written — both are the corridors' own door planes, and writing over
     * them would delete the doors. The lights repeat rather than sitting at fixed fractions of the
     * length, so a room authored at any length is lit the same way as the default one.</p>
     */
    public static void stampRoomBuiltIn(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                        boolean relight) {
        stampRoomBuiltIn(level, roomOrigin, size, relight, PortalCorridorMask.NONE);
    }

    public static void stampRoomBuiltIn(ServerLevel level, BlockPos roomOrigin, Vec3i size,
                                        boolean relight, PortalCorridorMask mask) {
        int x0 = roomOrigin.getX();
        int x1 = x0 + size.getX() - 1;
        int zWall0 = roomOrigin.getZ();
        int zWall1 = zWall0 + size.getZ() - 1;
        int z0 = zWall0 + 1;
        int z1 = zWall1 - 1;
        int floorY = roomOrigin.getY();
        int ceilingY = floorY + size.getY() - 1;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int x = x0; x <= x1; x++) {
            for (int z = zWall0; z <= zWall1; z++) {
                for (int y = floorY; y <= ceilingY; y++) {
                    if (mask.covers(x, y, z)) continue;
                    boolean shell = z < z0 || z > z1 || y == floorY || y == ceilingY;
                    BlockState state = !shell ? Blocks.AIR.defaultBlockState()
                        : (y == floorY ? POCKET_FLOOR : POCKET_SHELL);
                    setRoomBlock(level, pos.set(x, y, z), state, relight);
                }
            }
        }

        for (int x = x0 + LIGHT_INSET; x <= x1 - LIGHT_INSET; x += LIGHT_SPACING) {
            for (int z = z0 + LIGHT_INSET; z <= z1 - LIGHT_INSET; z += LIGHT_SPACING) {
                if (mask.covers(x, ceilingY, z)) continue;
                setRoomBlock(level, pos.set(x, ceilingY, z), POCKET_LIGHT, relight);
            }
        }
    }

    private static void setRoomBlock(ServerLevel level, BlockPos pos, BlockState state,
                                     boolean relight) {
        if (relight) {
            level.setBlock(pos, state, Block.UPDATE_ALL);
        } else {
            SilentBlockOps.setBlockSectionLocal(level, pos, state);
        }
    }

    /**
     * Wall off everything in a corridor's door plane that the room's own shell does not cover,
     * <b>in the room's own blocks</b>.
     *
     * <p>Only cells <b>outside</b> the corridor's cross-section are written — the corridor's own
     * blocks, doorway included, are never touched. That is what keeps a twin block-identical to its
     * carriage regardless of what the room is authored as.</p>
     *
     * <p>The fill used to be {@link #POCKET_SHELL}, which is the built-in room's palette and belongs
     * to nothing else in an authored one. A corridor's mouth then read as a slab of polished
     * blackstone dropped into somebody else's library — roughly fifty blocks of it per corridor, and
     * an endless room on {@link PortalRoomExits.Kind#RANDOM} scatters a corridor every few tiles.
     * {@link PortalRoomTiler#closeFace} had exactly this problem at the tiling boundary and solved it
     * the same way: what closes a face should be what the player would have seen had the room simply
     * carried on. See {@link #sealFillFor} for the three tiers.</p>
     *
     * <p><b>Under {@link PortalRoomDoorWall#SEALED} the plane fills the room's whole cross-section
     * and is solid.</b> It is the only thing between the room and the basement rock when the next
     * copy is never stamped — the budget is spent, or the chunks are not loaded — which
     * {@link PortalCorridorMask}'s javadoc records at length.</p>
     *
     * <p><b>Under {@link PortalRoomDoorWall#REPEATED} — the default — only the wall is carried on
     * ({@code wallOnly}).</b> Where the room's own end column has a block, the plane continues it;
     * where the author drew air, the cell is left as the rock it was cut from. Nothing is invented:
     * an open-sided room used to get a plane of its own floor block here, which is the wall nobody
     * drew that Kept exists to keep out. The copy at tile {@code (±1, 0)} lands nearest-first and
     * stamps its own end column over this plane, air and all, so the rock is what a player sees for
     * the tick or two before it does.</p>
     */
    private static void sealCorridorMouth(ServerLevel level, int planeX, BlockPos corridorOrigin,
                                          CarriageDims dims, BlockPos roomOrigin, Vec3i roomSize,
                                          BlockPos baseRoomOrigin, PortalCarriageRole role,
                                          boolean wallOnly, BlockState openFill,
                                          List<BoundingBox> quiet) {
        int floorY = roomOrigin.getY();
        int ceilingY = floorY + roomSize.getY() - 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = roomOrigin.getZ(); z < roomOrigin.getZ() + roomSize.getZ(); z++) {
            for (int y = floorY; y <= ceilingY; y++) {
                // The corridor's own cross-section, read off the CORRIDOR on both axes. Y used to
                // be measured from the room's floor (`y < floorY + dims.height()`), which is only
                // the same row range while the corridor sits at it — a room with a door-height
                // offset, or an exit door placed apart from its entry door, stands its corridor
                // somewhere else in the box. The old test then bricked the top rows of the doorway
                // and left the rows beneath it unfilled, which is a hole into the rock at the mouth.
                // PortalCorridorMask.forCorridor already reads it this way.
                boolean coveredByCorridor = z >= corridorOrigin.getZ()
                    && z < corridorOrigin.getZ() + dims.width()
                    && y >= corridorOrigin.getY()
                    && y < corridorOrigin.getY() + dims.height();
                if (coveredByCorridor) continue;
                BlockState fill = sealFillFor(level, baseRoomOrigin, roomOrigin, roomSize, role,
                    y, z, floorY, wallOnly, openFill);
                if (fill == null) continue;
                pos.set(planeX, y, z);
                if (quiet != null && PortalQuietFill.quietSafe(fill)) {
                    PortalQuietFill.set(level, pos, fill, quiet);
                } else {
                    level.setBlock(pos, fill, Block.UPDATE_ALL);
                }
            }
        }
    }

    /**
     * What one cell of a seal plane is made of, in three tiers.
     *
     * <ol>
     *   <li><b>The room's own wall beside it</b> — the end column the plane stands one block outside
     *       of. Where a room has a wall, the wall carries on and the boundary stops being visible as
     *       one.</li>
     *   <li><b>The room's floor in that column</b>, when it has no wall there. {@code distantenemies}
     *       is a sculk floor, a sculk ceiling and pillars, with open sides on purpose — so it gets a
     *       plane of its own sculk rather than of a palette it has nothing to do with. This does
     *       invent a wall the author never drew, which is unavoidable: unlike
     *       {@link PortalRoomTiler#closeFace}, this plane cannot be left open.</li>
     *   <li><b>The built-in palette</b>, exactly as before, if neither is a block that can stand in a
     *       wall. Never reached by any shipped room, and here so that no path can leave air.</li>
     * </ol>
     *
     * <p>Each candidate is gated by {@link PortalRoomTiler#usableAsFill} — the same test the face
     * fill uses, and for the same reasons: air closes nothing, a copied block entity plants empty
     * chests along the boundary, and a copied stair or torch keeps the facing it had and leaves a
     * hole besides.</p>
     */
    // Package-private rather than private so the tier rule can be exercised from a test.
    /**
     * As documented above, or — with {@code wallOnly} — tier 1 alone: the wall carried on where the
     * room has one, and {@code null} where it does not, which the caller leaves untouched.
     *
     * <p>A non-null {@code openFill} replaces tiers 2 and 3: where the wall has nothing usable, the
     * cell is that block. A chunk dimension passes its lock skin here — see
     * {@code stampCorridorHalf}.</p>
     */
    static BlockState sealFillFor(ServerLevel level, BlockPos baseRoomOrigin,
                                          BlockPos roomOrigin, Vec3i roomSize,
                                          PortalCarriageRole role, int y, int z, int floorY,
                                          boolean wallOnly, BlockState openFill) {
        BlockPos wall = sealFillSource(baseRoomOrigin, roomOrigin, roomSize, role, y, z);
        BlockState wallState = level.getBlockState(wall);
        if (PortalRoomTiler.usableAsFill(level, wall, wallState)) return wallState;
        if (wallOnly) return null;
        if (openFill != null) return openFill;

        BlockPos floor = wall.atY(baseRoomOrigin.getY());
        BlockState floorState = level.getBlockState(floor);
        if (PortalRoomTiler.usableAsFill(level, floor, floorState)) return floorState;

        return y == floorY ? POCKET_FLOOR : POCKET_SHELL;
    }

    /**
     * Which cell of the <b>base</b> room a seal cell copies — the whole of the rule, as integer
     * geometry, so it is testable without a live level.
     *
     * <p><b>Which column.</b> A seal plane sits one block outside the room box: an
     * {@link PortalCarriageRole#ENTRY} mouth at {@code roomOrigin.x - 1}, an
     * {@link PortalCarriageRole#EXIT} mouth at {@code roomOrigin.x + roomSize.x}. So the wall it
     * should carry on is the room's own end column on that side — local X {@code 0} for an entry,
     * {@code roomSize.x - 1} for an exit. Same {@code y} and {@code z}, so a room whose walls change
     * with height or across its width is copied faithfully rather than averaged.</p>
     *
     * <p><b>Why the base room and not this one.</b> {@code roomOrigin} may belong to a
     * {@link PortalStructure#shadowAt shadow} — a copy's anchor tile, or the tile a pair stood its
     * exit beside — and a shadow's room is not always standing when its corridor is laid.
     * {@code stampPairStructure} stamps the base room and <i>then</i> the corridors, so a pair whose
     * exit has moved seals against a tile the tiling has not reached yet; reading beside it would
     * copy raw basement rock. Every tile is the same room, which is the argument
     * {@link PortalRoomTiler#closeFace} already makes, so the base room answers for all of them and
     * is the one copy guaranteed to be there. The shadow differs from it by a pure X/Z translation,
     * which is all this subtracts.</p>
     */
    static BlockPos sealFillSource(BlockPos baseRoomOrigin, BlockPos roomOrigin, Vec3i roomSize,
                                   PortalCarriageRole role, int y, int z) {
        int localX = role == PortalCarriageRole.ENTRY ? 0 : roomSize.getX() - 1;
        return new BlockPos(
            baseRoomOrigin.getX() + localX,
            y - (roomOrigin.getY() - baseRoomOrigin.getY()),
            z - (roomOrigin.getZ() - baseRoomOrigin.getZ()));
    }

    /**
     * Say once that a room was stamped into a box that is not its own size.
     *
     * <p>Legitimate on the editor's own plot, where the box follows the size steppers and the
     * template only catches up on save. Everywhere else it means the caller sized the box from
     * something other than the template it then stamped — and the room a player walks into loses its
     * far edges to the clip, or gains a built-in one where it was grown. Under endless repetition
     * every tile inherits that, since the tiler stamps all of them from one size.</p>
     */
    private static void warnSizeMismatch(String roomName, Vec3i box, Vec3i template) {
        String key = roomName + "|" + box + "|" + template;
        if (!REPORTED_SIZE_MISMATCHES.add(key)) return;
        LOGGER.warn("[DungeonTrain] Room '{}' stamped into a {}x{}x{} box but its template is "
                + "{}x{}x{} — the authored room is clipped or shelled to fit. Expected while the "
                + "editor's size steppers are ahead of the last save; a bug anywhere else.",
            roomName, box.getX(), box.getY(), box.getZ(),
            template.getX(), template.getY(), template.getZ());
    }
}
