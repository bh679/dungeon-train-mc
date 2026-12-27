package games.brennan.dungeontrain.tribute;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeHopperCapabilitiesTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SAM = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void onlyABlockInsideAVisitRoomHasAnOwner() {
        Map<UUID, BoundingBox> rooms = Map.of(
            ALEX, new BoundingBox(0, 0, 0, 10, 6, 12),
            SAM, new BoundingBox(0, 0, 100, 10, 6, 112));
        assertSame(ALEX, TributeHopperCapabilities.ownerOf(rooms, new BlockPos(5, 3, 11)));
        assertSame(SAM, TributeHopperCapabilities.ownerOf(rooms, new BlockPos(5, 3, 105)));
        assertNull(TributeHopperCapabilities.ownerOf(rooms, new BlockPos(5, 3, 50)));
        assertNull(TributeHopperCapabilities.ownerOf(Map.of(), new BlockPos(5, 3, 11)));
    }

    @Test
    void enderChestGivesOutButTakesNothingIn() {
        net.minecraft.world.SimpleContainer ender = new net.minecraft.world.SimpleContainer(27);
        ender.setItem(0, new ItemStack(Items.DIAMOND, 5));
        EnderChestHopperOutput out = new EnderChestHopperOutput(ender, Supplier::get);
        ItemStack apple = new ItemStack(Items.APPLE);
        assertSame(apple, out.insertItem(1, apple, false));
        assertTrue(ender.getItem(1).isEmpty());
        assertEquals(1, out.extractItem(0, 1, false).getCount());
        assertEquals(4, ender.getItem(0).getCount());
    }

    @Test
    void tributeChestStacksOnlyLikeItems() {
        assertEquals(64, TributeChestHopperInput.room(ItemStack.EMPTY, new ItemStack(Items.DIAMOND)));
        assertEquals(54, TributeChestHopperInput.room(new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.DIAMOND)));
        assertEquals(0, TributeChestHopperInput.room(new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.APPLE)));
        assertEquals(1, TributeChestHopperInput.room(ItemStack.EMPTY, new ItemStack(Items.DIAMOND_SWORD)));
    }
}
