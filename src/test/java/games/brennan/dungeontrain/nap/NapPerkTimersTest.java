package games.brennan.dungeontrain.nap;

import games.brennan.dungeonperks.perks.effects.tank.TankTotemPerk;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A nap saves perk cooldowns as the time left, since the next world's clock starts at 0. */
class NapPerkTimersTest {

    @Test
    void onlyThePerkTimersMove() {
        CompoundTag timers = new CompoundTag();
        timers.putLong(TankTotemPerk.READY_AT_TAG, 374_400);
        timers.putString("othermod", "kept");
        CompoundTag player = new CompoundTag();
        player.putFloat("Health", 14f);
        player.put(NapPerkTimers.PERSISTENT_DATA, timers);
        CompoundTag before = player.copy();

        CompoundTag napped = NapPerkTimers.rebased(player, 360_000);

        assertEquals(before, player, "the given tag is left alone");
        assertEquals(14_400, napped.getCompound(NapPerkTimers.PERSISTENT_DATA).getLong(TankTotemPerk.READY_AT_TAG));
        assertEquals("kept", napped.getCompound(NapPerkTimers.PERSISTENT_DATA).getString("othermod"));
        assertEquals(14f, napped.getFloat("Health"));
    }

    @Test
    void aPlayerWithNoModDataIsUnchanged() {
        CompoundTag player = new CompoundTag();
        player.putFloat("Health", 14f);
        assertEquals(player, NapPerkTimers.rebased(player, 360_000));
    }
}
