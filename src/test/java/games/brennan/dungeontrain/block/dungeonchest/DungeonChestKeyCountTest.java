package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.player.DungeonChestStore;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every key in a stack is kept, not only the first. The open chest once shared its stacks with the copy it
 * compares against, so a key added to one already there changed both and was never saved.
 */
class DungeonChestKeyCountTest {

    private static final String PROFILE = "normal";
    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    /** What is in {@code slot} on reopening a chest that held {@code before} there and was changed by {@code change}. */
    private static int afterReopening(Path dir, int slot, ItemStack before, int change) {
        UUID player = UUID.randomUUID();
        List<ItemStack> items = new ArrayList<>(DungeonChestStore.Chest.empty().items());
        items.set(slot, before);
        new DungeonChestStore(dir).save(player, PROFILE, new DungeonChestStore.Chest(items, 0), registries);

        DungeonChestStore store = new DungeonChestStore(dir);
        DungeonChestStore.Chest opened = store.load(player, PROFILE, registries);
        SimpleContainer slots = DungeonChestMenu.holding(opened);
        // In place, as the game does when a stack joins one already in a slot, or part of it is taken.
        slots.getItem(slot).grow(change);
        DungeonChestStore.Chest now = new DungeonChestStore.Chest(DungeonChestMenu.contents(slots), 0);
        if (!DungeonChestMenu.sameChest(now, opened)) store.save(player, PROFILE, now, registries);

        return new DungeonChestStore(dir).load(player, PROFILE, registries).items().get(slot).getCount();
    }

    @Test
    void aSecondKeyIsKept(@TempDir Path dir) {
        for (int key = 0; key < DungeonChestSlots.KEY_IDS.size(); key++) {
            String id = DungeonChestSlots.KEY_IDS.get(key);
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            assertNotEquals(Items.AIR, item, id);
            assertEquals(2, afterReopening(dir, DungeonChestSlots.FIRST_KEY_SLOT + key, new ItemStack(item), 1), id);
        }
    }

    @Test
    void keysTakenFromAStackAreGone(@TempDir Path dir) {
        assertEquals(1, afterReopening(dir, DungeonChestSlots.FIRST_KEY_SLOT, new ItemStack(Items.TRIAL_KEY, 3), -2));
    }

    @Test
    void anUntouchedChestHasNothingToSave() {
        List<ItemStack> items = new ArrayList<>(DungeonChestStore.Chest.empty().items());
        items.set(DungeonChestSlots.FIRST_KEY_SLOT, new ItemStack(Items.TRIAL_KEY, 3));
        DungeonChestStore.Chest opened = new DungeonChestStore.Chest(items, 0);
        List<ItemStack> slots = DungeonChestMenu.contents(DungeonChestMenu.holding(opened));
        assertTrue(DungeonChestMenu.sameChest(new DungeonChestStore.Chest(slots, 0), opened));
    }
}
