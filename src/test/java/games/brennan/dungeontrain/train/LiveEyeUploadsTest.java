package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link LiveEyeUploads}, with a stick standing in for the Live Eye and a book for the TV. */
final class LiveEyeUploadsTest {

    private static final String EYE = "minecraft:stick";
    private static final RegistryAccess REGISTRIES = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack decidedTv(boolean boosted) {
        ItemStack tv = new ItemStack(Items.BOOK);
        LiveHeadpiecePendingTag.rememberPending(tv, boosted);
        return tv;
    }

    /** What {@code stack} is in the next world after travelling in a chest. */
    private static ItemStack travel(ItemStack stack) {
        ListTag items = new ListTag();
        items.add(stack.save(REGISTRIES));
        CompoundTag chest = new CompoundTag();
        chest.put("Items", items);
        ListTag blockEntities = new ListTag();
        blockEntities.add(chest);
        CompoundTag build = new CompoundTag();
        build.put("bes", blockEntities);
        LiveEyeUploads.restorePending(build, EYE);
        return ItemStack.parse(REGISTRIES, items.getCompound(0)).orElseThrow();
    }

    @Test
    void aDecidedTvTravelsAsAnUndecidedLiveEye() {
        ItemStack next = travel(decidedTv(false));
        assertTrue(next.is(Items.STICK));
        assertTrue(LiveHeadpiecePendingTag.isPending(next));
        assertFalse(LiveHeadpiecePendingTag.isBoosted(next));
        assertFalse(LiveHeadpiecePendingTag.isUntaken(next));
        assertTrue(LiveHeadpiecePendingTag.isBoosted(travel(decidedTv(true))));
    }

    @Test
    void aDecidedLiveEyeTravelsUndecidedToo() {
        ItemStack eye = new ItemStack(Items.STICK);
        LiveHeadpiecePendingTag.markUnclaimed(eye);
        LiveHeadpiecePendingTag.rememberPending(eye, false);
        ItemStack next = travel(eye);
        assertTrue(LiveHeadpiecePendingTag.isPending(next));
        assertFalse(LiveHeadpiecePendingTag.isUnclaimed(next));
    }

    @Test
    void onePackedInAShulkerBoxIsRestored() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT), decidedTv(false))));
        List<ItemStack> next = travel(box).get(DataComponents.CONTAINER).nonEmptyStream().toList();
        assertTrue(next.get(0).is(Items.DIRT));
        assertTrue(LiveHeadpiecePendingTag.isPending(next.get(1)));
    }

    @Test
    void everythingElseTravelsUntouched() {
        ItemStack plain = new ItemStack(Items.BOOK, 3);
        assertTrue(ItemStack.matches(plain, travel(plain)));
    }

    @Test
    void oneAPlayerTookIsTheirsAndStacksLikeAnyOther() {
        ItemStack taken = decidedTv(true);
        LiveHeadpiecePendingTag.clearUntaken(taken);
        assertTrue(ItemStack.isSameItemSameComponents(taken, new ItemStack(Items.BOOK)));
        assertEquals(Items.BOOK, travel(taken).getItem());
    }
}
