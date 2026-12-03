package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmeraldPriceTest {

    /**
     * The mod's 32-bit hash of a plain emerald and a plain emerald block. dp-relay's market-emeralds.js
     * LEGACY_HASH carries the same two values for the lots it mints: change both together.
     */
    static final String EMERALD_HASH = "1381086560";
    static final String EMERALD_BLOCK_HASH = "180575279";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void upToAStackAPriceIsEmeraldsPastItBlocksAndTheRest() {
        assertEquals(0, EmeraldPrice.blocksShown(64));
        assertEquals(64, EmeraldPrice.looseShown(64));
        assertEquals(7, EmeraldPrice.blocksShown(65));
        assertEquals(2, EmeraldPrice.looseShown(65));
        // AshSeven's 596: 66 blocks and 2 emeralds.
        assertEquals(66, EmeraldPrice.blocksShown(596));
        assertEquals(2, EmeraldPrice.looseShown(596));
        assertEquals(0, EmeraldPrice.looseShown(594));
    }

    @Test
    void stacksAreFullBlockStacksThenTheLooseEmeralds() {
        List<ItemStack> s = EmeraldPrice.stacks(596);
        assertEquals(3, s.size());
        assertTrue(s.get(0).is(Items.EMERALD_BLOCK) && s.get(0).getCount() == 64);
        assertTrue(s.get(1).is(Items.EMERALD_BLOCK) && s.get(1).getCount() == 2);
        assertTrue(s.get(2).is(Items.EMERALD) && s.get(2).getCount() == 2);
        assertEquals(596, EmeraldPrice.valueOf(s));
        assertEquals(1, EmeraldPrice.stacks(40).size());
        assertEquals(0, EmeraldPrice.stacks(0).size());
        assertEquals(EmeraldPrice.MAX, EmeraldPrice.valueOf(EmeraldPrice.stacks(EmeraldPrice.MAX)));
    }

    @Test
    void onlyPlainEmeraldsAndBlocksAreMoney() {
        assertEquals(10, EmeraldPrice.valueOf(new ItemStack(Items.EMERALD, 10)));
        assertEquals(90, EmeraldPrice.valueOf(new ItemStack(Items.EMERALD_BLOCK, 10)));
        assertEquals(0, EmeraldPrice.valueOf(new ItemStack(Items.DIAMOND, 10)));
        ItemStack named = new ItemStack(Items.EMERALD, 5);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky"));
        assertFalse(EmeraldPrice.isPlain(named));
        ItemStack stamped = new ItemStack(Items.EMERALD_BLOCK, 2);
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.put(games.brennan.dungeontrain.provenance.ItemProvenance.TAG, new net.minecraft.nbt.CompoundTag());
        stamped.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t));
        assertEquals(18, EmeraldPrice.valueOf(stamped));
        assertEquals(0, EmeraldPrice.valueOf(named));
    }

    @Test
    void payingUsesWholeBlocksThenLooseThenBreaksABlockForChange() {
        assertEquals(new EmeraldPrice.Take(66, 2, 0), EmeraldPrice.plan(100, 10, 596));
        // Only loose emeralds: no blocks touched.
        assertEquals(new EmeraldPrice.Take(0, 596, 0), EmeraldPrice.plan(0, 700, 596));
        // Only blocks: one more block is broken and 7 come back.
        assertEquals(new EmeraldPrice.Take(67, 0, 7), EmeraldPrice.plan(70, 0, 596));
        // Too few blocks for the whole-block part: loose emeralds make it up.
        assertEquals(new EmeraldPrice.Take(10, 506, 0), EmeraldPrice.plan(10, 600, 596));
        assertNull(EmeraldPrice.plan(66, 1, 596));
        assertEquals(new EmeraldPrice.Take(0, 0, 0), EmeraldPrice.plan(0, 0, 0));
    }

    @Test
    void clampKeepsAPriceInRange() {
        assertEquals(0, EmeraldPrice.clamp(-4));
        assertEquals(EmeraldPrice.MAX, EmeraldPrice.clamp(Long.MAX_VALUE));
        assertEquals(36_864, EmeraldPrice.MAX);
    }

    @Test
    void relayHashesMatch() {
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        assertEquals(EMERALD_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD), registries));
        assertEquals(EMERALD_BLOCK_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD_BLOCK), registries));
    }

    /**
     * Lots dp-relay mints for a 596 price (market-emeralds.js lots(596), copied verbatim): the mod reads
     * each back as the stack its row names, and its hash2 is the relay's.
     */
    @Test
    void relayMintedLotsDecodeAsTheirRows() {
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        String[][] lots = {
            {"H4sIAAAAAAAAE+NiYOBgYMpMYRDPzcxLTS5KTCuxSs1NLUrMSYlPyslPzmZmYE3OL80rYWBgcGAAAFMrPzAuAAAA", "minecraft:emerald_block", "64",
                "58d5ff396637aae790abbdf8a632cbe1c7c9b86643541215d404d04e82d27953"},
            {"H4sIAAAAAAAAE+NiYOBgYMpMYRDPzcxLTS5KTCuxSs1NLUrMSYlPyslPzmZmYE3OL80rYWBgYGIAANQGcPIuAAAA", "minecraft:emerald_block", "2",
                "58d5ff396637aae790abbdf8a632cbe1c7c9b86643541215d404d04e82d27953"},
            {"H4sIAAAAAAAAE+NiYOBgYMpMYRDMzcxLTS5KTCuxSs1NLUrMSWFmYE3OL80rYWBgYGIAAEzcpEwoAAAA", "minecraft:emerald", "2",
                "818aa395091265f76892f207abd677e0e2d7d4702c8dcd9d5b03e38e53e19fa6"},
        };
        int total = 0;
        for (String[] l : lots) {
            ItemStack s = MarketWire.decode(l[0], registries).orElseThrow();
            assertEquals(l[1], BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
            assertEquals(Integer.parseInt(l[2]), s.getCount());
            assertTrue(EmeraldPrice.isPlain(s));
            assertEquals(l[3], games.brennan.dungeontrain.market.MarketHash.ofBlob(l[0]).orElseThrow());
            total += EmeraldPrice.valueOf(s);
        }
        assertEquals(596, total);
    }
}
