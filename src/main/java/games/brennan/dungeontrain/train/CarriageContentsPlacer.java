package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.provenance.BakedGear;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.provenance.ProvenanceScope;
import games.brennan.dungeontrain.editor.GrowthPass;
import games.brennan.dungeontrain.editor.ConnectPass;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.MultiBlockVariants;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.debug.DebugFlags;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.difficulty.BabyZombies;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.SavedGearScaling;
import games.brennan.dungeontrain.difficulty.SpearUsers;
import games.brennan.dungeontrain.editor.CarriageContentsGroupStore;
import games.brennan.dungeontrain.editor.CarriageContentsStore;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCorridorKind;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.portal.PortalCorridorSize;
import games.brennan.dungeontrain.editor.CarriageContentsVariantBlocks;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.EntityVariantApplicator;
import games.brennan.dungeontrain.editor.LootPrefabStore;
import games.brennan.dungeontrain.editor.VariantConditions;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.editor.WaterMobCell;
import games.brennan.dungeontrain.narrative.block.NarrativeLecternBlock;
import games.brennan.dungeontrain.template.FlipOptions;
import games.brennan.dungeontrain.compat.PaintingTransformProcessor;
import games.brennan.dungeontrain.compat.vista.TvSpawnPower;
import games.brennan.dungeontrain.compat.vista.TvTemplateJoin;
import games.brennan.dungeontrain.train.ContentsFlip.Flip;
import games.brennan.dungeontrain.train.CarriageContents.ContentsType;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Interior-contents blueprint — stamps the {@link CarriageContents} template
 * into the interior volume of a carriage at a given origin. Parallel to
 * {@link CarriagePlacer} but scoped to the {@code (length-2) × (height-2) × (width-2)}
 * interior region; the shell floor/walls/ceiling are placed separately by
 * {@link CarriagePlacer#placeAt} and are not affected.
 *
 * <p>{@link #placeAt(ServerLevel, BlockPos, CarriageContents, CarriageDims)}
 * first tries an NBT-backed template from {@link CarriageContentsStore}; if
 * none is saved (or the file's footprint doesn't match the world's current
 * interior dims), the {@code default} built-in falls back to a hardcoded
 * generator that places a single stone pressure plate at the interior floor
 * centre, and custom contents place nothing.
 */
public final class CarriageContentsPlacer {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Diagnostic tag prefix. Combined with a carriage pIdx as
     * {@code DT_CONTENTS_TAG_PREFIX + pIdx}, e.g.
     * {@code "dungeontrain_contents_pidx_42"}. Read by
     * {@code ContentsEntityDiagnostics} to filter lifecycle events.
     */
    public static final String DT_CONTENTS_TAG_PREFIX = "dungeontrain_contents_pidx_";

    /**
     * Returns the tag string used to mark contents-entities for the given pIdx.
     */
    public static String contentsTagFor(int carriagePIdx) {
        return DT_CONTENTS_TAG_PREFIX + carriagePIdx;
    }

    /**
     * Mark {@code entity} as contents of carriage {@code carriagePIdx}, dropping any carriage tag it
     * already carries. A mob saved in the editor keeps the tag of the plot it stood in; with two tags
     * {@link TrainMembership#carriageIndexOf} may read the old one, which made traders deep in the
     * train spawn at the level of its start.
     */
    static void setContentsTag(Entity entity, int carriagePIdx) {
        for (String old : List.copyOf(entity.getTags())) {
            if (old.startsWith(DT_CONTENTS_TAG_PREFIX)) entity.removeTag(old);
        }
        entity.addTag(contentsTagFor(carriagePIdx));
    }

    /**
     * The saved-NBT side of {@link #setContentsTag}: removes every carriage tag from
     * {@code entityNbt} and its riders, leaving all other tags alone.
     */
    static void stripBakedContentsTags(CompoundTag entityNbt) {
        if (entityNbt.contains("Tags", Tag.TAG_LIST)) {
            ListTag tags = entityNbt.getList("Tags", Tag.TAG_STRING);
            tags.removeIf(t -> t.getAsString().startsWith(DT_CONTENTS_TAG_PREFIX));
            if (tags.isEmpty()) entityNbt.remove("Tags");
        }
        for (Tag rider : entityNbt.getList("Passengers", Tag.TAG_COMPOUND)) {
            stripBakedContentsTags((CompoundTag) rider);
        }
    }

    /**
     * NBT keys stamped on every spawned contents entity so the diagnostic
     * sampler can compare current position against original spawn pos.
     * All four are absolute world coords in shipyard space.
     */
    public static final String NBT_SPAWN_SHIPYARD_X = "DungeonTrainSpawnShipyardX";
    public static final String NBT_SPAWN_SHIPYARD_Y = "DungeonTrainSpawnShipyardY";
    public static final String NBT_SPAWN_SHIPYARD_Z = "DungeonTrainSpawnShipyardZ";
    public static final String NBT_SPAWN_GAME_TICK = "DungeonTrainSpawnGameTick";
    /** Carriage pIdx the entity was spawned for. Redundant with the tag but cheap. */
    public static final String NBT_SPAWN_CARRIAGE_PIDX = "DungeonTrainSpawnPIdx";

    /** On an extra hostile ({@link ExtraHostileSpawner}): the level its gear and buffs roll at, in place of the run's. */
    public static final String NBT_SPAWN_LEVEL = "DungeonTrainSpawnLevel";

    private CarriageContentsPlacer() {}

    /**
     * Interior size (x=length-2, y=height-2, z=width-2) as a {@link Vec3i}.
     * Returns a size where any component may be &lt;= 0 when the shell dims are
     * at their minimums; callers should treat a zero-or-negative dimension as
     * "no interior volume" and skip placement.
     */
    /**
     * The box {@code contents} is authored against — which is <b>not</b> always the world's carriage
     * dims.
     *
     * <p>It is the box of the contents' {@link #sizeOf size}: {@link ContentsSize#ROOM} is a carriage,
     * {@link ContentsSize#HALF} the long portal corridor (13×7×7 at the default, an 11×5×5 interior —
     * where the {@code portal} contents live), {@link ContentsSize#FULL} a whole group as one carriage.
     * ({@code portal_short}'s corridor is exactly a carriage, so its contents are ROOM.) The
     * contents-side counterpart of
     * {@link CarriagePlacer#variantDims}, and load-bearing for the same reason: the template's size
     * gate, the editor plot, and the sidecar's bounds all have to agree on one box or the template is
     * rejected, the plot is the wrong size, and entries past the carriage's length are dropped.</p>
     *
     * <p><b>Feed this the world's carriage dims, never its own output.</b> Every method here that
     * takes a {@code (contents, dims)} pair resolves the box itself, so callers pass the world's dims
     * and let it decide — handing one an already-resolved corridor box would grow it a second time.
     * The box-only methods ({@link #captureTemplate}, {@link #eraseAt}, {@link #discardEntitiesAt})
     * are the other half of that convention: they have no {@code contents} to resolve from, so their
     * callers pass the resolved box.</p>
     */
    public static CarriageDims contentsDims(CarriageContents contents, CarriageDims dims) {
        return sizeOf(contents).boxOrRoom(dims, games.brennan.dungeontrain.config.DungeonTrainConfig.getGroupSize());
    }

    /**
     * The {@link ContentsSize} {@code contents} is authored at — its own declared size, or, for a
     * sub-variant, its group root's. A sub-variant is another filling for its parent's slot,
     * so it is always its parent's box; one declared differently would be captured at a size its
     * slot can never take.
     *
     * <p>Walks the parent chain with the same bound as {@link #portalCorridorKindOf}, for the same
     * reason: the chain is read off sidecars on disk and an authored cycle must not hang a
     * placement.</p>
     */
    public static ContentsSize sizeOf(CarriageContents contents) {
        return sizeOf(contents.id());
    }

    public static ContentsSize sizeOf(String id) {
        String current = id;
        for (int depth = 0; depth <= MAX_GROUP_DEPTH; depth++) {
            Optional<String> parent = CarriageContentsGroupStore.findParentOf(current);
            if (parent.isEmpty()) {
                ContentsSize scratch = games.brennan.dungeontrain.editor.workbench.WorkbenchTestScratch.contentsSizeOf(current);
                if (scratch != null) return scratch;
                return games.brennan.dungeontrain.editor.TemplateSizeStore.CONTENTS.sizeOf(current);
            }
            current = parent.get();
        }
        LOGGER.warn("[DungeonTrain] Contents group chain from '{}' exceeded {} levels — "
            + "sizing as room. Check for a cycle in the group sidecars.", id, MAX_GROUP_DEPTH);
        return ContentsSize.ROOM;
    }


    /**
     * Which corridor kind's contents this id belongs to, or {@code null} if it is not a corridor's
     * at all.
     *
     * <p>No longer what sizes the box — that is {@link #sizeOf}, which reads the declared size
     * ({@code portal} is Half). This answers only "which corridor is this the furnishing of", so the
     * editor can shell a plot with the right one.</p>
     *
     * <p><b>Public because the editor's shell choice reads it</b>
     * ({@code CarriageContentsEditor.shellFor}): a plot showing {@code portal_short}'s contents has
     * to be shelled with the <i>short</i> corridor, or the author is furnishing a 9-block interior
     * inside a 13-block box.</p>
     */
    public static PortalCorridorKind portalCorridorKindOf(CarriageContents contents) {
        return portalCorridorKindOf(contents.id());
    }

    private static PortalCorridorKind portalCorridorKindOf(String id) {
        String current = id;
        for (int depth = 0; depth <= MAX_GROUP_DEPTH; depth++) {
            for (PortalCorridorKind kind : PortalCorridorKind.values()) {
                if (current.equals(PortalCarriageBuilder.portalContents(kind).id())) return kind;
            }
            Optional<String> parent = CarriageContentsGroupStore.findParentOf(current);
            if (parent.isEmpty()) return null;
            current = parent.get();
        }
        LOGGER.warn("[DungeonTrain] Contents group chain from '{}' exceeded {} levels — "
            + "treating as un-nested. Check for a cycle in the group sidecars.", id, MAX_GROUP_DEPTH);
        return null;
    }

    /** How far {@link #sizeOf} and {@link #portalCorridorKindOf} walk a group chain before calling it a cycle. */
    private static final int MAX_GROUP_DEPTH = 16;

    /** {@link #interiorSize} of the box {@code contents} is authored against. */
    public static Vec3i interiorSizeFor(CarriageContents contents, CarriageDims dims) {
        return interiorSize(contentsDims(contents, dims));
    }

    public static Vec3i interiorSize(CarriageDims dims) {
        return new Vec3i(
            Math.max(0, dims.length() - 2),
            Math.max(0, dims.height() - 2),
            Math.max(0, dims.width() - 2)
        );
    }

    /**
     * Interior origin = {@code carriageOrigin.offset(1, 1, 1)}. This is the
     * minimum corner of the inside volume — one block in from each perimeter
     * wall and one block above the floor.
     */
    public static BlockPos interiorOrigin(BlockPos carriageOrigin) {
        return carriageOrigin.offset(1, 1, 1);
    }

    /**
     * How far outside its interior a contents template's variant conditions may look: the one-block
     * ring that is the carriage's own floor, walls and ceiling. The shell is stamped first, so an edge
     * cell's touching condition reads the carriage it sits in rather than air.
     */
    static final int CARRIAGE_RING = 1;

    /**
     * Stamp the interior contents for {@code contents} at the given carriage
     * {@code carriageOrigin} (shell's min corner). Only places blocks inside
     * the interior volume — the shell's floor/walls/ceiling placed by
     * {@link CarriagePlacer#placeAt} are untouched.
     *
     * <p>This 4-arg overload is used by editor preview / template flows and
     * runs the contents pass synchronously: blocks AND entities together. The
     * carriagePIdx is unknown in these contexts (no train), so the entities
     * are spawned with the sentinel pIdx {@link #EDITOR_SENTINEL_PIDX}.</p>
     */
    public static void placeAt(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents, CarriageDims dims) {
        // Editor preview / template flows have no real seed — pass 0 so the
        // entity-variant lookup behaves deterministically for previews too
        // (sidecar.resolve handles any seed value the same way).
        CarriageStampGuard.run(() -> placeAtInternal(level, carriageOrigin, contents, dims, /*seed*/ 0L, EDITOR_SENTINEL_PIDX, /*placeBlocks*/ true, /*spawnEntities*/ true, PortalCorridorMask.NONE));
    }

    /**
     * Spawn-time variant-aware overload — stamps the base contents, then
     * overlays the per-position variants picked deterministically from
     * {@code (seed, carriageIndex, localPos)}. Editor calls go through the
     * 4-arg {@link #placeAt(ServerLevel, BlockPos, CarriageContents, CarriageDims)}
     * overload above so the author always sees the deterministic base, never
     * the random-pick view.
     *
     * <p>This 6-arg overload runs blocks AND entities together — kept for any
     * caller that needs the legacy combined pass. The train-spawn path uses
     * the split {@link #placeBlocksOnly} / {@link #placeEntitiesOnly} pair
     * instead, so the entity portion can be deferred until the carriage's
     * collision tracker confirms it's settled in place.</p>
     */
    public static void placeAt(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                               CarriageDims dims, long seed, int carriageIndex) {
        placeAt(level, carriageOrigin, contents, dims, seed, carriageIndex, PortalCorridorMask.NONE);
    }

    /**
     * {@link #placeAt(ServerLevel, BlockPos, CarriageContents, CarriageDims, long, int)} writing no
     * block into a cell {@code keep} covers — the carriage's own blocks when its template has
     * "carriage blocks win" on (see {@link ShellWinsMask}).
     */
    public static void placeAt(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                               CarriageDims dims, long seed, int carriageIndex, PortalCorridorMask keep) {
        PortalCorridorMask mask = keep == null ? PortalCorridorMask.NONE : keep;
        CarriageStampGuard.run(() -> {
            Flip flip = carriageFlip(contents, seed, carriageIndex);
            placeAtInternal(level, carriageOrigin, contents, dims, seed, carriageIndex, /*placeBlocks*/ true, /*spawnEntities*/ true, mask);
            applyVariantBlocks(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                contents, seed, carriageIndex, mask, flip, CARRIAGE_RING);
            applyContentPools(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                contents, seed, carriageIndex, mask, flip);
            applyHeadSkins(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                seed, carriageIndex, mask, flip);
            games.brennan.dungeontrain.compat.photo.RandomFramePhotos.resolveIn(level, interiorOrigin(carriageOrigin),
                interiorSizeFor(contents, dims), seed, carriageIndex, mask, flip);
            joinTvs(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims), seed, carriageIndex);
            gateCreakingHearts(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims), carriageIndex);
        });
    }

    /**
     * Joins the stamped Vista TVs into whole screens — see {@link TvTemplateJoin}. Last, so it sees the
     * template, variant and pool cells together. Not in the editor: an author's plot keeps exactly the
     * screens they built, and the editor never flips, so they are already right there. Then some of the
     * joined screens come on ({@link TvSpawnPower}), also not in the editor.
     */
    private static void joinTvs(ServerLevel level, BlockPos origin, Vec3i size, long seed, int carriageIndex) {
        if (carriageIndex == EDITOR_SENTINEL_PIDX) return;
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        TvTemplateJoin.rejoin(level, origin, size);
        TvSpawnPower.apply(level, origin, size, seed, carriageIndex);
    }

    /**
     * Decides each stamped creaking heart's Level / Stage / Band gate — see
     * {@link games.brennan.dungeontrain.compat.CreakingHeartStampGate}. Not in the editor: a plot's
     * heart keeps its settings untouched so the author sees them, and a template saved from it never
     * carries a verdict.
     */
    private static void gateCreakingHearts(ServerLevel level, BlockPos origin, Vec3i size, int carriageIndex) {
        if (carriageIndex == EDITOR_SENTINEL_PIDX) return;
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        games.brennan.dungeontrain.compat.CreakingHeartStampGate.apply(level, origin, size, carriageIndex);
    }

    /**
     * The flip this carriage's contents stamp came out with — a fresh roll of whichever axes the
     * template's {@link FlipOptions} enable (Z — left ↔ right — unless an author says otherwise).
     *
     * <p>{@link ContentsFlip#roll} is pure, so every pass of one placement calls this and gets the
     * same answer without threading state between the blocks pass and the entity pass that follows
     * it ticks later.</p>
     *
     * <p>The editor never flips: an author looking at a plot must see what they authored, and the
     * sentinel pIdx is exactly the "this is not a train carriage" signal the rest of this class
     * already uses.</p>
     *
     * <p>Package-visible because {@code CarriagePlacer} records the same answer into
     * {@link PlacedCarriageFacts} for the F3+4 panel. It calls THIS method rather than rolling its
     * own so the panel can never disagree with the stamp.</p>
     */
    static Flip carriageFlip(CarriageContents contents, long seed, int carriageIndex) {
        if (carriageIndex == EDITOR_SENTINEL_PIDX) return Flip.NONE;
        // A memorial faces whoever it was put up for.
        if (games.brennan.dungeontrain.train.memorial.MemorialRooms.CONTENTS_ID.equals(contents.id())) {
            return games.brennan.dungeontrain.train.memorial.MemorialRooms.flipAt(carriageIndex);
        }
        return ContentsFlip.roll(contents.id(),
            CarriageContentsWeights.current().flipFor(contents.id()), seed, carriageIndex);
    }

    /**
     * The flip for a portal-room furnishing. A room tiles the same template many times inside one
     * space, so flipping there is a louder change than a per-carriage roll — it is opted into per
     * template via {@link FlipOptions#rooms()}, and off by default.
     */
    private static Flip roomFlip(CarriageContents contents, long seed, int carriageIndex) {
        FlipOptions opts = CarriageContentsWeights.current().flipFor(contents.id());
        if (!opts.rooms()) return Flip.NONE;
        return ContentsFlip.roll(contents.id(), opts, seed, carriageIndex);
    }

    /**
     * Sentinel passed as {@code carriagePIdx} when the spawn context is the
     * editor / template preview rather than a real train carriage. Entities
     * tagged with this pIdx are still tagged so the diagnostics subscriber
     * can see them, but the value signals "not a train entity, ignore
     * placement-tracker correlation logic."
     *
     * <p><b>It must never be an index a real carriage can have.</b> It used to be {@code -1}, which
     * is the carriage directly behind spawn on every starting train, so that one real carriage was
     * handled as an editor plot: its contents and parts rolled with no Diff-Level gate (an
     * {@code evoker2} room, gated to Level 30, at Level 0), its eggs skipped the difficulty filter
     * and its baked hostiles skipped the onboarding stages. {@link Integer#MIN_VALUE} is far outside
     * {@link games.brennan.dungeontrain.difficulty.DifficultyProgression}'s plausible range, so it can
     * only be compared against, never used as a position: callers that want "tier 0, nowhere in
     * particular" pass {@code 0}.</p>
     */
    public static final int EDITOR_SENTINEL_PIDX = Integer.MIN_VALUE;

    /** How many carriage groups ahead {@link #applyHeadSkins} warms the death-skin pool for. */
    private static final int PREFETCH_GROUPS_AHEAD = 1;

    /**
     * Train-spawn helper — stamp the contents BLOCKS at {@code carriageOrigin}
     * but skip the entity-spawn pass. Pair with {@link #placeEntitiesOnly}
     * fired after the placement-collision tracker confirms the carriage has
     * stopped shifting.
     *
     * <p>Why split: when a runtime-spawned carriage overlaps an existing
     * sibling, the appender's {@code runPlacementCollisionTracker} nudges its
     * {@code spawnWorldPos} every tick for up to {@code CLEAN_TICKS_FOR_SUCCESS}
     * ticks until placement is clean. The blocks live in shipyard chunks and
     * track that shift transparently; entities, by contrast, are added to the
     * level via {@code level.addFreshEntity()} and their attachment to the
     * ship is mediated by VS's shipyard-entity mixin — that mixin's timing
     * relative to the placement-tracker shifts is the suspected root cause of
     * the "entities stop showing up after a while" bug. Spawning entities
     * after the shifts complete eliminates that timing race entirely.</p>
     */
    public static void placeBlocksOnly(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                                        CarriageDims dims, long seed, int carriageIndex) {
        placeBlocksOnly(level, carriageOrigin, contents, dims, seed, carriageIndex, PortalCorridorMask.NONE);
    }

    /** {@link #placeBlocksOnly} writing no block into a cell {@code keep} covers — see {@link ShellWinsMask}. */
    public static void placeBlocksOnly(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                                        CarriageDims dims, long seed, int carriageIndex, PortalCorridorMask keep) {
        PortalCorridorMask mask = keep == null ? PortalCorridorMask.NONE : keep;
        CarriageStampGuard.run(() -> {
            Flip flip = carriageFlip(contents, seed, carriageIndex);
            placeAtInternal(level, carriageOrigin, contents, dims, seed, carriageIndex, /*placeBlocks*/ true, /*spawnEntities*/ false, mask);
            applyVariantBlocks(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                contents, seed, carriageIndex, mask, flip, CARRIAGE_RING);
            applyContentPools(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                contents, seed, carriageIndex, mask, flip);
            applyHeadSkins(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims),
                seed, carriageIndex, mask, flip);
            games.brennan.dungeontrain.compat.photo.RandomFramePhotos.resolveIn(level, interiorOrigin(carriageOrigin),
                interiorSizeFor(contents, dims), seed, carriageIndex, mask, flip);
            joinTvs(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims), seed, carriageIndex);
            gateCreakingHearts(level, interiorOrigin(carriageOrigin), interiorSizeFor(contents, dims), carriageIndex);
        });
    }

    /**
     * Stamp a contents template's <b>blocks</b> at an explicit anchor and box, masked.
     *
     * <p>The entry point for a furnished portal room. Everything else here derives its interior from
     * a carriage — {@code carriageOrigin.offset(1,1,1)}, sized {@code dims - 2} — and a room is
     * neither: it is a larger box, and the furnishing sits at an offset inside it that
     * {@code PortalRoomContents.anchorsIn} decides. So the anchor and the box are passed rather than
     * re-derived, which is also why {@code box} here is the <b>template's</b> size and not the
     * room's: the variant sidecar and the content pools are authored against the template, so they
     * must be walked over the template's own extent wherever it happens to have landed.</p>
     *
     * <p><b>Blocks only, and no entity pass at all</b> — not even a deferred one. A room copy is
     * stamped, retired and re-stamped as the tiling window slides, so a per-copy entity spawn would
     * be a spawner with an outlet per tile. That is the same reason {@code PortalRoomMobs} exists for
     * the room's own mob entries: it pairs every spawn with a reap, and a contents template's entity
     * list has no such pairing. Corridors take the same line
     * ({@code PortalCarriageBuilder.stampCorridorContents}).</p>
     *
     * <p>{@code mask} is the volume the room's stamp must leave alone — the twin corridors standing
     * inside the tiling, and an {@code ENDLESS_OPEN} tile's whole interior.</p>
     */
    public static void placeBlocksAt(ServerLevel level, BlockPos anchor, CarriageContents contents,
                                     Vec3i box, long seed, int carriageIndex,
                                     PortalCorridorMask mask) {
        if (box.getX() <= 0 || box.getY() <= 0 || box.getZ() <= 0) return;
        PortalCorridorMask safeMask = mask == null ? PortalCorridorMask.NONE : mask;

        Optional<StructureTemplate> stored = CarriageContentsStore.getFitting(level, contents, box);
        if (stored.isEmpty()) return;

        Flip flip = roomFlip(contents, seed, carriageIndex);
        CarriageStampGuard.run(() -> {
            stampTemplateBlocks(level, anchor, stored.get(), safeMask, flip);
            clearBakedNarrativeLecternBooks(level, anchor, box);
            applyVariantBlocks(level, anchor, box, contents, seed, carriageIndex, safeMask, flip, /*ring*/ 0);
            applyContentPools(level, anchor, box, contents, seed, carriageIndex, safeMask, flip);
            games.brennan.dungeontrain.compat.photo.RandomFramePhotos.resolveIn(level, anchor, box, seed, carriageIndex,
                safeMask, flip);
            joinTvs(level, anchor, box, seed, carriageIndex);
            gateCreakingHearts(level, anchor, box, carriageIndex);
        });
        LOGGER.info("[DungeonTrain] Placed contents {} at {} source=stored box={}x{}x{} target=portal_room",
            contents.id(), anchor, box.getX(), box.getY(), box.getZ());
    }

    /**
     * Train-spawn helper — spawn ONLY the entities from the contents template
     * at {@code carriageOrigin}, without re-stamping blocks. Looks up the same
     * {@code (contents, dims)} template that {@link #placeBlocksOnly} used so
     * entity positions match the blocks the player can see. Tags every
     * spawned entity with {@link #contentsTagFor}{@code (carriagePIdx)} +
     * persistence flag + NBT spawn-coords for diagnostics.
     *
     * <p>Called by the placement-collision tracker once the carriage has
     * accumulated {@code CLEAN_TICKS_FOR_SUCCESS} consecutive collision-free
     * ticks (i.e. all shifts are done). Each pending spawn fires exactly
     * once — the appender clears the pending record before this call so a
     * double-shift can't double-spawn.</p>
     */
    public static void placeEntitiesOnly(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                                          CarriageDims dims, long seed, int carriagePIdx) {
        placeAtInternal(level, carriageOrigin, contents, dims, seed, carriagePIdx, /*placeBlocks*/ false, /*spawnEntities*/ true, PortalCorridorMask.NONE);
    }

    /**
     * Shared internal that resolves the template once and runs whichever of
     * {blocks, entities} the caller asked for. Centralising the template
     * lookup ensures {@link #placeBlocksOnly} and {@link #placeEntitiesOnly}
     * always agree on which template was used — they share the same
     * deterministic {@link CarriageContentsStore#get} result so entity local
     * coords match the placed blocks.
     */
    private static void placeAtInternal(ServerLevel level, BlockPos carriageOrigin, CarriageContents contents,
                                         CarriageDims dims, long seed, int carriagePIdx,
                                         boolean placeBlocks, boolean spawnEntities, PortalCorridorMask mask) {
        Vec3i size = interiorSizeFor(contents, dims);
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) {
            // Carriage at its minimum dims has zero or negative interior
            // along at least one axis — no room for contents.
            return;
        }
        BlockPos origin = interiorOrigin(carriageOrigin);

        Flip flip = carriageFlip(contents, seed, carriagePIdx);

        Optional<StructureTemplate> stored = CarriageContentsStore.get(level, contents, size);
        if (stored.isPresent()) {
            StructureTemplate template = stored.get();
            if (placeBlocks) {
                stampTemplateBlocks(level, origin, template, mask, flip);
                // Narrative lecterns must spawn EMPTY so they resolve their book
                // lazily on first right-click (via BookFactory.buildOrRandomForLectern)
                // instead of showing a book baked into the template. Some carriage
                // templates (campire/fireside) were mis-authored with a resolved pip
                // book in the lectern's block-entity; strip any such book so every
                // narrative lectern starts virgin and the per-world picker runs.
                clearBakedNarrativeLecternBooks(level, origin, size);
                BakedGear.markStorage(level, origin, size, ProvenanceScope.current());
            }
            if (spawnEntities) {
                spawnEntitiesFromTemplate(level, origin, template, carriagePIdx, contents, size, seed, flip);
                // Cell-link entity spawn — mirrors the block-side
                // applyContentPools pass. Lets a player who placed a prefab
                // armor stand in the editor without saving the template still
                // get the stand at runtime: the link in ContainerContentsStore
                // drives the entity spawn directly.
                spawnLinkedEntities(level, origin, contents, carriagePIdx, seed, size, flip);
                // Mob-variant entity spawn — re-rolls the variant sidecar
                // and spawns mobs at cells whose pick has entityId != null.
                // Block pass already AIRed those cells via the existing
                // empty-placeholder branch.
                // Pass carriageOrigin (NOT the interior `origin`): this method
                // applies interiorOrigin() itself, mirroring applyVariantBlocks
                // (line 156). Passing the already-interior origin would
                // double-offset every spawn by +1,+1,+1, landing entities a
                // block off their authored cell (into the shell for edge cells).
                spawnVariantMobsForContents(level, carriageOrigin, contents, dims, seed, carriagePIdx, flip);
            }
            if (placeBlocks) {
                LOGGER.info("[DungeonTrain] Placed contents {} at {} source=stored pIdx={} mode={}{}",
                    contents.id(), origin, carriagePIdx,
                    placeBlocks ? "blocks" : "",
                    spawnEntities ? "+entities" : "");
            }
            return;
        }
        if (contents instanceof CarriageContents.Builtin b && b.type() == ContentsType.DEFAULT) {
            if (placeBlocks) {
                legacyPlaceDefault(level, origin, size);
                LOGGER.info("[DungeonTrain] Placed contents {} at {} source=legacy pIdx={}",
                    contents.id(), origin, carriagePIdx);
            }
            // No entities in the legacy fallback — placeEntitiesOnly is a no-op
            // for a contents-pick that resolves to the hardcoded default.
            return;
        }
        if (placeBlocks) {
            LOGGER.warn("[DungeonTrain] No contents placed — contents={} origin={} reason=no-nbt-no-fallback. Check {} exists and matches interior size {}x{}x{}.",
                contents.id(), origin, CarriageContentsStore.fileFor(contents),
                size.getX(), size.getY(), size.getZ());
        }
    }

    /**
     * Force every {@code dungeontrain:narrative_lectern} in the just-placed
     * interior to spawn with an EMPTY block-entity, so it resolves its book
     * lazily on first right-click instead of showing a book baked into the
     * template. Defends against carriage templates saved in the editor with a
     * resolved lectern book (the "always pip" bug — campire/fireside shipped
     * with a pip book baked into the lectern BE).
     */
    private static void clearBakedNarrativeLecternBooks(ServerLevel level, BlockPos origin, Vec3i size) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < size.getX(); dx++) {
            for (int dy = 0; dy < size.getY(); dy++) {
                for (int dz = 0; dz < size.getZ(); dz++) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!(level.getBlockState(cursor).getBlock() instanceof NarrativeLecternBlock)) {
                        continue;
                    }
                    if (level.getBlockEntity(cursor) instanceof LecternBlockEntity lectern
                            && !lectern.getBook().isEmpty()) {
                        lectern.setBook(ItemStack.EMPTY);
                        lectern.setChanged();
                    }
                }
            }
        }
    }

    /**
     * Strip baked <em>dynamic</em> state off a {@code minecraft:villager} entity NBT
     * before it is created, so each template spawn starts clean and the existing
     * train systems re-derive that state per spawn:
     * <ul>
     *   <li>{@code CustomName} — removed so AIN's {@code NameComposer.applyMobName}
     *       (idempotent: no-ops when a name is already present) assigns a fresh name.</li>
     *   <li>{@code Offers} and {@code Xp} — removed so
     *       {@link games.brennan.dungeontrain.event.VillagerTrainSpawnEvents} rerolls
     *       trades and its persistence logic re-applies cleanly.</li>
     *   <li>The {@link games.brennan.dungeontrain.event.VillagerTrainSpawnEvents#REROLLED_TAG}
     *       marker — removed from {@code Tags} so the reroll handler actually fires
     *       (a captured template freezes this tag in, which would suppress the reroll), and
     *       the {@code NewJobMendingBlock#BLOCKED_TAG} marker, so a captured villager that took its
     *       job in play doesn't spawn unable to sell Mending.</li>
     *   <li>The Pigman Villagers roll ({@code PigmanVillager} / {@code PigmanRolled}) — cleared
     *       via {@link games.brennan.dungeontrain.compat.PigmanVillagersBridge#freshRoll} so each
     *       spawn rolls its own pigman chance instead of copying the captured villager's.</li>
     * </ul>
     *
     * <p>{@code VillagerData} (profession + type) is deliberately kept: it is the
     * authored carriage intent (an armorer carriage stays an armorer); the reroll
     * handler overwrites the level. No-op for any non-villager entity.</p>
     *
     * <p>Defends against carriage templates saved in the editor with a live villager
     * (the in-game editor captures entity NBT verbatim, baking in name/trades). The
     * block-side analogue is {@link #clearBakedNarrativeLecternBooks}.</p>
     */
    static void stripBakedVillagerState(CompoundTag entityNbt) {
        if (!"minecraft:villager".equals(entityNbt.getString("id"))) return;
        entityNbt.remove("CustomName");
        entityNbt.remove("Offers");
        entityNbt.remove("Xp");
        games.brennan.dungeontrain.compat.PigmanVillagersBridge.freshRoll(entityNbt);
        if (entityNbt.contains("Tags", Tag.TAG_LIST)) {
            ListTag tags = entityNbt.getList("Tags", Tag.TAG_STRING);
            tags.removeIf(t -> games.brennan.dungeontrain.event.VillagerTrainSpawnEvents.REROLLED_TAG
                .equals(t.getAsString())
                || games.brennan.dungeontrain.difficulty.NewJobMendingBlock.BLOCKED_TAG
                .equals(t.getAsString()));
            if (tags.isEmpty()) {
                entityNbt.remove("Tags");
            } else {
                entityNbt.put("Tags", tags);
            }
        }
    }

    /**
     * Overlay any {@link CarriageContentsVariantBlocks} entries for
     * {@code contents} onto the stamped interior. Each picked
     * {@link VariantState} is silent-placed at {@code interiorOrigin + localPos}
     * with the optional block-entity NBT applied. The empty-placeholder
     * sentinel resolves to AIR so authors can randomise "block or empty"
     * positions inside an interior.
     *
     * <p>Takes the interior {@code origin} and {@code size} outright rather than re-deriving them
     * from a carriage, because the portal-room path anchors the same template somewhere that is not
     * {@code carriageOrigin.offset(1,1,1)} — see {@code placeBlocksAt}. {@code mask} is the volume
     * this pass must not write into, {@link PortalCorridorMask#NONE} for a carriage. {@code ring} is how
     * far past the box a touching condition may read the world: {@link #CARRIAGE_RING} for a carriage,
     * 0 in a portal room, whose surroundings are not a shell stamped first.</p>
     */
    private static void applyVariantBlocks(ServerLevel level, BlockPos origin, Vec3i size,
                                            CarriageContents contents,
                                            long seed, int carriageIndex,
                                            PortalCorridorMask mask, Flip flip, int ring) {
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        VariantDoc sidecar = CarriageContentsVariantBlocks.loadFor(contents, size);
        if (sidecar.isEmpty()) return;

        // Difficulty gate: drop out-of-band eggs from each cell's candidate pool
        // before the pick, using the carriage's own positional tier (offset-aware,
        // so an admin /dungeontrain difficulty re-themes contents in step with the
        // shell template) so this pass and the deferred mob pass always agree.
        // Editor previews (sentinel pIdx) are never gated.
        boolean filterByDifficulty = carriageIndex != EDITOR_SENTINEL_PIDX;
        int diffTier = filterByDifficulty
            ? DifficultyProgression.positionTier(carriageIndex) : 0;
        java.util.function.Predicate<BlockPos> within =
            GrowthPass.inside(origin, size.getX(), size.getY(), size.getZ()).and(pos -> !mask.covers(pos));
        try (ConnectPass.Scope ignored = ConnectPass.open();
             GrowthPass.Scope grown = GrowthPass.open();
             VariantConditions.Scope conds = VariantConditions.open(
                 VariantConditions.stamped(level, p -> origin.offset(ContentsFlip.mapLocal(p, size, flip)), size, ring),
                 filterByDifficulty ? states -> CarriageContentsVariantBlocks.inBand(states, diffTier)
                     : java.util.function.UnaryOperator.identity())) {
            for (var entry : sidecar.entries()) {
                VariantState picked = filterByDifficulty
                    ? sidecar.resolve(entry.localPos(), seed, carriageIndex, diffTier)
                    : sidecar.resolve(entry.localPos(), seed, carriageIndex);
                // The cell keeps its AUTHORED local position everywhere a roll is seeded from it — only
                // where it lands moves with the flip, so a flipped carriage draws the same blocks as an
                // unflipped one, mirrored.
                BlockPos world = origin.offset(ContentsFlip.mapLocal(entry.localPos(), size, flip));
                if (mask.covers(world)) continue;
                if (picked == null) {
                    // Difficulty-filtered to nothing: the cell's only candidates were mob
                    // (spawn-egg) entries, all out of band for this carriage's tier. The mob
                    // would have occupied an air cell, so clear to air rather than leaving the
                    // stamped interior block. (Only reachable on the difficulty-filtered path;
                    // the 3-arg editor-preview path never returns null for a populated cell.)
                    if (filterByDifficulty) {
                        SilentBlockOps.setBlockSilent(level, world, Blocks.AIR.defaultBlockState());
                    }
                    continue;
                }
                // A fish authored into water keeps its cell's water; the mob pass spawns it later. The
                // editor's own stamps are left alone: water written there is saved with the template.
                if (picked.isMob() && carriageIndex != EDITOR_SENTINEL_PIDX) {
                    net.minecraft.world.level.block.state.BlockState cell = WaterMobCell.stateFor(level, world, picked);
                    if (!cell.isAir()) {
                        SilentBlockOps.setBlockSilent(level, world, cell);
                        continue;
                    }
                }
                int lockId = sidecar.lockIdAt(entry.localPos());
                // A two-space cell (door / bed / tall plant) expands to both spaces in the authored
                // local frame; each lands through the same flip as the cell itself.
                for (MultiBlockVariants.Write w : MultiBlockVariants.expand(entry.states(), sidecar.spanAt(entry.localPos()), picked,
                        entry.localPos(), seed, carriageIndex,
                        v -> games.brennan.dungeontrain.editor.RotationApplier.apply(
                            StagePlacementScope.resolve(v.state()), v,
                            entry.localPos(), seed, carriageIndex, lockId,
                            sidecar.rotationLockIdAt(entry.localPos())))) {
                    BlockPos wWorld = origin.offset(ContentsFlip.mapLocal(w.localPos(), size, flip));
                    if (!wWorld.equals(world) && mask.covers(wWorld)) continue;
                    if (w.isAir()) {
                        SilentBlockOps.setBlockSilent(level, wWorld, Blocks.AIR.defaultBlockState());
                        continue;
                    }
                    // Reflect AFTER the authored rotation roll, so the cell reads as the mirror image of
                    // what an unflipped stamp would have put there.
                    net.minecraft.world.level.block.state.BlockState rotated = ContentsFlip.reflect(w.state(), flip);
                    // First-band starter loot: swap rich loot/loot_irongold chests for the starter
                    // prefab while in the peaceful opening band. Skip the player scan for non-chest
                    // cells (null id) and never downgrade editor previews (sentinel pIdx).
                    String lootId = w.entry().linkedLootPrefabId();
                    if (lootId != null && carriageIndex != EDITOR_SENTINEL_PIDX) {
                        lootId = DifficultyProgression.effectiveLootPrefabId(level, lootId);
                    }
                    games.brennan.dungeontrain.editor.ContainerContentsPlacement.place(
                        level, wWorld, rotated, w.entry().blockEntityNbt(),
                        games.brennan.dungeontrain.editor.BlockVariantPlot.contentsKey(contents.id()), w.localPos(), seed, carriageIndex,
                        lootId);
                    ConnectPass.note(level, wWorld, w.entry(), rotated);
                    games.brennan.dungeontrain.editor.RotationApplier.stampObeliskGems(level, wWorld, rotated,
                        w.entry(), entry.localPos(), seed, carriageIndex, lockId);
                    // A Y flip turns the carriage upside down, so an up-growing column grows down.
                    VariantState growthEntry = flip.y() && !w.entry().growth().isDefault()
                        ? w.entry().withGrowth(w.entry().growth().flipped()) : w.entry();
                    GrowthPass.note(level, wWorld, growthEntry, rotated, w.localPos(), seed, carriageIndex, within);
                }
            }
        }
    }

    /**
     * Apply any {@link games.brennan.dungeontrain.editor.ContainerContentsStore}
     * pool at a cell that the static template stamped (rather than the variant
     * sidecar). The pool can be either a per-cell LINK to a {@code LootPrefabStore}
     * template ("this cell uses prefab X") or a LOCAL pool authored directly in
     * the C-menu. {@link games.brennan.dungeontrain.editor.ContainerContentsStore#poolAt}
     * read-throughs the link; either way we end up rolling the right entries.
     *
     * <p>For cells that also appear in the variants sidecar, the variant flow
     * already rolls; this pass covers cells the variant flow didn't touch —
     * static-template chests/furnaces/barrels whose contents are authored in
     * the C-menu without a block-variant override.</p>
     *
     * <p>Runs after {@link #applyVariantBlocks} so variant-overlaid cells aren't
     * touched twice (the pool read-through would otherwise re-roll into a
     * variant cell that already has its own roll).</p>
     */
    private static void applyContentPools(ServerLevel level, BlockPos origin, Vec3i size,
                                          CarriageContents contents,
                                          long seed, int carriageIndex,
                                          PortalCorridorMask mask, Flip flip) {
        String plotKey = games.brennan.dungeontrain.editor.BlockVariantPlot.contentsKey(contents.id());
        games.brennan.dungeontrain.editor.ContainerContentsStore store =
            games.brennan.dungeontrain.editor.ContainerContentsStore.loadFor(plotKey);
        // Skip cells already handled by a variant entry — the variant flow
        // already rolled into them.
        games.brennan.dungeontrain.editor.VariantDoc variants =
            games.brennan.dungeontrain.editor.CarriageContentsVariantBlocks.loadFor(contents, size);
        java.util.Set<BlockPos> variantPositions = new java.util.HashSet<>();
        if (!variants.isEmpty()) {
            for (var entry : variants.entries()) variantPositions.add(entry.localPos());
        }
        java.util.Set<BlockPos> storePositions = store.allPositions();
        for (BlockPos localPos : storePositions) {
            if (variantPositions.contains(localPos)) continue;
            // Single read-through — store.poolAt resolves a link if present,
            // else returns the local pool, else empty. Empty → skip.
            games.brennan.dungeontrain.editor.ContainerContentsPool pool = store.poolAt(localPos);
            if (pool.isEmpty()) continue;
            BlockPos world = origin.offset(ContentsFlip.mapLocal(localPos, size, flip));
            if (mask.covers(world)) continue;
            rollAndApplyPool(level, world, localPos, pool, seed, carriageIndex);
        }
        // Second pass: cells with NEITHER a variant entry NOR a store pool/link
        // never reach the loop above at all — e.g. a bookshelf baked directly
        // into a carriage's .nbt content template with no authored loot. Give
        // any block type registered in BlockLootDefaults (bookshelves, etc.) a
        // seeded chance to fill in here, without touching curated cells.
        for (int x = 0; x < size.getX(); x++) {
            for (int y = 0; y < size.getY(); y++) {
                for (int z = 0; z < size.getZ(); z++) {
                    BlockPos localPos = new BlockPos(x, y, z);
                    if (variantPositions.contains(localPos) || storePositions.contains(localPos)) continue;
                    // Walk AUTHORED cells and map each to where it landed: same coverage of the box,
                    // but localPos stays the seed the loot roll expects.
                    BlockPos worldPos = origin.offset(ContentsFlip.mapLocal(localPos, size, flip));
                    if (mask.covers(worldPos)) continue;
                    net.minecraft.world.level.block.state.BlockState state = level.getBlockState(worldPos);
                    if (!state.hasBlockEntity()) continue;
                    // Suspicious sand/gravel baked into a content .nbt: stamp a vanilla
                    // archaeology loot table so brushing yields loot like world gen.
                    if (games.brennan.dungeontrain.editor.ContainerContentsRoller.isBrushable(state)) {
                        net.minecraft.world.level.block.entity.BlockEntity brushBe = level.getBlockEntity(worldPos);
                        if (brushBe == null) continue;
                        net.minecraft.nbt.CompoundTag base = brushBe.saveWithFullMetadata(level.registryAccess());
                        net.minecraft.nbt.CompoundTag stamped =
                            games.brennan.dungeontrain.editor.ContainerContentsRoller.stampArchaeologyLoot(
                                state, base, localPos, seed, carriageIndex);
                        brushBe.loadCustomOnly(stamped, level.registryAccess());
                        brushBe.setChanged();
                        continue;
                    }
                    boolean vault = games.brennan.dungeontrain.editor.VaultLoot.isVault(state);
                    if (!vault
                        && !games.brennan.dungeontrain.editor.ContainerContentsRoller.isContainerState(state)
                        && !games.brennan.dungeontrain.editor.ContainerContentsRoller.isDecoratedPot(state)) continue;
                    // A vault baked into a content .nbt takes vanilla's trial reward, always.
                    java.util.Optional<games.brennan.dungeontrain.editor.ContainerContentsPool> defaultPool = vault
                        ? java.util.Optional.of(games.brennan.dungeontrain.editor.VaultLoot.defaultPool(
                            games.brennan.dungeontrain.editor.ContainerContentsPool.DEFAULT_VAULT_KEY))
                        : games.brennan.dungeontrain.editor.BlockLootDefaults.resolveDefaultPool(
                            state, localPos, seed, carriageIndex);
                    if (defaultPool.isEmpty()) continue;
                    rollAndApplyPool(level, worldPos, localPos, defaultPool.get(), seed, carriageIndex);
                }
            }
        }
    }

    /**
     * Shared roll-and-apply body for {@link #applyContentPools}'s two passes:
     * re-checks the container/pot gate, rolls {@code pool} into the cell's
     * BE NBT, writes it back, and re-syncs any chiseled-bookshelf blockstate
     * so the texture matches what was just rolled in.
     */
    private static void rollAndApplyPool(ServerLevel level, BlockPos worldPos, BlockPos localPos,
                                         games.brennan.dungeontrain.editor.ContainerContentsPool pool,
                                         long seed, int carriageIndex) {
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(worldPos);
        if (!state.hasBlockEntity()) return;
        if (!games.brennan.dungeontrain.editor.ContainerContentsRoller.isLootAuthorable(state)
            && !games.brennan.dungeontrain.editor.ContainerContentsRoller.isDecoratedPot(state)) return;
        net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(worldPos);
        if (be == null) return;
        net.minecraft.nbt.CompoundTag baseNbt = be.saveWithFullMetadata(level.registryAccess());
        net.minecraft.nbt.CompoundTag rolled = games.brennan.dungeontrain.editor.ContainerContentsRoller.roll(
            games.brennan.dungeontrain.editor.ContainerContentsPlacement.poolToPlace(pool, state, carriageIndex),
            state, localPos, seed, carriageIndex, baseNbt,
            level.registryAccess(), level);
        if (rolled == null) return;
        be.loadCustomOnly(rolled, level.registryAccess());
        be.setChanged();
        games.brennan.dungeontrain.editor.ChiseledBookshelfSync.syncIfNeeded(level, worldPos);
        games.brennan.dungeontrain.editor.VaultLoot.syncState(level, worldPos);
    }

    /**
     * Dress every generated {@code player_head} in this carriage with the skin of a player who died
     * in this same carriage group (see {@link DeathHeadSkins}).
     *
     * <p>Heads reach a carriage as ordinary weighted decoration in the contents variant tables —
     * {@code campire}, {@code trimming}, {@code cake} and friends all offer one — and until this pass
     * ran, every one of them rendered as the default Steve head. The skin is written to the block
     * entity's real owner profile rather than tinted at render time, which is what makes it survive
     * being mined: vanilla's {@code blocks/player_head} loot table copies the
     * {@code minecraft:profile} component off the block entity onto the dropped item, and placing
     * that item back writes it into the new block entity.</p>
     *
     * <p>Its own pass rather than a branch inside {@link #applyContentPools}: that method's two loops
     * deliberately skip cells owned by a variant entry, and a head IS a variant entry — the loot
     * passes and this one are looking for opposite things in the same volume.</p>
     *
     * <p>A head that already carries an owner is left alone: an author who put a specific face in a
     * template meant that face. Nothing here runs for a drifting shared carriage — those are stamped
     * from their relay blob by {@code CarriageBlockSnapshot.place} and never reach the contents
     * placer — which also keeps a dead player's skin from being uploaded onward inside a shared
     * build's block-entity NBT.</p>
     */
    private static void applyHeadSkins(ServerLevel level, BlockPos origin, Vec3i size,
                                       long seed, int carriageIndex, PortalCorridorMask mask, Flip flip) {
        // Pools are keyed per carriage GROUP (the granularity deaths are recorded at — see
        // DeathHeadSkins.poolIndexFor), so the group size is part of every lookup here.
        int groupSize = games.brennan.dungeontrain.world.DungeonTrainWorldData.get(level)
            .getGenerationConfig().groupSize();
        // Warm the pools for the groups just ahead of this one. The fetch is off-thread and a miss
        // costs nothing but a fallback skin, so the point is only that a run walking up the train
        // finds each group already resolved by the time it is generated.
        for (int ahead = 1; ahead <= PREFETCH_GROUPS_AHEAD; ahead++) {
            DeathHeadSkins.prefetch(carriageIndex + ahead * groupSize, groupSize);
        }
        for (int x = 0; x < size.getX(); x++) {
            for (int y = 0; y < size.getY(); y++) {
                for (int z = 0; z < size.getZ(); z++) {
                    BlockPos localPos = new BlockPos(x, y, z);
                    BlockPos worldPos = origin.offset(localPos);
                    // mapLocal is its own inverse, so this is the authored cell that landed here —
                    // the face a head wears follows the head, not the world position.
                    BlockPos authored = ContentsFlip.mapLocal(localPos, size, flip);
                    if (mask.covers(worldPos)) continue;
                    net.minecraft.world.level.block.state.BlockState state = level.getBlockState(worldPos);
                    if (!state.is(Blocks.PLAYER_HEAD) && !state.is(Blocks.PLAYER_WALL_HEAD)) continue;
                    if (!(level.getBlockEntity(worldPos)
                            instanceof net.minecraft.world.level.block.entity.SkullBlockEntity skull)) continue;
                    if (skull.getOwnerProfile() != null) continue; // authored face wins
                    DeathHeadSkins.pick(carriageIndex, groupSize, seed, authored).ifPresent(profile -> {
                        skull.setOwner(profile);
                        skull.setChanged();
                    });
                }
            }
        }
    }

    /**
     * Hardcoded fallback for the {@code default} built-in when no NBT is on
     * disk: a single {@link Blocks#STONE_PRESSURE_PLATE} at the floor centre
     * of the interior volume.
     *
     * <p>Pressure plates need a supporting block below them; the shell floor
     * at {@code interiorOrigin.below()} always provides it (the shell's floor
     * row is stamped by the shell template before contents are placed).</p>
     */
    private static void legacyPlaceDefault(ServerLevel level, BlockPos interiorOrigin, Vec3i interiorSize) {
        BlockState plate = Blocks.STONE_PRESSURE_PLATE.defaultBlockState();
        int dx = interiorSize.getX() / 2;
        int dz = interiorSize.getZ() / 2;
        BlockPos pos = interiorOrigin.offset(dx, 0, dz);
        SilentBlockOps.setBlockSilent(level, pos, plate);
    }

    /**
     * Stamp ONLY the blocks from {@code template} into the level at
     * {@code origin}. Entity spawning is the caller's responsibility — see
     * {@link #spawnEntitiesFromTemplate}.
     *
     * <p>StructureTemplate's built-in entity placement was unreliable in
     * shipyard chunks (possibly due to VS's entity section mixin timing), so
     * we always parse the entity list ourselves. {@code setIgnoreEntities(true)}
     * tells {@code placeInWorld} to skip its own entity pass.</p>
     */
    /**
     * {@link #stampTemplateBlocks} that leaves every cell {@code mask} covers alone — the portal-room
     * path, where the box a furnishing lands in may overlap a twin corridor or an open tile's
     * suppressed interior. Applied as a template processor, the same way
     * {@code CarriagePlacer.stampTemplateAt} masks a room's own stamp.
     */
    private static void stampTemplateBlocks(ServerLevel level, BlockPos origin, StructureTemplate template,
                                            PortalCorridorMask mask, Flip flip) {
        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true);
        if (mask != null && !mask.isEmpty()) settings.addProcessor(mask.asProcessor());
        // The stamp's random flip. X/Z ride vanilla's own mirror/rotation (so palette selection and
        // block-entity handling are untouched) with the origin shifted by size-1 on each flipped
        // axis, because vanilla mirrors about the origin rather than about the box — see
        // ContentsFlip.originFor. Y has no vanilla equivalent and is a flipped copy of the template.
        // The mask is unaffected either way: it tests world positions, which are already post-flip.
        StructureTemplate stamped = template;
        BlockPos stampOrigin = origin;
        if (flip != null && !flip.isNone()) {
            ContentsFlip.applyHorizontal(settings, flip);
            stampOrigin = ContentsFlip.originFor(origin, template.getSize(), flip);
            if (flip.y()) {
                stamped = ContentsFlip.verticallyFlipped(template,
                    level.registryAccess().lookupOrThrow(Registries.BLOCK));
            }
            // Fast Paintings' block paintings don't mirror/rotate themselves: re-hang each one on
            // the wall it now stands beside (facing, run direction, master cell) or it pops.
            settings.addProcessor(PaintingTransformProcessor.of(flip.y()));
        }
        // Relighting stamp (flag 3): unlike the shell/pads, the contents pass is NOT placed in the source
        // world before a Sable assemble — it runs post-assemble at shipyard coords (train) or on a permanent
        // editor plot. A raw section-local write there bypasses LevelChunk.setBlockState and therefore Sable's
        // plot light-engine redirect, leaving plain interior geometry + non-block-entity light sources
        // (torch/glowstone/…) dark. Stamp through the light engine so interiors light up. Block-entity cells
        // (chests/barrels/…) still create + load their BE via placeInWorld so loot round-trips.
        CarriagePlacer.stampTemplateRelit(level, stampOrigin, stamped, settings);
    }

    /**
     * Manually iterate the template's saved entity list and spawn each entity
     * at {@code origin + localPos}. Bypasses {@link StructureTemplate}'s
     * built-in entity placement because it proved unreliable at shipyard
     * coordinates. Each entity's UUID is cleared before deserialisation so MC
     * assigns a fresh one — otherwise every carriage would try to spawn the
     * same-UUID armor stand and all but the first would drop silently.
     *
     * <p>Every spawned entity gets:
     * <ul>
     *   <li>The tag {@code dungeontrain_contents_pidx_<carriagePIdx>} so the
     *       diagnostics subscriber can identify it across save/load and
     *       chunk reload.</li>
     *   <li>NBT fields recording the original spawn shipyard coords + game
     *       tick, so the per-20-tick position sampler can detect drift.</li>
     *   <li>{@code PersistenceRequired=true} on {@code Mob} instances so the
     *       vanilla despawn rules don't silently remove animals/villagers
     *       inside shipyard chunks (despawn caps look at world-loaded mobs,
     *       which inside-the-ship entities count toward by accident).</li>
     * </ul>
     */
    private static void spawnEntitiesFromTemplate(ServerLevel level, BlockPos origin, StructureTemplate template,
                                                   int carriagePIdx, CarriageContents contents, Vec3i interiorSize,
                                                   long seed, Flip flip) {
        CompoundTag saved = template.save(new CompoundTag());
        if (!saved.contains("entities", Tag.TAG_LIST)) {
            return;
        }
        ListTag entries = saved.getList("entities", Tag.TAG_COMPOUND);
        if (entries.isEmpty()) return;
        long spawnTick = level.getGameTime();
        String tag = contentsTagFor(carriagePIdx);
        // Variant sidecar drives armor stand / item frame equipment via the
        // same linkedLootPrefabId machinery as block-side container loot.
        // loadFor is cached + size-validated; null result means no variants
        // for this contents id — the applicator no-ops on null/empty.
        VariantDoc variantSidecar =
            CarriageContentsVariantBlocks.loadFor(contents, interiorSize);
        // Cells whose variant entry includes an entity candidate are owned by
        // the variant roll — skip the always-on template-baked entity there so
        // an author can override a baked armor stand with a randomised variant.
        // A block-only variant cell keeps its baked entity (the variant link can
        // still equip it via applyTo below).
        java.util.Set<BlockPos> entityOwned = entityVariantCells(variantSidecar);
        // Cell-level link / authored pool — populated when the player edits
        // an armor stand or item frame via the C menu (the menu writes to
        // this store, keyed by interior-local block pos). Mirrors the block-
        // side applyContentPools pass.
        ContainerContentsStore contentsLinkStore =
            ContainerContentsStore.loadFor(games.brennan.dungeontrain.editor.BlockVariantPlot.contentsKey(contents.id()));
        int spawned = 0;
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            if (!entry.contains("nbt", Tag.TAG_COMPOUND) || !entry.contains("pos", Tag.TAG_LIST)) continue;
            ListTag posList = entry.getList("pos", Tag.TAG_DOUBLE);
            if (posList.size() != 3) continue;
            double localX = posList.getDouble(0);
            double localY = posList.getDouble(1);
            double localZ = posList.getDouble(2);
            // Variant roll owns this cell's entity slot — skip the baked entity. Keyed on the
            // AUTHORED cell, which is what the sidecar is written against; the flip only decides
            // where the entity ends up.
            if (entityOwned.contains(BlockPos.containing(localX, localY, localZ))) continue;
            // This pass reads the UNFLIPPED template (the vertically flipped copy exists only for
            // the block stamp), so all three axes are mapped here — in continuous space, so an
            // entity standing mid-cell stays mid-cell.
            double worldX = origin.getX() + ContentsFlip.mapLocalCoord(localX, interiorSize.getX(), flip.x());
            double worldY = origin.getY() + ContentsFlip.mapLocalCoord(localY, interiorSize.getY(), flip.y());
            double worldZ = origin.getZ() + ContentsFlip.mapLocalCoord(localZ, interiorSize.getZ(), flip.z());

            CompoundTag entityNbt = entry.getCompound("nbt").copy();
            // minecraft:villager — strip baked dynamic state (CustomName / Offers /
            // trade-xp / the "already rerolled" marker) so each spawn gets a fresh
            // AIN name + freshly-rolled trades (see VillagerTrainSpawnEvents). The
            // editor captures live villager NBT, freezing name+trades into the
            // template otherwise — the duplicate-villager bug. Runs before the Tags
            // augmentation below so the carriage-contents tag is still added.
            stripBakedVillagerState(entityNbt);
            // Same for a hostile mob AIN named while it stood in the editor.
            games.brennan.dungeontrain.event.HostileTrainNameEvents.stripBakedHostileName(entityNbt);
            games.brennan.dungeontrain.event.StreamViewerNameEvents.stripViewerName(entityNbt);
            // An Archive Bot placed in the editor: each copy rolls its own name and holds no books.
            if ("dungeontrain:archive_bot".equals(entityNbt.getString("id"))) {
                games.brennan.dungeontrain.archivebot.ArchiveBotEntity.stripBakedState(entityNbt);
            }
            // Fresh UUID so spawning the same template at N carriages doesn't
            // collide on the UUID index (MC silently drops duplicate UUIDs).
            entityNbt.putUUID("UUID", UUID.randomUUID());
            // Rewrite the Pos field to the new world coordinates. Paintings /
            // item frames also use this field for their hanging position.
            ListTag newPos = new ListTag();
            newPos.add(DoubleTag.valueOf(worldX));
            newPos.add(DoubleTag.valueOf(worldY));
            newPos.add(DoubleTag.valueOf(worldZ));
            entityNbt.put("Pos", newPos);
            // For hanging entities (paintings, item frames) the TileX/Y/Z fields
            // anchor the attached block. Offset those too if present.
            if (entityNbt.contains("TileX", Tag.TAG_INT) && entry.contains("blockPos", Tag.TAG_INT_ARRAY)) {
                int[] localBlock = entry.getIntArray("blockPos");
                if (localBlock.length == 3) {
                    BlockPos anchor = ContentsFlip.mapLocal(
                        new BlockPos(localBlock[0], localBlock[1], localBlock[2]), interiorSize, flip);
                    entityNbt.putInt("TileX", origin.getX() + anchor.getX());
                    entityNbt.putInt("TileY", origin.getY() + anchor.getY());
                    entityNbt.putInt("TileZ", origin.getZ() + anchor.getZ());
                }
            }
            // A hanging entity's wall is on the other side of a mirrored room, so its facing has to
            // move with it or the frame ends up hung on air. Rotation (yaw) is mirrored for
            // everything else on the same axes.
            mirrorEntityFacing(entityNbt, flip);
            mirrorEntityRotation(entityNbt, flip);
            // Persistent vanilla tag — survives save/load and chunk reload.
            // The CompoundTag "Tags" list is the NBT-side form of
            // {@code Entity.getTags()} and is read back by Entity.load.
            // The editor's own carriage tag goes first, or the entity would claim two carriages.
            stripBakedContentsTags(entityNbt);
            ListTag tagList = entityNbt.contains("Tags", Tag.TAG_LIST)
                ? entityNbt.getList("Tags", Tag.TAG_STRING)
                : new ListTag();
            tagList.add(net.minecraft.nbt.StringTag.valueOf(tag));
            entityNbt.put("Tags", tagList);
            // Force-persistence on mobs so vanilla despawn (which kicks in
            // for animals/villagers under certain conditions) can't silently
            // eat our carriage entities.
            entityNbt.putBoolean("PersistenceRequired", true);

            // Variant-driven equipment for armor stands / item frames. Looks
            // up the variant cell at the entity's interior-local block pos
            // (floored from the float Pos) and, if the picked variant has a
            // linkedLootPrefabId, rolls the prefab into the entity's
            // ArmorItems/HandItems (stand) or Item (frame) before
            // EntityType.create so the entity is born equipped. No-op when
            // the sidecar has no entry at the position, no prefab link, or
            // the entity isn't a supported type.
            BlockPos localBlock = BlockPos.containing(localX, localY, localZ);
            // Gear the author left on a stand or in a frame gets the stats of this carriage's level,
            // as chest loot does. Before the fill below, whose rolls are already scaled. An editor
            // plot keeps the gear as saved, or the next save would bake the scaled stats in.
            if (carriagePIdx != EDITOR_SENTINEL_PIDX) {
                int gearTier = DifficultyProgression.positionTier(carriagePIdx);
                CompoundTag scaledNbt = SavedGearScaling.scaled(entityNbt, level.registryAccess(), seed,
                    carriagePIdx, localBlock, gearTier);
                if (scaledNbt != entityNbt && DebugFlags.logLootRolls()) {
                    LOGGER.info("[DT-saved-gear] {} at localPos={} pIdx={} tier={} armor={} hands={} item={}",
                        entityNbt.getString("id"), localBlock, carriagePIdx, gearTier,
                        scaledNbt.get("ArmorItems"), scaledNbt.get("HandItems"), scaledNbt.get("Item"));
                }
                entityNbt = scaledNbt;
            }
            EntityVariantApplicator.applyTo(entityNbt, localBlock, seed, carriagePIdx,
                variantSidecar, contentsLinkStore, level);

            try {
                // Editor-frozen mobs (Settings → Mobs | Blocks) come alive on a real train.
                Optional<Entity> created = EntityType.create(
                    games.brennan.dungeontrain.editor.FrozenMobs.prepareForSpawn(
                        entityNbt, level, BlockPos.containing(worldX, worldY, worldZ)),
                    level);
                if (created.isEmpty()) {
                    LOGGER.warn("[DungeonTrain] Contents: failed to create entity from nbt (id={})",
                        entityNbt.getString("id"));
                    continue;
                }
                Entity entity = created.get();
                // No Riding Trader until a player has reached the End.
                if (games.brennan.dungeontrain.trader.broker.RidingTraderUnlock.withholds(level, entity,
                        carriagePIdx == EDITOR_SENTINEL_PIDX || CarriageTestSession.isTestStamp(carriagePIdx))) {
                    LOGGER.info("[DungeonTrain] Contents: Riding Trader withheld (End not reached) pIdx={}",
                        carriagePIdx);
                    continue;
                }
                // Gentle onboarding: suppress a (rare) baked hostile in the no-hostiles stage, or
                // replace it with a small slime/magma cube in the slimes stage; else spawn authored.
                if (tryHandleOnboardingHostile(level, entity, new Vec3(worldX, worldY, worldZ), carriagePIdx,
                        CarriageTestSession.isTestStamp(carriagePIdx)) != OnboardingOutcome.AS_AUTHORED) continue;
                entity.moveTo(worldX, worldY, worldZ, entity.getYRot(), entity.getXRot());
                // Gear the template saved on a stand or in a frame comes in unmarked: mark it new.
                ItemProvenance.markFreshGear(entity, ProvenanceScope.current());
                // Diagnostic spawn-coords + tick on the persistent-data
                // subtree (the standard cross-mod-safe location for custom
                // per-entity state — survives save/load via NeoForge's
                // entity-save mixin). Written AFTER EntityType.create so it
                // doesn't conflict with vanilla NBT field handling.
                CompoundTag persistent = entity.getPersistentData();
                persistent.putDouble(NBT_SPAWN_SHIPYARD_X, worldX);
                persistent.putDouble(NBT_SPAWN_SHIPYARD_Y, worldY);
                persistent.putDouble(NBT_SPAWN_SHIPYARD_Z, worldZ);
                persistent.putLong(NBT_SPAWN_GAME_TICK, spawnTick);
                persistent.putInt(NBT_SPAWN_CARRIAGE_PIDX, carriagePIdx);
                // Belt + braces for PersistenceRequired — the NBT-time set
                // covers EntityType.create's path, this covers Mob subclasses
                // that override readAdditional and might re-read the flag.
                if (entity instanceof Mob mob) {
                    mob.setPersistenceRequired();
                }
                if (level.addFreshEntity(entity)) {
                    spawned++;
                    // Per-entity verbose log gated on the diagnostic flag —
                    // bounded log volume in production, full detail when
                    // investigating disappearance regressions.
                    //
                    // Logs both the REQUESTED spawn position (worldX/Y/Z —
                    // the coords we asked vanilla to place the entity at)
                    // and the ACTUAL post-add position read off the entity.
                    // A non-zero delta on the same line means vanilla's
                    // "no entity inside solid block" resolution displaced
                    // the mob synchronously inside {@code addFreshEntity} —
                    // the spawn target was clipping carriage geometry.
                    if (DebugFlags.logContentsEntities()) {
                        double dx0 = entity.getX() - worldX;
                        double dy0 = entity.getY() - worldY;
                        double dz0 = entity.getZ() - worldZ;
                        LOGGER.info("[DungeonTrain] Contents: spawned entity type={} uuid={} reqPos=({},{},{}) actualPos=({},{},{}) delta=({},{},{}) pIdx={} tag={}",
                            entity.getType().getDescriptionId(), entity.getUUID(),
                            String.format("%.3f", worldX),
                            String.format("%.3f", worldY),
                            String.format("%.3f", worldZ),
                            String.format("%.3f", entity.getX()),
                            String.format("%.3f", entity.getY()),
                            String.format("%.3f", entity.getZ()),
                            String.format("%+.3f", dx0),
                            String.format("%+.3f", dy0),
                            String.format("%+.3f", dz0),
                            carriagePIdx, tag);
                        // Register for per-tick drift sampling at +1, +5,
                        // +20, +60 elapsed ticks. Bounded lifetime; the
                        // tracker self-evicts after the final milestone.
                        TrainCarriageAppender.trackEntityDrift(
                            entity.getUUID(), spawnTick,
                            worldX, worldY, worldZ, carriagePIdx);
                    }
                } else {
                    // Always log rejections — those are real failures, not
                    // routine bookkeeping.
                    LOGGER.warn("[DungeonTrain] Contents: addFreshEntity rejected {} at ({},{},{}) pIdx={}",
                        entity.getType().getDescriptionId(), worldX, worldY, worldZ, carriagePIdx);
                }
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] Contents: entity spawn threw for id={} pIdx={}: {}",
                    entityNbt.getString("id"), carriagePIdx, t.toString());
            }
        }
        if (spawned > 0) {
            LOGGER.info("[DungeonTrain] Contents: spawned {} entities at origin={} (template listed {}) pIdx={} tag={}",
                spawned, origin, entries.size(), carriagePIdx, tag);
        }
    }

    /**
     * Mirror a wall-attached entity's stored facing across the flipped axes.
     *
     * <p>The two encodings in the entity NBT are distinguished by their key, not by entity id:
     * item frames write {@code "Facing"} as a 3D data value (they can hang on floors and ceilings),
     * paintings and other block-attached entities write {@code "facing"} as a 2D (horizontal) one.
     * Anything with neither key is left alone.</p>
     */
    private static void mirrorEntityFacing(CompoundTag entityNbt, Flip flip) {
        if (flip == null || flip.isNone()) return;
        if (entityNbt.contains("Facing", Tag.TAG_BYTE)) {
            Direction dir = Direction.from3DDataValue(entityNbt.getByte("Facing"));
            Direction moved = games.brennan.dungeontrain.editor.EditorMirror.mirrorDirection(
                dir, flip.x(), flip.y(), flip.z());
            entityNbt.putByte("Facing", (byte) moved.get3DDataValue());
        }
        if (entityNbt.contains("facing", Tag.TAG_BYTE)) {
            Direction dir = Direction.from2DDataValue(entityNbt.getByte("facing"));
            Direction moved = games.brennan.dungeontrain.editor.EditorMirror.mirrorDirection(
                dir, flip.x(), /*flipY*/ false, flip.z());
            // A horizontal-only field: a vertical flip can't move it, and get2DDataValue would throw
            // on an up/down direction, so Y is deliberately not passed above.
            entityNbt.putByte("facing", (byte) moved.get2DDataValue());
        }
    }

    /** Mirror an entity's stored yaw ({@code Rotation[0]}) across the flipped horizontal axes. */
    private static void mirrorEntityRotation(CompoundTag entityNbt, Flip flip) {
        if (flip == null || (!flip.x() && !flip.z())) return;
        if (!entityNbt.contains("Rotation", Tag.TAG_LIST)) return;
        ListTag rot = entityNbt.getList("Rotation", Tag.TAG_FLOAT);
        if (rot.size() != 2) return;
        rot.set(0, net.minecraft.nbt.FloatTag.valueOf(ContentsFlip.reflectYaw(rot.getFloat(0), flip)));
    }

    /**
     * Interior-local cells whose variant entry includes at least one entity
     * (mob / armor-stand) candidate. At such a cell the variant roll owns the
     * entity slot, so the always-on entity passes ({@link #spawnEntitiesFromTemplate}
     * and {@link #spawnLinkedEntities}) skip it and let
     * {@link #spawnVariantMobsForContents} decide (spawn the stand, place a
     * block, or leave it empty). Block-only variant cells are excluded so a
     * baked / linked stand at such a cell still spawns and can be equipped via
     * the variant link.
     */
    private static java.util.Set<BlockPos> entityVariantCells(VariantDoc sidecar) {
        if (sidecar == null || sidecar.isEmpty()) return java.util.Collections.emptySet();
        java.util.Set<BlockPos> out = new java.util.HashSet<>();
        for (var e : sidecar.entries()) {
            for (VariantState s : e.states()) {
                if (s.isMob()) { out.add(e.localPos()); break; }
            }
        }
        return out;
    }

    /**
     * Cell-link entity spawn pass — mirror of
     * {@link #applyContentPools} for entities. Iterates every cell in the
     * carriage's {@link ContainerContentsStore}; for each link whose prefab
     * has {@code category="armor_stand"}, spawns a fresh armor stand at the
     * cell's world position and applies the rolled equipment via
     * {@link EntityVariantApplicator#applyPoolToLiveEntity}.
     *
     * <p>Skips cells that already host an armor stand (template-captured
     * entity from a saved template wins the dedup). Item frames are
     * deferred — they need facing data we don't currently persist in the
     * store.</p>
     *
     * <p>Runs every carriage spawn (and every editor preview re-stamp) so a
     * link → entity association at the cell is the source of truth, the
     * same way `applyContentPools` makes the pool → chest-loot association
     * the source of truth on the block side.</p>
     */
    private static void spawnLinkedEntities(ServerLevel level, BlockPos interiorOrigin,
                                             CarriageContents contents,
                                             int carriagePIdx, long seed, Vec3i size, Flip flip) {
        ContainerContentsStore store = ContainerContentsStore.loadFor(games.brennan.dungeontrain.editor.BlockVariantPlot.contentsKey(contents.id()));
        java.util.Set<BlockPos> allPositions = store.allPositions();
        if (allPositions.isEmpty()) return;

        // A cell whose variant entry includes an entity candidate is owned by
        // the variant roll (which may roll the stand, a block, or nothing).
        // Skip the always-on cell link there so the two systems don't both
        // control the entity slot — otherwise the link forces a stand every
        // spawn and the variant's randomisation can never win. Cells with only
        // block variants (or none) keep the link, preserving the equip-a-baked-
        // stand-via-link behaviour.
        java.util.Set<BlockPos> entityOwned = java.util.Collections.emptySet();
        if (size.getX() > 0 && size.getY() > 0 && size.getZ() > 0) {
            entityOwned = entityVariantCells(CarriageContentsVariantBlocks.loadFor(contents, size));
        }

        net.minecraft.core.HolderLookup.Provider registries = level.registryAccess();
        String tag = contentsTagFor(carriagePIdx);
        long spawnTick = level.getGameTime();
        int spawned = 0;

        for (BlockPos localPos : allPositions) {
            if (entityOwned.contains(localPos)) continue; // variant roll owns the entity here
            String linkId = store.linkAt(localPos);
            if (linkId == null) continue;
            Optional<LootPrefabStore.Data> loaded = LootPrefabStore.load(linkId);
            if (loaded.isEmpty()) continue;
            LootPrefabStore.Data data = loaded.get();
            if (!LootPrefabStore.CATEGORY_ARMOR_STAND.equals(data.category())) continue;
            ContainerContentsPool pool = data.pool();
            if (pool == null || pool.isEmpty()) continue;

            BlockPos worldPos = interiorOrigin.offset(ContentsFlip.mapLocal(localPos, size, flip));
            // Dedup: skip if a captured stand from the template was already
            // placed at this cell. spawnEntitiesFromTemplate runs first, so
            // captured entities are in the level by the time we get here.
            AABB cellAabb = new AABB(worldPos);
            if (!level.getEntitiesOfClass(ArmorStand.class, cellAabb).isEmpty()) continue;

            Vec3 spawnPos = Vec3.atBottomCenterOf(worldPos);
            ArmorStand stand = new ArmorStand(level, spawnPos.x, spawnPos.y, spawnPos.z);
            stand.addTag(tag);
            CompoundTag persistent = stand.getPersistentData();
            persistent.putDouble(NBT_SPAWN_SHIPYARD_X, spawnPos.x);
            persistent.putDouble(NBT_SPAWN_SHIPYARD_Y, spawnPos.y);
            persistent.putDouble(NBT_SPAWN_SHIPYARD_Z, spawnPos.z);
            persistent.putLong(NBT_SPAWN_GAME_TICK, spawnTick);
            persistent.putInt(NBT_SPAWN_CARRIAGE_PIDX, carriagePIdx);

            if (!level.addFreshEntity(stand)) {
                LOGGER.warn("[DungeonTrain] LinkedEntities: addFreshEntity rejected armor_stand at {} pIdx={} link={}",
                    worldPos, carriagePIdx, linkId);
                continue;
            }
            EntityVariantApplicator.applyPoolToLiveEntity(stand, pool, seed, carriagePIdx, registries);
            spawned++;
        }
        if (spawned > 0) {
            LOGGER.info("[DungeonTrain] LinkedEntities: spawned {} armor stand(s) for contents={} pIdx={} tag={}",
                spawned, contents.id(), carriagePIdx, tag);
        }
    }

    /**
     * Entity types that become a small <b>magma cube</b> (instead of a small slime) when
     * substituted in the first band — nether mobs and pillager/illager raiders. Backed by the
     * {@code dungeontrain:first_band_magma_mobs} data tag (which includes
     * {@code #minecraft:raiders}), so the roster is tunable without recompiling.
     *
     * <p>Members that are also in {@link #FIRST_BAND_NETHER_ONLY_MOBS} only magma-cube inside the
     * Nether; outside the Nether they spawn as authored. {@link #FIRST_BAND_NO_SUBSTITUTE_MOBS} are
     * never substituted at all (see {@link #tryHandleOnboardingHostile}).</p>
     */
    private static final TagKey<EntityType<?>> FIRST_BAND_MAGMA_MOBS =
        TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "first_band_magma_mobs"));

    /**
     * Entity types that are <b>never</b> substituted during the first band — they always spawn as
     * authored, in every dimension (e.g. {@code zombified_piglin}, which is Nether-native and
     * shouldn't be downgraded to a magma cube even in the Nether). Highest precedence: overrides
     * both {@link #FIRST_BAND_NETHER_ONLY_MOBS} and {@link #FIRST_BAND_MAGMA_MOBS}. Backed by the
     * {@code dungeontrain:first_band_no_substitute_mobs} data tag, tunable without recompiling.
     */
    private static final TagKey<EntityType<?>> FIRST_BAND_NO_SUBSTITUTE_MOBS =
        TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "first_band_no_substitute_mobs"));

    /**
     * Entity types that are only substituted (to a magma cube) while the train is in the
     * <b>Nether</b> ({@code piglin}, {@code piglin_brute}); outside the Nether they spawn as
     * authored, since a magma cube is a Nether creature and a real piglin would zombify in the
     * overworld. Members should also live in {@link #FIRST_BAND_MAGMA_MOBS} so they magma-cube in
     * the Nether. Backed by the {@code dungeontrain:first_band_nether_only_mobs} data tag.
     */
    private static final TagKey<EntityType<?>> FIRST_BAND_NETHER_ONLY_MOBS =
        TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "first_band_nether_only_mobs"));

    /**
     * Gentle-onboarding hostile gate. For an authored hostile ({@link Enemy}) carriage mob, applies
     * the current {@link DifficultyProgression.OnboardingStage}:
     * <ul>
     *   <li>{@link DifficultyProgression.OnboardingStage#NO_HOSTILES NO_HOSTILES} — suppresses the
     *       mob entirely ({@link OnboardingOutcome#SUPPRESSED} — nothing is spawned; the original is
     *       discarded unadded, exactly like the slime path below);</li>
     *   <li>{@link DifficultyProgression.OnboardingStage#EASY_MOBS EASY_MOBS} — spawns a small Slime
     *       (or a small Magma Cube when {@code original}'s type is in {@link #FIRST_BAND_MAGMA_MOBS})
     *       at {@code pos}, tagged + persisted exactly like a carriage-contents mob, and returns
     *       {@link OnboardingOutcome#SUBSTITUTED} so the caller skips the original; the slime / magma / no-substitute decision
     *       is delegated to {@link DifficultyProgression#firstBandSubstitute};</li>
     *   <li>{@link DifficultyProgression.OnboardingStage#NORMAL NORMAL} — returns
     *       {@link OnboardingOutcome#AS_AUTHORED} so the caller spawns the original as authored.</li>
     * </ul>
     * Also returns {@link OnboardingOutcome#AS_AUTHORED} for editor previews (sentinel pIdx), for a
     * stamp that asked to be spawned as authored ({@code asAuthored} — a Test-the-Carriage room,
     * where the author is checking their build and the ramp would hide its hostiles), for
     * non-hostile mobs, and — in the {@code EASY_MOBS} stage only — for
     * {@link #FIRST_BAND_NO_SUBSTITUTE_MOBS} (never substituted, e.g. zombified piglin) or
     * {@link #FIRST_BAND_NETHER_ONLY_MOBS} outside the Nether. In the {@code NO_HOSTILES} stage every
     * hostile is suppressed regardless of those tags.
     *
     * <p>The outcome distinguishes a suppressed hostile from a substituted one on purpose: a caller
     * counting what it placed must not count a mob that was never added. It used to return a single
     * "handled" boolean, and {@code PortalRoomMobs} logged a spawn for every hostile the no-hostiles
     * stage quietly dropped.</p>
     */
    private static OnboardingOutcome tryHandleOnboardingHostile(ServerLevel level, Entity original,
                                                                Vec3 pos, int carriagePIdx,
                                                                boolean asAuthored) {
        return tryHandleOnboardingHostile(level, original, pos, carriagePIdx, asAuthored, sub -> { });
    }

    /** As above, handing the added substitute to {@code onSubstituted} on {@link OnboardingOutcome#SUBSTITUTED}. */
    private static OnboardingOutcome tryHandleOnboardingHostile(ServerLevel level, Entity original,
                                                                Vec3 pos, int carriagePIdx,
                                                                boolean asAuthored,
                                                                java.util.function.Consumer<Entity> onSubstituted) {
        DifficultyProgression.OnboardingStage stage = DifficultyProgression.onboardingStageFor(level);
        OnboardingOutcome outcome = onboardingOutcome(stage, original instanceof Enemy,
            carriagePIdx == EDITOR_SENTINEL_PIDX, asAuthored);
        if (outcome != OnboardingOutcome.SUBSTITUTED) return outcome;

        // EASY_MOBS stage: replace the authored hostile with a small slime / magma cube.
        var holder = original.getType().builtInRegistryHolder();
        DifficultyProgression.FirstBandSubstitute kind = DifficultyProgression.firstBandSubstitute(
            holder.is(FIRST_BAND_NO_SUBSTITUTE_MOBS),
            holder.is(FIRST_BAND_NETHER_ONLY_MOBS),
            holder.is(FIRST_BAND_MAGMA_MOBS),
            level.dimension().equals(Level.NETHER));
        if (kind == DifficultyProgression.FirstBandSubstitute.NONE) return OnboardingOutcome.AS_AUTHORED;
        Slime sub = kind == DifficultyProgression.FirstBandSubstitute.MAGMA_CUBE
            ? EntityType.MAGMA_CUBE.create(level)
            : EntityType.SLIME.create(level);
        if (sub == null) return OnboardingOutcome.SUPPRESSED; // creation failed — still suppress the original hostile
        // "small or next size up" — size 1 or 2.
        sub.setSize(1 + level.getRandom().nextInt(2), true);
        sub.setUUID(UUID.randomUUID());
        sub.moveTo(pos.x, pos.y, pos.z, level.getRandom().nextFloat() * 360.0f, 0.0f);
        stampContentsEntity(sub, pos, level.getGameTime(), carriagePIdx);
        if (!level.addFreshEntity(sub)) {
            LOGGER.warn("[DungeonTrain] First-band substitute: addFreshEntity rejected {} at {} pIdx={}",
                sub.getType().getDescriptionId(), pos, carriagePIdx);
            return OnboardingOutcome.SUPPRESSED;
        }
        onSubstituted.accept(sub);
        return OnboardingOutcome.SUBSTITUTED;
    }

    /**
     * The carriage-contents identity every spawned contents entity carries: the per-carriage
     * contents tag (carriage cleanup), the spawn-diagnostic persistent NBT, and
     * {@code PersistenceRequired} on mobs (vanilla distance despawn). Does not touch the UUID.
     */
    private static void stampContentsEntity(Entity entity, Vec3 pos, long spawnTick, int carriagePIdx) {
        setContentsTag(entity, carriagePIdx);
        CompoundTag persistent = entity.getPersistentData();
        persistent.putDouble(NBT_SPAWN_SHIPYARD_X, pos.x);
        persistent.putDouble(NBT_SPAWN_SHIPYARD_Y, pos.y);
        persistent.putDouble(NBT_SPAWN_SHIPYARD_Z, pos.z);
        persistent.putLong(NBT_SPAWN_GAME_TICK, spawnTick);
        persistent.putInt(NBT_SPAWN_CARRIAGE_PIDX, carriagePIdx);
        if (entity instanceof Mob mob) mob.setPersistenceRequired();
    }

    /**
     * Fresh UUIDs for {@code root} and its riders that are not in the level yet, so the same template
     * at several carriages doesn't collide on the UUID index (MC silently drops duplicate UUIDs).
     */
    private static void reidentifyUnadded(Entity root) {
        root.getSelfAndPassengers().forEach(e -> {
            if (!e.isAddedToLevel()) e.setUUID(UUID.randomUUID());
        });
    }

    /**
     * What the gentle-onboarding gate does with one authored mob. {@link #SUBSTITUTED} and
     * {@link #SUPPRESSED} both mean "do not spawn the original"; only {@link #SUBSTITUTED} put
     * something in its place.
     */
    enum OnboardingOutcome { AS_AUTHORED, SUPPRESSED, SUBSTITUTED }

    /**
     * The pure half of {@link #tryHandleOnboardingHostile}: which way the gate goes, from the stage
     * and what is known about the mob, before any entity is created. Package-visible so the table
     * is unit-tested without a level.
     *
     * @param hostile        whether the mob is an {@link Enemy}
     * @param editorSentinel whether the stamp is an editor preview ({@link #EDITOR_SENTINEL_PIDX})
     * @param asAuthored     whether the stamp asked for the room exactly as built (a test carriage)
     */
    static OnboardingOutcome onboardingOutcome(DifficultyProgression.OnboardingStage stage, boolean hostile,
                                               boolean editorSentinel, boolean asAuthored) {
        if (!hostile || editorSentinel || asAuthored) return OnboardingOutcome.AS_AUTHORED;
        return switch (stage) {
            case NO_HOSTILES -> OnboardingOutcome.SUPPRESSED;
            case EASY_MOBS -> OnboardingOutcome.SUBSTITUTED;
            case NORMAL -> OnboardingOutcome.AS_AUTHORED;
        };
    }

    /**
     * Mob-variant entity-pass for a carriage's interior. Re-rolls the
     * contents variant sidecar with the same {@code (seed, carriagePIdx)}
     * the block pass used and spawns a mob at every cell whose pick has
     * {@code entityId != null}.
     *
     * <p>The block pass already cleared those cells to AIR through the
     * existing empty-placeholder sentinel branch (the canonical
     * {@link VariantState} constructor force-stamps the empty-placeholder
     * sentinel onto mob entries), so this pass only spawns entities — it
     * never touches blocks.</p>
     *
     * <p>Spawn position is the bottom-centre of the cell. Subject to the
     * existing 48-block player-distance gate that wraps the entity pass.</p>
     */
    private static void spawnVariantMobsForContents(ServerLevel level, BlockPos carriageOrigin,
                                                     CarriageContents contents, CarriageDims dims,
                                                     long seed, int carriagePIdx, Flip flip) {
        // Editor preview / template-load path uses EDITOR_SENTINEL_PIDX —
        // skip variant mob spawning so authoring doesn't drop random live
        // mobs into the editor plot every time the template is restamped.
        // Template-baked entities (armor stands etc. captured into the
        // .nbt file) still spawn here via spawnEntitiesFromTemplate; only
        // the stochastic per-spawn variant rolls are suppressed.
        if (carriagePIdx == EDITOR_SENTINEL_PIDX) return;
        Vec3i size = interiorSizeFor(contents, dims);
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        VariantDoc sidecar = CarriageContentsVariantBlocks.loadFor(contents, size);
        if (sidecar.isEmpty()) return;
        BlockPos origin = interiorOrigin(carriageOrigin);
        // Same carriage-positional tier the block pass used (offset-aware), so both
        // passes agree on which eggs are in-band. (EDITOR_SENTINEL_PIDX already early-returned.)
        int diffTier = DifficultyProgression.positionTier(carriagePIdx);
        int spawned = 0;
        try (VariantConditions.Scope conds = VariantConditions.open(
                 VariantConditions.stamped(level, p -> origin.offset(ContentsFlip.mapLocal(p, size, flip)), size,
                     CARRIAGE_RING),
                 states -> CarriageContentsVariantBlocks.inBand(states, diffTier))) {
            for (var entry : sidecar.entries()) {
                VariantState picked = sidecar.resolve(entry.localPos(), seed, carriagePIdx, diffTier);
                if (picked == null || !picked.isMob()) continue;
                BlockPos world = origin.offset(ContentsFlip.mapLocal(entry.localPos(), size, flip));
                Entity mob = spawnVariantMobEntity(level, world, picked, carriagePIdx, seed,
                    CarriageTestSession.isTestStamp(carriagePIdx));
                if (mob == null) continue;
                BrokerSeating.rollIdentity(mob, seed, carriagePIdx, entry.localPos());
                spawned++;
            }
        }
        if (spawned > 0) {
            LOGGER.info("[DungeonTrain] Mob-variant: spawned {} mobs for contents={} pIdx={} seed={}",
                spawned, contents.id(), carriagePIdx, seed);
        }
    }

    /**
     * Spawn a single mob at {@code worldPos} from a mob-variant pick.
     * Reuses the same tag / persistence / NBT-stamping pattern as
     * {@link #spawnEntitiesFromTemplate} so mobs from variant rolls are
     * indistinguishable from template-baked entities for the diagnostics
     * subscriber and despawn rules.
     *
     * @param level        Target level.
     * @param worldPos     Cell world position; the mob spawns at the cell's
     *                     bottom-centre.
     * @param picked       Mob variant entry (must satisfy {@link VariantState#isMob}).
     * @param carriagePIdx Carriage's pIdx for tag + diagnostics.
     * @return {@code true} when the mob was successfully added to the
     *         level; {@code false} on registry-resolve failure or
     *         {@code addFreshEntity} rejection.
     */
    public static boolean spawnVariantMob(ServerLevel level, BlockPos worldPos,
                                           VariantState picked, int carriagePIdx) {
        // Shell / part placers don't thread a contents seed; derive the
        // armor-stand equipment-roll seed from the level so loadouts stay
        // deterministic across reloads.
        return spawnVariantMob(level, worldPos, picked, carriagePIdx, level.getSeed());
    }

    /**
     * Seed-aware overload of {@link #spawnVariantMob}. {@code seed} drives the
     * deterministic armor-stand equipment roll (matching the cell-linked stand
     * path in {@link #spawnLinkedEntities}); pass the same seed the variant
     * picker used so the rolled loadout is stable across reloads.
     */
    public static boolean spawnVariantMob(ServerLevel level, BlockPos worldPos,
                                           VariantState picked, int carriagePIdx, long seed) {
        // A Test-the-Carriage copy is the one carriage stamp that spawns its hostiles as authored —
        // the onboarding ramp would otherwise empty the build the author is there to check.
        return spawnVariantMob(level, worldPos, picked, carriagePIdx, seed,
            CarriageTestSession.isTestStamp(carriagePIdx));
    }

    /**
     * {@link #spawnVariantMob(ServerLevel, BlockPos, VariantState, int, long)} with the
     * gentle-onboarding hostile gate switched off when {@code asAuthored} is set. For a stamp that
     * exists to show the author their own room — Test the Carriage — where the ramp that keeps the
     * opening carriages of a run gentle would instead hide every hostile they placed.
     *
     * @return {@code true} only when a mob was actually added — a hostile the onboarding stage
     *         withheld returns {@code false}, so callers counting placements stay honest.
     */
    public static boolean spawnVariantMob(ServerLevel level, BlockPos worldPos,
                                           VariantState picked, int carriagePIdx, long seed,
                                           boolean asAuthored) {
        return spawnVariantMobEntity(level, worldPos, picked, carriagePIdx, seed, asAuthored) != null;
    }

    /**
     * The NBT to create {@code picked}'s mob from: its own egg NBT, plus — for BetterEnd's End slime
     * whose egg did not bake a {@code Variant} — one of the row's lit types (any of the four when none
     * is lit). The variant path skips {@code finalizeSpawn}, where BetterEnd would pick the type, and
     * the entity reads {@code Variant} back in {@code readAdditionalSaveData}, so no BetterEnd class
     * is touched here.
     */
    private static CompoundTag withEndSlimeType(VariantState picked, ServerLevel level) {
        CompoundTag mobNbt = picked.blockEntityNbt();
        if (!games.brennan.dungeontrain.editor.VariantSlime.isEndSlime(picked.entityId())) return mobNbt;
        if (mobNbt != null && mobNbt.contains("Variant")) return mobNbt;
        CompoundTag out = mobNbt == null ? new CompoundTag() : mobNbt.copy();
        out.putInt("Variant", picked.slime().rollType(level.getRandom()));
        return out;
    }

    /**
     * {@link #spawnVariantMob(ServerLevel, BlockPos, VariantState, int, long, boolean)} returning what
     * it put in the level: the mob (its riders already added with it), the onboarding substitute, or
     * {@code null} when nothing was added. Public for {@code /dungeontrain debug spider-jockey}.
     */
    public static Entity spawnVariantMobEntity(ServerLevel level, BlockPos worldPos,
                                               VariantState picked, int carriagePIdx, long seed,
                                               boolean asAuthored) {
        if (picked == null || !picked.isMob()) return null;
        // PlayerMobs wait until a player has reached Diff-Level 1 once. Editor previews (sentinel
        // pIdx) and test carriages still spawn them as authored.
        if (!asAuthored && carriagePIdx != EDITOR_SENTINEL_PIDX
                && "playermob:player_mob".equals(picked.entityId().toString())
                && !games.brennan.dungeontrain.difficulty.ProgressionUnlocks.isUnlocked(level.getServer(),
                    games.brennan.dungeontrain.difficulty.ProgressionUnlocks.Unlock.PLAYER_MOBS)) {
            return null;
        }
        Optional<EntityType<?>> typeOpt = EntityType.byString(picked.entityId().toString());
        if (typeOpt.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Mob-variant: unknown entity id '{}' at {} pIdx={} — skipping.",
                picked.entityId(), worldPos, carriagePIdx);
            return null;
        }
        EntityType<?> type = typeOpt.get();
        Entity entity;
        try {
            // An unpatterned tropical fish takes a common pattern from the seed (finalizeSpawn is skipped).
            CompoundTag mobNbt = games.brennan.dungeontrain.editor.VariantFish.withPattern(
                picked.entityId(), withEndSlimeType(picked, level), seed ^ worldPos.asLong());
            // A cushion row: its colour, rolled for a white one (a stage colour reads the stage in scope).
            if (games.brennan.dungeontrain.editor.VariantCushions.isCushion(picked.entityId())) {
                mobNbt = games.brennan.dungeontrain.editor.VariantCushions.spawnNbt(picked, worldPos.asLong(),
                    seed, carriagePIdx, StagePlacementScope.current());
            }
            if (mobNbt != null) {
                CompoundTag spawnNbt = games.brennan.dungeontrain.editor.FrozenMobs.thaw(mobNbt.copy());
                spawnNbt.putString("id", picked.entityId().toString());
                Optional<Entity> created = EntityType.create(spawnNbt, level);
                if (created.isEmpty()) {
                    LOGGER.warn("[DungeonTrain] Mob-variant: EntityType.create failed for {} at {} pIdx={}",
                        picked.entityId(), worldPos, carriagePIdx);
                    return null;
                }
                entity = created.get();
            } else {
                entity = type.create(level);
                if (entity == null) {
                    LOGGER.warn("[DungeonTrain] Mob-variant: type.create returned null for {} at {} pIdx={}",
                        picked.entityId(), worldPos, carriagePIdx);
                    return null;
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Mob-variant: spawn threw for {} at {} pIdx={}: {}",
                picked.entityId(), worldPos, carriagePIdx, t.toString());
            return null;
        }
        // No Riding Trader until a player has reached the End.
        if (games.brennan.dungeontrain.trader.broker.RidingTraderUnlock.withholds(level, entity,
                asAuthored || carriagePIdx == EDITOR_SENTINEL_PIDX)) {
            LOGGER.info("[DungeonTrain] Mob-variant: Riding Trader withheld (End not reached) at {} pIdx={}",
                worldPos, carriagePIdx);
            return null;
        }
        // Gentle onboarding: in the no-hostiles stage suppress an authored hostile entirely; in the
        // slimes stage replace it with a small slime (magma cube for nether/raider mobs); no-op
        // otherwise. The substitute is spawned + tagged inside the helper, so we early-return here.
        Entity[] substitute = new Entity[1];
        switch (tryHandleOnboardingHostile(level, entity, Vec3.atBottomCenterOf(worldPos), carriagePIdx,
                asAuthored, sub -> substitute[0] = sub)) {
            case SUBSTITUTED -> { return substitute[0]; }
            case SUPPRESSED -> {
                LOGGER.debug("[DungeonTrain] Mob-variant: '{}' withheld by onboarding stage {} at {} pIdx={}",
                    picked.entityId(), DifficultyProgression.onboardingStageFor(level), worldPos, carriagePIdx);
                return null;
            }
            case AS_AUTHORED -> { }
        }
        // Spawn at cell bottom-centre — matches the mob's footprint to the
        // cell so it doesn't clip the floor / walls.
        Vec3 pos = Vec3.atBottomCenterOf(worldPos);
        // Y-rot: zero by default. Future: reuse VariantRotation.dirMask to
        // pick a Direction and convert via Direction.toYRot.
        entity.moveTo(pos.x, pos.y, pos.z, 0.0f, 0.0f);

        // Slimes/magma cubes: the variant path skips Mob#finalizeSpawn (where
        // vanilla rolls slime size), so without this every variant slime spawns
        // at the default size 1. Roll a uniform random size 1–4 unless the
        // variant author baked an explicit Size into the egg NBT (anvil-renamed
        // / EntityTag egg) — then respect it.
        if (entity instanceof Slime slime) {
            CompoundTag mobNbt = picked.blockEntityNbt();
            boolean authoredSize = mobNbt != null && mobNbt.contains("Size");
            if (!authoredSize) {
                // One of the row's lit sizes (Z menu Size option); any of 1–4 when none is lit.
                int size = picked.slime().rollSize(level.getRandom());
                slime.setSize(size, true); // resizes bbox + resets health/damage
            }
        }
        if (entity instanceof Mob mob) {
            // Default equipment + spawn-type rolls. The variant path bypasses the
            // vanilla spawn-egg flow, so without this mobs come out bare — pillagers
            // with no crossbow / banner, skeletons & bogged with no bow. Mirror a real
            // spawn egg: finalizeSpawn(SPAWN_EGG) populates default equipment, rolls
            // weapon enchants, and (for raiders) the ~6% patrol-leader ominous banner.
            // Skipped for the NBT-baked path (author defined the entity explicitly —
            // finalizeSpawn would clobber it) and Slimes (DT rolled their size above).
            if (shouldPopulateDefaultEquipment(picked.blockEntityNbt() != null, entity instanceof Slime)) {
                try {
                    finalizeForDifficulty(level, mob, worldPos);
                } catch (Throwable t) {
                    LOGGER.warn("[DungeonTrain] Mob-variant: finalizeSpawn threw for {} at {} pIdx={}: {}",
                        picked.entityId(), worldPos, carriagePIdx, t.toString());
                }
            }
        }
        // finalizeSpawn can give the mob riders it never adds to the level: vanilla Spider rolls a
        // 1-in-100 skeleton jockey and only calls startRiding, relying on its caller
        // (EntityType.spawn) to use addFreshEntityWithPassengers. A plain addFreshEntity left that
        // skeleton a ghost passenger — invisible until a chunk reload loaded it from the saved
        // Passengers, untagged and despawnable. So stamp the whole riding tree with the contents
        // identity and add it in one go. Only the mob and its riders: a vehicle it mounted (a baby
        // zombie's chicken) is already in the level and may be a world chicken that isn't ours.
        // Villager rows: the Z menu's J / R / N job mode. Set after finalizeSpawn (which picks the
        // biome type) and before the villager joins, so VillagerTrainSpawnEvents sees the profession:
        // a Random job skips the job-block claim and gets its level and trades; a nitwit gets none.
        if (entity instanceof Villager villager) {
            applyVillagerMode(villager, picked.villager(), level);
        }
        // A room's PlayerMobs get perks like the train's own; editor previews and test carriages stay as authored.
        if (!asAuthored && carriagePIdx != EDITOR_SENTINEL_PIDX) {
            games.brennan.dungeontrain.trainperks.PlayerMobPerks.rollFor(level, entity);
        }
        long spawnTick = level.getGameTime();
        entity.getSelfAndPassengers().forEach(e -> stampContentsEntity(e, pos, spawnTick, carriagePIdx));
        reidentifyUnadded(entity);
        if (!level.tryAddFreshEntityWithPassengers(entity)) {
            // A UUID in the tree is already loaded — re-roll once and retry, as the snapshot restores do.
            reidentifyUnadded(entity);
            if (!level.tryAddFreshEntityWithPassengers(entity)) {
                LOGGER.warn("[DungeonTrain] Mob-variant: level rejected {} (with {} passenger(s)) at {} pIdx={}",
                    picked.entityId(), entity.getPassengers().size(), worldPos, carriagePIdx);
                return null;
            }
        }
        // Armor-stand entries carry an equipment loadout via a linked
        // CATEGORY_ARMOR_STAND loot prefab. Roll + apply it onto the live stand
        // exactly like the cell-linked path (spawnLinkedEntities) —
        // deterministic on (seed, carriagePIdx, pos).
        if (entity instanceof ArmorStand stand && picked.hasLootPrefabLink()) {
            Optional<LootPrefabStore.Data> loaded = LootPrefabStore.load(picked.linkedLootPrefabId());
            if (loaded.isPresent()) {
                ContainerContentsPool pool = loaded.get().pool();
                if (pool != null && !pool.isEmpty()) {
                    EntityVariantApplicator.applyPoolToLiveEntity(
                        stand, pool, seed, carriagePIdx, level.registryAccess());
                }
            } else {
                LOGGER.warn("[DungeonTrain] Mob-variant: armor-stand loot prefab '{}' not found at {} pIdx={}",
                    picked.linkedLootPrefabId(), worldPos, carriagePIdx);
            }
        }
        return entity;
    }

    /**
     * Apply a villager variant row's job mode: Job leaves the villager to claim the nearest job
     * block on join, Random gives it one of the vanilla job professions, Nitwit makes it a nitwit.
     * The brain is rebuilt for the new profession so it stops seeking job blocks it can't keep.
     */
    static void applyVillagerMode(Villager villager,
                                  games.brennan.dungeontrain.editor.VariantVillager.Mode mode,
                                  ServerLevel level) {
        VillagerProfession profession = switch (mode) {
            case JOB -> null;
            case NITWIT -> VillagerProfession.NITWIT;
            case RANDOM -> {
                List<VillagerProfession> pool =
                    games.brennan.dungeontrain.event.VillagerJobSiteAssigner.jobProfessions();
                yield pool.get(level.getRandom().nextInt(pool.size()));
            }
        };
        if (profession == null) return;
        villager.setVillagerData(villager.getVillagerData().setProfession(profession));
        // The brain was built at construction for a jobless villager, so it still hunts every job
        // block, and vanilla's AssignProfessionFromJobSite then overwrites the profession (a nitwit
        // turned farmer, green particles). Rebuild it for the new profession, as vanilla does
        // whenever a profession changes.
        villager.refreshBrain(level);
    }

    /**
     * Add one extra hostile ({@link ExtraHostileSpawner}) at {@code floorPos} (shipyard coords), carrying the same
     * contents identity as a room's own mobs plus the {@link #NBT_SPAWN_LEVEL} its gear and buffs roll at.
     * {@code slimeSize} only matters to a slime.
     *
     * @return {@code true} when the mob was added to the level
     */
    static boolean spawnExtraHostile(ServerLevel level, BlockPos floorPos, EntityType<?> type, int slimeSize,
                                     int carriagePIdx, int spawnLevel, RandomSource rng) {
        if (!(type.create(level) instanceof Mob mob)) {
            LOGGER.warn("[DungeonTrain] Extra hostile: {} did not create a mob pIdx={}",
                EntityType.getKey(type), carriagePIdx);
            return false;
        }
        Vec3 pos = Vec3.atBottomCenterOf(floorPos);
        mob.moveTo(pos.x, pos.y, pos.z, rng.nextFloat() * 360.0f, 0.0f);
        if (mob instanceof Slime slime) {
            slime.setSize(slimeSize, true);
        } else if (DungeonTrainConfig.getDifficultyEnabled()) {
            finalizeAtLevel(level, mob, floorPos, spawnLevel);
        } else {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(floorPos), MobSpawnType.SPAWN_EGG, null);
        }
        dropRidersOutOfAir(level, mob);
        long spawnTick = level.getGameTime();
        mob.getSelfAndPassengers().forEach(e -> {
            stampContentsEntity(e, pos, spawnTick, carriagePIdx);
            e.getPersistentData().putInt(NBT_SPAWN_LEVEL, spawnLevel);
        });
        reidentifyUnadded(mob);
        if (!level.tryAddFreshEntityWithPassengers(mob)) {
            LOGGER.warn("[DungeonTrain] Extra hostile: level rejected {} at {} pIdx={}",
                EntityType.getKey(type), floorPos, carriagePIdx);
            return false;
        }
        return true;
    }

    /** The spot was checked for the mob alone, so a rider (a spider's skeleton) only stays if there is air for it too. */
    private static void dropRidersOutOfAir(ServerLevel level, Mob mob) {
        for (Entity rider : List.copyOf(mob.getPassengers())) {
            if (CarriageSpawnSpot.onlyAir(level, mob.getBoundingBox().expandTowards(0.0, rider.getBbHeight(), 0.0))) continue;
            rider.stopRiding();
            rider.discard();
        }
    }

    /**
     * Vanilla's {@code finalizeSpawn(SPAWN_EGG)}, with baby zombies and their spears held back to the
     * live difficulty level ({@link BabyZombies}, {@link SpearUsers}). Plain vanilla when difficulty is off.
     */
    private static void finalizeForDifficulty(ServerLevel level, Mob mob, BlockPos worldPos) {
        DifficultyInstance difficulty = level.getCurrentDifficultyAt(worldPos);
        if (!DungeonTrainConfig.getDifficultyEnabled()) {
            mob.finalizeSpawn(level, difficulty, MobSpawnType.SPAWN_EGG, null);
            return;
        }
        finalizeAtLevel(level, mob, worldPos, DifficultyProgression.currentTier(level));
    }

    /** {@link #finalizeForDifficulty}'s rules at a level of the caller's choosing. */
    private static void finalizeAtLevel(ServerLevel level, Mob mob, BlockPos worldPos, int diffLevel) {
        DifficultyInstance difficulty = level.getCurrentDifficultyAt(worldPos);
        mob.finalizeSpawn(level, difficulty, MobSpawnType.SPAWN_EGG,
            BabyZombies.groupDataFor(mob, diffLevel, level.getRandom()));
        SpearUsers.thinDefaultSpear(mob, diffLevel, level.getRandom());
    }

    /**
     * Whether {@link #spawnVariantMob} should run the vanilla default-equipment
     * pass ({@code finalizeSpawn(SPAWN_EGG)}) on a freshly-created variant mob.
     *
     * <p>True only for a plain, non-Slime mob:</p>
     * <ul>
     *   <li>{@code hasAuthoredNbt} — the entry baked an explicit entity definition
     *       (anvil-renamed / EntityTag egg). {@code populateDefaultEquipmentSlots}
     *       inside finalizeSpawn would clobber it, so the baked NBT is respected
     *       as-authored — same philosophy as the Slime {@code authoredSize} guard.</li>
     *   <li>{@code isSlime} — Slimes / MagmaCubes get their size from DT's own
     *       uniform 1–4 roll in {@link #spawnVariantMob}; finalizeSpawn would only
     *       re-roll it with a different distribution.</li>
     * </ul>
     */
    static boolean shouldPopulateDefaultEquipment(boolean hasAuthoredNbt, boolean isSlime) {
        return !hasAuthoredNbt && !isSlime;
    }

    /**
     * Capture the interior volume at {@code carriageOrigin} into a fresh
     * {@link StructureTemplate} — used by the contents editor save flow.
     * Includes entities (armor stands, paintings, item frames, etc.) so a
     * decorated interior round-trips through save/load. Air positions are
     * excluded so the saved NBT only describes placed blocks. An all-air
     * interior with no entities still saves as a zero-size template, which
     * {@link CarriageContentsStore#save} writes so the author can clear
     * contents explicitly.
     *
     * <p>The 4th {@code fillFromWorld} argument is {@code includeEntities}
     * in 1.20.1 — passing {@code true} is what pulls entities in the AABB
     * into the template's {@code StructureEntityInfo} list.</p>
     */
    public static StructureTemplate captureTemplate(ServerLevel level, BlockPos carriageOrigin, CarriageDims dims) {
        Vec3i size = interiorSize(dims);
        // Strip dropped-item entities from the capture region first. Door /
        // parts overlay re-stamps can break supporting blocks underneath
        // buttons (or other small attachments) during edit sessions, leaving
        // the dropped-item form drifting on the floor; capturing those into
        // the saved template bakes phantom items into every future spawn of
        // this carriage's contents. Other entities (armor stands, paintings,
        // item frames) are kept — they're legitimate decoration the author
        // placed and wants to round-trip through save/load.
        discardDroppedItemsIn(level, interiorOrigin(carriageOrigin), size);
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, interiorOrigin(carriageOrigin), size, true, Blocks.AIR);
        // No flowing fluid in a saved template; AIR is ignored here, so no air cells are written.
        return games.brennan.dungeontrain.template.TemplateDecor.withoutFlowingFluid(level, template, false);
    }

    /**
     * Remove every {@link net.minecraft.world.entity.item.ItemEntity}
     * (a dropped item floating in the world) whose bounding box overlaps
     * the given region. Leaves armor stands, item frames, paintings, and
     * other non-item entities alone — those are the legitimate decoration
     * the author wants captured.
     */
    private static void discardDroppedItemsIn(ServerLevel level, BlockPos origin, Vec3i size) {
        AABB box = new AABB(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX(),
            origin.getY() + size.getY(),
            origin.getZ() + size.getZ()
        );
        List<net.minecraft.world.entity.item.ItemEntity> drops =
            level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box);
        for (net.minecraft.world.entity.item.ItemEntity item : drops) {
            item.discard();
        }
    }

    /**
     * Reset the interior volume at {@code carriageOrigin} to air and discard
     * any non-player entities inside it. Used by the editor before re-stamping
     * contents on {@code enter}, so previously placed blocks AND entities
     * don't blend with the newly chosen contents.
     */
    public static void eraseAt(ServerLevel level, BlockPos carriageOrigin, CarriageDims dims) {
        Vec3i size = interiorSize(dims);
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        BlockPos origin = interiorOrigin(carriageOrigin);
        BlockState air = Blocks.AIR.defaultBlockState();
        // Guarded for the reason CarriagePlacer.eraseAt gives: a frame must not pop mid-clear.
        CarriageStampGuard.run(() -> {
            for (int dx = 0; dx < size.getX(); dx++) {
                for (int dy = 0; dy < size.getY(); dy++) {
                    for (int dz = 0; dz < size.getZ(); dz++) {
                        level.setBlock(origin.offset(dx, dy, dz), air, 3);
                    }
                }
            }
        });
        discardEntitiesIn(level, origin, size);
    }

    /**
     * Public entity-only clear for the interior volume at
     * {@code carriageOrigin}. Used by the rolling-window spawn path (before
     * stamping new contents) so leftover armor stands / paintings from a
     * previous carriage at this shipyard position don't accumulate. The
     * block-only erase in {@link CarriagePlacer#eraseAt} already handles
     * stale interior blocks.
     */
    public static void discardEntitiesAt(ServerLevel level, BlockPos carriageOrigin, CarriageDims dims) {
        Vec3i size = interiorSize(dims);
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        discardEntitiesIn(level, interiorOrigin(carriageOrigin), size);
    }

    /**
     * Remove every non-player entity whose bounding box overlaps the interior
     * volume. Players are spared so an author who slipped through the barrier
     * cage mid-edit doesn't get kicked out of existence. Block-entity data is
     * already handled by the {@code setBlock(air)} pass in
     * {@link #eraseAt}.
     */
    private static void discardEntitiesIn(ServerLevel level, BlockPos interiorOrigin, Vec3i interiorSize) {
        AABB box = new AABB(
            interiorOrigin.getX(), interiorOrigin.getY(), interiorOrigin.getZ(),
            interiorOrigin.getX() + interiorSize.getX(),
            interiorOrigin.getY() + interiorSize.getY(),
            interiorOrigin.getZ() + interiorSize.getZ()
        );
        List<Entity> entities = level.getEntitiesOfClass(Entity.class, box, e -> !(e instanceof Player));
        for (Entity e : entities) {
            e.discard();
        }
    }
}
