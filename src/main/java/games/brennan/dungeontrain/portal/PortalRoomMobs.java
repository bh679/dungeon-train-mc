package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriagePets;
import games.brennan.dungeontrain.train.TrainMembership;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The mobs a portal room's variant sidecar asks for — spawning them, and taking them away again.
 *
 * <p>Room mobs used to be dropped with a warning, and the reason was sound: a portal room
 * <b>repeats</b>. The tiling window is Chebyshev radius 5 — 121 copies — and it has no memory, so
 * walking back over ground you left re-stamps it. Spawning per stamp with nothing removing them again
 * is not a burst but a leak: every mob is {@code setPersistenceRequired()}, so none ever despawn. A
 * room with two mob cells at a one-in-eleven roll works out around two hundred of them per hundred
 * rooms walked, climbing for as long as anyone keeps walking.</p>
 *
 * <p>So spawning is only half of it, and this class owns both halves — {@link #spawn} when a copy is
 * stamped, {@link #sweepVolume} when it retires. Keeping them together is the point: they are one
 * invariant, and splitting them across two files is how the second one gets forgotten.</p>
 *
 * <p><b>Retiring sweeps; relocating carries.</b> {@code PortalClear.isLoose} deliberately spares
 * mobs, because a structure that moves should take its occupants with it — {@link #reapPair} then
 * takes only what the room itself authored, so the villager or pet a player led in is carried across.
 * A copy falling out of the window is the other event entirely: its floor is deleted and nothing is
 * built to replace it, so it should leave nothing behind at all. Hence a separate sweep here rather
 * than a widened {@code isLoose}, and hence the two having different rules about what they take.</p>
 */
public final class PortalRoomMobs {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Most authored mobs one portal structure may have alive at once.
     *
     * <p>The window bounds this on its own for a sanely-weighted room — a full 121 copies of a room
     * with two one-in-eleven cells is about twenty mobs. This is the backstop for a room that is not
     * sanely weighted: a cell at weight 1 against nothing else spawns in <i>every</i> copy. Refusals
     * are logged rather than silent, because a room quietly holding fewer mobs than it was authored
     * with looks like the spawn is broken again.</p>
     */
    public static final int MAX_LIVE_PER_STRUCTURE = 64;

    /** Which portal pair placed this mob — the pair's entry carriage index. */
    private static final String NBT_PAIR = "DungeonTrainPortalPair";
    /**
     * Which copy of the room placed it. Provenance rather than a rule — a retiring copy sweeps its
     * whole volume now ({@link #sweepVolume}) — but the copy that spawned a mob is the first thing
     * worth knowing when one turns up somewhere it should not have, and it is one {@code /data get
     * entity} away.
     */
    private static final String NBT_TILE_X = "DungeonTrainPortalTileX";
    private static final String NBT_TILE_Z = "DungeonTrainPortalTileZ";

    /**
     * On a pet that came with the room, from its template or another player's world: whether it sat then.
     * It is the room's until its owner tells it to do otherwise ({@link #isRoomsOwnPet}).
     */
    private static final String NBT_ROOMS_PET = "DungeonTrainPortalRoomsPet";

    /** How far past its structure a room's own mob is still looked for: a vex flies through the walls. */
    private static final double STRAY_REACH = 32.0;

    private PortalRoomMobs() {}

    /**
     * Put one authored mob into a copy of the room.
     *
     * <p>The spawn itself is {@link CarriageContentsPlacer#spawnVariantMob}, unchanged — it already
     * builds the entity from the cell's NBT, gives it a fresh UUID, applies DT's contents tag, rolls
     * a slime's size, calls {@code finalizeSpawn} and makes it persistent. Two things follow from
     * reusing it rather than writing a second spawner:</p>
     *
     * <ul>
     *   <li>it spawns as {@code MobSpawnType.SPAWN_EGG}, which {@link PortalRoomSpawnGuard} does not
     *       cancel — the guard's rule is "nothing arrives here on its own", and this did not;</li>
     *   <li>it goes through the gentle-onboarding hostile gate like a carriage mob — except for a
     *       Test-the-Carriage stamp ({@link PortalTestSession#isTestStamp}), which spawns as
     *       authored, and it returns {@code false} for a hostile that gate withheld, so a stamp
     *       never logs or counts a mob it did not place;</li>
     *   <li>the mob carries {@code contentsTagFor(pairKey)}, so everything that already asks "is this
     *       one of ours" answers yes — the train's runway sweep spares it, difficulty scales it
     *       against that point on the track, and {@code clearIntruders} leaves it standing.</li>
     * </ul>
     *
     * <p>{@code pairKey} is the pair's entry carriage index, which is what makes the difficulty
     * scaling land somewhere meaningful rather than on an invented index.</p>
     *
     * @return whether a mob was actually placed
     */
    public static boolean spawn(ServerLevel level, BlockPos worldPos, VariantState picked,
                                int pairKey, PortalRoomTiling.Tile tile, long seed, int liveCount) {
        if (picked == null || !picked.isMob()) return false;

        if (!withinCap(liveCount)) {
            LOGGER.info("[DungeonTrain] Portal pair {} already holds {} authored mobs — not spawning"
                    + " '{}' at {}. Lower the mob cells' weights if the room should be this busy.",
                pairKey, liveCount, picked.entityId(), worldPos);
            return false;
        }

        // A test carriage spawns as authored: the author is checking their build, and the
        // gentle-onboarding ramp — which reads their zero carriages travelled as the opening stretch
        // of a run — would otherwise withhold every hostile in it and leave the cells empty.
        boolean asAuthored = PortalTestSession.isTestStamp(pairKey);
        if (!CarriageContentsPlacer.spawnVariantMob(level, worldPos, picked, pairKey, seed, asAuthored)) {
            return false;
        }

        // Mark which copy placed it. The contents tag says "DT put this here"; these say WHICH copy,
        // which is what lets one retiring copy reap its own mobs and leave its neighbour's alone.
        // Persistent data, so a copy retired after a reload still reaps correctly.
        for (Entity spawned : level.getEntities((Entity) null,
                new AABB(worldPos).inflate(1.0), e -> isUnmarkedRoomMob(e, pairKey))) {
            mark(spawned.getPersistentData(), pairKey, tile);
        }
        // Logged on success, not only on refusal. A room's mob cells are weighted rolls — two cells
        // at one-in-eleven means most stamps place nothing — so without this a run that spawned
        // nothing reads exactly like a run where the spawn is broken, which is the state this whole
        // change was fixing. The reap logs at debug; this is the one worth seeing by default.
        LOGGER.info("[DungeonTrain] Portal pair {} copy {},{} spawned '{}' at {}",
            pairKey, tile.x(), tile.z(), picked.entityId(), worldPos);
        return true;
    }

    /**
     * Claim what a copy's stamp just placed — its pictures, and the mobs the room was authored with.
     *
     * <p>{@link TemplateDecor} spawns a room's carried entities as part of the block stamp and hands
     * back no handle on what it made, so the mark is applied by looking for it — the same shape as
     * {@link #isUnmarkedRoomMob}, and narrow in the same way: only what a template carries, only
     * inside this copy's box, and only what carries no mark already, so a neighbouring copy's frame
     * that this box happens to touch is never re-claimed.</p>
     *
     * <p>Without this a room's pictures would be spawned once per copy and taken away never — the
     * reap is scoped by the mark, and an unmarked entity is invisible to it.</p>
     *
     * <h2>Mobs are capped here; pictures are not</h2>
     * <p>A room <b>repeats</b>: 121 copies in the window, so a room authored with five mobs is six
     * hundred persistent mobs, which is the leak this class exists to prevent. Authored mobs are held
     * to {@link #MAX_LIVE_PER_STRUCTURE} whether a variant cell rolled them ({@link #spawn}) or the
     * template carried them, so the two paths cannot add up to more than one of them alone would.
     * Anything over the line is discarded rather than left unmarked — an unmarked mob is one no reap
     * can ever see again.</p>
     *
     * <p>Pictures are exempt on purpose: they are inert, they do not path, and a room's decoration
     * disappearing at the far edge of the window is a visible hole in somebody's build.</p>
     *
     * @param liveCount  authored mobs this pair already holds — {@link #liveCount}'s answer
     * @param petsBefore {@link #petsIn} from just before a room was laid from its template or another
     *                   world, so an owned pet not among them came with it; null for this world's own room
     * @return how many were marked
     */
    public static int markDecor(ServerLevel level, BlockPos origin, Vec3i size, int pairKey,
                                PortalRoomTiling.Tile tile, int liveCount, @Nullable Set<UUID> petsBefore) {
        AABB box = new AABB(
            origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX(), origin.getY() + size.getY(), origin.getZ() + size.getZ());
        int marked = 0;
        int live = liveCount;
        int refused = 0;
        for (Entity entity : level.getEntities((Entity) null, box, e -> TemplateDecor.carried(e, TemplateDecor.Rule.ROOM))) {
            // Before the pair test: a pet out of another world may bring that world's mark along.
            if (petsBefore != null && CarriagePets.ownerOf(entity) != null && !petsBefore.contains(entity.getUUID())) {
                markRoomsPet(entity.getPersistentData(), CarriagePets.isSitting(entity));
            }
            if (entity.getPersistentData().contains(NBT_PAIR)) continue;
            if (entity instanceof LivingEntity) {
                if (!withinCap(live)) {
                    entity.discard();
                    refused++;
                    continue;
                }
                live++;
            }
            mark(entity.getPersistentData(), pairKey, tile);
            marked++;
        }
        if (refused > 0) {
            // Logged for the reason a refused variant-mob spawn is: a room quietly holding fewer mobs
            // than it was authored with looks exactly like a spawn that has stopped working.
            LOGGER.info("[DungeonTrain] Portal pair {} copy {},{} already holds {} authored mobs — "
                    + "{} of the room's own were not kept. Author fewer mobs into the room if it "
                    + "should be this busy.", pairKey, tile.x(), tile.z(), liveCount, refused);
        }
        return marked;
    }

    /**
     * Take away everything standing in a volume that is about to stop existing — a retiring room copy
     * or a retiring extra corridor.
     *
     * <p><b>The whole volume, not just what this copy placed.</b> The reap used to be scoped by the
     * copy's box <i>and</i> its {@code tile} mark, which left a mob that had walked one copy over
     * matched by neither: not by its birth tile, whose box it had left, and not by the tile it now
     * stood in, whose mark it did not carry. Every authored mob is
     * {@code setPersistenceRequired()}, so each one that slipped through was permanent — it lost its
     * floor with the copy and fell to the world floor to stand there for the life of the world. The
     * same held for anything that got in by another route: a mob led in, a minecart, an armour stand.
     * Retiring a copy deletes its floor either way, so leaving an entity behind only converts it into
     * a falling one.</p>
     *
     * <p><b>Position, not overlap.</b> Tile boxes abut, so an entity standing just inside the copy
     * next door has an AABB that touches this one. The query is by AABB because that is the index the
     * level offers; membership is then decided on the entity's own position, so a sweep takes only
     * what is really in the volume that is going.</p>
     *
     * <p><b>No pet is lost.</b> One the copy was saved with goes, and comes back with the copy. Any other
     * goes to its owner ({@link #leaving}).</p>
     *
     * <p><b>Players are never swept</b>, nor is anything in a stack a player is part of — the horse
     * they are riding, the boat they are in. A copy is only retired once nobody is within the tiling
     * window of it ({@code PortalRoomTiler#tick}), so this should never fire under anyone's feet;
     * it is the guard that keeps a bug there from being a fatal one.</p>
     *
     * @param what a short name for the retiring volume, for the log — the caller knows whether it is
     *             a room copy or a corridor
     * @param saved ids of the entities the volume was saved with, empty when it was not
     * @return how many were removed
     */
    public static int sweepVolume(ServerLevel level, BoundingBox box, int pairKey, String what, Set<UUID> saved) {
        List<Entity> standing = level.getEntities((Entity) null, AABB.of(box),
            e -> inside(box, e.getX(), e.getY(), e.getZ()));
        for (Entity entity : standing) {
            if (leavingOf(entity, saved) == Leaving.HOME) CarriagePets.sendHomeOrHold(level, entity, "a retiring " + what);
        }
        // Asked again: a pet that has left its boat is no longer a reason to keep the boat.
        List<Entity> doomed = level.getEntities((Entity) null, AABB.of(box),
            e -> inside(box, e.getX(), e.getY(), e.getZ()) && leavingOf(e, saved) == Leaving.SWEPT);
        for (Entity entity : doomed) {
            entity.discard();
        }
        if (!doomed.isEmpty()) {
            LOGGER.debug("[DungeonTrain] Portal pair {} {} retired — swept {} entities",
                pairKey, what, doomed.size());
        }
        return doomed.size();
    }

    /**
     * The entities one room or copy was saved with, and the box they were saved from.
     *
     * @param tile       which copy it is, {@link PortalRoomTiling.Tile#BASE} for the room itself
     * @param ids        the live entities the save holds; one it could not hold is not among them
     * @param ownBoxOnly whether laying it back drops what stood outside the box. A capture reaches
     *                   half a block past it; a copy is laid clipped, the base room is not
     */
    public record Saved(PortalRoomTiling.Tile tile, BlockPos origin, Vec3i size, Set<UUID> ids, boolean ownBoxOnly) {

        /** Whether laying this back puts a new copy of the entity {@code id}, standing there, in the world. */
        boolean holds(UUID id, double x, double y, double z) {
            return ids.contains(id) && (!ownBoxOnly || inside(BoundingBox.fromCorners(origin,
                origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1)), x, y, z));
        }
    }

    /**
     * Take away the entities {@code saved} will put back.
     *
     * <p>For a room that is saved and then left behind rather than carried: a structure being evicted,
     * and every one still standing when the server stops, whose entities the world saves as well. The
     * next stamp lays the saved ones, so an original left standing is a second one, gear and all.
     * Only what was really saved goes: a standing pet, one a player sits in, or one too large or too
     * many to save, stays, and so does one the save holds but no stamp lays back (an end crystal).
     * Its riders are saved inside it and laid back in it, so they go with it; one that is not
     * ({@link TemplateDecor#discardWithRiders}) is set down.</p>
     *
     * @return how many were removed
     */
    public static int discardSaved(ServerLevel level, Saved saved) {
        AABB reach = new AABB(saved.origin().getCenter(), saved.origin().offset(saved.size()).getCenter()).inflate(2.0);
        List<Entity> doomed = level.getEntities((Entity) null, reach,
            e -> TemplateDecor.carried(e, TemplateDecor.Rule.ROOM)
                && !hasPlayer(e)
                && saved.holds(e.getUUID(), e.getX(), e.getY(), e.getZ()));
        for (Entity entity : doomed) TemplateDecor.discardWithRiders(entity, TemplateDecor.Rule.ROOM);
        return doomed.size();
    }

    /**
     * Take away what this pair's template placed in every part of it that was <b>not</b> saved, for a
     * server that is stopping: the next stamp lays those parts from the template again, authored mobs
     * and pictures included, while the world would load the old ones back beside them. Needs nobody to
     * have been inside. A part that was saved keeps what is left in it: the save could not hold it.
     *
     * @return how many were removed
     */
    public static int reapUnsaved(ServerLevel level, BoundingBox box, int pairKey, Set<PortalRoomTiling.Tile> saved) {
        List<Entity> doomed = level.getEntities((Entity) null, AABB.of(box).inflate(STRAY_REACH),
            e -> isPairs(e, pairKey) && !saved.contains(markedTile(e.getPersistentData())));
        for (Entity entity : doomed) entity.discard();
        return doomed.size();
    }

    /**
     * Whether {@code entity} belongs with a player and not with the room it stands in: a pet that is not
     * sitting, a minion, a converted mob, or anything a player rides. No save holds one, so taking it
     * away with a room would lose it.
     */
    static boolean goesWithPlayer(Entity entity) {
        return hasPlayer(entity)
            || CarriagePets.isStandingPet(entity) && !isRoomsOwnPet(entity)
            || games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents.isConverted(entity);
    }

    private static boolean hasPlayer(Entity entity) {
        return entity.getRootVehicle().getSelfAndPassengers().anyMatch(part -> part instanceof Player);
    }

    /** What becomes of something standing in a volume that retires. */
    enum Leaving {
        /** Left alone: it is with a player, or finds its own way to one. */
        SPARED,
        /** Sent to its owner, or kept for them. */
        HOME,
        /** Taken with the volume. */
        SWEPT
    }

    /**
     * {@link Leaving}, on plain facts.
     *
     * @param follower a minion or a converted mob
     * @param pet      owned by a player, and not placed by the room itself
     * @param saved    the save holds it, so it comes back with the copy
     */
    static Leaving leaving(boolean withPlayer, boolean follower, boolean pet, boolean saved) {
        if (withPlayer || follower) return Leaving.SPARED;
        return pet && !saved ? Leaving.HOME : Leaving.SWEPT;
    }

    private static Leaving leavingOf(Entity entity, Set<UUID> saved) {
        return leaving(hasPlayer(entity),
            games.brennan.dungeonperks.perks.effects.warlock.minion.Minions.isMinion(entity)
                || games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents.isConverted(entity),
            CarriagePets.ownerOf(entity) != null && !isRoomsOwnPet(entity),
            saved.contains(entity.getRootVehicle().getUUID())); // a rider is saved inside what it rides
    }

    private static boolean isRoomsOwnPet(Entity entity) {
        return isRoomsOwnPet(entity.getPersistentData(), CarriagePets.isSitting(entity));
    }

    static void markRoomsPet(CompoundTag data, boolean sitting) {
        data.putBoolean(NBT_ROOMS_PET, sitting);
    }

    /** Marked, and still sitting or standing as it came: only its owner can change that. */
    static boolean isRoomsOwnPet(CompoundTag data, boolean sitting) {
        return data.contains(NBT_ROOMS_PET) && data.getBoolean(NBT_ROOMS_PET) == sitting;
    }

    /** The owned pets standing in a room box, for {@link #markDecor}. */
    static Set<UUID> petsIn(ServerLevel level, BlockPos origin, Vec3i size) {
        return level.getEntities((Entity) null, AABB.encapsulatingFullBlocks(origin, origin.offset(size)),
                e -> CarriagePets.ownerOf(e) != null)
            .stream().map(Entity::getUUID).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Send home the pets in a volume that is about to be saved and erased, and that no save can hold: the
     * ones not sitting. Before the save, because a boat with one aboard is not saved either.
     */
    public static void sendStandingPetsHome(ServerLevel level, BoundingBox box, String what) {
        sendPetsHome(level, box, what, pet -> !CarriagePets.isSitting(pet));
    }

    /** Send home every pet still standing in a volume whose saved entities have already been taken out. */
    public static void sendPetsHome(ServerLevel level, BoundingBox box, String what) {
        sendPetsHome(level, box, what, pet -> true);
    }

    private static void sendPetsHome(ServerLevel level, BoundingBox box, String what, Predicate<Entity> which) {
        for (Entity pet : level.getEntities((Entity) null, AABB.of(box),
                e -> e.isAlive() && inside(box, e.getX(), e.getY(), e.getZ()) && !TrainMembership.isOnTrain(e)
                    && leavingOf(e, Set.of()) == Leaving.HOME && which.test(e))) {
            CarriagePets.sendHomeOrHold(level, pet, what);
        }
    }

    /**
     * True when a position lies in {@code box}.
     *
     * <p>Split out and package-private so the seam rule can be tested without a world: two copies of a
     * room share a wall, and a sweep that took what was standing on the far side of it would empty the
     * room the player is walking back into.</p>
     */
    static boolean inside(BoundingBox box, double x, double y, double z) {
        return box.isInside(BlockPos.containing(x, y, z));
    }

    /**
     * Take away every mob this pair's room placed, in any copy of it.
     *
     * <p>{@link #sweepVolume}'s counterpart for a structure that is being <b>relocated</b> rather than
     * shedding one copy. The whole room is about to be erased and stamped again somewhere else, and
     * the stamp rolls a fresh set of authored mobs — so without this the old set is carried to the
     * new site by {@code carryStructureOccupants}, spared by {@code clearIntruders} for carrying DT's
     * contents tag, and left standing beside its own replacement, once per relocation.</p>
     *
     * <p>Scoped by the pair mark, so it takes only what this room authored: a villager or pet a
     * player led into the portal carries no mark and is carried across as before. A room's own animal
     * a player has tamed is theirs now ({@link #goesWithPlayer}).</p>
     *
     * @return how many were removed
     */
    public static int reapPair(ServerLevel level, BoundingBox box, int pairKey) {
        List<Entity> doomed = level.getEntities((Entity) null, AABB.of(box).inflate(STRAY_REACH),
            e -> isPairs(e, pairKey));
        for (Entity entity : doomed) {
            entity.discard();
        }
        if (!doomed.isEmpty()) {
            LOGGER.debug("[DungeonTrain] Portal pair {} relocating — reaped {} authored mobs", pairKey,
                doomed.size());
        }
        return doomed.size();
    }

    /** This pair's own, and not taken over by a player or led aboard the train. */
    private static boolean isPairs(Entity entity, int pairKey) {
        return markedPair(entity) == pairKey && !goesWithPlayer(entity) && !TrainMembership.isOnTrain(entity);
    }

    /** How many authored mobs this structure currently has standing, across every copy. */
    public static int liveCount(ServerLevel level, BoundingBox structureBox, int pairKey) {
        return level.getEntities((Entity) null, AABB.of(structureBox),
            e -> markedPair(e) == pairKey).size();
    }

    /** The pair that placed {@code entity}, or {@link Integer#MIN_VALUE} if DT's room did not. */
    private static int markedPair(Entity entity) {
        if (entity instanceof Player) return Integer.MIN_VALUE;
        return markedPair(entity.getPersistentData());
    }

    // ---------- the marks, as plain NBT ----------
    //
    // Split out from the entity so the reap rule can be tested without a world. It is the whole
    // correctness of the reap — a copy must take its own mobs and leave its neighbour's — and that
    // is exactly the kind of off-by-one an in-game pass is bad at noticing.

    /** Record that this pair's copy {@code tile} placed the entity carrying {@code data}. */
    static void mark(CompoundTag data, int pairKey, PortalRoomTiling.Tile tile) {
        data.putInt(NBT_PAIR, pairKey);
        data.putInt(NBT_TILE_X, tile.x());
        data.putInt(NBT_TILE_Z, tile.z());
    }

    /** The pair named in {@code data}, or {@link Integer#MIN_VALUE} if it carries no mark. */
    static int markedPair(CompoundTag data) {
        return data.contains(NBT_PAIR) ? data.getInt(NBT_PAIR) : Integer.MIN_VALUE;
    }

    /** The copy named in {@code data}; only meaningful on something {@link #markedPair} knows. */
    static PortalRoomTiling.Tile markedTile(CompoundTag data) {
        return new PortalRoomTiling.Tile(data.getInt(NBT_TILE_X), data.getInt(NBT_TILE_Z));
    }

    /** Whether another authored mob may be added to a structure already holding {@code liveCount}. */
    static boolean withinCap(int liveCount) {
        return liveCount < MAX_LIVE_PER_STRUCTURE;
    }

    /**
     * A mob this pair just spawned that has not been marked with its copy yet.
     *
     * <p>Narrow on purpose: {@code spawnVariantMob} gives no handle on what it created, so the mark
     * is applied by looking for it. Requiring the pair's contents tag and the absence of a mark keeps
     * that from touching a mob an earlier copy already claimed.</p>
     */
    private static boolean isUnmarkedRoomMob(Entity entity, int pairKey) {
        if (entity instanceof Player) return false;
        if (entity.getPersistentData().contains(NBT_PAIR)) return false;
        return entity.getTags().contains(CarriageContentsPlacer.contentsTagFor(pairKey));
    }
}
