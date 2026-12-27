package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.ExtraHostileCurve;
import games.brennan.dungeontrain.difficulty.ExtraHostilePool;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.provenance.ProvenanceScope;
import games.brennan.dungeontrain.ship.ManagedShip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.TrialSpawnerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Gives a room that came out with no hostile mob a {@link #CHANCE_PERCENT}% chance of one, weaker than the room:
 * {@link ExtraHostileCurve} sets the level its gear and buffs are rolled at, {@link ExtraHostilePool} the mob.
 *
 * <p>Runs once per carriage group, right after the group's own mobs are in, so it judges what really spawned and
 * not what the template might have rolled. The roll is seeded by world and carriage, so a room always answers the
 * same way at a given level. The mob only ever stands in air. Rooms where a villager or trader spawned are left alone: most extras are zombies.</p>
 *
 * <p>Leased community builds never reach this: they have neither kind of pending record, and a mob added to one
 * could be uploaded into its author's build.</p>
 */
public final class ExtraHostileSpawner {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int CHANCE_PERCENT = 25;

    /** Slimes come small or the next size up, like the ones that open a run. */
    private static final int SLIME_MAX_SIZE = 2;

    /** Decorrelates this roll from every other {@code (seed, carriage)} roll. */
    private static final long SALT = 0x7E57_A40B_1E25L;

    private static final String CREAKING_HEART_PATH = "creaking_heart";

    private ExtraHostileSpawner() {}

    /** One room to judge: its box in shipyard coords and the carriages whose tags its mobs may carry. */
    record Room(BlockPos origin, CarriageDims dims, int carriageIndex, int carriages) {}

    /** What already stands in a room, as far as the extra mob cares. */
    record Occupants(boolean hostile, boolean villager, boolean hostileBlock) {
        boolean allowsExtra() {
            return !hostile && !villager && !hostileBlock;
        }
    }

    static void spawnForGroup(ServerLevel level, TrainTransformProvider provider, ManagedShip ship,
                              PendingContentsEntitySpawn[] contents, PendingWholeDecorSpawn[] whole) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) return;
        if (DifficultyProgression.onboardingStageFor(level) == DifficultyProgression.OnboardingStage.NO_HOSTILES) return;
        if (PortalCarriageSelection.isPortalGroup(level, provider.getPIdx())) return;
        long seed = PortalCarriageSelection.generationSeed(level);
        for (Room room : roomsOf(contents, whole, provider.dims())) {
            try {
                ProvenanceScope.run(room.carriageIndex(), () -> rollRoom(level, ship, room, seed));
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Extra hostile failed for pIdx={} origin={}",
                    room.carriageIndex(), room.origin(), e);
            }
        }
    }

    /** Each enclosed room of the group once: a full or half carriage has both kinds of record for one room. */
    private static List<Room> roomsOf(PendingContentsEntitySpawn[] contents, PendingWholeDecorSpawn[] whole,
                                      CarriageDims dims) {
        List<Room> rooms = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        if (contents != null) {
            for (PendingContentsEntitySpawn p : contents) {
                if (p == null || !seen.add(p.carriageIndex()) || isFlatbed(p.variant())) continue;
                rooms.add(new Room(p.shipyardOrigin(), CarriagePlacer.variantDims(p.variant(), p.dims()),
                    p.carriageIndex(), 1));
            }
        }
        if (whole != null) {
            for (PendingWholeDecorSpawn p : whole) {
                if (p == null || !seen.add(p.firstCarriagePIdx())) continue;
                int carriages = Math.max(1, p.carriages());
                rooms.add(new Room(p.shipyardOrigin(),
                    CarriageDims.clamp(dims.length() * carriages, dims.width(), dims.height()),
                    p.firstCarriagePIdx(), carriages));
            }
        }
        return rooms;
    }

    private static boolean isFlatbed(CarriageVariant variant) {
        return variant instanceof CarriageVariant.Builtin b && b.type() == CarriagePlacer.CarriageType.FLATBED;
    }

    private static void rollRoom(ServerLevel level, ManagedShip ship, Room room, long seed) {
        if (CarriageTestSession.isTestStamp(room.carriageIndex())) return;
        RandomSource rng = rollFor(seed, room.carriageIndex());
        if (!rollsExtra(rng)) return;
        // The run's level, which the room's ordinary mobs are geared at, not the room's place on the train: a
        // death starts the run again from 0 wherever on the train it goes on.
        int roomLevel = DifficultyProgression.currentTier(level);
        int spawnLevel = ExtraHostileCurve.spawnLevel(roomLevel, rng);
        if (spawnLevel == ExtraHostileCurve.NONE) return;
        String id = ExtraHostilePool.pick(spawnLevel, rng);
        if (!occupantsOf(level, ship, room).allowsExtra()) return;

        Optional<EntityType<?>> type = EntityType.byString(id);
        if (type.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Extra hostile: unknown entity id '{}' pIdx={}", id, room.carriageIndex());
            return;
        }
        int size = type.get() == EntityType.SLIME ? 1 + rng.nextInt(SLIME_MAX_SIZE) : 1;
        Optional<BlockPos> spot = airySpot(level, type.get(), size, room);
        if (spot.isEmpty() && size > 1) {
            size = 1; // the bigger slime is wider than a block, so it needs far more open floor
            spot = airySpot(level, type.get(), size, room);
        }
        if (spot.isEmpty()) {
            LOGGER.debug("[DungeonTrain] Extra hostile: no airy floor for {} pIdx={}", id, room.carriageIndex());
            return;
        }
        boolean added = CarriageContentsPlacer.spawnExtraHostile(
            level, spot.get(), type.get(), size, room.carriageIndex(), spawnLevel, rng);
        if (added) {
            LOGGER.info("[DungeonTrain] Extra hostile: {} level={} in room level={} pIdx={}",
                id, spawnLevel, roomLevel, room.carriageIndex());
        }
    }

    private static Optional<BlockPos> airySpot(ServerLevel level, EntityType<?> type, int size, Room room) {
        return CarriageSpawnSpot.airyFloorIn(level, type.getDimensions().scale(size), room.origin(), room.dims());
    }

    static RandomSource rollFor(long seed, int carriageIndex) {
        return RandomSource.create(Mth.murmurHash3Mixer((int) (seed ^ seed >>> 32) ^ carriageIndex * 0x9E3779B9)
            ^ seed ^ SALT);
    }

    static boolean rollsExtra(RandomSource rng) {
        return rng.nextInt(100) < CHANCE_PERCENT;
    }

    private static Occupants occupantsOf(ServerLevel level, ManagedShip ship, Room room) {
        boolean hostile = false;
        boolean villager = false;
        for (Entity entity : taggedEntities(level, ship, room)) {
            hostile |= entity instanceof Enemy;
            villager |= entity instanceof AbstractVillager;
        }
        return new Occupants(hostile, villager, holdsHostileBlock(level, room));
    }

    /**
     * The room's own entities. Looked up both in shipyard coords and over the ship's place in the world, because
     * Sable re-anchors an entity added on a carriage from the first to the second.
     */
    private static List<Entity> taggedEntities(ServerLevel level, ManagedShip ship, Room room) {
        Set<String> tags = new HashSet<>();
        for (int i = 0; i < room.carriages(); i++) {
            tags.add(CarriageContentsPlacer.contentsTagFor(room.carriageIndex() + i));
        }
        BlockPos o = room.origin();
        CarriageDims d = room.dims();
        AABB shipyard = new AABB(o.getX(), o.getY(), o.getZ(),
            o.getX() + d.length(), o.getY() + d.height(), o.getZ() + d.width()).inflate(1);
        var b = ship.worldAABB();
        AABB world = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).inflate(2);
        List<Entity> found = new ArrayList<>(level.getEntitiesOfClass(Entity.class, shipyard, e -> hasAny(e, tags)));
        found.addAll(level.getEntitiesOfClass(Entity.class, world, e -> hasAny(e, tags)));
        return found;
    }

    private static boolean hasAny(Entity entity, Set<String> tags) {
        return entity.getTags().stream().anyMatch(tags::contains);
    }

    /** A mob spawner, trial spawner or creaking heart: the room makes its own hostiles once someone walks in. */
    private static boolean holdsHostileBlock(ServerLevel level, Room room) {
        Vec3i size = CarriageContentsPlacer.interiorSize(room.dims());
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return false;
        BlockPos from = CarriageContentsPlacer.interiorOrigin(room.origin());
        BlockPos to = from.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (makesHostiles(level.getBlockState(pos))) return true;
        }
        return false;
    }

    private static boolean makesHostiles(BlockState state) {
        return !state.isAir() && (state.getBlock() instanceof SpawnerBlock
            || state.getBlock() instanceof TrialSpawnerBlock
            || BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals(CREAKING_HEART_PATH));
    }
}
