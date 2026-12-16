package games.brennan.dungeontrain.cheat;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What may go into the Ender Chest from a world that never finished saving. */
class CarriedAllowanceTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack of(Item item, int n) {
        return new ItemStack(item, n);
    }

    private static ItemStack box(ItemStack... in) {
        ItemStack s = of(Items.SHULKER_BOX, 1);
        s.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(in)));
        return s;
    }

    private static CarriedAllowance carried(ItemStack... s) {
        return CarriedAllowance.of(List.of(s));
    }

    private static final ItemStack NONE = ItemStack.EMPTY;

    @Test
    void whatWasCarriedGoesIn() {
        var v = carried(of(Items.DIAMOND, 10)).judge(List.of(NONE), List.of(of(Items.DIAMOND, 10)));
        assertTrue(v.returned().isEmpty());
        assertEquals(10, v.kept().get(0).getCount());
        assertEquals(0, v.left().countOf(of(Items.DIAMOND, 1)));
    }

    @Test
    void aChestCopyComesBackOut() {
        var v = carried(of(Items.DIAMOND, 3)).judge(List.of(NONE, NONE),
            List.of(of(Items.DIAMOND, 5), of(Items.NETHERITE_INGOT, 1)));
        assertEquals(3, v.kept().get(0).getCount());
        assertTrue(v.kept().get(1).isEmpty());
        assertEquals(List.of(2, 1), v.returned().stream().map(ItemStack::getCount).toList());
    }

    /** Stash it, take it out in another world, come back for the copy in the chest. */
    @Test
    void theSameItemCanNotGoInTwice() {
        ItemStack d = of(Items.DIAMOND, 1);
        var first = carried(d).judge(List.of(NONE), List.of(d));
        var second = first.left().judge(List.of(NONE), List.of(d));
        assertEquals(1, second.returned().size());
    }

    @Test
    void takenOutMayGoBackIn() {
        ItemStack d = of(Items.DIAMOND, 4);
        var out = CarriedAllowance.EMPTY.judge(List.of(d), List.of(NONE));
        assertEquals(4, out.left().countOf(d));
        assertTrue(out.left().judge(List.of(NONE), List.of(d)).returned().isEmpty());
    }

    @Test
    void whatWasAlreadyThereStaysWhenACopyIsAdded() {
        ItemStack full = box(of(Items.DIAMOND, 2));
        var v = CarriedAllowance.EMPTY.judge(List.of(NONE, full), List.of(of(Items.DIAMOND, 2), full));
        assertTrue(ItemStack.matches(full, v.kept().get(1)));
        assertTrue(v.kept().get(0).isEmpty());
    }

    @Test
    void wornAndPartUsedGearIsStillTheSameGear() {
        ItemStack worn = of(Items.DIAMOND_SWORD, 1);
        worn.setDamageValue(400);
        assertTrue(carried(of(Items.DIAMOND_SWORD, 1)).judge(List.of(NONE), List.of(worn)).returned().isEmpty());
        assertTrue(carried(of(Items.ARROW, 64)).judge(List.of(NONE), List.of(of(Items.ARROW, 12))).returned().isEmpty());
    }

    @Test
    void aRenamedItemIsADifferentItem() {
        ItemStack named = of(Items.DIAMOND_SWORD, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("x"));
        assertEquals(1, carried(of(Items.DIAMOND_SWORD, 1)).judge(List.of(NONE), List.of(named)).returned().size());
    }

    @Test
    void shulkerContentsMayMoveAboutButNotGrow() {
        CarriedAllowance a = carried(box(of(Items.DIAMOND, 5)), of(Items.EMERALD, 2));
        assertTrue(a.judge(List.of(NONE, NONE), List.of(box(of(Items.EMERALD, 2)), of(Items.DIAMOND, 5))).returned().isEmpty());
        var v = a.judge(List.of(NONE), List.of(box(of(Items.DIAMOND, 6))));
        assertEquals(1, v.returned().size());
        assertTrue(v.kept().get(0).isEmpty());
        assertEquals(5, v.left().countOf(of(Items.DIAMOND, 1)), "a refused box spends nothing");
    }

    /** An item already moved out by the newer of the two saved copies is not carried. */
    @Test
    void onlyWhatBothSavedCopiesHoldCounts() {
        CarriedAllowance both = carried(of(Items.DIAMOND, 5), of(Items.EMERALD, 1)).common(carried(of(Items.DIAMOND, 2)));
        assertEquals(2, both.countOf(of(Items.DIAMOND, 1)));
        assertEquals(0, both.countOf(of(Items.EMERALD, 1)));
    }

    @Test
    void savesAndLoads() {
        RegistryAccess reg = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        CarriedAllowance a = carried(box(of(Items.DIAMOND, 5)), of(Items.ARROW, 300));
        assertEquals(a, CarriedAllowance.load(a.save(reg), reg));
    }
}
