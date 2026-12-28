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
    @DisplayName("bare hands take nine punches, about three seconds")
    void bareHands() {
        assertEquals(58, ticksToBreak(MobBreakBoatGoal.hitDamage(0.0, false)));
    }

    @Test
    @DisplayName("tools and weapons break it faster, the stronger the quicker")
    void heldItems() {
        assertEquals(22, ticksToBreak(MobBreakBoatGoal.hitDamage(0.0, true)), "hoe");
        assertEquals(16, ticksToBreak(MobBreakBoatGoal.hitDamage(3.0, true)), "wooden sword");
        assertEquals(10, ticksToBreak(MobBreakBoatGoal.hitDamage(5.0, true)), "iron sword");
    }

    @Test
    @DisplayName("an item that weakens its holder never drops below a fist")
    void neverBelowFist() {
        assertEquals(MobBreakBoatGoal.FIST_DAMAGE, MobBreakBoatGoal.hitDamage(-4.0, false));
    }

    /** Vanilla's boat: 10 damage a point, 1 healed a tick, broken past 40. */
    private static int ticksToBreak(float hit) {
        float damage = 0;
        for (int tick = 1; tick < 1000; tick++) {
            damage = Math.max(0, damage - 1);
            if (MobBreakBoatGoal.hitsOn(tick)) damage += hit * 10.0F;
            if (damage > 40.0F) return tick;
        }
        return -1;
    }
}
