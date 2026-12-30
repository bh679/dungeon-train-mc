package games.brennan.dungeontrain.player.leave;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LeftBodiesTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID BODY = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID TRAIN = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private static LeftBodies.Entry standing(int ticksLeft) {
        return new LeftBodies.Entry(LeftBodies.State.STANDING, BODY,
            new LastTrainSpot(TRAIN, 42, "minecraft:overworld"), ticksLeft, 13.5f);
    }

    private static LeftBodies empty() {
        return LeftBodies.load(new CompoundTag());
    }

    @Test
    void aBodyStandsForFourMinutes() {
        assertEquals(20 * 60 * 4, LeftBodies.STAND_TICKS);
    }

    @Test
    void entriesSurviveASaveAndLoad() {
        LeftBodies bodies = empty();
        bodies.put(PLAYER, standing(1234));
        bodies.put(OTHER, standing(10).killed());

        LeftBodies loaded = LeftBodies.load(bodies.save(new CompoundTag(), null));

        assertEquals(standing(1234), loaded.get(PLAYER));
        LeftBodies.Entry killed = loaded.get(OTHER);
        assertNotNull(killed);
        assertEquals(LeftBodies.State.KILLED, killed.state());
        assertEquals(42, killed.spot().carriage());
    }

    @Test
    void whatKilledABodyIsKeptAcrossASaveAndLoad() {
        LeftBodies bodies = empty();
        bodies.put(PLAYER, standing(10).killed("arrow", "Skeleton"));

        LeftBodies.Entry loaded = LeftBodies.load(bodies.save(new CompoundTag(), null)).get(PLAYER);

        assertNotNull(loaded);
        assertEquals("arrow", loaded.cause());
        assertEquals("Skeleton", loaded.killer());
    }

    @Test
    void aSaveFromBeforeCausesWereKeptLoadsWithNone() {
        LeftBodies bodies = empty();
        bodies.put(PLAYER, standing(10).killed());

        LeftBodies.Entry loaded = LeftBodies.load(bodies.save(new CompoundTag(), null)).get(PLAYER);

        assertNotNull(loaded);
        assertEquals("", loaded.cause());
        assertEquals("", loaded.killer());
    }

    @Test
    void aKilledBodyHasNoTimeOrHealthLeft() {
        LeftBodies.Entry killed = standing(900).killed();
        assertEquals(LeftBodies.State.KILLED, killed.state());
        assertEquals(0, killed.ticksLeft());
        assertEquals(0.0f, killed.health());
        assertEquals(BODY, killed.bodyId());
    }

    @Test
    void aServerStartDropsStandingBodiesAndKeepsOwedDeaths() {
        LeftBodies bodies = empty();
        bodies.put(PLAYER, standing(1234));
        bodies.put(OTHER, standing(10).killed());

        assertEquals(1, bodies.dropStanding());

        assertNull(bodies.get(PLAYER));
        assertNotNull(bodies.get(OTHER));
    }

    @Test
    void theOwnerOfABodyIsFoundByTheBodysId() {
        LeftBodies bodies = empty();
        bodies.put(PLAYER, standing(5));
        assertEquals(PLAYER, bodies.ownerOf(BODY));
        assertNull(bodies.ownerOf(TRAIN));
    }

    @Test
    void removingTheLastEntryLeavesItEmpty() {
        LeftBodies bodies = empty();
        assertTrue(bodies.isEmpty());
        bodies.put(PLAYER, standing(5));
        assertEquals(standing(5), bodies.remove(PLAYER));
        assertTrue(bodies.isEmpty());
        assertNull(bodies.remove(PLAYER));
    }

    @Test
    void aCorruptEntryIsSkipped() {
        CompoundTag good = bodiesWith(PLAYER, standing(7));
        ListTag entries = good.getList("bodies", 10);
        entries.add(new CompoundTag()); // no ids at all
        LeftBodies loaded = LeftBodies.load(good);
        assertEquals(standing(7), loaded.get(PLAYER));
        assertEquals(1, loaded.snapshot().size());
    }

    @Test
    void aTimeBelowZeroLoadsAsZero() {
        CompoundTag tag = bodiesWith(PLAYER, standing(7));
        tag.getList("bodies", 10).getCompound(0).putInt("ticksLeft", -50);
        assertEquals(0, LeftBodies.load(tag).get(PLAYER).ticksLeft());
    }

    private static CompoundTag bodiesWith(UUID player, LeftBodies.Entry entry) {
        LeftBodies bodies = empty();
        bodies.put(player, entry);
        return bodies.save(new CompoundTag(), null);
    }
}
