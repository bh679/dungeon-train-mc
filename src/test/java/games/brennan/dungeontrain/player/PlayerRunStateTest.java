package games.brennan.dungeontrain.player;

import com.mojang.serialization.DataResult;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks down the {@link PlayerRunState#travelledCarriageIndex} field that
 * landed in v0.255.0 — both the in-memory mutator/reset wiring and the
 * codec persistence path.
 *
 * <p>The two load-bearing guarantees these tests pin:
 * <ul>
 *   <li>{@link PlayerRunState#resetCarts()} (called from
 *       {@link PlayerRunState#resetAll()} on {@code PlayerRespawnEvent})
 *       clears {@code travelledCarriageIndex}. If a future edit adds a
 *       new counter and forgets to clear it here, mob difficulty after
 *       respawn would silently inherit pre-death progress.</li>
 *   <li>{@link PlayerRunState#CODEC} declares
 *       {@code optionalFieldOf("travelledCarriageIndex", 0)} so v0.254-era
 *       save files (which never wrote the key) decode cleanly with a
 *       default of 0. If a future refactor drops the {@code optional} part,
 *       all existing players' saves would fail to load.</li>
 * </ul></p>
 */
final class PlayerRunStateTest {

    @Test
    @DisplayName("Own-shelf boost: writing a book earns it, arriving in an own-books library spends it")
    void ownShelfBoostIsEarnedAndSpent() {
        PlayerRunState state = new PlayerRunState();
        assertFalse(state.ownShelfBoostPending(), "nothing written yet");

        state.incrementBooksWritten();
        assertTrue(state.ownShelfBoostPending());

        state.visitOwnShelves(12);
        assertFalse(state.ownShelfBoostPending(), "the visit spends it");

        state.incrementBooksWritten();
        assertTrue(state.ownShelfBoostPending(), "another book earns it back");
    }

    @Test
    @DisplayName("Own-shelf boost: a book signed inside the library is not spent by that same library")
    void ownShelfBoostSurvivesTheRoomItWasWrittenIn() {
        PlayerRunState state = new PlayerRunState();
        state.visitOwnShelves(12);

        state.incrementBooksWritten();
        state.visitOwnShelves(12);
        assertTrue(state.ownShelfBoostPending(), "still standing in pair 12 — one visit, not two");

        state.visitOwnShelves(-30);
        assertFalse(state.ownShelfBoostPending(), "a different library is a new visit");
    }

    @Test
    @DisplayName("Own-shelf boost: a new run starts without it, and with no library remembered")
    void ownShelfBoostResetsWithTheRun() {
        PlayerRunState state = new PlayerRunState();
        state.visitOwnShelves(12);
        state.incrementBooksWritten();

        state.resetDeathStats();
        assertFalse(state.ownShelfBoostPending());

        state.incrementBooksWritten();
        state.visitOwnShelves(12);
        assertFalse(state.ownShelfBoostPending(), "pair 12 counts as a fresh visit after the reset");
    }

    @Test
    @DisplayName("Default state: travelledCarriageIndex is 0")
    void defaultTravelledIsZero() {
        PlayerRunState state = new PlayerRunState();
        assertEquals(0, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("advanceTravelled: positive deltas accumulate (5 + 3 = 8)")
    void advanceTravelledPositiveDelta() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(5);
        state.advanceTravelled(3);
        assertEquals(8, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("advanceTravelled: negative delta subtracts (10 + (-3) = 7) — sign is preserved")
    void advanceTravelledNegativeDelta() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(10);
        state.advanceTravelled(-3);
        assertEquals(7, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("advanceTravelled: zero delta is a no-op (early-return guard)")
    void advanceTravelledZeroDeltaNoOp() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(5);
        state.advanceTravelled(0);
        assertEquals(5, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("recordLeaderAdvance: returns the POST-advance index, so a threshold of 3 is met on the advance reaching 3")
    void recordLeaderAdvanceReturnsPostAdvanceIndex() {
        PlayerRunState state = new PlayerRunState();
        assertEquals(2, state.recordLeaderAdvance(2));
        // Regression: milestones used to read the index before it advanced, so 3 was
        // only seen on the NEXT advance.
        assertEquals(3, state.recordLeaderAdvance(1));
        assertEquals(3, state.travelledCarriageIndex());
        assertEquals(3, state.cartsSinceDeath());
        assertEquals(0, state.cartsBackwardSinceDeath());
    }

    @Test
    @DisplayName("recordLeaderAdvance: negative delta returns the signed index and books backward travel")
    void recordLeaderAdvanceNegativeDelta() {
        PlayerRunState state = new PlayerRunState();
        state.recordLeaderAdvance(5);
        assertEquals(2, state.recordLeaderAdvance(-3));
        assertEquals(8, state.cartsSinceDeath());
        assertEquals(3, state.cartsBackwardSinceDeath());
        assertEquals(5, state.cartsForwardSinceDeath());
    }

    @Test
    @DisplayName("recordLeaderAdvance: zero delta is a no-op and returns the current index")
    void recordLeaderAdvanceZeroDelta() {
        PlayerRunState state = new PlayerRunState();
        state.recordLeaderAdvance(4);
        assertEquals(4, state.recordLeaderAdvance(0));
        assertEquals(4, state.cartsSinceDeath());
    }

    @Test
    @DisplayName("resetCarts clears travelledCarriageIndex AND both cart counters")
    void resetCartsClearsTravelled() {
        PlayerRunState state = new PlayerRunState();
        state.recordCartMovement(5);
        state.recordCartMovement(-3);
        state.advanceTravelled(42);
        // Sanity: we actually put non-zero values in before resetting.
        assertEquals(8, state.cartsSinceDeath());
        assertEquals(3, state.cartsBackwardSinceDeath());
        assertEquals(42, state.travelledCarriageIndex());

        state.resetCarts();

        assertEquals(0, state.cartsSinceDeath());
        assertEquals(0, state.cartsBackwardSinceDeath());
        assertEquals(0, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("resetAll clears chests AND every counter (including travelledCarriageIndex)")
    void resetAllClearsTravelledAndChests() {
        PlayerRunState state = new PlayerRunState();
        state.addChestPos(new BlockPos(1, 64, 2));
        state.addChestPos(new BlockPos(3, 64, 4));
        state.recordCartMovement(7);
        state.recordCartMovement(-2);
        state.advanceTravelled(42);
        // Sanity:
        assertEquals(2, state.chestStreak());
        assertEquals(9, state.cartsSinceDeath());
        assertEquals(2, state.cartsBackwardSinceDeath());
        assertEquals(42, state.travelledCarriageIndex());

        state.resetAll();

        assertEquals(0, state.chestStreak());
        assertTrue(state.uniqueChests().isEmpty());
        assertEquals(0, state.cartsSinceDeath());
        assertEquals(0, state.cartsBackwardSinceDeath());
        assertEquals(0, state.travelledCarriageIndex());
    }

    @Test
    @DisplayName("addTrainTimeTicks accumulates; resetDeathStats clears it (single-life semantics)")
    void trainTimeTicksAccumulateAndReset() {
        PlayerRunState state = new PlayerRunState();
        assertEquals(0L, state.trainTimeTicks());
        state.addTrainTimeTicks(10L);
        state.addTrainTimeTicks(10L);
        assertEquals(20L, state.trainTimeTicks());
        // Negative / zero deltas are ignored (mirrors the addDistance guard).
        state.addTrainTimeTicks(0L);
        state.addTrainTimeTicks(-5L);
        assertEquals(20L, state.trainTimeTicks());
        // Death resets single-life time, just like distanceBlocks.
        state.resetDeathStats();
        assertEquals(0L, state.trainTimeTicks());
    }

    @Test
    @DisplayName("Codec round-trip via NbtOps preserves travelledCarriageIndex and every other field")
    void codecRoundTripPreservesTravelled() {
        List<BlockPos> chests = List.of(
            new BlockPos(10, 64, 20),
            new BlockPos(-5, 70, 15)
        );
        // Constructor signature: chests, cartsSinceDeath, cartsBackwardSinceDeath,
        // travelledCarriageIndex, mobKills, distanceBlocks,
        // containersOpened, booksReadCount, weaponKills, playerKills,
        // damageDealt, damageTaken, encounteredMobs, befriendedMobs, trainTimeTicks.
        List<UUID> encountered = List.of(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000002")
        );
        List<UUID> befriended = List.of(
            UUID.fromString("00000000-0000-0000-0000-00000000000a")
        );
        PlayerRunState original = new PlayerRunState(chests, 11, 4, 17, 0, 0.0, 0, 0, Map.of(),
            3, 12.5, 7.0, encountered, befriended, 99000L, java.util.Optional.empty());

        DataResult<Tag> encoded = PlayerRunState.CODEC.encodeStart(NbtOps.INSTANCE, original);
        Tag tag = encoded.result().orElseThrow(
            () -> new AssertionError("encode failed: " + encoded.error().map(DataResult.Error::message).orElse("?"))
        );
        assertNotNull(tag);

        DataResult<PlayerRunState> parsed = PlayerRunState.CODEC.parse(NbtOps.INSTANCE, tag);
        PlayerRunState reloaded = parsed.result().orElseThrow(
            () -> new AssertionError("parse failed: " + parsed.error().map(DataResult.Error::message).orElse("?"))
        );

        assertEquals(11, reloaded.cartsSinceDeath());
        assertEquals(4, reloaded.cartsBackwardSinceDeath());
        assertEquals(17, reloaded.travelledCarriageIndex());
        assertEquals(2, reloaded.chestStreak());
        assertTrue(reloaded.uniqueChests().contains(new BlockPos(10, 64, 20)));
        assertTrue(reloaded.uniqueChests().contains(new BlockPos(-5, 70, 15)));
        assertEquals(3, reloaded.playerKills());
        assertEquals(12.5, reloaded.damageDealt());
        assertEquals(7.0, reloaded.damageTaken());
        assertEquals(2, reloaded.encounteredCount());
        assertEquals(1, reloaded.befriendedCount());
        assertEquals(99000L, reloaded.trainTimeTicks());
    }

    @Test
    @DisplayName("Codec back-compat: legacy v0.254 tag (no travelledCarriageIndex key) decodes with default 0")
    void codecBackwardCompatMissingTravelledDefaultsToZero() {
        // Handcraft a CompoundTag matching the v0.254 wire format: the three
        // pre-existing fields are present, travelledCarriageIndex is absent.
        // This is the exact shape an existing player save will have before
        // they first respawn under the new code.
        List<BlockPos> chests = List.of(new BlockPos(100, 65, 200));
        DataResult<Tag> chestsTag = BlockPos.CODEC.listOf().encodeStart(NbtOps.INSTANCE, chests);
        Tag encodedChests = chestsTag.result().orElseThrow(
            () -> new AssertionError("chest list encode failed: " + chestsTag.error().map(DataResult.Error::message).orElse("?"))
        );

        CompoundTag legacy = new CompoundTag();
        legacy.put("uniqueChests", encodedChests);
        legacy.putInt("cartsSinceDeath", 12);
        legacy.putInt("cartsBackwardSinceDeath", 3);
        // Deliberately no "travelledCarriageIndex" key — that's the migration we're testing.

        DataResult<PlayerRunState> parsed = PlayerRunState.CODEC.parse(NbtOps.INSTANCE, legacy);
        PlayerRunState reloaded = parsed.result().orElseThrow(
            () -> new AssertionError("legacy parse failed: " + parsed.error().map(DataResult.Error::message).orElse("?"))
        );

        assertEquals(0, reloaded.travelledCarriageIndex(),
            "missing travelledCarriageIndex key must default to 0 — guards the optionalFieldOf migration");
        assertEquals(12, reloaded.cartsSinceDeath(),
            "old fields must still round-trip alongside the missing-default behaviour");
        assertEquals(3, reloaded.cartsBackwardSinceDeath());
        assertEquals(1, reloaded.chestStreak());
        assertTrue(reloaded.uniqueChests().contains(new BlockPos(100, 65, 200)));
    }

    @Test
    @DisplayName("recordNarrativeRead dedupes per run (first true, repeat false); resetDeathStats clears the set")
    void narrativeReadDedupAndReset() {
        PlayerRunState state = new PlayerRunState();
        // First read of a distinct lectern letter counts; a re-read (page-turn /
        // re-open of the same letter) no-ops, so the books-read tally isn't inflated.
        assertTrue(state.recordNarrativeRead("augustus_park#1"), "first read of a letter is new this run");
        assertFalse(state.recordNarrativeRead("augustus_park#1"), "re-reading the same letter no-ops this run");
        assertTrue(state.recordNarrativeRead("augustus_park#2"), "a different letter is new");
        // Death resets the per-run set — re-reading next life counts again.
        state.resetDeathStats();
        assertTrue(state.recordNarrativeRead("augustus_park#1"),
            "after respawn the letter is fresh again — counts toward the new life's books-read");
    }

    @Test
    @DisplayName("the chest-free streak keeps its high-water mark when a loot container ends it")
    void chestFreeStreakHighWaterMark() {
        PlayerRunState state = new PlayerRunState();
        state.recordCartMovement(5);
        state.recordCartMovement(4);
        assertEquals(9, state.maxCarriagesNoChest(), "nine carriages passed with nothing opened");

        state.openedLootContainer(); // streak ends, the record it set does not
        assertEquals(9, state.maxCarriagesNoChest());

        state.recordCartMovement(3);
        assertEquals(9, state.maxCarriagesNoChest(), "a shorter later run does not beat the record");
        state.recordCartMovement(20);
        assertEquals(23, state.maxCarriagesNoChest(), "a longer one does");
    }

    @Test
    @DisplayName("a vase counts as a container opened, but is not loot enough to end the streak")
    void vaseCountsWithoutEndingTheChestFreeStreak() {
        PlayerRunState state = new PlayerRunState();
        state.recordCartMovement(6);

        // The pot-break path. It tallies, because the player did open something...
        assertEquals(1, state.incrementContainersOpened(), "the vase counts toward containers opened");
        state.recordCartMovement(4);
        assertEquals(10, state.maxCarriagesNoChest(),
            "...but the streak ran straight through it — Walk Past The Loot is about leaving "
                + "chests alone, and a vase is not loot");

        // The chest path is the one that ends it, and tallies on the same counter.
        assertEquals(2, state.openedLootContainer(), "a chest counts too");
        state.recordCartMovement(2);
        assertEquals(10, state.maxCarriagesNoChest(), "the chest reset it; two carriages do not beat ten");
    }

    @Test
    @DisplayName("backward carriages count towards the chest-free streak, same as the absolute cart counter")
    void chestFreeStreakCountsBackwardTravel() {
        PlayerRunState state = new PlayerRunState();
        state.recordCartMovement(4);
        state.recordCartMovement(-3);
        assertEquals(7, state.maxCarriagesNoChest());
    }

    @Test
    @DisplayName("pacifist carriages count only while no damage has been dealt at all")
    void pacifistCarriagesRequireZeroDamage() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(14);
        assertEquals(14, state.pacifistCarriages(), "no damage dealt — every carriage counts");

        state.addDamageDealt(0.5);
        assertEquals(0, state.pacifistCarriages(), "one hit disqualifies the whole run, not just the rest");
    }

    @Test
    @DisplayName("pacifist carriages measure distance travelled either way, never a negative")
    void pacifistCarriagesUseAbsoluteTravel() {
        PlayerRunState state = new PlayerRunState();
        state.advanceTravelled(-6);
        assertEquals(6, state.pacifistCarriages());
    }

    @Test
    @DisplayName("echo kills tally per run and reset on death")
    void echoKillsResetOnDeath() {
        PlayerRunState state = new PlayerRunState();
        assertEquals(1, state.incrementEchoesKilled());
        assertEquals(2, state.incrementEchoesKilled());
        state.resetDeathStats();
        assertEquals(0, state.echoesKilled(), "a new life starts its own count");
    }

    @Test
    @DisplayName("resetDeathStats clears the chest-free streak AND its high-water mark")
    void chestFreeStreakResetsOnDeath() {
        PlayerRunState state = new PlayerRunState();
        state.recordCartMovement(11);
        state.resetDeathStats();
        assertEquals(0, state.maxCarriagesNoChest());
        state.recordCartMovement(2);
        assertEquals(2, state.maxCarriagesNoChest(), "the streak restarts rather than resuming");
    }

    @Test
    @DisplayName("Photo page stats: shots, views, Tributes and their emeralds add up and reset with the run")
    void photoPageStatsCountAndReset() {
        PlayerRunState state = new PlayerRunState();
        state.incrementPhotoShots();
        state.incrementPhotoShots();
        state.incrementPhotosViewed();
        state.recordTribute(4);
        state.recordTribute(12);
        state.recordTribute(-3);

        assertEquals(2, state.photoShots());
        assertEquals(1, state.photosViewed());
        assertEquals(3, state.tributesMade());
        assertEquals(16, state.tributeEmeralds(), "a negative cost never takes emeralds off the total");
        assertEquals(0, state.photosTributed(), "the leaderboard twin is counted separately, where the relay is told");

        state.resetDeathStats();
        assertEquals(0, state.photoShots());
        assertEquals(0, state.photosViewed());
        assertEquals(0, state.tributesMade());
        assertEquals(0, state.tributeEmeralds());
    }
}
