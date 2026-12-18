package games.brennan.dungeontrain.perks;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerkProfileFirstAppleTest {

    @Test
    void profileFlagIsSetWithoutTouchingTheRest() {
        CompoundTag root = new CompoundTag();
        root.putInt("Other", 7);
        assertFalse(PerkProfileStore.firstAppleFoundIn(root));
        CompoundTag next = PerkProfileStore.withFirstAppleFound(root);
        assertTrue(PerkProfileStore.firstAppleFoundIn(next));
        assertFalse(PerkProfileStore.firstAppleFoundIn(root), "the old root is unchanged");
        assertEquals(7, next.getInt("Other"));
    }
}
