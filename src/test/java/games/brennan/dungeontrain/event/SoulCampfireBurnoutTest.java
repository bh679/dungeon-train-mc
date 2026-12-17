package games.brennan.dungeontrain.event;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoulCampfireBurnoutTest {

    @Test
    void goesOutOnTheHealThatReachesFifteenHearts() {
        CompoundTag data = new CompoundTag();
        for (int heal = 1; heal < 30; heal++) {
            assertFalse(SoulCampfireBurnout.addHealed(data, 1.0F), "went out after " + heal);
        }
        assertTrue(SoulCampfireBurnout.addHealed(data, 1.0F));
    }

    @Test
    void partHealsCountForWhatTheyRestored() {
        CompoundTag data = new CompoundTag();
        assertFalse(SoulCampfireBurnout.addHealed(data, 0.25F));
        assertFalse(SoulCampfireBurnout.addHealed(data, 0.5F));
        assertEquals(0.75F, data.getFloat(SoulCampfireBurnout.HEALED_KEY));
    }

    @Test
    void relitFireStartsAFreshAllowance() {
        CompoundTag data = new CompoundTag();
        assertTrue(SoulCampfireBurnout.addHealed(data, 30.0F));
        assertFalse(data.contains(SoulCampfireBurnout.HEALED_KEY));
        assertFalse(SoulCampfireBurnout.addHealed(data, 29.0F));
    }
}
