package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.world.OwnerSave;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** The order a Dungeon Chest and an inventory are saved in, and what becomes of a held stack. */
class DungeonChestCommitTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static BooleanSupplier step(List<String> ran, String name, boolean ok) {
        return () -> {
            ran.add(name);
            return ok;
        };
    }

    @Test
    void eachStepWaitsForTheOneBefore() {
        for (int fails = 0; fails <= 3; fails++) {
            List<String> ran = new ArrayList<>();
            boolean done = OwnerSave.inOrder(step(ran, "out", fails != 0), step(ran, "player", fails != 1),
                step(ran, "chest", fails != 2));
            assertEquals(fails == 3, done);
            assertEquals(List.of("out", "player", "chest").subList(0, Math.min(3, fails + 1)), ran);
        }
    }

    private static List<ItemStack> empty() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) out.add(ItemStack.EMPTY);
        return out;
    }

    @Test
    void aHeldStackGoesInAFreeSlotThatTakesIt() {
        List<ItemStack> before = empty();
        List<ItemStack> after = DungeonChestSlots.withHeld(before, new ItemStack(Items.IRON_SWORD), 1);
        assertTrue(after.get(4).is(Items.IRON_SWORD));
        assertTrue(before.get(4).isEmpty(), "the chest itself is not touched");
    }

    @Test
    void aHeldStackJoinsTheRestOfItsOwn() {
        List<ItemStack> items = empty();
        items.set(9, new ItemStack(Items.TRIAL_KEY, 3));
        assertEquals(5, DungeonChestSlots.withHeld(items, new ItemStack(Items.TRIAL_KEY, 2), 1).get(9).getCount());
    }

    @Test
    void aHeldStackGoesOnlyInASetThatIsOwned() {
        List<ItemStack> items = empty();
        items.set(0, new ItemStack(Items.IRON_HELMET));
        ItemStack held = new ItemStack(Items.DIAMOND_HELMET);
        assertTrue(DungeonChestSlots.withHeld(items, held, 1).get(12).isEmpty());
        assertTrue(DungeonChestSlots.withHeld(items, held, 2).get(12).is(Items.DIAMOND_HELMET));
    }

    @Test
    void aHeldStackWithNowhereToGoChangesNothing() {
        assertTrue(DungeonChestSlots.withHeld(empty(), new ItemStack(Items.DIRT), 1).stream().allMatch(ItemStack::isEmpty));
    }
}
