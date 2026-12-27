package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.tribute.LockedDisk;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a player holds, for a room put back without it: never judged by a chest that could not be read. */
final class TributeRestoreHoldingsTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000ac");

    @TempDir
    Path dir;

    @Test
    @DisplayName("both chests known: all four are compared, an empty chest included")
    void known() {
        assertEquals(4, TributeRestoreEvents.holdings(new CompoundTag(), new ListTag(), new ListTag(), new CompoundTag()).size());
    }

    @Test
    @DisplayName("either chest unknown: there is nothing to compare by")
    void unknown() {
        assertNull(TributeRestoreEvents.holdings(new CompoundTag(), new ListTag(), null, new CompoundTag()));
        assertNull(TributeRestoreEvents.holdings(new CompoundTag(), new ListTag(), new ListTag(), null));
    }

    @Test
    @DisplayName("a Tribute Chest file held by another program makes the holdings unknown, then known again")
    void lockedTributeChest() {
        ListTag items = new ListTag();
        CompoundTag diamond = new CompoundTag();
        diamond.putInt("Slot", 0);
        diamond.putString("id", "minecraft:diamond");
        diamond.putInt("count", 3);
        items.add(diamond);
        assertTrue(new TributeChestStore(dir).setItems(PLAYER, "hard", items));
        LockedDisk disk = new LockedDisk();
        TributeChestStore tribute = new TributeChestStore(dir, disk.cache());
        DungeonChestStore dungeon = new DungeonChestStore(dir.resolve("dungeon"), disk.cache());
        disk.noRead.add(dir.resolve(PLAYER + ".dat"));
        assertNull(TributeRestoreEvents.holdings(new CompoundTag(), new ListTag(), tribute.tryItems(PLAYER, "hard"),
            dungeon.tryTag(PLAYER, "p")));
        disk.noRead.clear();
        assertNotNull(TributeRestoreEvents.holdings(new CompoundTag(), new ListTag(), tribute.tryItems(PLAYER, "hard"),
            dungeon.tryTag(PLAYER, "p")));
    }
}
