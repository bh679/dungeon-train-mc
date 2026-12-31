package games.brennan.dungeontrain.player.spectate;

import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules behind {@link DeadSpectators}: who watches, who counts as alive, and what is no cheat. */
class DeadSpectatorsTest {

    @Test
    @DisplayName("a dead player watches only while someone else is alive")
    void watchesOnlyWithSomeoneAlive() {
        assertTrue(DeadSpectators.shouldSpectate(1));
        assertTrue(DeadSpectators.shouldSpectate(3));
        assertFalse(DeadSpectators.shouldSpectate(0));
    }

    @Test
    @DisplayName("only a living survival player counts as alive for the party")
    void whoCountsAsLiving() {
        assertTrue(DeadSpectators.countsAsLiving(true, false, false, false));
        assertFalse(DeadSpectators.countsAsLiving(false, false, false, false), "on the death screen");
        assertFalse(DeadSpectators.countsAsLiving(true, true, false, false), "a spectator of any kind");
        assertFalse(DeadSpectators.countsAsLiving(true, true, true, false), "dead and watching");
        assertFalse(DeadSpectators.countsAsLiving(true, false, false, true), "on the tribute room visit");
    }

    @Test
    @DisplayName("a spectator is put back past the leash or in another dimension")
    void strayed() {
        double leash = DeadSpectators.LEASH_BLOCKS;
        assertFalse(DeadSpectators.strayed(true, 0.0, leash));
        assertFalse(DeadSpectators.strayed(true, leash * leash, leash));
        assertTrue(DeadSpectators.strayed(true, leash * leash + 1.0, leash));
        assertTrue(DeadSpectators.strayed(false, 0.0, leash));
    }

    @Test
    @DisplayName("watching a body someone left, a spectator is held much closer")
    void bodyLeash() {
        assertEquals(DeadSpectators.LEASH_BLOCKS, DeadSpectators.leashFor(false));
        double leash = DeadSpectators.leashFor(true);
        assertEquals(DeadSpectators.BODY_LEASH_BLOCKS, leash);
        assertFalse(DeadSpectators.strayed(true, 40.0 * 40.0, leash));
        assertTrue(DeadSpectators.strayed(true, 60.0 * 60.0, leash), "60 blocks is fine beside a living player, too far from a body");
        assertFalse(DeadSpectators.strayed(true, 60.0 * 60.0, DeadSpectators.leashFor(false)));
    }

    @Test
    @DisplayName("only dead players watching, nobody alive online: the wait is on a left body")
    void onlyTheDeadWait() {
        assertTrue(DeadSpectators.onlyTheDeadWait(0, 1));
        assertTrue(DeadSpectators.onlyTheDeadWait(0, 3));
        assertFalse(DeadSpectators.onlyTheDeadWait(1, 2), "someone alive is online");
        assertFalse(DeadSpectators.onlyTheDeadWait(0, 0), "nobody is watching");
    }

    @Test
    @DisplayName("only a dead player's spectator mode is spared Free Play")
    void freePlayExemption() {
        assertTrue(DeadSpectators.exemptFromFreePlay(true, GameType.SPECTATOR));
        assertFalse(DeadSpectators.exemptFromFreePlay(false, GameType.SPECTATOR), "a chosen spectator switch");
        assertFalse(DeadSpectators.exemptFromFreePlay(true, GameType.CREATIVE), "creative is never spared");
        assertFalse(DeadSpectators.exemptFromFreePlay(false, GameType.CREATIVE));
    }
}
