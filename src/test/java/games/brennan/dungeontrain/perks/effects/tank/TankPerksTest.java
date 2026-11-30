package games.brennan.dungeontrain.perks.effects.tank;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TankPerksTest {

    private static final double EPS = 1e-6;

    @Test
    @DisplayName("rank 0 does nothing")
    void rankZeroIsInert() {
        assertEquals(0.0, TankPerks.armourBonus(0), EPS);
        assertEquals(1, TankPerks.soupStackSize(0));
        assertEquals(0, TankPerks.healIntervalTicks(0));
        assertEquals(0L, TankPerks.totemCooldownTicks(0));
    }

    @Test
    @DisplayName("Armour: +2 per point, uncapped")
    void armour() {
        assertEquals(2.0, TankPerks.armourBonus(1), EPS);
        assertEquals(20.0, TankPerks.armourBonus(10), EPS);
    }

    @Test
    @DisplayName("Stack Soups: +2 per point (3, 5, 7 ...), capped at the game's 99")
    void stackSoups() {
        assertEquals(3, TankPerks.soupStackSize(1));
        assertEquals(5, TankPerks.soupStackSize(2));
        assertEquals(21, TankPerks.soupStackSize(10));
        assertEquals(99, TankPerks.soupStackSize(49));
        assertEquals(99, TankPerks.soupStackSize(Integer.MAX_VALUE));
        assertEquals(1, TankPerks.soupStackSize(-3));
    }

    @Test
    @DisplayName("Stack Soups stamp: never below the stack's count or the item's own default")
    void soupStamp() {
        assertEquals(1, TankPerks.soupStamp(0, 1, 1));
        assertEquals(3, TankPerks.soupStamp(1, 1, 1));
        assertEquals(5, TankPerks.soupStamp(0, 5, 1));
        assertEquals(16, TankPerks.soupStamp(2, 1, 16));
        assertEquals(21, TankPerks.soupStamp(10, 1, 16));
        assertEquals(99, TankPerks.soupStamp(200, 1, 1));
    }

    @Test
    @DisplayName("Healing: 60 s at 1 point, 5 s at 10, 1 s at 20, half a heart each")
    void healing() {
        assertEquals(60.0, TankPerks.healIntervalSeconds(1), EPS);
        assertEquals(5.0, TankPerks.healIntervalSeconds(10), EPS);
        assertEquals(1.0, TankPerks.healIntervalSeconds(20), EPS);
        assertEquals(1200, TankPerks.healIntervalTicks(1));
        assertEquals(100, TankPerks.healIntervalTicks(10));
        assertEquals(20, TankPerks.healIntervalTicks(20));
        for (int r = 1; r <= 20; r++) assertEquals(1.0F, TankPerks.healAmount(r), "rank " + r);
        for (int r = 2; r <= 20; r++) {
            assertTrue(TankPerks.healIntervalSeconds(r) < TankPerks.healIntervalSeconds(r - 1), "rank " + r);
        }
    }

    @Test
    @DisplayName("Healing past 20: 7.5% faster per point; at half a second the heal and wait double")
    void healingDoublesInsteadOfTicking() {
        assertEquals(0.925, TankPerks.healIntervalSeconds(21), EPS);
        assertEquals(1.0F, TankPerks.healAmount(28));
        assertEquals(0.536, TankPerks.healIntervalSeconds(28), 0.001);
        assertEquals(2.0F, TankPerks.healAmount(29));
        assertEquals(0.991, TankPerks.healIntervalSeconds(29), 0.001);
        assertEquals(2.0F, TankPerks.healAmount(30));
        assertEquals(0.92, TankPerks.healIntervalSeconds(30), 0.01);
        assertEquals(4.0F, TankPerks.healAmount(40));
        assertEquals(0.84, TankPerks.healIntervalSeconds(40), 0.01);
        for (int r = 21; r <= 1000; r++) {
            double rate = TankPerks.healAmount(r) / TankPerks.healIntervalSeconds(r);
            double before = TankPerks.healAmount(r - 1) / TankPerks.healIntervalSeconds(r - 1);
            assertTrue(TankPerks.healIntervalTicks(r) >= 10, "never every tick, rank " + r);
            assertTrue(TankPerks.healIntervalSeconds(r) > 0.5 && TankPerks.healIntervalSeconds(r) <= 1.0, "rank " + r);
            assertTrue(Float.isFinite(TankPerks.healAmount(r)), "rank " + r);
            if (r <= 250) assertTrue(rate > before, "heal rate still climbs, rank " + r);
        }
    }

    @Test
    @DisplayName("Totem: 30 min x0.93 per point (27.9 at 1, 14.5 at 10)")
    void totem() {
        assertEquals(27.9, TankPerks.totemCooldownMinutes(1), EPS);
        assertEquals(14.5, TankPerks.totemCooldownMinutes(10), 0.05);
        assertEquals(Math.round(27.9 * 60 * 20), TankPerks.totemCooldownTicks(1));
    }
}
