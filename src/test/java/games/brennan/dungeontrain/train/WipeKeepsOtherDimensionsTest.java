package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.debug.BackwardGenTrace;
import games.brennan.dungeontrain.ship.InertiaSnapshot;
import games.brennan.dungeontrain.ship.KinematicDriver;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.SableHoldingIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBd;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starting a train in one dimension wipes that dimension's old train. The stores describing trains are
 * shared by all dimensions, and emptying them split a train somebody was riding elsewhere (CCQ2TV14).
 */
final class WipeKeepsOtherDimensionsTest {

    private static final UUID RIDDEN = new UUID(1, 1);
    private static final UUID WIPED = new UUID(2, 2);
    private static final UUID RIDDEN_GROUP = new UUID(1, 60);
    private static final UUID WIPED_GROUP = new UUID(2, 60);

    @AfterEach
    void clear() {
        Trains.clearRegistry();
        TrainMotionFreeze.clear();
        SableHoldingIndex.clear();
        TrainCarriageAppender.clearSettleTracker();
    }

    @Test
    @DisplayName("Only trains of other dimensions survive, sleeping ones included")
    void namesTrainsOfOtherDimensions() {
        Trains.registerSpawned(RIDDEN, 60, new Fake(RIDDEN_GROUP, RIDDEN, Level.OVERWORLD));
        Trains.registerSpawned(WIPED, 60, new Fake(WIPED_GROUP, WIPED, Level.NETHER));

        assertEquals(Set.of(RIDDEN), Trains.registeredOutside(Level.NETHER));
        assertEquals(Set.of(WIPED), Trains.registeredOutside(Level.OVERWORLD));
        assertEquals(Set.of(RIDDEN, WIPED), Trains.registeredOutside(Level.END));
    }

    @Test
    @DisplayName("A lone train is not a survivor of its own wipe")
    void loneTrainIsWipedWhole() {
        Trains.registerSpawned(WIPED, 60, new Fake(WIPED_GROUP, WIPED, Level.OVERWORLD));

        assertTrue(Trains.registeredOutside(Level.OVERWORLD).isEmpty());
    }

    @Test
    @DisplayName("The registry keeps the ridden train's groups and drops the wiped one's")
    void registry() {
        Trains.registerSpawned(RIDDEN, 60, new Fake(RIDDEN_GROUP, RIDDEN, Level.OVERWORLD));
        Trains.registerSpawned(WIPED, 60, new Fake(WIPED_GROUP, WIPED, Level.NETHER));

        Trains.retainTrains(Set.of(RIDDEN));

        assertEquals(Set.of(60), Trains.knownGroups(RIDDEN).keySet());
        assertTrue(Trains.knownGroups(WIPED).isEmpty());
        assertEquals(Set.of(RIDDEN), Trains.registeredTrainIds());
    }

    @Test
    @DisplayName("A train that once stood still keeps its count, or it would jump forward")
    void stoppedTime() {
        for (UUID train : new UUID[] {RIDDEN, WIPED}) {
            TrainMotionFreeze.setFrozen(train, true);
            TrainMotionFreeze.tickFrozen();
            TrainMotionFreeze.rewind(train, 5);
        }
        long frozen = TrainMotionFreeze.frozenTicks(RIDDEN);
        long rewound = TrainMotionFreeze.rewoundTicks(RIDDEN);
        assertTrue(frozen > 0);

        TrainMotionFreeze.retainTrains(Set.of(RIDDEN));

        assertTrue(TrainMotionFreeze.isFrozen(RIDDEN));
        assertEquals(frozen, TrainMotionFreeze.frozenTicks(RIDDEN));
        assertEquals(rewound, TrainMotionFreeze.rewoundTicks(RIDDEN));
        assertFalse(TrainMotionFreeze.isFrozen(WIPED));
        assertEquals(0, TrainMotionFreeze.frozenTicks(WIPED));
    }

    @Test
    @DisplayName("Sleeping groups of the ridden train can still be found")
    void sleepingGroups() {
        SableHoldingIndex.filed(RIDDEN_GROUP, new ChunkPos(1, 0));
        SableHoldingIndex.filed(WIPED_GROUP, new ChunkPos(2, 0));

        SableHoldingIndex.retain(Set.of(RIDDEN_GROUP));

        assertTrue(SableHoldingIndex.contains(RIDDEN_GROUP));
        assertFalse(SableHoldingIndex.contains(WIPED_GROUP));
    }

    @Test
    @DisplayName("Everything a full wipe of the appender empties is kept for the ridden train alone")
    void appenderState() throws ReflectiveOperationException {
        Map<String, Map<Object, Object>> stores = new HashMap<>();
        for (Class<?> owner : new Class<?>[] {TrainCarriageAppender.class, BackwardGenTrace.class, HeldGroupWakeVeto.class}) {
            for (Field f : owner.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || !Map.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                Map<Object, Object> map = (Map<Object, Object>) f.get(null);
                stores.put(owner.getSimpleName() + "." + f.getName(), map);
            }
        }
        // What the full wipe empties is what the narrow one must sort.
        Set<String> wiped = new HashSet<>();
        stores.forEach((name, map) -> fill(map));
        TrainCarriageAppender.clearSettleTracker();
        stores.forEach((name, map) -> { if (map.isEmpty()) wiped.add(name); });
        assertTrue(wiped.size() > 35, "found only " + wiped);

        stores.forEach((name, map) -> { map.clear(); fill(map); });
        TrainCarriageAppender.retainTrains(Set.of(RIDDEN), Set.of(RIDDEN_GROUP), Level.NETHER);

        for (String name : wiped) {
            Set<Object> expected = name.contains("BURST_") ? Set.of(RIDDEN_GROUP)
                : name.contains("LAST_EARLY_SAVE_TICK") ? Set.of(Level.OVERWORLD) : Set.of(RIDDEN);
            Set<Object> kept = new HashSet<>(stores.get(name).keySet());
            kept.retainAll(name.contains("BURST_") ? Set.of(RIDDEN_GROUP, WIPED_GROUP)
                : name.contains("LAST_EARLY_SAVE_TICK") ? Set.of(Level.OVERWORLD, Level.NETHER) : Set.of(RIDDEN, WIPED));
            assertEquals(expected, kept, name);
        }
        stores.values().forEach(Map::clear);
    }

    /** Erased maps, so any value will do: nothing reads it back. */
    private static void fill(Map<Object, Object> map) {
        for (Object key : new Object[] {RIDDEN, WIPED, RIDDEN_GROUP, WIPED_GROUP, Level.OVERWORLD, Level.NETHER}) {
            map.put(key, "x");
        }
    }

    private static final class Fake implements ManagedShip {
        private final UUID id;
        private final KinematicDriver driver;

        Fake(UUID id, UUID trainId, ResourceKey<Level> dimension) {
            this.id = id;
            this.driver = new TrainTransformProvider(new Vector3d(2, 0, 0), BlockPos.ZERO, dimension, 60, 3,
                new CarriageDims(9, 7, 7), trainId);
        }

        @Override public boolean isResident() { return false; }
        @Override public Vector3d worldToShip(Vector3d w) { return w; }
        @Override public Vector3d shipToWorld(Vector3d p) { return p; }
        @Override public long id() { return id.getLeastSignificantBits(); }
        @Override public UUID subLevelId() { return id; }
        @Override public Vector3dc currentWorldPosition() { return new Vector3d(); }
        @Override public Quaterniondc currentRotation() { return new Quaterniond(); }
        @Override public Vector3dc currentPositionInModel() { return new Vector3d(); }
        @Override public AABBdc worldAABB() { return new AABBd(); }
        @Override public KinematicDriver getKinematicDriver() { return driver; }
        @Override public void setKinematicDriver(KinematicDriver driver) {}
        @Override public void setStatic(boolean isStatic) {}
        @Override public void applyTickOutput(KinematicDriver.TickOutput output) {}
        @Override public InertiaSnapshot captureInertia() { return null; }
        @Override public void restoreInertia(InertiaSnapshot snapshot) {}
    }
}
