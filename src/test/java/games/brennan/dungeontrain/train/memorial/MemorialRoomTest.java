package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import games.brennan.dungeontrain.train.CarriageGenerationMode;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.ContentsFlip;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who a memorial still waits for, and what becomes of its flowers. */
final class MemorialRoomTest {

    private static final UUID A = new UUID(1, 1);
    private static final UUID B = new UUID(1, 2);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static MemorialRoom room() {
        FlowerTributePool.Book book = new FlowerTributePool.Book(1, 2L, "Steve", "Steve died", null,
            List.of(new Honour("Alex", "Steve", "Poppy", "block.minecraft.poppy", 0, 0)));
        MemorialRoom.Site site = new MemorialRoom.Site(A, -7, BlockPos.ZERO, CarriageVariant.custom("pen"),
            new CarriageDims(9, 7, 7), new CarriageGenerationConfig(CarriageGenerationMode.values()[0], 3, 1L), 0, false);
        return new MemorialRoom(site, book, ContentsFlip.Flip.NONE, null, Map.of(A, 10), false, false);
    }

    @Test
    void anchorOfACarriageBehindTheStart() {
        assertEquals(-9, room().site().anchor());
    }

    @Test
    @DisplayName("it leaves only when the last person owed turns away and nobody was inside")
    void leaves() {
        MemorialRoom shared = room().awaiting(B, 5);
        assertFalse(shared.leftBy(A).leaving());
        assertTrue(shared.leftBy(A).leftBy(B).leaving());
        assertFalse(shared.reachedBy(A).leftBy(B).leaving());
    }

    @Test
    void closestApproachOnlyShrinks() {
        assertEquals(4, room().awaiting(A, 4).awaiting(A, 30).owed().get(A));
    }

    @Test
    @DisplayName("extra flowers stack by kind, and more kinds than slots lose none")
    void barrel() {
        List<Block> flowers = new ArrayList<>(Collections.nCopies(70, Blocks.POPPY));
        flowers.addAll(List.of(Blocks.ALLIUM, Blocks.ALLIUM, Blocks.OAK_SAPLING));
        List<ItemStack> all = MemorialFlowers.stacks(flowers, 27);
        assertEquals(List.of(64, 6, 2, 1), all.stream().map(ItemStack::getCount).toList());
        List<ItemStack> tight = MemorialFlowers.stacks(flowers, 2);
        assertEquals(2, tight.size());
        assertEquals(73, tight.stream().mapToInt(ItemStack::getCount).sum());
        assertTrue(tight.get(1).is(Items.POPPY));
    }

    @Test
    @DisplayName("the most flowers a death can have, of far more kinds than the barrel has slots, lose none")
    void barrelOfManyKinds() {
        List<Block> flowers = BuiltInRegistries.BLOCK.stream()
            .filter(b -> !new ItemStack(b).isEmpty() && b.asItem().getDefaultMaxStackSize() == 64)
            .limit(85).flatMap(b -> Collections.nCopies(2, b).stream()).toList();
        List<ItemStack> stacks = MemorialFlowers.stacks(flowers, 27);
        assertEquals(27, stacks.size());
        assertEquals(170, stacks.stream().mapToInt(ItemStack::getCount).sum());
    }

    @Test
    void saplingsMushroomsAndWitherRosesStandInPots() {
        assertEquals(Blocks.POTTED_OAK_SAPLING, MemorialFlowers.standing(Blocks.OAK_SAPLING).getBlock());
        assertEquals(Blocks.POTTED_RED_MUSHROOM, MemorialFlowers.standing(Blocks.RED_MUSHROOM).getBlock());
        assertEquals(Blocks.POTTED_WITHER_ROSE, MemorialFlowers.standing(Blocks.WITHER_ROSE).getBlock());
        assertEquals(Blocks.SUNFLOWER, MemorialFlowers.standing(Blocks.SUNFLOWER).getBlock());
    }
}
