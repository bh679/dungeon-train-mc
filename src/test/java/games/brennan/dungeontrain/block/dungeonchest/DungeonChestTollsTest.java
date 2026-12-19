package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.provenance.ItemProvenance;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What taking gear early costs, and what putting it back returns. */
class DungeonChestTollsTest {

    private static final String NOW = "now", OLD = "old";
    private static final ItemStack NONE = ItemStack.EMPTY;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack sword() {
        return new ItemStack(Items.DIAMOND_SWORD);
    }

    private static DungeonChestTolls opened() {
        return DungeonChestTolls.opened(List.of(OLD, ""));
    }

    private static DungeonChestTolls takeSword() {
        return opened().settle(List.of(sword(), NONE), List.of(NONE, NONE), i -> 20, NOW);
    }

    @Test
    void takingEarlyIsCharged() {
        DungeonChestTolls taken = takeSword();
        assertEquals(-20, taken.bankChange());
        assertEquals(List.of("", ""), taken.lives());
        assertEquals(1, taken.paid().size());
    }

    @Test
    void takingWhatIsFreeIsNot() {
        DungeonChestTolls taken = opened().settle(List.of(sword(), NONE), List.of(NONE, NONE), i -> 0, NOW);
        assertEquals(0, taken.bankChange());
        assertTrue(taken.paid().isEmpty());
    }

    @Test
    void puttingItBackAnywhereRefundsItOnceAndItWaitsAgain() {
        DungeonChestTolls back = takeSword().settle(List.of(NONE, NONE), List.of(NONE, sword()), i -> 0, NOW);
        assertEquals(20, back.bankChange());
        assertEquals(List.of("", OLD), back.lives());
        DungeonChestTolls second = back.settle(List.of(NONE, sword()), List.of(sword(), sword()), i -> 20, NOW);
        assertEquals(0, second.bankChange());
        assertEquals(List.of(NOW, OLD), second.lives());
    }

    @Test
    void somethingElsePutInIsFreeThisLife() {
        DungeonChestTolls in = takeSword().settle(List.of(NONE, NONE),
            List.of(new ItemStack(Items.IRON_SWORD), NONE), i -> 0, NOW);
        assertEquals(0, in.bankChange());
        assertEquals(List.of(NOW, ""), in.lives());
        assertEquals(1, in.paid().size());
    }

    @Test
    void aWornCopyIsNotTheOnePaidFor() {
        ItemStack worn = sword();
        worn.setDamageValue(3);
        assertEquals(0, takeSword().settle(List.of(NONE, NONE), List.of(worn, NONE), i -> 0, NOW).bankChange());
    }

    @Test
    void aHistoryWrittenWhileHeldDoesNotLoseTheRefund() {
        ItemStack held = sword();
        ItemProvenance.claim(held, UUID.randomUUID(), "Steve", 20000, Optional.empty(), 7, 0);
        DungeonChestTolls back = takeSword().settle(List.of(NONE, NONE), List.of(held, NONE), i -> 0, NOW);
        assertEquals(20, back.bankChange());
        assertEquals(List.of(OLD, ""), back.lives());
    }

    private static ItemStack swordFrom(int level) {
        ItemStack stack = sword();
        ItemProvenance.markFresh(stack, OptionalInt.empty());
        ItemProvenance.claim(stack, UUID.randomUUID(), "Steve", 20000, Optional.empty(), level, 0);
        return stack;
    }

    @Test
    void aLookalikeSwappedInDoesNotGetThePriceBack() {
        ItemStack strong = swordFrom(90), crafted = swordFrom(1);
        DungeonChestTolls out = opened().settle(List.of(strong, NONE), List.of(NONE, NONE), i -> 100, NOW);
        assertEquals(0, out.settle(List.of(NONE, NONE), List.of(crafted, NONE), i -> 0, NOW).bankChange());
        DungeonChestTolls oneClick = opened().settle(List.of(strong, NONE), List.of(crafted, NONE), i -> 100, NOW);
        assertEquals(-100, oneClick.bankChange());
        assertEquals(1, oneClick.paid().size());
    }

    @Test
    void twoLookalikesEachRefundTheirOwnPrice() {
        ItemStack strong = swordFrom(90), weak = swordFrom(50);
        int[] prices = {100, 20};
        DungeonChestTolls out = opened().settle(List.of(strong, weak), List.of(NONE, NONE), i -> prices[i], NOW);
        assertEquals(-120, out.bankChange());
        DungeonChestTolls back = out.settle(List.of(NONE, NONE), List.of(weak, NONE), i -> 0, NOW);
        assertEquals(20, back.bankChange());
        assertEquals(100, back.settle(List.of(weak, NONE), List.of(weak, strong), i -> 0, NOW).bankChange());
    }

    @Test
    void swappingChargesForWhatCameOut() {
        DungeonChestTolls swapped = opened().settle(List.of(sword(), NONE),
            List.of(new ItemStack(Items.IRON_SWORD), NONE), i -> 20, NOW);
        assertEquals(-20, swapped.bankChange());
        assertEquals(List.of(NOW, ""), swapped.lives());
        DungeonChestTolls back = swapped.settle(List.of(new ItemStack(Items.IRON_SWORD), NONE),
            List.of(sword(), NONE), i -> 0, NOW);
        assertEquals(20, back.bankChange());
        assertEquals(List.of(OLD, ""), back.lives());
    }

    @Test
    void partOfAStackPaysForAllOfIt() {
        ItemStack two = new ItemStack(Items.SNOWBALL, 2), one = new ItemStack(Items.SNOWBALL);
        DungeonChestTolls taken = opened().settle(List.of(two, NONE), List.of(one, NONE), i -> 20, NOW);
        assertEquals(-20, taken.bankChange());
        assertEquals(List.of(NOW, ""), taken.lives());
        assertTrue(taken.paid().isEmpty());
        assertEquals(0, taken.settle(List.of(one, NONE), List.of(two, NONE), i -> 0, NOW).bankChange());
    }
}
