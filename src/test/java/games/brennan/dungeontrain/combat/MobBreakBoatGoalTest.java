package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link MobBreakBoatGoal}: who breaks out of a boat, and how long it takes. */
final class MobBreakBoatGoalTest {

    @Test
    @DisplayName("a hostile mob breaks out for any living target")
    void livingTarget() {
        assertTrue(MobBreakBoatGoal.worthBreakingOut(true, false, true));
        assertTrue(MobBreakBoatGoal.worthBreakingOut(true, false, false));
        assertFalse(MobBreakBoatGoal.worthBreakingOut(false, false, true));
    }

    @Test
    @DisplayName("a PlayerMob breaks out only to go after a player")
    void playerMob() {
        assertTrue(MobBreakBoatGoal.worthBreakingOut(true, true, true));
        assertFalse(MobBreakBoatGoal.worthBreakingOut(true, true, false));
    }

    @Test
    @DisplayName("four hits, two seconds, by vanilla's boat damage")
    void hitsToBreak() {
        float damage = 0;
        int hits = 0;
        while (damage <= 40.0F && hits < 100) {
            if (hits > 0) damage = Math.max(0, damage - MobBreakBoatGoal.HIT_EVERY_TICKS);
            damage += MobBreakBoatGoal.HIT_DAMAGE * 10.0F;
            hits++;
        }
        assertEquals(4, hits);
        assertEquals(40, hits * MobBreakBoatGoal.HIT_EVERY_TICKS);
    }
}
