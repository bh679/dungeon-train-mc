package games.brennan.dungeontrain.hack;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Unbreakable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class HackContainerCheckTest {

    private static final String FLAG = "test_flag";

    /** Flags an unbreakable item, the way the real sweep flags a hacked one. */
    private static final Predicate<ItemStack> CHECK = s -> {
        if (s.has(DataComponents.UNBREAKABLE)) {
            CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putBoolean(FLAG, true));
        }
        return true;
    };
    private static final Predicate<ItemStack> FLAGGED = s -> {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBoolean(FLAG);
    };

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack hacked() {
        ItemStack s = new ItemStack(Items.NETHERITE_SWORD);
        s.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        return s;
    }

    private static ItemStack shulker(ItemStack... items) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    private static List<ItemStack> boxItems(ItemStack box) {
        List<ItemStack> out = new ArrayList<>();
        box.get(DataComponents.CONTAINER).nonEmptyItemsCopy().forEach(out::add);
        return out;
    }

    @Test
    @DisplayName("A hacked item inside a shulker box is flagged in the box and returned")
    void flagsInsideShulker() {
        ItemStack box = shulker(new ItemStack(Items.DIRT, 64), hacked());
        List<ItemStack> found = HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> false, s -> null);
        assertEquals(1, found.size());
        assertTrue(FLAGGED.test(found.get(0)));
        List<ItemStack> stored = boxItems(box);
        assertFalse(FLAGGED.test(stored.get(0)), "dirt untouched");
        assertTrue(FLAGGED.test(stored.get(1)), "the flag is written back into the box");
        assertEquals(64, stored.get(0).getCount());
    }

    @Test
    @DisplayName("Nested containers are walked: a bundle inside a shulker box")
    void nested() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(hacked())));
        ItemStack box = shulker(bundle);
        List<ItemStack> found = HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> false, s -> null);
        assertEquals(1, found.size());
        ItemStack storedBundle = boxItems(box).get(0);
        ItemStack inner = storedBundle.get(DataComponents.BUNDLE_CONTENTS).itemsCopy().iterator().next();
        assertTrue(FLAGGED.test(inner));
    }

    @Test
    @DisplayName("Nothing hacked inside: nothing returned, the box component is left as it was")
    void cleanBoxUntouched() {
        ItemStack box = shulker(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.BREAD, 5));
        ItemContainerContents before = box.get(DataComponents.CONTAINER);
        assertTrue(HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> false, s -> null).isEmpty());
        assertSame(before, box.get(DataComponents.CONTAINER));
    }

    @Test
    @DisplayName("An item already flagged inside is returned without being changed")
    void alreadyFlagged() {
        ItemStack flagged = hacked();
        CHECK.test(flagged);
        ItemStack box = shulker(flagged);
        ItemContainerContents before = box.get(DataComponents.CONTAINER);
        assertEquals(1, HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> false, s -> null).size());
        assertSame(before, box.get(DataComponents.CONTAINER));
    }

    @Test
    @DisplayName("Not a container, or empty: nothing")
    void notAContainer() {
        assertTrue(HackContainerCheck.checkInside(hacked(), CHECK, FLAGGED, s -> false, s -> null).isEmpty());
        assertTrue(HackContainerCheck.checkInside(ItemStack.EMPTY, CHECK, FLAGGED, s -> false, s -> null).isEmpty());
    }

    @Test
    @DisplayName("A shulker box that also offers an item handler (NeoForge does) is walked once")
    void shulkerHandlerNotWalkedTwice() {
        ItemStack box = shulker(hacked(), new ItemStack(Items.DIRT));
        java.util.function.Function<ItemStack, net.neoforged.neoforge.items.IItemHandler> handlers = s ->
            s.has(DataComponents.CONTAINER) ? new net.neoforged.neoforge.items.ComponentItemHandler(s, DataComponents.CONTAINER, 27) : null;
        assertEquals(1, HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> false, handlers).size());
    }

    @Test
    @DisplayName("What onFound writes on an already-flagged item is written back into the box")
    void onFoundWritesBack() {
        ItemStack flagged = hacked();
        CHECK.test(flagged);
        ItemStack box = shulker(flagged);
        HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> {
            CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putString("rep", "Dev"));
            return true;
        }, s -> null);
        assertEquals("Dev", boxItems(box).get(0).get(DataComponents.CUSTOM_DATA).copyTag().getString("rep"));
    }

    @Test
    @DisplayName("forEachInside visits every item once, nested, and writes back changes")
    void forEachInsideVisits() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(Items.APPLE))));
        ItemStack box = shulker(new ItemStack(Items.DIRT), bundle);
        List<String> seen = new ArrayList<>();
        HackContainerCheck.forEachInside(box, s -> {
            seen.add(s.getItem().toString());
            if (s.is(Items.APPLE)) {
                CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putBoolean("seen", true));
                return true;
            }
            return false;
        }, s -> null);
        assertEquals(3, seen.size());
        ItemStack apple = boxItems(box).get(1).get(DataComponents.BUNDLE_CONTENTS).itemsCopy().iterator().next();
        assertTrue(apple.get(DataComponents.CUSTOM_DATA).copyTag().getBoolean("seen"));
    }

    private static final java.util.function.Consumer<ItemStack> FLAG_IT = CHECK::test;

    @Test
    @DisplayName("checkDeep flags a hacked item inside a shulker box and writes it back into the box")
    void deepFlagsInsideShulker() {
        ItemStack box = shulker(new ItemStack(Items.DIRT, 64), hacked());
        assertTrue(HackContainerCheck.checkDeep(box, FLAGGED, FLAG_IT, s -> null));
        List<ItemStack> stored = boxItems(box);
        assertFalse(FLAGGED.test(stored.get(0)));
        assertTrue(FLAGGED.test(stored.get(1)));
        assertFalse(FLAGGED.test(box), "the box itself is clean");
    }

    @Test
    @DisplayName("checkDeep reaches a bundle inside a shulker box")
    void deepNested() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(hacked())));
        ItemStack box = shulker(bundle);
        assertTrue(HackContainerCheck.checkDeep(box, FLAGGED, FLAG_IT, s -> null));
        ItemStack inner = boxItems(box).get(0).get(DataComponents.BUNDLE_CONTENTS).itemsCopy().iterator().next();
        assertTrue(FLAGGED.test(inner));
    }

    @Test
    @DisplayName("checkDeep flags a loose hacked item, and reports nothing new the second time")
    void deepLooseAndIdempotent() {
        ItemStack sword = hacked();
        assertTrue(HackContainerCheck.checkDeep(sword, FLAGGED, FLAG_IT, s -> null));
        assertTrue(FLAGGED.test(sword));
        assertFalse(HackContainerCheck.checkDeep(sword, FLAGGED, FLAG_IT, s -> null));
        ItemStack box = shulker(hacked());
        HackContainerCheck.checkDeep(box, FLAGGED, FLAG_IT, s -> null);
        ItemContainerContents after = box.get(DataComponents.CONTAINER);
        assertFalse(HackContainerCheck.checkDeep(box, FLAGGED, FLAG_IT, s -> null));
        assertSame(after, box.get(DataComponents.CONTAINER), "no rewrite when nothing changed");
    }

    @Test
    @DisplayName("checkDeep leaves a clean box's component untouched")
    void deepCleanBoxUntouched() {
        ItemStack box = shulker(new ItemStack(Items.DIAMOND_SWORD));
        ItemContainerContents before = box.get(DataComponents.CONTAINER);
        assertFalse(HackContainerCheck.checkDeep(box, FLAGGED, FLAG_IT, s -> null));
        assertSame(before, box.get(DataComponents.CONTAINER));
        assertFalse(HackContainerCheck.checkDeep(ItemStack.EMPTY, FLAGGED, FLAG_IT, s -> null));
    }
}
