package games.brennan.dungeontrain.duel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The once-per-life mark: absent on a new life, set once a duel is called, and never death-proof. */
class DuelLifeLimitTest {

    @Test
    void newLifeHasNotCalledADuel() {
        assertFalse(DuelLifeLimit.used(new CompoundTag()));
    }

    @Test
    void markingUsesTheLife() {
        CompoundTag data = new CompoundTag();
        DuelLifeLimit.markUsed(data);
        assertTrue(DuelLifeLimit.used(data));
    }

    @Test
    void markIsNotKeptThroughDeath() {
        CompoundTag data = new CompoundTag();
        DuelLifeLimit.markUsed(data);
        assertFalse(data.getCompound(Player.PERSISTED_NBT_TAG).contains(DuelLifeLimit.KEY),
            "the mark must sit outside the part of player data that survives death");
    }
}
