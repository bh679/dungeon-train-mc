package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.player.DungeonChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When an empty chest may say its items are on another difficulty, and which it names. */
class OtherDifficultyChestHintTest {

    private static ListTag oneItem() {
        ListTag items = new ListTag();
        CompoundTag tag = new CompoundTag();
        tag.putInt(TributeChestStore.TAG_SLOT, 0);
        tag.putString("id", "minecraft:diamond");
        tag.putInt("count", 1);
        items.add(tag);
        return items;
    }

    @Test
    @DisplayName("Only on a difficulty's own chest: not Free Play, a test world, or a chest they all share")
    void applies() {
        assertTrue(OtherDifficultyChestHint.applies(false, false, true));
        assertFalse(OtherDifficultyChestHint.applies(true, false, true), "Free Play");
        assertFalse(OtherDifficultyChestHint.applies(false, true, true), "test world");
        assertFalse(OtherDifficultyChestHint.applies(false, false, false), "one chest for every difficulty");
    }

    @Test
    @DisplayName("Names the others that hold something, easiest first, never the one being played")
    void others() {
        assertEquals(List.of(Difficulty.NORMAL), OtherDifficultyChestHint.others(Difficulty.HARD, "normal"::equals));
        assertEquals(List.of(Difficulty.EASY, Difficulty.NORMAL),
            OtherDifficultyChestHint.others(Difficulty.HARD, Set.of("hard", "normal", "easy")::contains));
        assertEquals(List.of(), OtherDifficultyChestHint.others(Difficulty.HARD, "hard"::equals));
        assertEquals(List.of(), OtherDifficultyChestHint.others(Difficulty.HARD, key -> false));
    }

    @Test
    @DisplayName("A Free Play chest is no difficulty's")
    void freePlayChestNotNamed() {
        assertEquals(List.of(), OtherDifficultyChestHint.others(Difficulty.HARD,
            Set.of("freeplay", "normal_freeplay")::contains));
    }

    @Test
    @DisplayName("Emeralds alone count in the Dungeon Chest; bought sets alone, or a chest that can't be read, do not")
    void holds() {
        CompoundTag chest = new CompoundTag();
        assertFalse(OtherDifficultyChestHint.holdsAnything(null));
        assertFalse(OtherDifficultyChestHint.holdsAnything(chest));
        chest.putInt(DungeonChestStore.TAG_SETS, 2);
        assertFalse(OtherDifficultyChestHint.holdsAnything(chest));
        chest.putLong(DungeonChestStore.TAG_EMERALDS, 12);
        assertTrue(OtherDifficultyChestHint.holdsAnything(chest));
        CompoundTag gear = new CompoundTag();
        gear.put(DungeonChestStore.TAG_ITEMS, oneItem());
        assertTrue(OtherDifficultyChestHint.holdsAnything(gear));

        assertFalse(OtherDifficultyChestHint.holdsItems(null));
        assertFalse(OtherDifficultyChestHint.holdsItems(new ListTag()));
        assertTrue(OtherDifficultyChestHint.holdsItems(oneItem()));
    }

    @Test
    @DisplayName("A chest filled on Normal is found from Hard")
    void throughTheStore(@TempDir Path dir) {
        UUID uuid = UUID.randomUUID();
        TributeChestStore store = new TributeChestStore(dir);
        assertTrue(store.setItems(uuid, "normal", oneItem()));
        assertEquals(List.of(Difficulty.NORMAL), OtherDifficultyChestHint.others(Difficulty.HARD,
            key -> OtherDifficultyChestHint.holdsItems(store.tryItems(uuid, key))));
        assertEquals(List.of(), OtherDifficultyChestHint.others(Difficulty.NORMAL,
            key -> OtherDifficultyChestHint.holdsItems(store.tryItems(uuid, key))));
    }
}
