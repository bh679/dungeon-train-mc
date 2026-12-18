package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BetterEnd pedestals roll one item from their pool, saved where the pedestal loads it. */
final class ContainerContentsRollerEndPedestalTest {

    private static final BlockPos CELL = new BlockPos(2, 1, 4);
    private static final long SEED = 123456789L;

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    /** Always one item (fill 1..1), stacks of 16 so the count cap shows. */
    private static ContainerContentsPool pool() {
        return new ContainerContentsPool(List.of(
            new ContainerContentsEntry(ResourceLocation.withDefaultNamespace("arrow"), 16, 1),
            new ContainerContentsEntry(ResourceLocation.withDefaultNamespace("bread"), 16, 1)), 1, 1);
    }

    @Test
    @DisplayName("BetterEnd's decorative pedestals count, the infusion and eternal pedestals do not")
    void whichPedestals() {
        assertTrue(ContainerContentsRoller.isEndPedestalId("betterend", "quartz_pedestal"));
        assertTrue(ContainerContentsRoller.isEndPedestalId("betterend", "virid_jadestone_pedestal"));
        assertFalse(ContainerContentsRoller.isEndPedestalId("betterend", "infusion_pedestal"));
        assertFalse(ContainerContentsRoller.isEndPedestalId("betterend", "eternal_pedestal"));
        assertFalse(ContainerContentsRoller.isEndPedestalId("minecraft", "quartz_pedestal"));
        assertFalse(ContainerContentsRoller.isEndPedestalId("betterend", "quartz_pillar"));
        assertTrue(ContainerContentsRoller.isEndPedestalId("dungeontrain", "stage_pedestal"));
    }

    @Test
    @DisplayName("the roll writes one item under active_item and no Items list")
    void rollsOneItemUnderActiveItem() {
        CompoundTag base = new CompoundTag();
        base.put("Items", new ListTag());
        CompoundTag out = ContainerContentsRoller.rollEndPedestal(pool(), pool().totalWeight(), CELL, SEED, 7, 7,
            base, registries);
        assertFalse(out.contains("Items"), "a pedestal never loads an Items list");
        assertTrue(out.contains(ContainerContentsRoller.NBT_PEDESTAL_ITEM));
        ItemStack stack = ItemStack.parseOptional(registries, out.getCompound(ContainerContentsRoller.NBT_PEDESTAL_ITEM));
        assertFalse(stack.isEmpty());
        assertEquals(1, stack.getCount(), "a pedestal holds a single item");
    }

    @Test
    @DisplayName("the pedestal's item is fingerprinted like a vase's")
    void fingerprintSeesActiveItem() {
        CompoundTag out = ContainerContentsRoller.rollEndPedestal(pool(), pool().totalWeight(), CELL, SEED, 7, 7,
            null, registries);
        assertTrue(RolledItemsFingerprint.hashOfSaved(out, registries).isPresent());
        CompoundTag stamped = RolledItemsFingerprint.stamp(out, registries);
        assertTrue(RolledItemsFingerprint.isPristine(stamped, registries));
    }

    @Test
    @DisplayName("a Stage Pedestal lists its pool's items for the preview; a real pedestal drops the list")
    void stagePedestalPreview() {
        CompoundTag stage = ContainerContentsRoller.withPedestalPreview(new CompoundTag(), pool());
        ListTag ids = stage.getList(ContainerContentsRoller.NBT_PEDESTAL_PREVIEW, net.minecraft.nbt.Tag.TAG_STRING);
        assertEquals(List.of("minecraft:arrow", "minecraft:bread"), List.of(ids.getString(0), ids.getString(1)));
        assertEquals(2, ids.size());
        CompoundTag real = ContainerContentsRoller.withPedestalPreview(stage.copy(), null);
        assertFalse(real.contains(ContainerContentsRoller.NBT_PEDESTAL_PREVIEW));
    }
}
