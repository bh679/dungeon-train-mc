package games.brennan.dungeontrain.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link BoatBreaking}: who breaks a boat, from which level, and how long it takes. */
final class BoatBreakingTest {

    @Test
    @DisplayName("nothing before level 3, friends' boats from 3, their own from 7")
    void levels() {
        assertFalse(BoatBreaking.freesAllies(2));
        assertTrue(BoatBreaking.freesAllies(3));
        assertTrue(BoatBreaking.freesAllies(7));
        assertFalse(BoatBreaking.freesItself(3));
        assertFalse(BoatBreaking.freesItself(6));
        assertTrue(BoatBreaking.freesItself(7));
    }

    @Test
    @DisplayName("a target close by, or nearer than the boat, is fought first")
    void friendFirst() {
        assertTrue(MobFreeAllyGoal.friendFirst(5.0, 4.0));
        assertFalse(MobFreeAllyGoal.friendFirst(2.9, 1.0));
        assertFalse(MobFreeAllyGoal.friendFirst(4.0, 5.0));
    }

    @Test
    @DisplayName("a hostile mob breaks out for any living target")
    void livingTarget() {
        assertTrue(BoatBreaking.worthBreakingOut(true, false, true));
        assertTrue(BoatBreaking.worthBreakingOut(true, false, false));
        assertFalse(BoatBreaking.worthBreakingOut(false, false, true));
    }

    @Test
    @DisplayName("a PlayerMob breaks out only to go after a player")
    void playerMob() {
        assertTrue(BoatBreaking.worthBreakingOut(true, true, true));
        assertFalse(BoatBreaking.worthBreakingOut(true, true, false));
    }

    @Test
    @DisplayName("bare hands take nine punches, about three seconds")
    void bareHands() {
        assertEquals(58, ticksToBreak(BoatBreaking.hitDamage(0.0, false)));
    }

    @Test
    @DisplayName("tools and weapons break it faster, the stronger the quicker")
    void heldItems() {
        assertEquals(22, ticksToBreak(BoatBreaking.hitDamage(0.0, true)), "hoe");
        assertEquals(16, ticksToBreak(BoatBreaking.hitDamage(3.0, true)), "wooden sword");
        assertEquals(10, ticksToBreak(BoatBreaking.hitDamage(5.0, true)), "iron sword");
    }

    @Test
    @DisplayName("an item that weakens its holder never drops below a fist")
    void neverBelowFist() {
        assertEquals(BoatBreaking.FIST_DAMAGE, BoatBreaking.hitDamage(-4.0, false));
    }

    /** Vanilla's boat: 10 damage a point, 1 healed a tick, broken past 40. */
    private static int ticksToBreak(float hit) {
        float damage = 0;
        for (int tick = 1; tick < 1000; tick++) {
            damage = Math.max(0, damage - 1);
            if (BoatBreaking.hitsOn(tick)) damage += hit * 10.0F;
            if (damage > 40.0F) return tick;
        }
        return -1;
    }
}
