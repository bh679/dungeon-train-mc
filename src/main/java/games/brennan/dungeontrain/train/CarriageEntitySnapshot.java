package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeontrain.compat.EchoIdentity;
import games.brennan.dungeontrain.event.StreamViewerNameEvents;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.template.TemplateDecor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The free ENTITIES of a shared carriage — armor stands, item frames, paintings, end crystals, the mobs
 * a builder put in a room — captured into the carriage's relay blob and spawned back when another world
 * leases that build. {@link CarriageBlockSnapshot} owns the blocks; this owns everything standing among
 * them, and the two meet only at the blob's {@code ents} list.
 *
 * <h2>Ship space, not world space</h2>
 * A carriage's blocks live in its Sable sub-level's plot chunks, but its entities are ordinary
 * <b>world-space</b> entities that Sable re-anchors onto the moving carriage each tick (the same truth
 * {@link ContentsEntitySnapshot} is built on). The exceptions are the types Sable keeps in the plot
 * (item frames, paintings, minecarts), which stand at ship coordinates already ({@link #shipOffset}).
 * A world position means nothing to another world, so capture converts it through {@link ManagedShip#worldToShip} and stores the offset from the carriage's own
 * origin — the exact frame the blocks' {@code p} offsets use, so a card in the 3D preview and a
 * respawned armor stand land at the same spot as the block they stand on.
 *
 * <h2>What is captured</h2>
 * Every non-player entity inside the footprint. Excluded, deliberately:
 * <ul>
 *   <li><b>Players</b>, and any vehicle a player is riding — a shared build must never carry a person.</li>
 *   <li><b>PlayerMobs</b> ({@value ContentsDespawnController#PLAYER_MOB_ID}): an echo carries a real
 *       player's name and skin, and shipping one into a stranger's world hands out an identity the
 *       player never shared with them. A build uploaded from an editor ({@link Rule#AUTHORED}) keeps the
 *       ones its author placed and leaves out only the echoes; a drifting carriage leaves out all.</li>
 *   <li><b>Bosses</b> — a wither posted into the community pool is a weapon, not a build.</li>
 *   <li><b>Passengers</b> as roots: a passenger is already written inside its vehicle's tag.</li>
 *   <li><b>Pets that are not sitting</b>: a standing pet belongs with its owner, not with the build.
 *       A pet told to sit stays in the carriage and drifts with it ({@link CarriagePets}). A mob
 *       turned by Convert Mob follows its player too, so it is left out the same way.</li>
 * </ul>
 *
 * <h2>Identity</h2>
 * Unlike {@link ContentsEntitySnapshot} — which discards the originals and therefore keeps their UUIDs —
 * capture here leaves the live entity untouched, so every UUID in the tree is stripped. The copy that
 * respawns in another world is a NEW entity; keeping the id would risk a collision the moment a world
 * leased back a build it had authored, and any leash/owner reference it carried would point at an entity
 * that does not exist there.
 */
public final class CarriageEntitySnapshot {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Entity types never captured, whatever a builder does with them. Brokers are seated by each world's
     * own carriages ({@code BrokerSeating}); a shared copy would carry another world's browse seed.
     */
    private static final Set<String> EXCLUDED_TYPES = Set.of(
            "dungeontrain:riding_trader",
            "dungeontrain:plant_tag",
            "minecraft:wither",
            "minecraft:ender_dragon");

    /** What a capture is of, which decides whether its PlayerMobs are content. */
    public enum Rule {
        /** A carriage or room out of somebody's run: any PlayerMob aboard is the world's, not the build's. */
        DRIFTING,
        /** A build its author saved in an editor: a PlayerMob in it is one they placed. */
        AUTHORED
    }

    /**
     * PlayerMob data about the world it stood in, not the mob its author designed: who it met, where it
     * has been, whom it travels with, where it was tethered, and what an earlier life was writing.
     */
    private static final List<String> PLAYER_MOB_WORLD_KEYS = List.of(
            "Feelings", "ExploredBlocks", "ExploredEntities", "TrainPairPartner", "StayNear",
            "Drafts", "DraftsRecord");

    /** A single entity's NBT over this many bytes is dropped rather than bloating every lease. */
    private static final int MAX_ENTITY_TAG_BYTES = 64 * 1024;

    /** How far outside the footprint an entity still counts as "in this carriage" (deck edges, doorways). */
    private static final double FOOTPRINT_MARGIN = 0.5;

    private CarriageEntitySnapshot() {}

    /**
     * A capture's outputs: the blob's {@code ents} list, the authored text it carries for moderation, and
     * the owned pets in it.
     *
     * @param leftOut mobs an {@link Rule#AUTHORED} capture had to leave behind although the author's own
     *                save keeps them: echoes, mobs past the cap, and mobs too large to send
     * @param saved   the live entity behind each of {@code ents}, for a caller that takes the originals
     *                away. Never part of the blob, which carries no ids at all
     */
    public record Captured(ListTag ents, String text, List<PetRoster.Ref> pets, int leftOut, Set<UUID> saved) {
        public Captured(ListTag ents, String text, List<PetRoster.Ref> pets) {
            this(ents, text, pets, 0, Set.of());
        }
    }

    // ---- capture ----

    /**
     * Capture every eligible entity standing in the carriage footprint {@code [origin, origin+dims)} of
     * {@code ship}'s sub-level. Returns an empty list (never null) when the carriage holds none.
     *
     * @param origin      the per-carriage shipyard origin — the same one {@link CarriageBlockSnapshot#capture} uses
     * @param maxEntities hard cap; anything past it is dropped with a warning rather than uploaded
     */
    public static Captured capture(SableManagedShip ship, ServerLevel level, BlockPos origin,
                                   CarriageDims dims, int maxEntities) {
        return captureFrom(candidates(level, ship),
                entity -> footprintOffset(ship, origin, dims, entity), origin, maxEntities, Rule.DRIFTING);
    }

    /**
     * The same capture, of just these {@code mobs}: the ones an unload is about to take out of the level
     * ({@link ContentsEntitySnapshot#captureAndDiscard}).
     */
    public static Captured captureOnly(ManagedShip ship, List<Entity> mobs, BlockPos origin,
                                       CarriageDims dims, int maxEntities) {
        return captureFrom(mobs, entity -> footprintOffset(ship, origin, dims, entity), origin, maxEntities,
                Rule.DRIFTING);
    }

    /** The owned pets an upload of this carriage would carry right now; a read, not a capture. */
    public static PetRoster livePets(ManagedShip ship, ServerLevel level, BlockPos origin, CarriageDims dims,
                                     int maxEntities) {
        if (maxEntities <= 0) return PetRoster.EMPTY;
        List<PetRoster.Ref> pets = new ArrayList<>();
        for (Entity entity : candidates(level, ship)) {
            if (!hasOwnedPart(entity) || !isCapturable(entity, Rule.DRIFTING)) continue;
            if (footprintOffset(ship, origin, dims, entity) == null) continue;
            addPets(entity, 0, pets);
        }
        return PetRoster.of(pets, 1);
    }

    private static boolean hasOwnedPart(Entity entity) {
        return entity.getSelfAndPassengers().anyMatch(part -> CarriagePets.ownerOf(part) != null);
    }

    private static void addPets(Entity root, int entry, List<PetRoster.Ref> pets) {
        root.getSelfAndPassengers().forEach(part -> {
            UUID owner = CarriagePets.ownerOf(part);
            if (owner != null) pets.add(PetRoster.Ref.of(part.getUUID(), typeId(part), owner, entry));
        });
    }

    /**
     * Whether the entities aboard can be read at all. A ship can be live while the world chunks round it
     * are not, and then its carriage reads as empty although nobody left it.
     */
    public static boolean entitiesReadable(ServerLevel level, ManagedShip ship) {
        if (!ship.isResident()) return false;
        var b = ship.worldAABB();
        for (int cx = chunk(b.minX() - 1); cx <= chunk(b.maxX() + 1); cx++) {
            for (int cz = chunk(b.minZ() - 1); cz <= chunk(b.maxZ() + 1); cz++) {
                if (!level.hasChunk(cx, cz) || !level.areEntitiesLoaded(ChunkPos.asLong(cx, cz))) return false;
            }
        }
        return true;
    }

    private static int chunk(double blockCoord) {
        return SectionPos.blockToSectionCoord(Mth.floor(blockCoord));
    }

    /**
     * The same capture for a build that has no ship — the Train Builder's and the Train Editor's plots,
     * which hold their blocks at ordinary world coordinates. The sibling of
     * {@link CarriageBlockSnapshot#captureLevel}, and its counterpart in every way that matters: the
     * exclusion list, the UUID stripping, the per-entity size cap and the moderation text scrape are
     * the shared {@link #captureFrom} rather than a second copy, so a build uploaded from an editor
     * carries exactly what one captured off a moving train does.
     *
     * <p>{@code size} rather than {@link CarriageDims} for the reason {@code captureLevel} takes one:
     * the editors author things that are not carriage-shaped.</p>
     *
     * @param origin      the volume's minimum corner in world space
     * @param maxEntities hard cap; anything past it is dropped with a warning rather than uploaded
     */
    public static Captured captureLevel(ServerLevel level, BlockPos origin, Vec3i size, int maxEntities) {
        return captureLevel(level, origin, size, maxEntities, Rule.DRIFTING);
    }

    /** {@link #captureLevel} under an explicit {@link Rule}. */
    public static Captured captureLevel(ServerLevel level, BlockPos origin, Vec3i size, int maxEntities,
                                        Rule rule) {
        if (level == null || origin == null || size == null) return new Captured(new ListTag(), "", List.of());
        return captureFrom(levelCandidates(level, origin, size),
                entity -> levelOffset(origin, size, entity), origin, maxEntities, rule);
    }

    /**
     * The capture itself, over whatever entities were swept and whatever frame their offsets are in.
     *
     * <p>The two public captures differ in exactly two things — which entities are candidates, and how
     * a world position becomes an offset from the build's origin. Everything else is a rule about what
     * may be uploaded at all, and those rules must not fork: an exclusion that held for a leased
     * carriage but not for a builder upload would be a hole in the same fence. The one difference is
     * {@link Rule}'s, and it still keeps every echo out.</p>
     *
     * @param offsetOf the entity's offset from the build's origin, or null when it is outside it
     */
    private static Captured captureFrom(List<Entity> candidates,
                                        java.util.function.Function<Entity, double[]> offsetOf,
                                        BlockPos origin, int maxEntities, Rule rule) {
        ListTag out = new ListTag();
        StringBuilder text = new StringBuilder();
        List<PetRoster.Ref> pets = new ArrayList<>();
        Set<UUID> saved = new HashSet<>();
        if (maxEntities <= 0) return new Captured(out, "", List.of());

        int skippedForCap = 0;
        int leftOut = 0;
        for (Entity entity : candidates) {
            boolean capturable = isCapturable(entity, rule);
            if (!capturable && !isAuthoredEcho(entity, rule)) continue;
            double[] offset = offsetOf.apply(entity);
            if (offset == null) continue; // in the swept box, but not in THIS build
            if (!capturable) { leftOut++; continue; }
            CompoundTag entry = out.size() < maxEntities ? encodeEntity(entity, offset) : null;
            addPets(entity, entry == null ? -1 : out.size(), pets);
            if (entry == null && entity instanceof LivingEntity) leftOut++;
            if (out.size() >= maxEntities) { skippedForCap++; continue; }
            if (entry == null) continue;
            out.add(entry);
            saved.add(entity.getUUID());
            CarriageTextScan.appendEntity(entity, text);
        }
        if (skippedForCap > 0) {
            LOGGER.warn("[DungeonTrain] shared carriage at {} holds more entities than the cap ({}) — {} not captured.",
                    origin, maxEntities, skippedForCap);
        }
        return new Captured(out, text.toString(), List.copyOf(pets), rule == Rule.AUTHORED ? leftOut : 0,
                Set.copyOf(saved));
    }

    /** Entities anywhere aboard the ship — the same inflated box {@link ContentsEntitySnapshot} sweeps. */
    private static List<Entity> candidates(ServerLevel level, ManagedShip ship) {
        var b = ship.worldAABB();
        AABB box = new AABB(
                b.minX() - 1, b.minY() - 1, b.minZ() - 1,
                b.maxX() + 1, b.maxY() + 2, b.maxZ() + 1);
        return level.getEntities((Entity) null, box, Entity::isAlive);
    }

    /** Entities standing in a world-space volume — the no-ship twin of {@link #candidates}. */
    private static List<Entity> levelCandidates(ServerLevel level, BlockPos origin, Vec3i size) {
        AABB box = new AABB(
                origin.getX() - 1, origin.getY() - 1, origin.getZ() - 1,
                origin.getX() + size.getX() + 1, origin.getY() + size.getY() + 2, origin.getZ() + size.getZ() + 1);
        return level.getEntities((Entity) null, box, Entity::isAlive);
    }

    /** Whether this entity may be uploaded at all — see the class javadoc's exclusion list. */
    private static boolean isCapturable(Entity entity, Rule rule) {
        if (entity == null || entity instanceof Player) return false;
        if (entity.isPassenger()) return false; // written inside its vehicle's tag instead
        if (CarriagePets.isStandingPet(entity)) return false;
        if (ConvertMobEvents.isConverted(entity)) return false; // following its player, not part of the build
        for (Entity part : entity.getSelfAndPassengers().toList()) {
            // A boat or minecart a player is sitting in takes the player with it if captured whole.
            if (part instanceof Player) return false;
            if (!mayCarry(typeId(part), EchoIdentity.sourcePlayer(part).isPresent(), rule)) return false;
        }
        return true;
    }

    /**
     * Whether an entity of this type may be uploaded under {@code rule}. {@code echo}: it reincarnates a
     * real player ({@link EchoIdentity}), which no rule lets through.
     */
    static boolean mayCarry(String typeId, boolean echo, Rule rule) {
        if (echo || EXCLUDED_TYPES.contains(typeId)) return false;
        return rule == Rule.AUTHORED || !ContentsDespawnController.PLAYER_MOB_ID.equals(typeId);
    }

    /** An echo standing in an authored build: never uploaded, but its author is told it was left out. */
    private static boolean isAuthoredEcho(Entity entity, Rule rule) {
        return rule == Rule.AUTHORED && entity != null && !entity.isPassenger()
                && entity.getSelfAndPassengers().anyMatch(part -> EchoIdentity.sourcePlayer(part).isPresent());
    }

    private static String typeId(Entity entity) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
    }

    /**
     * The entity's position as an offset from the carriage origin, in the blocks' own frame, or null when
     * it falls outside this carriage's footprint (a group holds several carriages inside one ship box).
     */
    private static double[] footprintOffset(ManagedShip ship, BlockPos origin, CarriageDims dims, Entity entity) {
        return shipOffset(new Vector3d(entity.getX(), entity.getY(), entity.getZ()), origin, dims, ship::worldToShip);
    }

    /**
     * {@link #footprintOffset} over plain numbers. An entity Sable keeps in the plot (a hung item frame, a
     * minecart on a rail) is found by the same sweep as the ones in the world, but already stands at ship
     * coordinates: converting those a second time would put it far outside every carriage.
     */
    static double[] shipOffset(Vector3d pos, BlockPos origin, CarriageDims dims, UnaryOperator<Vector3d> worldToShip) {
        double[] inPlot = within(pos, origin, dims);
        // worldToShip mutates its argument in place, so hand it a copy.
        return inPlot != null ? inPlot : within(worldToShip.apply(new Vector3d(pos)), origin, dims);
    }

    private static double[] within(Vector3d shipPos, BlockPos origin, CarriageDims dims) {
        double dx = shipPos.x - origin.getX();
        double dy = shipPos.y - origin.getY();
        double dz = shipPos.z - origin.getZ();
        if (outside(dx, dims.length()) || outside(dy, dims.height()) || outside(dz, dims.width())) return null;
        return new double[]{dx, dy, dz};
    }

    /**
     * The world-space twin of {@link #footprintOffset} — plain subtraction, because a build in an
     * editor plot is already in the frame its blocks are stored in and there is no ship to convert
     * through. Same {@link #FOOTPRINT_MARGIN} on the way out, so an armour stand in a doorway counts
     * as inside here exactly as it does aboard a train.
     */
    private static double[] levelOffset(BlockPos origin, Vec3i size, Entity entity) {
        double dx = entity.getX() - origin.getX();
        double dy = entity.getY() - origin.getY();
        double dz = entity.getZ() - origin.getZ();
        if (outside(dx, size.getX()) || outside(dy, size.getY()) || outside(dz, size.getZ())) return null;
        return new double[]{dx, dy, dz};
    }

    /** The {@code ents} entries that stand inside a build of {@code size} — what a resize keeps. */
    public static ListTag within(ListTag ents, Vec3i size) {
        ListTag kept = new ListTag();
        for (int i = 0; i < ents.size(); i++) {
            ListTag p = ents.getCompound(i).getList("p", Tag.TAG_DOUBLE);
            if (p.size() != 3 || outside(p.getDouble(0), size.getX()) || outside(p.getDouble(1), size.getY())
                    || outside(p.getDouble(2), size.getZ())) continue;
            kept.add(ents.getCompound(i).copy());
        }
        return kept;
    }

    private static boolean outside(double v, int extent) {
        return v < -FOOTPRINT_MARGIN || v >= extent + FOOTPRINT_MARGIN;
    }

    /**
     * One blob entry: {@code { id, p:[dx,dy,dz], y:<yaw>, bb:[w,h], dn?:<custom name>, n:<entity NBT> } }.
     * Returns null when the entity refuses to serialise or its tag is implausibly large.
     *
     * <p>{@code bb} and {@code dn} are redundant with {@code n} on purpose: they are what the web viewer
     * draws a card from, and paying two floats and a string here saves it from having to understand
     * entity NBT at all.</p>
     */
    private static CompoundTag encodeEntity(Entity entity, double[] offset) {
        CompoundTag nbt = new CompoundTag();
        if (!entity.saveAsPassenger(nbt)) return null;
        // Position and motion are re-derived at spawn: a stale world Pos would drop the entity where this
        // world's train happened to be, and a minutes-old velocity makes it lurch on arrival.
        clean(nbt);
        if (tooLarge(nbt)) {
            LOGGER.debug("[DungeonTrain] shared-carriage entity {} too large to capture — skipping.", typeId(entity));
            return null;
        }

        return entry(typeId(entity), offset, entity.getYRot(), entity.getBbWidth(), entity.getBbHeight(),
                entity.getCustomName() == null || !nbt.contains("CustomName") ? null : entity.getCustomName().getString(), nbt);
    }

    /** {@code saved}, a copy, without what {@link #encodeEntity} never sends. */
    static CompoundTag cleaned(CompoundTag saved) {
        CompoundTag nbt = saved.copy();
        clean(nbt);
        return nbt;
    }

    private static void clean(CompoundTag nbt) {
        nbt.remove("Pos");
        nbt.remove("Motion");
        stripIds(nbt);
        stripPlayerMobWorldData(nbt);
        StreamViewerNameEvents.stripViewerName(nbt);
    }

    static boolean tooLarge(CompoundTag nbt) {
        return nbt.toString().length() > MAX_ENTITY_TAG_BYTES;
    }

    /** The blob entry {@link #encodeEntity} describes, from its parts. {@code name} may be null or empty. */
    static CompoundTag entry(String typeId, double[] offset, float yaw, float width, float height,
                             String name, CompoundTag nbt) {
        CompoundTag entry = new CompoundTag();
        entry.putString("id", typeId);
        ListTag pos = new ListTag();
        for (double v : offset) pos.add(DoubleTag.valueOf(v));
        entry.put("p", pos);
        entry.putFloat("y", yaw);
        ListTag bb = new ListTag();
        bb.add(FloatTag.valueOf(width));
        bb.add(FloatTag.valueOf(height));
        entry.put("bb", bb);
        if (name != null && !name.isEmpty()) entry.putString("dn", name);
        entry.put("n", nbt);
        return entry;
    }

    /** Drop every UUID in an entity tree (see the class javadoc's Identity note). */
    public static void stripIds(CompoundTag nbt) {
        nbt.remove("UUID");
        ListTag passengers = nbt.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < passengers.size(); i++) stripIds(passengers.getCompound(i));
    }

    /** Drop {@link #PLAYER_MOB_WORLD_KEYS} from every PlayerMob in an entity tree; other mobs are untouched. */
    static void stripPlayerMobWorldData(CompoundTag nbt) {
        if (ContentsDespawnController.PLAYER_MOB_ID.equals(nbt.getString("id"))) {
            PLAYER_MOB_WORLD_KEYS.forEach(nbt::remove);
        }
        ListTag passengers = nbt.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < passengers.size(); i++) stripPlayerMobWorldData(passengers.getCompound(i));
    }

    // ---- spawn (a leased build's entities, at world coords) ----

    /**
     * Spawn a leased carriage's captured entities at {@code shipyardOrigin} — the carriage's origin in
     * shipyard coordinates, the same origin (and the same coordinate frame) the local contents pass
     * spawns its entities at, so an entry's offset lands it exactly where it stood in the world that
     * built it. Returns how many entities actually spawned.
     *
     * <p><b>Runs deferred, not at placement.</b> The caller is the appender's settle handler, the same
     * point local carriage contents spawn from ({@link PendingContentsEntitySpawn}) — an entity added
     * while the placement tracker is still shifting the group is the known displacement bug.</p>
     *
     * <p>Every spawned entity is tagged {@link CarriagePlacer}-style with
     * {@link CarriageContentsPlacer#contentsTagFor(int)} and its spawn anchor. That tag is load-bearing,
     * not bookkeeping: {@link TrainStaticContentsCarrier} carries end crystals with the moving train only if
     * they carry it — untagged, a leased build's crystal is left standing on the tracks the moment the train
     * pulls away. Item frames and paintings stay in the plot, attached to their wall.</p>
     */
    public static int spawn(ServerLevel level, BlockPos shipyardOrigin, ListTag ents, int carriagePIdx) {
        return spawn(level, shipyardOrigin, ents, carriagePIdx, 1, 1);
    }

    /**
     * {@link #spawn} for a build spanning {@code carriages} carriages of {@code carriageLength} — a
     * drifting Group carriage. Each entity is tagged with the carriage it stands in, so the static
     * contents carrier moves it with the right carriage rather than the group's first.
     */
    public static int spawn(ServerLevel level, BlockPos shipyardOrigin, ListTag ents, int firstCarriagePIdx,
                            int carriageLength, int carriages) {
        if (ents == null || ents.isEmpty()) return 0;
        int spawned = 0;
        for (int i = 0; i < ents.size(); i++) {
            CompoundTag entry = ents.getCompound(i);
            int carriagePIdx = firstCarriagePIdx + carriageSlotOf(entry, carriageLength, carriages);
            try {
                if (spawnOne(level, shipyardOrigin, entry, carriagePIdx)) spawned++;
            } catch (Exception e) {
                LOGGER.warn("[DungeonTrain] leased-carriage entity {} failed to spawn at pIdx={}: {}",
                        entry.getString("id"), carriagePIdx, e.toString());
            }
        }
        return spawned;
    }

    /** Which carriage of a {@code carriages}-long build the entity at {@code entry}'s offset stands in. */
    static int carriageSlotOf(CompoundTag entry, int carriageLength, int carriages) {
        if (carriages <= 1 || carriageLength <= 0) return 0;
        ListTag p = entry.getList("p", Tag.TAG_DOUBLE);
        if (p.size() < 1) return 0;
        int slot = (int) Math.floor(p.getDouble(0) / carriageLength);
        return Math.max(0, Math.min(carriages - 1, slot));
    }

    private static boolean spawnOne(ServerLevel level, BlockPos shipyardOrigin, CompoundTag entry, int carriagePIdx) {
        CompoundTag nbt = entry.getCompound("n").copy();
        if (nbt.isEmpty()) return false;
        ListTag p = entry.getList("p", Tag.TAG_DOUBLE);
        if (p.size() < 3) return false;
        Vec3 at = new Vec3(
                shipyardOrigin.getX() + p.getDouble(0),
                shipyardOrigin.getY() + p.getDouble(1),
                shipyardOrigin.getZ() + p.getDouble(2));

        // Write Pos before loading so the entity is constructed in the destination chunk rather than
        // built somewhere else and moved (the ContentsEntitySnapshot.restore idiom).
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(at.x));
        pos.add(DoubleTag.valueOf(at.y));
        pos.add(DoubleTag.valueOf(at.z));
        nbt.put("Pos", pos);
        moveAnchorTo(nbt, BlockPos.containing(at));

        // A leased build is a template in another world: its villagers, riding or not, roll their own
        // pigman chance, and mobs frozen in the editor are thawed.
        Entity entity = EntityType.loadEntityRecursive(
            TemplateDecor.readied(nbt, level, BlockPos.containing(at)), level, e -> e);
        if (entity == null) {
            // An entity type this world does not have (a leased build from a world with more mods) is a
            // gap in the build, not a failure of it — the blocks are already down.
            LOGGER.debug("[DungeonTrain] leased carriage: unknown entity id={} — skipped.", entry.getString("id"));
            return false;
        }
        entity.moveTo(at.x, at.y, at.z, entry.getFloat("y"), 0.0f);
        entity.setDeltaMovement(Vec3.ZERO);
        SeatedRiders.seat(entity);
        for (Entity part : entity.getSelfAndPassengers().toList()) tagAsContents(level, part, at, carriagePIdx);

        if (!level.tryAddFreshEntityWithPassengers(entity)) {
            // Capture strips every UUID, so a rejection here means a collision with a re-identified copy;
            // re-roll and retry once, exactly as the contents restore does.
            entity.getSelfAndPassengers().forEach(e -> e.setUUID(UUID.randomUUID()));
            if (!level.tryAddFreshEntityWithPassengers(entity)) {
                LOGGER.warn("[DungeonTrain] leased carriage: level rejected entity id={} at pIdx={} — dropped.",
                        entry.getString("id"), carriagePIdx);
                return false;
            }
        }
        return true;
    }

    /**
     * Point a saved hanging entity's own block position ({@code TileX/Y/Z}) at where it is about to hang.
     * It still names the block it hung on in the world that built it, which the game logs as invalid.
     */
    static void moveAnchorTo(CompoundTag nbt, BlockPos at) {
        if (!nbt.contains("TileX", Tag.TAG_INT)) return;
        nbt.putInt("TileX", at.getX());
        nbt.putInt("TileY", at.getY());
        nbt.putInt("TileZ", at.getZ());
    }

    /**
     * Tag + anchor a spawned entity so the static-contents carrier moves it with its carriage. The anchor
     * is the entity's OWN spawn position in shipyard coords, written with the same keys and the same
     * DOUBLE type {@link CarriageContentsPlacer} uses — {@link TrainStaticContentsCarrier} reads exactly
     * those, resolves the carriage that owns that coordinate, and re-anchors from it every tick.
     */
    private static void tagAsContents(ServerLevel level, Entity entity, Vec3 at, int carriagePIdx) {
        CarriageContentsPlacer.setContentsTag(entity, carriagePIdx);
        CompoundTag data = entity.getPersistentData();
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, at.x);
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, at.y);
        data.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, at.z);
        data.putLong(CarriageContentsPlacer.NBT_SPAWN_GAME_TICK, level.getGameTime());
        data.putInt(CarriageContentsPlacer.NBT_SPAWN_CARRIAGE_PIDX, carriagePIdx);
        // Never let a leased build's mob wander off through vanilla's distance despawn — it is part of
        // the build, and the build is what another world lent us.
        if (entity instanceof Mob mob) mob.setPersistenceRequired();
    }

    // ---- decor fingerprint (has a builder changed the entities, as opposed to a mob wandering?) ----

    /**
     * The entity types whose position is an authoring decision rather than a mob's own business. Only
     * these count towards the fingerprint below: a villager pacing a carriage must not re-upload the
     * build every sweep, but hanging a new item frame is exactly the edit that has to reach the pool.
     * The vehicles a template carries ({@link TemplateDecor#VEHICLE_TYPES}) count for the same
     * reason: a boat dragged to the other side of the deck is an edit, and the only one that could
     * ever queue an upload for it is this.
     */
    private static final Set<String> DECOR_TYPES = Stream.concat(
            Stream.of(
                "minecraft:armor_stand",
                "minecraft:item_frame",
                "minecraft:glow_item_frame",
                "minecraft:painting",
                "minecraft:end_crystal"),
            TemplateDecor.VEHICLE_TYPES.stream())
        .collect(Collectors.toUnmodifiableSet());

    /**
     * A cheap value summarising which decor entities stand where in a carriage. The shared-carriage sweep
     * compares the LIVE value ({@link #liveDecorFingerprint}) against the one last uploaded to notice an
     * entity-only edit — placing an armor stand changes no block, so nothing else would ever queue an
     * upload for it. Positions are rounded to a third of a block, which is finer than any deliberate
     * reposition and coarser than float drift. What an item frame holds, and how it is turned, counts too.
     */
    public static long decorFingerprint(ListTag ents) {
        long h = SEED;
        if (ents == null) return h;
        for (int i = 0; i < ents.size(); i++) {
            CompoundTag e = ents.getCompound(i);
            String id = e.getString("id");
            if (!DECOR_TYPES.contains(id)) continue;
            ListTag p = e.getList("p", Tag.TAG_DOUBLE);
            CompoundTag n = e.getCompound("n");
            h = mix(h, id, e.getString("dn"), framed(n.getCompound("Item"), n.getByte("ItemRotation")),
                    p.size() >= 3 ? new double[]{p.getDouble(0), p.getDouble(1), p.getDouble(2)} : new double[3]);
        }
        return h;
    }

    /**
     * The same fingerprint computed from the LIVE carriage without serialising anything — the sweep runs
     * this every 30s per shared carriage, so it must stay a position read, not a capture. The one thing
     * it serialises is the item in a filled frame.
     */
    public static long liveDecorFingerprint(SableManagedShip ship, ServerLevel level, BlockPos origin,
                                            CarriageDims dims) {
        long h = SEED;
        for (Entity entity : candidates(level, ship)) {
            if (entity == null) continue;
            // Type first, capturability second — the two are AND-ed either way, so the fingerprint is
            // unchanged. The box is full of contents mobs and dropped items on a lived-in carriage, and
            // isCapturable walks each one's passenger list; only the handful of decor entities ever
            // needed that work done.
            String id = typeId(entity);
            if (!DECOR_TYPES.contains(id)) continue;
            if (!isCapturable(entity, Rule.DRIFTING)) continue;
            double[] offset = footprintOffset(ship, origin, dims, entity);
            if (offset == null) continue;
            String name = entity.getCustomName() == null ? "" : entity.getCustomName().getString();
            h = mix(h, id, name, framed(entity), offset);
        }
        return h;
    }

    /** What a live item frame shows, hashed as {@link #framed(CompoundTag, int)} hashes a captured one. */
    private static int framed(Entity entity) {
        if (!(entity instanceof ItemFrame frame) || frame.getItem().isEmpty()) return 0;
        if (!(frame.getItem().save(frame.registryAccess()) instanceof CompoundTag item)) return 0;
        LiveEyeUploads.restorePending(item); // as an upload does
        return framed(item, frame.getRotation());
    }

    /** The item in a frame and its rotation as one number; 0 for an empty frame and for any other decor. */
    private static int framed(CompoundTag item, int rotation) {
        return item.isEmpty() ? 0 : 31 * item.hashCode() + rotation;
    }

    private static final long SEED = 1125899906842597L;

    /**
     * Order-independent mixing (XOR of per-entity hashes): the live scan and a captured list enumerate the
     * same entities in different orders, and a fingerprint that disagreed with itself over ordering would
     * re-upload the carriage on every single sweep.
     */
    private static long mix(long acc, String id, String name, int framed, double[] pos) {
        long h = id.hashCode();
        h = 31 * h + name.hashCode();
        h = 31 * h + framed;
        for (double v : pos) h = 31 * h + Math.round(v * 3.0);
        return acc ^ (h * 0x9E3779B97F4A7C15L);
    }

    /** Every entity id in a captured list, for logs and tests. */
    public static List<String> idsOf(ListTag ents) {
        List<String> ids = new ArrayList<>();
        if (ents == null) return ids;
        for (int i = 0; i < ents.size(); i++) ids.add(ents.getCompound(i).getString("id"));
        return ids;
    }
}
