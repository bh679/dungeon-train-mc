package games.brennan.dungeontrain.perks.effects.warlock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Warlock perks' pure maths: {@link WarlockPerks}. */
class WarlockPerksTest {

    @Test
    void everythingIsOffAtRankZero() {
        assertEquals(0f, WarlockPerks.throwDamage(0));
        assertEquals(0, WarlockPerks.throwEffectTicks(0));
        assertEquals(0f, WarlockPerks.throwBlastPower(0));
        assertEquals(0.0, WarlockPerks.eggChancePercent(0, 20f));
        assertEquals(0, WarlockPerks.teleportCooldownTicks(0));
        assertEquals(0f, WarlockPerks.lightningDamage(0));
        assertEquals(0f, WarlockPerks.lightningCost(0));
        assertEquals(0, WarlockPerks.convertTicks(0));
        assertEquals(0, WarlockPerks.convertCooldownTicks(0));
    }

    @Test
    void throwDamageStepsTwoHeartsOnTriangularPoints() {
        // hit points: 2♥ = 4
        int[] expect = {4, 4, 8, 8, 8, 12, 12, 12, 12, 16, 16, 16, 16, 16, 20};
        for (int r = 1; r <= expect.length; r++) assertEquals(expect[r - 1], WarlockPerks.throwDamage(r), "rank " + r);
        assertEquals(24, WarlockPerks.throwDamage(21));
    }

    @Test
    void throwEffectIsTwoRootPointsSeconds() {
        assertEquals(40, WarlockPerks.throwEffectTicks(1));   // 2.0 s
        assertEquals(56, WarlockPerks.throwEffectTicks(2));   // 2.8 s
        assertEquals(70, WarlockPerks.throwEffectTicks(3));   // 3.5 s
        assertEquals(80, WarlockPerks.throwEffectTicks(4));   // 4.0 s
        assertEquals(126, WarlockPerks.throwEffectTicks(10)); // 6.3 s
        for (int r = 1; r < 100; r++) { // one decimal: past ~100 points a step can round to the same tenth
            assertTrue(WarlockPerks.throwEffectTicks(r + 1) > WarlockPerks.throwEffectTicks(r), "rank " + r);
        }
    }

    @Test
    void fireChargeBlastGrowsHalfOnTriangularPointsWithNoCap() {
        assertEquals(1.0f, WarlockPerks.throwBlastPower(1));
        assertEquals(1.0f, WarlockPerks.throwBlastPower(2));
        assertEquals(1.5f, WarlockPerks.throwBlastPower(3));
        assertEquals(2.0f, WarlockPerks.throwBlastPower(6));
        assertEquals(2.5f, WarlockPerks.throwBlastPower(10));
        assertEquals(3.0f, WarlockPerks.throwBlastPower(15));
        assertEquals(4.0f, WarlockPerks.throwBlastPower(28));
        assertEquals(4.5f, WarlockPerks.throwBlastPower(36));
        assertEquals(5.5f, WarlockPerks.throwBlastPower(55));
        assertEquals(7.5f, WarlockPerks.throwBlastPower(105));
    }

    @Test
    void eggChickenChanceIsFourHundredOverHealthLeftRaisedATenthPerPoint() {
        assertEquals(20.0, WarlockPerks.eggChancePercent(1, 20f), 1e-9);  // full zombie
        assertEquals(24.0, WarlockPerks.eggChancePercent(3, 20f), 1e-9);
        assertEquals(38.0, WarlockPerks.eggChancePercent(10, 20f), 1e-9);
        assertEquals(78.0, WarlockPerks.eggChancePercent(30, 20f), 1e-9);
        assertEquals(4.0, WarlockPerks.eggChancePercent(1, 100f), 1e-9);  // iron golem
        assertEquals(40.0, WarlockPerks.eggChancePercent(1, 10f), 1e-9);
        assertEquals(100.0, WarlockPerks.eggChancePercent(1, 4f), 1e-9);  // capped
        assertEquals(100.0, WarlockPerks.eggChancePercent(1, 1f), 1e-9);
        assertEquals(100.0, WarlockPerks.eggChancePercent(20, 10f), 1e-9);
        assertEquals(100.0, WarlockPerks.eggChancePercent(5, 0f), 1e-9);
    }

    @Test
    void pearlSwapsMobsWithTwoHeartsAPointOrLess() {
        assertEquals(4f, WarlockPerks.pearlSwapHealth(1));
        assertEquals(8f, WarlockPerks.pearlSwapHealth(2));
        assertEquals(40f, WarlockPerks.pearlSwapHealth(10));
        assertTrue(WarlockPerks.pearlSwaps(1, 4f));
        assertTrue(!WarlockPerks.pearlSwaps(1, 4.5f));
        assertTrue(WarlockPerks.pearlSwaps(2, 8f));
        assertTrue(!WarlockPerks.pearlSwaps(0, 1f));
        assertTrue(!WarlockPerks.pearlSwaps(5, 0f)); // already dead
    }

    @Test
    void throwsGoATenthFurtherAPoint() {
        assertEquals(0.0, WarlockPerks.throwRangeBonus(0));
        assertEquals(0.1, WarlockPerks.throwRangeBonus(1), 1e-9);
        assertEquals(1.0, WarlockPerks.throwRangeBonus(10), 1e-9);
        assertEquals(1.0f, WarlockPerks.throwSpeedFactor(0));
        double vanilla = flight(1.5);
        for (int r : new int[] {1, 5, 10, 20}) {
            double further = flight(1.5 * WarlockPerks.throwSpeedFactor(r)) / vanilla;
            assertEquals(1.0 + WarlockPerks.throwRangeBonus(r), further, 0.1, "rank " + r);
        }
    }

    /** How far a thrown item goes at {@code speed}, 40 degrees up from eye height, by vanilla's drag and gravity. */
    private static double flight(double speed) {
        double x = 0, y = 1.5;
        double vx = speed * Math.cos(Math.toRadians(40)), vy = speed * Math.sin(Math.toRadians(40));
        while (y > 0) {
            x += vx;
            y += vy;
            vx *= 0.99;
            vy = vy * 0.99 - 0.03;
        }
        return x;
    }

    @Test
    void eachThrowDoesItsOwnThing() {
        int r = 10;
        var snow = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.SNOWBALL, r);
        assertEquals(WarlockPerks.ThrowEffect.FREEZE, snow.effect());
        assertEquals(1, snow.level());
        assertEquals(WarlockPerks.throwEffectTicks(r), snow.ticks());
        var slime = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.SLIMEBALL, r);
        assertEquals(WarlockPerks.ThrowEffect.SLOW, slime.effect());
        assertEquals(2, slime.level());
        var magma = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.MAGMA_CREAM, r);
        assertEquals(WarlockPerks.ThrowEffect.IGNITE, magma.effect());
        assertEquals(WarlockPerks.throwEffectTicks(r), magma.ticks());
        var fire = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.FIRE_CHARGE, r);
        assertEquals(WarlockPerks.ThrowEffect.EXPLODE, fire.effect());
        assertEquals(2.5f, fire.blastPower());
        var egg = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.EGG, 3);
        assertEquals(WarlockPerks.ThrowEffect.CHICKEN, egg.effect());
        assertEquals(WarlockPerks.throwEffectTicks(3), egg.ticks());
        assertEquals(WarlockPerks.ThrowEffect.PUSH, WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.WIND_CHARGE, r).effect());
        var clay = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.CLAY_BALL, r);
        assertEquals(WarlockPerks.ThrowEffect.FATIGUE, clay.effect());
        assertEquals(2, clay.level());
        assertEquals(WarlockPerks.throwEffectTicks(r), clay.ticks());
        var brick = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.NETHER_BRICK, r);
        assertEquals(WarlockPerks.ThrowEffect.BLIND, brick.effect());
        assertEquals(WarlockPerks.throwEffectTicks(r), brick.ticks());
        var skull = WarlockPerks.throwOutcome(WarlockPerks.ThrowKind.WITHER_SKULL, r);
        assertEquals(WarlockPerks.ThrowEffect.WITHER_BLAST, skull.effect());
        assertEquals(2, skull.level());
        assertEquals(200, skull.ticks()); // 10 s at any points
        assertEquals(fire.blastPower(), skull.blastPower());
        for (var kind : WarlockPerks.ThrowKind.values()) {
            assertEquals(WarlockPerks.throwDamage(r), WarlockPerks.throwOutcome(kind, r).damageHp(), kind.name());
        }
    }

    @Test
    void blindedMobOnlyGoesAfterWhatIsWithinThreeBlocks() {
        assertTrue(WarlockPerks.blindCanTarget(0));
        assertTrue(WarlockPerks.blindCanTarget(3.0 * 3.0));
        assertTrue(!WarlockPerks.blindCanTarget(3.1 * 3.1));
    }

    @Test
    void snowballHoldsFullyFrozenForTheTime() {
        // vanilla melts two frozen ticks a tick; 140 is a player's freeze point
        assertEquals(140 + 80, ThrowablesEvents.frozenTicksFor(140, 40));
    }

    @Test
    void chickComesBackWhenDueOrOnAnotherWorldsClock() {
        assertTrue(ThrowableChicks.timeUp(100, 200, 100));
        assertTrue(ThrowableChicks.timeUp(100, 200, 150));
        assertTrue(!ThrowableChicks.timeUp(300, 200, 150));
        assertTrue(ThrowableChicks.timeUp(10_000, 200, 150)); // further off than it ever lasts
    }

    @Test
    void teleportCooldownFallsTenPercentAPointAndNeverReachesZero() {
        assertEquals(300 * 20, WarlockPerks.teleportCooldownTicks(1));
        assertEquals(270 * 20, WarlockPerks.teleportCooldownTicks(2));
        assertEquals(243 * 20, WarlockPerks.teleportCooldownTicks(3));
        assertEquals(197 * 20, WarlockPerks.teleportCooldownTicks(5));
        assertEquals(116 * 20, WarlockPerks.teleportCooldownTicks(10));
        assertEquals(41 * 20, WarlockPerks.teleportCooldownTicks(20));
        assertEquals(20, WarlockPerks.teleportCooldownTicks(1000));
    }

    @Test
    void playerMobsComeWhenTheyLikeYouOtherwiseByFriendliness() {
        assertEquals(100, WarlockPerks.playerMobAcceptPercent(true, 0));
        assertEquals(0, WarlockPerks.playerMobAcceptPercent(false, 0));
        assertEquals(40, WarlockPerks.playerMobAcceptPercent(false, 4));
        assertEquals(100, WarlockPerks.playerMobAcceptPercent(false, 10));
        assertEquals(100, WarlockPerks.playerMobAcceptPercent(false, 99));
    }

    @Test
    void lightningFollowsBrennansTable() {
        // hearts, as written: damage - cost
        double[][] table = {
            {5, 4}, {5.5, 4}, {5.5, 3.5}, {6, 3.5}, {6, 3}, {6.5, 3}, {7, 3}, {7, 2.5}, {7.5, 2.5}, {8, 2.5},
            {9, 2.5}, {10, 2.5}, {10, 2}, {10.5, 2}, {11.5, 2}, {12, 2}, {13, 2}};
        for (int r = 1; r <= table.length; r++) {
            assertEquals(table[r - 1][0] * 2, WarlockPerks.lightningDamage(r), "damage at " + r);
            assertEquals(table[r - 1][1] * 2, WarlockPerks.lightningCost(r), "cost at " + r);
        }
        assertEquals(40f, WarlockPerks.lightningDamage(24));
        assertEquals(4f, WarlockPerks.lightningCost(24));
        assertEquals(40f, WarlockPerks.lightningDamage(25));
        assertEquals(3f, WarlockPerks.lightningCost(25));
    }

    @Test
    void lightningCostDropsAtDoubleTheDistanceThenTurnsIntoAChance() {
        assertEquals(3f, WarlockPerks.lightningCost(48));
        assertEquals(2f, WarlockPerks.lightningCost(49));
        assertEquals(1f, WarlockPerks.lightningCost(97));
        assertEquals(100.0, WarlockPerks.lightningCostPercent(192));
        assertEquals(1f, WarlockPerks.lightningCost(193));
        assertEquals(50.0, WarlockPerks.lightningCostPercent(193));
        assertEquals(25.0, WarlockPerks.lightningCostPercent(385));
        assertEquals(12.5, WarlockPerks.lightningCostPercent(769));
    }

    @Test
    void lightningChangesSomethingEveryPoint() {
        for (int r = 1; r < 2000; r++) {
            boolean damage = WarlockPerks.lightningDamage(r + 1) != WarlockPerks.lightningDamage(r);
            boolean cost = WarlockPerks.lightningCost(r + 1) != WarlockPerks.lightningCost(r)
                || WarlockPerks.lightningCostPercent(r + 1) != WarlockPerks.lightningCostPercent(r);
            assertTrue(damage || cost, "rank " + r + " changes nothing");
            assertTrue(WarlockPerks.lightningDamage(r + 1) >= WarlockPerks.lightningDamage(r), "damage falls at " + r);
            assertTrue(WarlockPerks.lightningCost(r + 1) <= WarlockPerks.lightningCost(r), "cost rises at " + r);
        }
        // past the table: 1♥ a point, holding on the drop at 49
        assertEquals(42f, WarlockPerks.lightningDamage(26));
        assertEquals(WarlockPerks.lightningDamage(48), WarlockPerks.lightningDamage(49));
    }

    @Test
    void convertDurationAndCooldownEase() {
        assertEquals(300, WarlockPerks.convertTicks(1));   // 15 s
        assertEquals(424, WarlockPerks.convertTicks(2));   // 21.2 s
        assertEquals(948, WarlockPerks.convertTicks(10));  // 47.4 s
        assertEquals(2400, WarlockPerks.convertCooldownTicks(1));  // 120 s
        assertEquals(2200, WarlockPerks.convertCooldownTicks(2));  // 110 s
        assertEquals(2020, WarlockPerks.convertCooldownTicks(3));  // 101 s
        assertEquals(1174, WarlockPerks.convertCooldownTicks(10)); // 58.7 s
        assertEquals(560, WarlockPerks.convertCooldownTicks(25));  // 28 s
        assertEquals(412, WarlockPerks.convertCooldownTicks(50));  // 20.6 s
        assertEquals(402, WarlockPerks.convertCooldownTicks(10_000)); // 20.1 s: never 20
        for (int r = 1; r < 300; r++) {
            assertTrue(WarlockPerks.convertCooldownTicks(r + 1) <= WarlockPerks.convertCooldownTicks(r), "rank " + r);
            assertTrue(WarlockPerks.convertCooldownTicks(r) > 400, "rank " + r);
        }
        for (int r = 1; r < 300; r++) {
            assertTrue(WarlockPerks.convertTicks(r + 1) > WarlockPerks.convertTicks(r), "rank " + r);
        }
    }

    @Test
    void boltThicknessIsHalfAtFiveVanillaAtTenDoubleAtFortyHearts() {
        assertEquals(0.5f, WarlockPerks.boltThickness(10f), 1e-5);   // 5♥
        assertEquals(1.0f, WarlockPerks.boltThickness(20f), 1e-5);   // 10♥
        assertEquals(2.0f, WarlockPerks.boltThickness(80f), 1e-5);   // 40♥
        assertEquals(2.5f, WarlockPerks.boltThickness(160f), 1e-5);  // 80♥: still growing, slower
        assertTrue(WarlockPerks.boltThickness(1f) >= 0.25f);
    }

    @Test
    void oneBoltPerFiveHeartsToTwentyThenOnePerTen() {
        assertEquals(1, WarlockPerks.boltCount(10f));   // 5♥
        assertEquals(2, WarlockPerks.boltCount(20f));   // 10♥
        assertEquals(4, WarlockPerks.boltCount(40f));   // 20♥
        assertEquals(4, WarlockPerks.boltCount(58f));   // 29♥
        assertEquals(5, WarlockPerks.boltCount(60f));   // 30♥
        assertEquals(6, WarlockPerks.boltCount(80f));   // 40♥
        assertEquals(1, WarlockPerks.boltCount(2f));
    }

    @Test
    void tooWeakOnlyWhileTheCostIsCertainAndWouldKill() {
        assertTrue(WarlockPerks.tooWeakToCast(1, 8f));    // costs 4♥, has 4♥
        assertTrue(WarlockPerks.tooWeakToCast(1, 3f));
        assertTrue(!WarlockPerks.tooWeakToCast(1, 9f));
        assertTrue(!WarlockPerks.tooWeakToCast(193, 0.5f)); // a 50% chance never refuses
    }

    @Test
    void convertedMobGainsAFifthOfItsHealthAPoint() {
        assertEquals(0.0, WarlockPerks.convertHealthBonus(0));
        assertEquals(0.2, WarlockPerks.convertHealthBonus(1), 1e-9);
        assertEquals(1.0, WarlockPerks.convertHealthBonus(5), 1e-9);
        assertEquals(2.0, WarlockPerks.convertHealthBonus(10), 1e-9);
    }

    @Test
    void aClassHoldingABossEventCountsAsABossBarMob() {
        assertTrue(BossBarMobs.scan(WithBar.class));
        assertTrue(!BossBarMobs.scan(WithoutBar.class));
    }

    @SuppressWarnings("unused")
    private static final class WithBar {
        private net.minecraft.server.level.ServerBossEvent bar;
    }

    @SuppressWarnings("unused")
    private static final class WithoutBar {
        private int health;
    }
}
