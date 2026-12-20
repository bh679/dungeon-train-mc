package games.brennan.dungeontrain.tribute;

import com.mojang.serialization.DynamicOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What may be taken back out of the Tribute Chest during a run. */
class TributeRunLedgerTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack of(Item item, int count) {
        return new ItemStack(item, count);
    }

    private static List<TributeRunDeposits.Entry> put(Item item, int count) {
        return List.of(new TributeRunDeposits.Entry(of(item, 1), count));
    }

    private static int total(List<ItemStack> stacks, Item item) {
        return stacks.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    @Test
    void whatWasAlreadyThereStays() {
        List<ItemStack> chest = List.of(of(Items.DIAMOND, 10));
        TributeRunLedger ledger = new TributeRunLedger(List.of(), chest);
        assertEquals(0, ledger.allowance(of(Items.DIAMOND, 1), chest));
        assertTrue(ledger.entries(chest).isEmpty());
    }

    @Test
    void onlyTheAmountPutInComesBackOut() {
        TributeRunLedger ledger = new TributeRunLedger(List.of(), List.of(of(Items.DIAMOND, 10)));
        assertEquals(5, ledger.allowance(of(Items.DIAMOND, 1), List.of(of(Items.DIAMOND, 15))));
        assertEquals(2, ledger.allowance(of(Items.DIAMOND, 1), List.of(of(Items.DIAMOND, 12))));
        assertEquals(0, ledger.allowance(of(Items.DIAMOND, 1), List.of(of(Items.DIAMOND, 10))));
    }

    @Test
    void putInEarlierThisRunStillCounts() {
        List<ItemStack> chest = List.of(of(Items.DIAMOND, 15));
        assertEquals(5, new TributeRunLedger(put(Items.DIAMOND, 5), chest).allowance(of(Items.DIAMOND, 1), chest));
    }

    @Test
    void aDifferentEnchantOrWearIsADifferentItem() {
        ItemStack worn = of(Items.IRON_SWORD, 1);
        worn.set(DataComponents.DAMAGE, 7);
        TributeRunLedger ledger = new TributeRunLedger(List.of(), List.of(of(Items.IRON_SWORD, 1)));
        List<ItemStack> now = List.of(of(Items.IRON_SWORD, 1), worn);
        assertEquals(1, ledger.allowance(worn, now));
        assertEquals(0, ledger.allowance(of(Items.IRON_SWORD, 1), now));
    }

    @Test
    void aVaultPayoutInBetweenNeverLeavesMoreThanTheChestHeld() {
        List<ItemStack> afterPayout = List.of(of(Items.DIAMOND, 3));
        TributeRunLedger ledger = new TributeRunLedger(put(Items.DIAMOND, 5), afterPayout);
        assertEquals(3, ledger.allowance(of(Items.DIAMOND, 1), afterPayout));
        // What goes in next adds to those three, not to the five on record.
        assertEquals(4, ledger.allowance(of(Items.DIAMOND, 1), List.of(of(Items.DIAMOND, 4))));
    }

    @Test
    void eachRoomKeyHasItsOwnRecordAndANewLifeHasNone() {
        TributeRunDeposits deposits = TributeRunDeposits.NONE.with("normal", put(Items.DIAMOND, 5));
        assertEquals(5, deposits.under("normal").get(0).count());
        assertTrue(deposits.under("freeplay").isEmpty());
        assertTrue(TributeRunDeposits.NONE.under("normal").isEmpty());
        assertEquals(TributeRunDeposits.NONE, deposits.with("normal", List.of()));
    }

    @Test
    void theRecordSurvivesASave() {
        DynamicOps<Tag> ops = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
            .createSerializationContext(NbtOps.INSTANCE);
        ItemStack named = of(Items.IRON_SWORD, 1);
        named.set(DataComponents.DAMAGE, 7);
        TributeRunDeposits deposits = TributeRunDeposits.NONE.with("normal",
            List.of(new TributeRunDeposits.Entry(named, 1), new TributeRunDeposits.Entry(of(Items.DIAMOND, 1), 300)));
        Tag tag = TributeRunDeposits.CODEC.encodeStart(ops, deposits).getOrThrow();
        List<TributeRunDeposits.Entry> back = TributeRunDeposits.CODEC.parse(ops, tag).getOrThrow().under("normal");
        assertTrue(ItemStack.isSameItemSameComponents(named, back.get(0).item()));
        assertEquals(300, back.get(1).count());
    }

    @Test
    void clicksThatTakeNeedSomethingOfThisRuns() {
        ItemStack slot = of(Items.DIAMOND, 15);
        for (ClickType click : List.of(ClickType.PICKUP, ClickType.QUICK_MOVE, ClickType.THROW)) {
            assertFalse(TributeRunLedger.allows(click, slot, ItemStack.EMPTY, 0), click.name());
            assertTrue(TributeRunLedger.allows(click, slot, ItemStack.EMPTY, 5), click.name());
        }
    }

    @Test
    void clicksThatMoveTheWholeStackNeedAllOfIt() {
        ItemStack slot = of(Items.DIAMOND, 15);
        assertFalse(TributeRunLedger.allows(ClickType.SWAP, slot, ItemStack.EMPTY, 14));
        assertTrue(TributeRunLedger.allows(ClickType.SWAP, slot, ItemStack.EMPTY, 15));
        assertTrue(TributeRunLedger.allows(ClickType.SWAP, ItemStack.EMPTY, of(Items.STICK, 1), 0));
        assertFalse(TributeRunLedger.allows(ClickType.PICKUP, slot, of(Items.STICK, 1), 14));
        assertTrue(TributeRunLedger.allows(ClickType.PICKUP, slot, of(Items.STICK, 1), 15));
    }

    @Test
    void puttingInIsAlwaysAllowedAndCollectingNever() {
        ItemStack old = of(Items.DIAMOND, 15);
        assertTrue(TributeRunLedger.allows(ClickType.PICKUP, old, of(Items.DIAMOND, 3), 0));
        assertTrue(TributeRunLedger.allows(ClickType.PICKUP, ItemStack.EMPTY, of(Items.DIAMOND, 3), 0));
        assertTrue(TributeRunLedger.allows(ClickType.QUICK_CRAFT, old, of(Items.DIAMOND, 3), 0));
        assertFalse(TributeRunLedger.allows(ClickType.PICKUP_ALL, old, of(Items.DIAMOND, 3), 15));
        assertFalse(TributeRunLedger.allows(ClickType.CLONE, old, ItemStack.EMPTY, 15));
    }

    @Test
    void anOldBundleTakesNothingInside() {
        ItemStack bundle = of(Items.BUNDLE, 1);
        assertFalse(TributeRunLedger.allows(ClickType.PICKUP, bundle, bundle.copy(), 0));
    }

    @Test
    void theFirstWriteLosesWhatWasTakenAndGainsNothing() {
        List<ItemStack> stored = Arrays.asList(of(Items.DIAMOND, 15), ItemStack.EMPTY, of(Items.STICK, 2));
        List<ItemStack> now = Arrays.asList(of(Items.STICK, 2), of(Items.DIAMOND, 10), of(Items.APPLE, 4));
        assertTrue(TributeRunLedger.tookAny(stored, now));
        List<ItemStack> first = TributeRunLedger.withoutTaken(stored, now);
        assertEquals(10, total(first, Items.DIAMOND));
        assertEquals(2, total(first, Items.STICK));
        assertEquals(0, total(first, Items.APPLE));
        assertEquals(15, stored.get(0).getCount());
    }

    @Test
    void movingThingsAroundTakesNothing() {
        assertFalse(TributeRunLedger.tookAny(
            List.of(of(Items.DIAMOND, 15), of(Items.STICK, 2)),
            List.of(of(Items.STICK, 2), of(Items.DIAMOND, 9), of(Items.DIAMOND, 6))));
    }

    /** Stands in for a photo pointed at its kept picture: the same item, told apart by a component. */
    private static ItemStack settled(ItemStack stack) {
        if (!stack.is(Items.PAPER) || stack.has(DataComponents.DAMAGE)) return stack;
        ItemStack out = stack.copy();
        out.set(DataComponents.DAMAGE, 1);
        return out;
    }

    @Test
    void aSettledPhotoStillComesBackOutAndNoMoreThanWentIn() {
        TributeRunDeposits settled = new TributeRunDeposits(java.util.Map.of("normal", put(Items.PAPER, 2)))
            .mapped("normal", TributeRunLedgerTest::settled);
        List<ItemStack> chest = List.of(settled(of(Items.PAPER, 5)));
        TributeRunLedger ledger = new TributeRunLedger(settled.under("normal"), chest);
        assertEquals(2, ledger.allowance(chest.get(0), chest));
    }

    @Test
    void settlingDepositsTwiceOrWithoutPhotosChangesNothing() {
        TributeRunDeposits plain = new TributeRunDeposits(java.util.Map.of("normal", put(Items.DIAMOND, 3)));
        assertTrue(plain == plain.mapped("normal", TributeRunLedgerTest::settled));
        TributeRunDeposits once = new TributeRunDeposits(java.util.Map.of("normal", put(Items.PAPER, 1)))
            .mapped("normal", TributeRunLedgerTest::settled);
        assertTrue(once == once.mapped("normal", TributeRunLedgerTest::settled));
        assertTrue(once == once.mapped("hard", TributeRunLedgerTest::settled));
    }
}
