package games.brennan.dungeontrain.trader;

import games.brennan.dungeontrain.editor.PotPlantBandGate.Source;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link WanderingTraderBandGate}: a wandering trader only sells blocks from bands already reached. */
final class WanderingTraderBandGateTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Stands in for a band block: a refused result. */
    private static final Predicate<MerchantOffer> NO_CACTUS = offer -> !offer.getResult().is(Items.CACTUS);

    private static VillagerTrades.ItemListing selling(Item item) {
        return (trader, rng) -> new MerchantOffer(new ItemCost(Items.EMERALD, 1), new ItemStack(item), 1, 0, 0f);
    }

    private static ResourceLocation id(String s) {
        return ResourceLocation.parse(s);
    }

    @Test
    @DisplayName("band items wait for their band; vanilla overworld items are always sold")
    void allows() {
        Set<Source> start = Set.of(Source.ANY);
        assertTrue(WanderingTraderBandGate.allows(id("minecraft:cactus"), start));
        assertFalse(WanderingTraderBandGate.allows(id("biomesoplenty:hellbark_sapling"), start));
        assertFalse(WanderingTraderBandGate.allows(id("betternether:soul_lily"), start));
        assertFalse(WanderingTraderBandGate.allows(id("minecraft:crimson_fungus"), start));

        Set<Source> later = EnumSet.of(Source.ANY, Source.NETHER, Source.BOP);
        assertTrue(WanderingTraderBandGate.allows(id("biomesoplenty:hellbark_sapling"), later));
        assertTrue(WanderingTraderBandGate.allows(id("minecraft:crimson_fungus"), later));
        assertFalse(WanderingTraderBandGate.allows(id("betterend:umbrella_moss"), later));
    }

    @Test
    @DisplayName("a gated generic listing answers null so vanilla draws another; allowed ones pass")
    void generic() {
        VillagerTrades.ItemListing[] gated = WanderingTraderBandGate.gateGeneric(
            new VillagerTrades.ItemListing[] {selling(Items.CACTUS), selling(Items.POPPY)}, NO_CACTUS);
        RandomSource rng = RandomSource.create(1);
        assertEquals(2, gated.length);
        assertNull(gated[0].getOffer(null, rng));
        assertTrue(gated[1].getOffer(null, rng).getResult().is(Items.POPPY));
    }

    @Test
    @DisplayName("a gated rare listing re-rolls from its pool")
    void rareRerolls() {
        VillagerTrades.ItemListing[] gated = WanderingTraderBandGate.gateRare(
            new VillagerTrades.ItemListing[] {selling(Items.CACTUS), selling(Items.POPPY)}, NO_CACTUS);
        for (long seed = 0; seed < 50; seed++) {
            MerchantOffer offer = gated[0].getOffer(null, RandomSource.create(seed));
            assertNotNull(offer, "seed " + seed);
            assertTrue(offer.getResult().is(Items.POPPY));
        }
    }

    @Test
    @DisplayName("a rare pool with nothing allowed gives no rare trade")
    void rareAllGated() {
        VillagerTrades.ItemListing[] gated = WanderingTraderBandGate.gateRare(
            new VillagerTrades.ItemListing[] {selling(Items.CACTUS)}, NO_CACTUS);
        assertNull(gated[0].getOffer(null, RandomSource.create(3)));
    }
}
