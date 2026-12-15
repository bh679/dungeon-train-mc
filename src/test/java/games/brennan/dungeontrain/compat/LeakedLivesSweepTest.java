package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.net.relay.EchoRemovalsClient.Life;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LeakedLivesSweepTest {

    private static final UUID ME = new UUID(1, 1);
    private static final UUID STRANGER = new UUID(2, 2);

    private static CompoundTag life(int health) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Health", health);
        return tag;
    }

    private static final List<Life> LISTED = List.of(new Life(STRANGER, life(5)), new Life(ME, life(5)));

    @Test
    void aListedLifeOfSomebodyElseGoes() {
        assertTrue(LeakedLivesSweep.isLeaked(STRANGER, life(5), ME, LISTED));
    }

    @Test
    void thePlayersOwnLifeStaysEvenWhenListed() {
        assertFalse(LeakedLivesSweep.isLeaked(ME, life(5), ME, LISTED));
        assertFalse(LeakedLivesSweep.isLeaked(STRANGER, life(5), STRANGER, LISTED));
    }

    @Test
    void anotherLifeOfTheSamePlayerStays() {
        assertFalse(LeakedLivesSweep.isLeaked(STRANGER, life(6), ME, LISTED));
    }

    @Test
    void aFriendWithTheSameSnapshotStays() {
        assertFalse(LeakedLivesSweep.isLeaked(new UUID(3, 3), life(5), ME, LISTED));
    }

    @Test
    void anEmptyListRemovesNothing() {
        assertFalse(LeakedLivesSweep.isLeaked(STRANGER, life(5), ME, List.of()));
    }
}
