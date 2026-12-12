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
        List<ItemStack> found = HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> null);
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
        List<ItemStack> found = HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> null);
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
        assertTrue(HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> null).isEmpty());
        assertSame(before, box.get(DataComponents.CONTAINER));
    }

    @Test
    @DisplayName("An item already flagged inside is returned without being changed")
    void alreadyFlagged() {
        ItemStack flagged = hacked();
        CHECK.test(flagged);
        ItemStack box = shulker(flagged);
        ItemContainerContents before = box.get(DataComponents.CONTAINER);
        assertEquals(1, HackContainerCheck.checkInside(box, CHECK, FLAGGED, s -> null).size());
        assertSame(before, box.get(DataComponents.CONTAINER));
    }

    @Test
    @DisplayName("Not a container, or empty: nothing")
    void notAContainer() {
        assertTrue(HackContainerCheck.checkInside(hacked(), CHECK, FLAGGED, s -> null).isEmpty());
        assertTrue(HackContainerCheck.checkInside(ItemStack.EMPTY, CHECK, FLAGGED, s -> null).isEmpty());
    }
}
