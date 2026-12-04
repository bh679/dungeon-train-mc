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
        // A provenance-stamped stack hashes as a plain one, so it pays a price as the market counts it.
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        assertEquals(EmeraldPrice.BLOCK_HASH, MarketWire.componentHash(stamped, registries));
        ItemStack stampedEm = new ItemStack(Items.EMERALD, 7);
        stampedEm.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t.copy()));
        assertEquals(EmeraldPrice.EMERALD_HASH, MarketWire.componentHash(stampedEm, registries));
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
        assertEquals(4_608, EmeraldPrice.MAX);
    }

    /**
     * The hashes a plain emerald and a plain emerald block are known by. dp-relay's market-validate.js
     * EMERALD_VALUE carries the same two values to count a price paid: change both together.
     */
    @Test
    void relayHashesMatch() {
        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        assertEquals("1381086560", EmeraldPrice.EMERALD_HASH);
        assertEquals("180575279", EmeraldPrice.BLOCK_HASH);
        assertEquals(EmeraldPrice.EMERALD_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD), registries));
        assertEquals(EmeraldPrice.BLOCK_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD_BLOCK), registries));
    }

    @Test
    void aPriceFitsTheSlotsLeftBesideTheAskedItems() {
        assertEquals(596, EmeraldPrice.fitting(596, 3));
        // Two slots: the loose emeralds go, the blocks stay.
        assertEquals(594, EmeraldPrice.fitting(596, 2));
        // One slot: a full stack of blocks at most.
        assertEquals(576, EmeraldPrice.fitting(596, 1));
        assertEquals(40, EmeraldPrice.fitting(40, 1));
        assertEquals(0, EmeraldPrice.fitting(40, 0));
        assertEquals(EmeraldPrice.MAX, EmeraldPrice.fitting(Integer.MAX_VALUE, 8));
        assertEquals(6 * 64 * 9, EmeraldPrice.fitting(EmeraldPrice.MAX, 6));
    }

    @Test
    void aPriceGhostFillsWithTheOtherKindAtTheSameValue() {
        com.google.gson.JsonObject fullStack = EmeraldPrice.rows(603).get(0); // 64 blocks: 576 emeralds is no one stack
        assertNull(ConsignmentActions.otherMoney(fullStack));
        com.google.gson.JsonObject r = ConsignmentActions.otherMoney(row("minecraft:emerald_block", EmeraldPrice.BLOCK_HASH, 7));
        assertEquals("minecraft:emerald", r.get("id").getAsString());
        assertEquals(63, r.get("count").getAsInt());
        assertEquals(EmeraldPrice.EMERALD_HASH, r.get("hash").getAsString());
        r = ConsignmentActions.otherMoney(row("minecraft:emerald", EmeraldPrice.EMERALD_HASH, 63));
        assertEquals("minecraft:emerald_block", r.get("id").getAsString());
        assertEquals(7, r.get("count").getAsInt());
        assertNull(ConsignmentActions.otherMoney(row("minecraft:emerald", EmeraldPrice.EMERALD_HASH, 2)));
        assertNull(ConsignmentActions.otherMoney(row("minecraft:diamond", "x", 9)));
        assertNull(ConsignmentActions.otherMoney(row("minecraft:emerald", "renamed", 9)));
    }

    private static com.google.gson.JsonObject row(String id, String hash, int count) {
        com.google.gson.JsonObject r = new com.google.gson.JsonObject();
        r.addProperty("id", id);
        r.addProperty("hash", hash);
        r.addProperty("count", count);
        return r;
    }

    @Test
    void rowsAreTheStacksAsTheMarketMatchesThem() {
        List<com.google.gson.JsonObject> r = EmeraldPrice.rows(596);
        assertEquals(3, r.size());
        assertEquals("minecraft:emerald_block", r.get(0).get("id").getAsString());
        assertEquals(64, r.get(0).get("count").getAsInt());
        assertEquals(EmeraldPrice.BLOCK_HASH, r.get(1).get("hash").getAsString());
        assertEquals(EmeraldPrice.EMERALD_HASH, r.get(2).get("hash").getAsString());
        long total = 0;
        for (var row : r) total += EmeraldPrice.moneyValue(row.get("id").getAsString(), row.get("hash").getAsString(), row.get("count").getAsInt());
        assertEquals(596, total);
        assertEquals(0, EmeraldPrice.moneyValue("minecraft:emerald", "other", 5));
        assertEquals(0, EmeraldPrice.moneyValue("minecraft:diamond", EmeraldPrice.EMERALD_HASH, 5));
    }
}
