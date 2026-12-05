package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.item.VariantClipboardItem;
import games.brennan.dungeontrain.net.ContainerContentsEditPacket;
import games.brennan.dungeontrain.net.ContainerContentsSyncPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A vault's two loot tiers ({@link ContainerContentsPool.Tier}): Basic rolls first, Best rolls last with
 * its own range, Luck's extra roll is Basic alone, and Best survives every place a pool is saved or sent.
 */
final class VaultTierTest {

    private static final ResourceLocation DIAMOND = ResourceLocation.withDefaultNamespace("diamond");
    private static final ResourceLocation NETHERITE = ResourceLocation.withDefaultNamespace("netherite_ingot");
    private static final BlockPos CELL = new BlockPos(3, 0, 2);

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    /** Basic: 2-4 diamonds picks; Best: {@code bestMin}-{@code bestMax} netherite picks. */
    private static ContainerContentsPool tiered(int bestMin, int bestMax) {
        ContainerContentsPool best = new ContainerContentsPool(
            List.of(new ContainerContentsEntry(NETHERITE, 1, 1)), bestMin, bestMax);
        return new ContainerContentsPool(List.of(new ContainerContentsEntry(DIAMOND, 1, 1)), 2, 4,
            VaultLoot.GREEN_KEY, best);
    }

    private static long count(List<ItemStack> items, ResourceLocation id) {
        return items.stream().filter(s -> BuiltInRegistries.ITEM.getKey(s.getItem()).equals(id)).count();
    }

    @Test
    @DisplayName("Basic rolls first within its range, then Best within its own range, always last")
    void bestRollsLast() {
        for (long seed = 1; seed <= 60; seed++) {
            List<ItemStack> r = VaultLoot.rollTiers(tiered(1, 2), CELL, seed, 0, 0, 0, registries);
            long diamonds = count(r, DIAMOND);
            long netherite = count(r, NETHERITE);
            assertTrue(diamonds >= 2 && diamonds <= 4, "basic picks " + diamonds);
            assertTrue(netherite >= 1 && netherite <= 2, "best picks " + netherite);
            for (int i = 0; i < diamonds; i++) assertTrue(r.get(i).is(Items.DIAMOND), "basic first at " + i);
            for (int i = (int) diamonds; i < r.size(); i++) assertTrue(r.get(i).is(Items.NETHERITE_INGOT), "best last at " + i);
        }
    }

    @Test
    @DisplayName("Best at 0-0 rolls nothing, and Luck's extra roll (pass 1) is Basic alone")
    void noBestWhenZeroOrLuckPass() {
        for (long seed = 1; seed <= 30; seed++) {
            assertEquals(0, count(VaultLoot.rollTiers(tiered(0, 0), CELL, seed, 0, 0, 0, registries), NETHERITE));
            assertEquals(0, count(VaultLoot.rollTiers(tiered(1, 1), CELL, seed, 0, 0, 1, registries), NETHERITE));
        }
    }

    @Test
    @DisplayName("a pool without Best rolls exactly what the Basic roll alone gives")
    void noBestUnchanged() {
        ContainerContentsPool plain = tiered(1, 1).withBest(null);
        for (long seed = 1; seed <= 20; seed++) {
            List<ItemStack> tiers = VaultLoot.rollTiers(plain, CELL, seed, 0, 0, 0, registries);
            List<ItemStack> basic = ContainerContentsRoller.rollStacks(plain, VaultLoot.VAULT_SLOTS, CELL, seed,
                0, 0, true, registries);
            assertEquals(basic.size(), tiers.size());
            for (int i = 0; i < basic.size(); i++) assertTrue(ItemStack.matches(basic.get(i), tiers.get(i)));
        }
    }

    @Test
    @DisplayName("tier helpers: editing one tier keeps the other and the key; an empty 1-1 Best is no Best")
    void tierHelpers() {
        ContainerContentsPool pool = tiered(1, 1);
        ContainerContentsPool basic = pool.tier(ContainerContentsPool.Tier.BASIC).withFillMax(6);
        ContainerContentsPool back = pool.withTier(ContainerContentsPool.Tier.BASIC, basic);
        assertEquals(6, back.fillMax());
        assertEquals(VaultLoot.GREEN_KEY, back.vaultKey());
        assertEquals(pool.best(), back.best());

        ContainerContentsPool bestEdited = pool.withTier(ContainerContentsPool.Tier.BEST,
            pool.tier(ContainerContentsPool.Tier.BEST).withFillMax(3));
        assertEquals(3, bestEdited.best().fillMax());
        assertEquals(pool.entries(), bestEdited.entries());

        ContainerContentsPool cleared = pool.withTier(ContainerContentsPool.Tier.BEST, ContainerContentsPool.empty()
            .withFillMin(1).withFillMax(1));
        assertNull(cleared.best());
        assertFalse(cleared.hasBest());
        assertEquals(1, cleared.tier(ContainerContentsPool.Tier.BEST).fillMin());
    }

    @Test
    @DisplayName("Best survives the loot prefab text, and a file without it reads with no Best")
    void prefabTextRoundTrip() {
        ResourceLocation vault = ResourceLocation.withDefaultNamespace("vault");
        ContainerContentsPool pool = tiered(1, 2);
        ContainerContentsPool read = LootPrefabStore.poolFromText(LootPrefabStore.poolText(pool, vault)).orElseThrow();
        assertEquals(pool, read);

        ContainerContentsPool plain = pool.withBest(null);
        assertNull(LootPrefabStore.poolFromText(LootPrefabStore.poolText(plain, vault)).orElseThrow().best());
    }

    @Test
    @DisplayName("Best survives the variant clipboard's NBT")
    void clipboardRoundTrip() {
        ContainerContentsPool pool = tiered(2, 3);
        CompoundTag wrap = new CompoundTag();
        wrap.put("dt_pool", VariantClipboardItem.encodePool(pool));
        ContainerContentsPool read = VariantClipboardItem.decodePool(wrap);
        assertNotNull(read);
        assertEquals(pool.best(), read.best());
    }

    @Test
    @DisplayName("the sync packet carries a vault's tier tabs, and the edit packet its SELECT_TIER op")
    void packetsRoundTrip() {
        ContainerContentsSyncPacket.Tiers tiers = new ContainerContentsSyncPacket.Tiers(1, 3, 5, 1, 2);
        ContainerContentsSyncPacket sync = new ContainerContentsSyncPacket("plot", CELL, List.of(), 1, 2, 9,
            Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0), null, VaultLoot.GREEN_KEY, tiers);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sync.encode(buf);
        assertEquals(tiers, ContainerContentsSyncPacket.decode(buf).tiers());

        ContainerContentsEditPacket edit = new ContainerContentsEditPacket(
            ContainerContentsEditPacket.Op.SELECT_TIER, "plot", CELL, -1, "", 1);
        FriendlyByteBuf eb = new FriendlyByteBuf(Unpooled.buffer());
        edit.encode(eb);
        ContainerContentsEditPacket back = ContainerContentsEditPacket.decode(eb);
        assertEquals(ContainerContentsEditPacket.Op.SELECT_TIER, back.op());
        assertEquals(ContainerContentsPool.Tier.BEST, ContainerContentsPool.Tier.byId(back.delta()));
    }

    @Test
    @DisplayName("every bundled vault table starts with a Best tier copied from its Basic one")
    void bundledVaultsHaveBest() {
        for (String key : List.of(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.OMINOUS_KEY, VaultLoot.GREEN_KEY)) {
            ContainerContentsPool pool = VaultLoot.defaultPool(key);
            assertTrue(pool.hasBest(), key);
            assertEquals(1, pool.best().fillMin(), key);
            assertEquals(1, pool.best().fillMax(), key);
        }
    }
}
