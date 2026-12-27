package games.brennan.dungeontrain.market;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link MarketValue#elytraPart}: the elytras in a stack, boxes included, for the higher listing fee. */
final class MarketValueElytraTest {

    /** Elytra 640, everything else 16, per item. */
    private static final ToIntFunction<ItemStack> PRICE = s -> s.is(Items.ELYTRA) ? 640 : 16;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void anElytraIsAllElytra() {
        ItemStack elytra = new ItemStack(Items.ELYTRA);
        assertEquals(640, MarketValue.elytraPart(elytra, PRICE, 0));
        assertEquals(MarketValue.of(elytra, PRICE, 0), MarketValue.elytraPart(elytra, PRICE, 0));
    }

    @Test
    void aBoxCountsOnlyTheElytrasInside() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
            List.of(new ItemStack(Items.ELYTRA), new ItemStack(Items.DIRT, 10))));
        assertEquals(640, MarketValue.elytraPart(box, PRICE, 0));
        assertEquals(16 + 640 + 160, MarketValue.of(box, PRICE, 0));
    }

    @Test
    void otherItemsHaveNoElytraPart() {
        assertEquals(0, MarketValue.elytraPart(new ItemStack(Items.DIAMOND_CHESTPLATE), PRICE, 0));
    }
}
