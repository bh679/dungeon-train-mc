package games.brennan.dungeontrain.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which recorded lives were really a Dungeon Totem save. */
class TotemSaveEchoSweepTest {

    private static CompoundTag holding(String mainHand, String offHand) {
        ListTag hands = new ListTag();
        for (String id : new String[] {mainHand, offHand}) {
            CompoundTag item = new CompoundTag();
            if (!id.isEmpty()) item.putString("id", id);
            hands.add(item);
        }
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("HandItems", hands);
        return snapshot;
    }

    @Test
    void aSaveAllTotemInEitherHandOnTheTrainIsASave() {
        assertTrue(TotemSaveEchoSweep.isTotemSave(holding("dungeontotems:weakness_totem", ""), true));
        assertTrue(TotemSaveEchoSweep.isTotemSave(holding("minecraft:iron_sword", "dungeontotems:morphing_totem"), true));
    }

    @Test
    void offTrainLivesAndOtherItemsAreKept() {
        assertFalse(TotemSaveEchoSweep.isTotemSave(holding("dungeontotems:weakness_totem", ""), false));
        assertFalse(TotemSaveEchoSweep.isTotemSave(holding("minecraft:totem_of_undying", "minecraft:shield"), true));
        assertFalse(TotemSaveEchoSweep.isTotemSave(holding("", ""), true));
        assertFalse(TotemSaveEchoSweep.isTotemSave(new CompoundTag(), true));
    }

    @Test
    void onlyTheFourSinglePurposeTotemsAreExempt() {
        long saveAll = PlayerMobTotemTiers.all().keySet().stream().filter(TotemSaveEchoSweep::savesFromAnyDeath).count();
        assertEquals(15, saveAll, "19 Dungeon Totems less void, feather, boom and fire");
        for (String name : new String[] {"void", "feather", "boom", "fire"}) {
            assertFalse(TotemSaveEchoSweep.savesFromAnyDeath("dungeontotems:" + name + "_totem"), name);
        }
    }
}
