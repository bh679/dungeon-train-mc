package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.CarriedStaticEntityPacket;
import games.brennan.dungeontrain.ship.CarriageBoxIndex;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.ResidentCarriageBoxes;
import games.brennan.dungeontrain.ship.Shipyards;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Carries "static" carriage-contents entities with their moving carriage.
 *
 * <p><b>Why this exists.</b> Sable binds an entity to a moving sub-level only through per-tick
 * hooks injected into {@code Entity.move} and {@code Entity.tick} (its collision sweep records a
 * plot position; a second hook re-anchors the entity to the sub-level's pose each tick). End
 * Crystals override {@code tick()} without calling
 * {@code super.tick()} and never call {@code move()} at all, so <b>none of Sable's carry hooks ever
 * run for them</b> — they sit at their spawn coordinate while the carriage drives away. The player
 * sees the crystal "left behind" by the train.</p>
 *
 * <p><b>What this does.</b> DT re-anchors them itself, once per server tick, through the
 * {@link ManagedShip} abstraction: resolve the carriage that owns the entity's fixed spawn
 * <i>shipyard</i> coordinate ({@link Shipyards#of}{@code .findAt}) and set the entity's world
 * position to {@link ManagedShip#shipToWorld} of that coordinate — exactly Sable's own anchor
 * formula. The anchor coordinate is the spawn shipyard position {@link CarriageContentsPlacer}
 * already persists on every contents entity ({@link CarriageContentsPlacer#NBT_SPAWN_SHIPYARD_X}
 * etc.), so this survives save / reload with no new on-disk state.</p>
 *
 * <p><b>Networking / client render.</b> The server position keeps game state correct (persistence,
 * collision, staying in loaded chunks near the train), but the <i>client</i> does not learn the
 * ride from per-entity position packets — that channel interpolates out of phase with Sable's
 * sub-level-pose packets and the crystal shimmers. Instead, on {@code PlayerEvent.StartTracking} we
 * send the tracking client the entity's constant plot coordinate ({@link CarriedStaticEntityPacket}),
 * and {@link games.brennan.dungeontrain.client.ClientCarriedStatics} positions the entity each client
 * tick from the same sub-level pose that draws the blocks — phase-locked, no shimmer.</p>
 *
 * <p><b>Membership.</b> The tracked set is a per-dimension {@code UUID -> shipyard-pos} map,
 * populated on {@link EntityJoinLevelEvent}, which fires both for the fresh spawn and whenever the
 * entity is loaded from disk again. An entity whose chunk only goes to sleep (players moved away, the
 * chunk is not unloaded yet) is different: it leaves with an {@link EntityLeaveLevelEvent} that has no
 * removal reason, and wakes with no join event. It therefore stays registered, and an entry is only
 * dropped once its entity has been removed ({@link #endsCarry}, {@link #isOver}). Two things get tracked: DT's own contents entities (which carry a
 * contents tag and a spawn anchor from {@link CarriageContentsPlacer}) and armor stands a
 * <i>player</i> places inside a carriage, adopted on the spot by {@link #adoptPlacedDecor}. Decor
 * placed in the plain world resolves to no carriage and is never touched.</p>
 *
 * <p><b>Cost.</b> {@link #onLevelTick} walks only this registry, never the level — O(tracked static
 * contents entities), single digits in practice and zero when no such decor exists. Entities on
 * culled carriages resolve to {@code null} and are skipped.</p>
 *
 * <p><b>Hanging entities are not carried.</b> Item frames and paintings don't move themselves either, but
 * Sable keeps them in the carriage's plot and draws them on the carriage from there, steady. Carrying one
 * breaks it: it snaps to whole blocks, so it jitters as the train moves, and its wall check then reads
 * the world beside the track, finds no wall, and drops it within 5 seconds. One that an older build
 * carried, and saved out in the world, is put back on its wall once ({@link #onLevelTick}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrainStaticContentsCarrier {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Per-dimension {@code UUID -> carried entity}. Keyed by dimension because entity
     * UUIDs are unique per save but an entity lives in exactly one level at a time; keying keeps
     * {@link #onLevelTick} from probing another dimension's entities.
     */
    private static final Map<ResourceKey<Level>, Map<UUID, Carried<Entity>>> TRACKED = new ConcurrentHashMap<>();

    /**
     * One carried entity and its constant plot coordinate. The link is weak so a world that has been
     * closed is never kept in memory by this registry.
     */
    record Carried<T>(Vector3d plotPos, WeakReference<T> entity) {
        Carried(Vector3d plotPos, T entity) {
            this(plotPos, new WeakReference<>(entity));
        }
    }

    /**
     * Persistent marker written by {@link #adoptPlacedDecor} on a decoration a player hung inside a
     * carriage. Distinguishes an adopted armor stand — which this class carries — from one DT's own
     * {@link CarriageContentsPlacer} spawned, which carries the same anchor keys but is left to
     * Sable. Crystals don't need it: their type alone says they must be carried.
     */
    private static final String NBT_PLACED_DECOR = "DungeonTrainPlacedDecor";

    /**
     * How far below a crystal's feet to probe for the block it was placed on. Vanilla spawns it at
     * the top face of that block; half a block down lands inside it whatever the float drift.
     */
    private static final double CRYSTAL_BASE_PROBE = 0.5;

    private TrainStaticContentsCarrier() {}

    /**
     * True for the entity classes whose {@code tick()} never reaches Sable's carry hooks and that Sable
     * does not keep in the plot — End Crystals, mainly. Kept as one predicate so the carried
     * set is easy to widen if another static content type surfaces the same bug.
     */
    private static boolean isCarriableType(Entity entity) {
        return entity instanceof EndCrystal || isCushion(entity)
            || entity instanceof games.brennan.dungeontrain.train.chatplant.PlantTagEntity;
    }

    /**
     * Whether a hanging entity is away from the plot spot it was hung at, as a build that still carried
     * them left it. Half a block, because a hanging entity only ever moves by whole ones.
     */
    static boolean isOffItsWall(double x, double y, double z, Vector3d anchor) {
        return anchor.distanceSquared(x, y, z) > 0.25;
    }

    /**
     * VanillaBackport's cushion: a {@code BlockAttachedEntity} that, like a crystal, never
     * calls {@code move()}, so Sable does not carry it. Matched by type id, not class.
     */
    private static boolean isCushion(Entity entity) {
        return games.brennan.dungeontrain.editor.VariantCushions.ID.equals(
            net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    /**
     * True for a cushion DT put on a carriage and carries with it. Its block-below check reads the
     * world where it is drawn, which on a moving carriage is thin air (the floor is in the plot), so
     * {@code TributeRoomDecorSurvivesMixin} answers the check for it.
     */
    public static boolean isCarriedCushion(Entity entity) {
        if (!isCushion(entity) || !(entity.level() instanceof ServerLevel level)) return false;
        Map<UUID, Carried<Entity>> byUuid = TRACKED.get(level.dimension());
        return byUuid != null && byUuid.containsKey(entity.getUUID());
    }

    /**
     * True for a decoration a <em>player</em> can place on a carriage and expect to ride along.
     *
     * <p>Armor stands only, for now. They tick, so Sable's carry hooks would ordinarily run — but
     * Sable tags {@code minecraft:armor_stand} into {@code sable:retain_in_sub_level}, which means
     * it deliberately does <em>not</em> kick a stand out of the plot into world space when one
     * spawns there. DT carries it instead.</p>
     *
     * <p>Paintings and item frames are retained by the same Sable tag (via
     * {@code #sable:wall_entities}) and are left there on purpose: see the class note.</p>
     */
    private static boolean isAdoptableType(Entity entity) {
        return entity instanceof ArmorStand;
    }

    /** True if {@code entity} carries a {@link CarriageContentsPlacer#DT_CONTENTS_TAG_PREFIX} tag. */
    private static boolean hasContentsTag(Entity entity) {
        for (String tag : entity.getTags()) {
            if (tag.startsWith(CarriageContentsPlacer.DT_CONTENTS_TAG_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        boolean contentsType = isCarriableType(entity);
        boolean hanging = entity instanceof HangingEntity;
        if (!contentsType && !hanging && !isAdoptableType(entity)) return;

        CompoundTag persistent = entity.getPersistentData();
        double x = persistent.getDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X);
        double y = persistent.getDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y);
        double z = persistent.getDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z);

        if (hanging) {
            if ((x == 0.0 && y == 0.0 && z == 0.0)
                || !isOffItsWall(entity.getX(), entity.getY(), entity.getZ(), new Vector3d(x, y, z))) return;
            track(level, entity, new Vector3d(x, y, z)); // until onLevelTick has put it back
            return;
        }

        // (0,0,0) means no anchor was ever persisted — a contents entity from before the spawn NBT
        // existed (nothing to anchor to), or a stand or crystal a player just placed on a carriage.
        if (x == 0.0 && y == 0.0 && z == 0.0) {
            if (hasContentsTag(entity)) return;
            Vector3d adopted;
            if (entity instanceof EndCrystal) {
                // Only a fresh placement can be a player's: a crystal loaded from disk with no
                // anchor is ordinary world decor (End spikes) and must not cost a carriage scan.
                if (event.loadedFromDisk()) return;
                adopted = adoptPlacedCrystal(level, entity);
            } else if (contentsType) {
                return;
            } else {
                adopted = adoptPlacedDecor(level, entity);
            }
            if (adopted == null) return;
            x = adopted.x;
            y = adopted.y;
            z = adopted.z;
        } else if (!contentsType && !persistent.getBoolean(NBT_PLACED_DECOR)) {
            // An anchored armor stand DT spawned itself (CarriageContentsPlacer writes the same
            // anchor keys on every contents entity). Those are Sable's business, not the carrier's —
            // only stands this class adopted at placement are carried.
            return;
        }

        track(level, entity, new Vector3d(x, y, z));
    }

    private static void track(ServerLevel level, Entity entity, Vector3d plotPos) {
        TRACKED.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>())
            .put(entity.getUUID(), new Carried<>(plotPos, entity));
    }

    /**
     * Adopt an armor stand a <em>player</em> just placed inside a carriage, so it rides with the
     * train the way DT's own carriage contents do.
     *
     * <p>Sable runs block placement — and the entity spawns vanilla's placement code does alongside
     * it — in the carriage's <i>plot</i> coordinate space, so the stand is created at the plot
     * coordinate of the block face the player clicked. Being a retained type
     * (see {@link #isAdoptableType}) it is then left there, in a region no player is near: the
     * placement succeeds and the stand is nowhere to be seen.</p>
     *
     * <p>The fix is to give it the same anchor DT's own decor gets: the plot coordinate it was
     * placed at <em>is</em> the shipyard coordinate the carrier wants, so persist it under the same
     * {@link CarriageContentsPlacer#NBT_SPAWN_SHIPYARD_X} keys and let the existing per-tick
     * re-anchor, the {@code StartTracking} packet and {@code ClientCarriedStatics} do the rest.
     * Persisting is what makes it survive a carriage cull or a world reload: by then the carrier has
     * moved the entity into world space, so this lookup would no longer find a carriage.</p>
     *
     * <p>Returns {@code null} — leaving the stand entirely alone — unless the spawn position
     * resolves to a live carriage, so one placed on plain ground keeps its vanilla behaviour.</p>
     */
    @Nullable
    private static Vector3d adoptPlacedDecor(ServerLevel level, Entity entity) {
        Vector3d plotPos = new Vector3d(entity.getX(), entity.getY(), entity.getZ());
        ManagedShip ship = Shipyards.of(level).findAt(BlockPos.containing(plotPos.x, plotPos.y, plotPos.z));
        if (ship == null || !ship.isResident()) return null;

        // Welded decor, per design: the carrier owns this entity's position from here on, so leave
        // it nothing to fight. Otherwise the stand spends every tick falling and being yanked back.
        entity.setNoGravity(true);
        return persistAnchor(entity, plotPos, ship);
    }

    /**
     * Adopt an End Crystal a <em>player</em> just placed on obsidian or bedrock on a carriage.
     *
     * <p>Unlike an armor stand, a crystal is not a Sable-retained type, so by the time it joins the
     * level Sable has already kicked it out of the plot to the matching <i>world</i> point — where,
     * never ticking {@code move()}, it then stays while the train drives off. Map that world point
     * back into the carriage that is under it and anchor it there.</p>
     *
     * <p>A plot position is still accepted first, in case Sable ever stops kicking on add. A
     * carriage is only taken when the plot block under the crystal is one a crystal can be placed
     * on, so one set down beside a passing train is left alone.</p>
     */
    @Nullable
    private static Vector3d adoptPlacedCrystal(ServerLevel level, Entity entity) {
        Vector3d pos = new Vector3d(entity.getX(), entity.getY(), entity.getZ());
        ManagedShip plotShip = Shipyards.of(level).findAt(BlockPos.containing(pos.x, pos.y, pos.z));
        if (plotShip != null && plotShip.isResident()) {
            return persistAnchor(entity, pos, plotShip);
        }

        CarriageBoxIndex<ManagedShip> boxes = ResidentCarriageBoxes.forTick(level);
        if (!boxes.mayContain(pos.x, pos.y, pos.z)) return null;
        for (int i = boxes.nextCandidate(pos.x, pos.y, pos.z, 0); i >= 0;
             i = boxes.nextCandidate(pos.x, pos.y, pos.z, i + 1)) {
            ManagedShip ship = boxes.handle(i);
            // worldToShip mutates its argument; keep pos for the next candidate.
            Vector3d plotPos = ship.worldToShip(new Vector3d(pos));
            BlockPos base = BlockPos.containing(plotPos.x, plotPos.y - CRYSTAL_BASE_PROBE, plotPos.z);
            ManagedShip owner = Shipyards.of(level).findAt(base);
            if (owner == null || owner.id() != ship.id()) continue;
            BlockState below = level.getBlockState(base);
            if (below.is(Blocks.OBSIDIAN) || below.is(Blocks.BEDROCK)) {
                return persistAnchor(entity, plotPos, ship);
            }
        }
        return null;
    }

    /**
     * Persist {@code plotPos} as {@code entity}'s carriage anchor under the same keys
     * {@link CarriageContentsPlacer} writes, so the per-tick re-anchor, the client packet and a
     * reload all treat an adopted entity exactly like DT's own contents.
     */
    private static Vector3d persistAnchor(Entity entity, Vector3d plotPos, ManagedShip ship) {
        CompoundTag persistent = entity.getPersistentData();
        persistent.putBoolean(NBT_PLACED_DECOR, true);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, plotPos.x);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, plotPos.y);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, plotPos.z);

        LOGGER.info("[DungeonTrain] StaticContents: adopted player-placed {} at plot {} on carriage {}",
            entity.getType().getDescriptionId(), plotPos, ship.id());
        return plotPos;
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Map<UUID, Carried<Entity>> byUuid = TRACKED.get(level.dimension());
        if (byUuid == null) return;
        Entity entity = event.getEntity();
        byUuid.computeIfPresent(entity.getUUID(),
            (id, carried) -> endsCarry(carried, entity, entity.getRemovalReason()) ? null : carried);
    }

    /**
     * Whether {@code leaving}'s leave event ends the carry. Not when it has no removal reason: its chunk
     * only went to sleep, and it wakes with no join event to register it again. Not when the entry
     * belongs to another copy, loaded under the same UUID since.
     */
    static <T> boolean endsCarry(Carried<T> carried, T leaving, @Nullable Entity.RemovalReason reason) {
        return reason != null && carried.entity().refersTo(leaving);
    }

    /**
     * Whether an entry whose entity the level cannot find is finished. A sleeping entity that is then
     * unloaded gets no second leave event, so this is where its entry goes.
     */
    private static boolean isOver(Carried<Entity> carried) {
        Entity entity = carried.entity().get();
        return entity == null || entity.isRemoved();
    }

    /**
     * When a player starts tracking a carried static entity, hand them its constant plot coordinate
     * so their client can position it from the carriage's synced sub-level pose. Fires once per
     * player per entity and re-fires on reload / re-entering range, which is exactly when the client
     * needs (or needs to refresh) the mapping.
     */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getTarget();
        if (target instanceof HangingEntity) return; // about to go back to its plot, where Sable draws it
        Map<UUID, Carried<Entity>> byUuid = TRACKED.get(player.level().dimension());
        if (byUuid == null) return;
        Carried<Entity> carried = byUuid.get(target.getUUID());
        if (carried == null) return;
        Vector3d plotPos = carried.plotPos();
        PacketDistributor.sendToPlayer(player,
            new CarriedStaticEntityPacket(target.getId(), plotPos.x, plotPos.y, plotPos.z));
    }

    /**
     * Re-anchor every tracked static contents entity in {@code level} to its carriage on the server
     * (keeps persistence, collision and chunk-tracking correct). The client renders the ride itself
     * from the sub-level pose (see {@link games.brennan.dungeontrain.client.ClientCarriedStatics}),
     * so this deliberately does <b>not</b> network the position. Called once per server tick from
     * {@link games.brennan.dungeontrain.event.TrainTickEvents}. No-op when the dimension has no
     * tracked entities.
     */
    public static void onLevelTick(ServerLevel level) {
        Map<UUID, Carried<Entity>> byUuid = TRACKED.get(level.dimension());
        if (byUuid == null || byUuid.isEmpty()) return;

        for (Map.Entry<UUID, Carried<Entity>> e : byUuid.entrySet()) {
            Entity entity = level.getEntity(e.getKey());
            if (entity == null) {
                // Asleep with its chunk: keep the entry, nothing registers it again when it wakes. Unloaded
                // since: drop it, loading from disk fires join again.
                if (isOver(e.getValue())) byUuid.remove(e.getKey(), e.getValue());
                continue;
            }
            Vector3d shipyardPos = e.getValue().plotPos();
            // findAt takes the fixed shipyard coordinate and returns the carriage that owns it —
            // internally Sable's getContaining, the same lookup Sable uses for the entities it does
            // carry. Null when that carriage is culled/removed; leave the entity put until it reloads.
            ManagedShip ship = Shipyards.of(level).findAt(
                BlockPos.containing(shipyardPos.x, shipyardPos.y, shipyardPos.z));
            if (ship == null || !ship.isResident()) continue;

            if (entity instanceof HangingEntity) {
                entity.setPos(shipyardPos.x, shipyardPos.y, shipyardPos.z);
                byUuid.remove(e.getKey(), e.getValue());
                continue;
            }

            // shipToWorld mutates the passed vector, so hand it a throwaway copy and keep the stored
            // shipyard coordinate intact for next tick.
            Vector3d world = ship.shipToWorld(new Vector3d(shipyardPos));
            if (samePos(entity, world)) continue;

            // Server-side truth only; the client positions its own copy from the sub-level pose.
            entity.setPos(world.x, world.y, world.z);
        }
    }

    /** Skip the setPos + packet when the entity is already within a hair of its target. */
    private static boolean samePos(Entity entity, Vector3d target) {
        double dx = entity.getX() - target.x;
        double dy = entity.getY() - target.y;
        double dz = entity.getZ() - target.z;
        return dx * dx + dy * dy + dz * dz < 1.0e-6;
    }
}
