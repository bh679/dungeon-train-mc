package games.brennan.dungeontrain.player.restart;

import games.brennan.dungeontrain.player.restart.PartyLife.Seen;
import games.brennan.dungeontrain.player.restart.PartyLife.State;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyLifeTest {

    private static Seen away(boolean bodyStands, boolean bodyKilled, boolean keptRun, boolean savedAlive) {
        return new Seen(false, false, bodyStands, bodyKilled, keptRun, savedAlive);
    }

    @Test
    @DisplayName("online: alive counts, and dead, watching or in the tribute room does not")
    void online() {
        assertEquals(State.ALIVE, PartyLife.of(new Seen(true, true, false, false, false, false)));
        assertNull(PartyLife.of(new Seen(true, false, false, false, false, true)));
    }

    @Test
    @DisplayName("someone who left counts by their body first, then by the life saved for them")
    void offline() {
        assertEquals(State.BODY, PartyLife.of(away(true, false, false, true)));
        assertEquals(State.AWAY, PartyLife.of(away(false, false, false, true)));
        assertNull(PartyLife.of(away(false, false, false, false)));
    }

    @Test
    @DisplayName("a killed body ends the saved life, but not a run kept for them by a bed save")
    void killedBody() {
        assertNull(PartyLife.of(away(false, true, false, true)));
        assertEquals(State.AWAY, PartyLife.of(away(false, false, true, false)));
    }

    @Test
    @DisplayName("a saved player is alive with health left, unless they were watching after a death")
    void savedPlayer() {
        assertTrue(PartyLives.savedAlive(saved(20.0F, 0)));
        assertTrue(PartyLives.savedAlive(saved(1.0F, 1)));
        assertFalse(PartyLives.savedAlive(saved(0.0F, 0)));
        assertFalse(PartyLives.savedAlive(saved(20.0F, 3)));
        assertFalse(PartyLives.savedAlive((CompoundTag) null));
    }

    private static CompoundTag saved(float health, int gameType) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("Health", health);
        tag.putInt("playerGameType", gameType);
        return tag;
    }
}
