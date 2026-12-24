package games.brennan.dungeontrain.event;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link LiveEyeHoldings#replaceFirst}, with a stick standing in for the Live Eye. */
final class LiveEyeHoldingsTest {

    private static final Predicate<ItemStack> STICK = s -> s.is(Items.STICK);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack bundle(ItemStack... items) {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(items)));
        return bundle;
    }

    private static List<ItemStack> inBundle(ItemStack bundle) {
        return bundle.get(DataComponents.BUNDLE_CONTENTS).itemCopyStream().toList();
    }

    @Test
    @DisplayName("the match itself is replaced; a stack without one is returned untouched")
    void replacesTheStackItself() {
        assertTrue(LiveEyeHoldings.replaceFirst(new ItemStack(Items.STICK), STICK, ItemStack.EMPTY).isEmpty());
        ItemStack dirt = new ItemStack(Items.DIRT, 5);
        assertSame(dirt, LiveEyeHoldings.replaceFirst(dirt, STICK, ItemStack.EMPTY));
        assertSame(ItemStack.EMPTY, LiveEyeHoldings.replaceFirst(ItemStack.EMPTY, STICK, new ItemStack(Items.BOOK)));
    }

    @Test
    @DisplayName("one packed in a bundle is taken out and the rest stays, the original bundle unchanged")
    void takesItOutOfABundle() {
        ItemStack bundle = bundle(new ItemStack(Items.DIRT, 3), new ItemStack(Items.STICK), new ItemStack(Items.BOOK));
        ItemStack left = LiveEyeHoldings.replaceFirst(bundle, STICK, ItemStack.EMPTY);
        assertEquals(List.of(Items.DIRT, Items.BOOK), inBundle(left).stream().map(ItemStack::getItem).toList());
        assertEquals(3, inBundle(bundle).size());
        ItemStack plain = bundle(new ItemStack(Items.DIRT));
        assertSame(plain, LiveEyeHoldings.replaceFirst(plain, STICK, ItemStack.EMPTY));
    }

    @Test
    @DisplayName("only the first match goes, and a shulker box keeps its slots in place")
    void onlyTheFirst() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
            List.of(new ItemStack(Items.STICK), new ItemStack(Items.DIRT), new ItemStack(Items.STICK))));
        ItemStack left = LiveEyeHoldings.replaceFirst(box, STICK, ItemStack.EMPTY);
        List<ItemStack> slots = left.get(DataComponents.CONTAINER).stream().toList();
        assertTrue(slots.get(0).isEmpty());
        assertTrue(slots.get(1).is(Items.DIRT));
        assertTrue(slots.get(2).is(Items.STICK));
    }
}
