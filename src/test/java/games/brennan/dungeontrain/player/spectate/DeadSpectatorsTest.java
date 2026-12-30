package games.brennan.dungeontrain.player.spectate;

import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
        assertFalse(DeadSpectators.strayed(true, 0.0));
        assertFalse(DeadSpectators.strayed(true, leash * leash));
        assertTrue(DeadSpectators.strayed(true, leash * leash + 1.0));
        assertTrue(DeadSpectators.strayed(false, 0.0));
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
