package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two-tier vault end to end, the way a placed vault rolls it: {@link VaultLoot#writeVault} stamps the
 * pool into a real {@link VaultBlockEntity}'s data, and {@link VaultLoot#rollForPlayer} unlocks it as one
 * player after another. Basic items come first, the Best tier's items last and within its own range,
 * Luck's extra pass is Basic alone, and each player always gets the same reward.
 */
final class VaultTierUnlockTest {

    private static final BlockPos CELL = new BlockPos(4, 1, 3);
    private static final long SEED = 987654321L;
    private static final int PLAYERS = 200;

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    /** Basic: diamonds and emeralds, 2-4 picks; Best: netherite ingots or a heavy core, {@code min}-{@code max} picks. */
    private static ContainerContentsPool tiered(int min, int max) {
        ContainerContentsPool best = new ContainerContentsPool(List.of(
            new ContainerContentsEntry(id("netherite_ingot"), 1, 3),
            new ContainerContentsEntry(id("heavy_core"), 1, 1)), min, max);
        return new ContainerContentsPool(List.of(
            new ContainerContentsEntry(id("diamond"), 1, 1),
            new ContainerContentsEntry(id("emerald"), 1, 1)), 2, 4, VaultLoot.OMINOUS_KEY, best);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    /** A vault block entity carrying {@code pool} exactly as placement stamps it. */
    private static VaultBlockEntity placed(ContainerContentsPool pool) {
        CompoundTag nbt = VaultLoot.writeVault(pool, CELL, SEED, 7, 7, null, registries);
        VaultBlockEntity be = new VaultBlockEntity(BlockPos.ZERO, Blocks.VAULT.defaultBlockState());
        be.getPersistentData().put(VaultLoot.TAG_VAULT, nbt.getCompound("NeoForgeData").getCompound(VaultLoot.TAG_VAULT));
        assertTrue(VaultLoot.hasPool(be), "the stamped pool reads back");
        return be;
    }

    private static boolean isBest(ItemStack s) {
        return s.is(Items.NETHERITE_INGOT) || s.is(Items.HEAVY_CORE);
    }

    private static List<UUID> players() {
        Random r = new Random(42);
        return java.util.stream.IntStream.range(0, PLAYERS).mapToObj(i -> new UUID(r.nextLong(), r.nextLong())).toList();
    }

    @Test
    @DisplayName("each unlock: 2-4 Basic items first, then 1-2 Best items last; every player differs, each repeats")
    void unlockRollsBothTiersInOrder() {
        VaultBlockEntity be = placed(tiered(1, 2));
        int sawTwoBest = 0;
        java.util.Set<String> distinct = new java.util.HashSet<>();
        for (UUID player : players()) {
            List<ItemStack> r = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
            int firstBest = 0;
            while (firstBest < r.size() && !isBest(r.get(firstBest))) firstBest++;
            int basic = firstBest;
            int best = r.size() - firstBest;
            assertTrue(basic >= 2 && basic <= 4, "basic picks " + basic + " in " + r);
            assertTrue(best >= 1 && best <= 2, "best picks " + best + " in " + r);
            for (int i = firstBest; i < r.size(); i++) assertTrue(isBest(r.get(i)), "Best items stay last: " + r);
            if (best == 2) sawTwoBest++;
            distinct.add(r.toString());

            List<ItemStack> again = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
            assertEquals(r.size(), again.size());
            for (int i = 0; i < r.size(); i++) assertTrue(ItemStack.matches(r.get(i), again.get(i)), "same player, same reward");
        }
        assertTrue(sawTwoBest > 0, "Best's max of 2 is reachable");
        assertTrue(distinct.size() > 20, "players get different rewards: " + distinct.size());
    }

    /** The order the vault throws items out: vanilla pops its list from the end. */
    private static List<ItemStack> ejected(List<ItemStack> handedToVanilla) {
        List<ItemStack> out = new java.util.ArrayList<>(handedToVanilla);
        java.util.Collections.reverse(out);
        return out;
    }

    @Test
    @DisplayName("ejected: the reward in roll order, Basic first, then Best, Luck's Best rolls last")
    void ejectsBestLast() {
        VaultBlockEntity be = placed(tiered(1, 2));
        for (UUID player : players()) {
            List<ItemStack> reward = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
            List<ItemStack> withLuck = new java.util.ArrayList<>(reward);
            for (int pass = 1; pass <= 2; pass++) {
                withLuck.addAll(VaultLoot.rollBestForPlayer(be, player, registries, pass).orElseThrow());
            }
            List<ItemStack> out = ejected(VaultLoot.ejectOrder(withLuck));
            assertEquals(withLuck.size(), out.size());
            for (int i = 0; i < out.size(); i++) assertTrue(ItemStack.matches(withLuck.get(i), out.get(i)), "roll order: " + out);
            assertFalse(isBest(out.getFirst()), "the first item out is Basic: " + out);
            assertTrue(isBest(out.getLast()), "the last item out is Best: " + out);
        }
    }

    @Test
    @DisplayName("a pool with no Best tier ejects its reward in roll order")
    void noBestEjectsInRollOrder() {
        VaultBlockEntity be = placed(tiered(1, 1).withBest(null));
        UUID player = players().get(0);
        List<ItemStack> reward = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
        List<ItemStack> out = ejected(VaultLoot.ejectOrder(reward));
        for (int i = 0; i < out.size(); i++) assertTrue(ItemStack.matches(reward.get(i), out.get(i)));
    }

    @Test
    @DisplayName("Luck's extra roll (pass 1) never carries a Best item")
    void luckPassIsBasicOnly() {
        VaultBlockEntity be = placed(tiered(1, 2));
        for (UUID player : players()) {
            List<ItemStack> extra = VaultLoot.rollForPlayer(be, player, registries, 1).orElseThrow();
            assertFalse(extra.isEmpty());
            assertTrue(extra.stream().noneMatch(VaultTierUnlockTest::isBest), "luck extra " + extra);
        }
    }

    @Test
    @DisplayName("Best 0-0, or a pool with no Best tier, unlocks with Basic items only")
    void noBestRollsBasicOnly() {
        for (ContainerContentsPool pool : List.of(tiered(0, 0), tiered(1, 1).withBest(null))) {
            VaultBlockEntity be = placed(pool);
            for (UUID player : players()) {
                List<ItemStack> r = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
                assertTrue(r.size() >= 2 && r.size() <= 4, "basic only " + r);
                assertTrue(r.stream().noneMatch(VaultTierUnlockTest::isBest), "no Best item " + r);
            }
        }
    }

    @Test
    @DisplayName("over many unlocks, Best's weights hold: netherite about three times as often as the heavy core")
    void bestWeightsHold() {
        VaultBlockEntity be = placed(tiered(1, 1));
        int netherite = 0;
        int core = 0;
        for (UUID player : players()) {
            ItemStack last = VaultLoot.rollForPlayer(be, player, registries).orElseThrow().getLast();
            if (last.is(Items.NETHERITE_INGOT)) netherite++;
            if (last.is(Items.HEAVY_CORE)) core++;
        }
        assertEquals(PLAYERS, netherite + core, "exactly one Best item, always last");
        double share = (double) netherite / PLAYERS;
        assertTrue(share > 0.62 && share < 0.88, "netherite share " + share + " (expected 0.75)");
    }

    @Test
    @DisplayName("every bundled vault table stamps into a vault with its Best tier intact")
    void bundledTablesCarryBest() {
        for (String key : List.of(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.OMINOUS_KEY, VaultLoot.GREEN_KEY)) {
            ContainerContentsPool pool = VaultLoot.defaultPool(key);
            assertTrue(pool.hasBest(), key + " has a Best tier");
            VaultBlockEntity be = placed(pool);
            CompoundTag vault = be.getPersistentData().getCompound(VaultLoot.TAG_VAULT);
            ContainerContentsPool back = LootPrefabStore.poolFromText(vault.getString("pool")).orElseThrow();
            assertEquals(pool.best(), back.best(), key + " Best survives the block entity");
            // Not rolled here: their books roll random enchantments, whose tags only bind on a running server.
        }
    }
}
