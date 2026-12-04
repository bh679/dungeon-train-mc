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
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Luck's extra Best rolls ({@link VaultLoot#rollBestForPlayer}) on a vault stamped the way placement
 * stamps it: Best items only, each roll within Best's range, fixed per player and pass, and nothing at
 * all for a vault with no Best tier, so Luck falls back to a Basic extra there.
 */
final class VaultLuckBestTest {

    private static final BlockPos CELL = new BlockPos(4, 1, 3);
    private static final long SEED = 123456789L;
    private static final int PLAYERS = 200;
    /** The most extra Best rolls Luck ever adds: Luck V, a coin flip landing Best ({@link VaultLuck#planFor}). */
    private static final int MAX_BEST_EXTRA = VaultLuck.planFor(5f, true).best();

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
            new ContainerContentsEntry(id("emerald"), 1, 1)), 2, 4, VaultLoot.GREEN_KEY, best);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    private static VaultBlockEntity placed(ContainerContentsPool pool) {
        CompoundTag nbt = VaultLoot.writeVault(pool, CELL, SEED, 7, 7, null, registries);
        VaultBlockEntity be = new VaultBlockEntity(BlockPos.ZERO, Blocks.VAULT.defaultBlockState());
        be.getPersistentData().put(VaultLoot.TAG_VAULT, nbt.getCompound("NeoForgeData").getCompound(VaultLoot.TAG_VAULT));
        return be;
    }

    private static boolean isBest(ItemStack s) {
        return s.is(Items.NETHERITE_INGOT) || s.is(Items.HEAVY_CORE);
    }

    private static List<UUID> players() {
        Random r = new Random(7);
        return IntStream.range(0, PLAYERS).mapToObj(i -> new UUID(r.nextLong(), r.nextLong())).toList();
    }

    private static boolean same(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!ItemStack.matches(a.get(i), b.get(i))) return false;
        return true;
    }

    @Test
    @DisplayName("each extra Best roll is Best items only, within Best's range, and the same every time")
    void extraBestRollsAreBestOnly() {
        VaultBlockEntity be = placed(tiered(1, 2));
        int differs = 0;
        for (UUID player : players()) {
            List<ItemStack> own = VaultLoot.rollBestForPlayer(be, player, registries, 0).orElseThrow();
            List<ItemStack> reward = VaultLoot.rollForPlayer(be, player, registries).orElseThrow();
            assertTrue(same(own, reward.subList(reward.size() - own.size(), reward.size())),
                "pass 0 is the reward's own Best roll: " + own + " in " + reward);
            for (int pass = 1; pass <= MAX_BEST_EXTRA; pass++) {
                List<ItemStack> extra = VaultLoot.rollBestForPlayer(be, player, registries, pass).orElseThrow();
                assertTrue(extra.size() >= 1 && extra.size() <= 2, "Best picks " + extra);
                assertTrue(extra.stream().allMatch(VaultLuckBestTest::isBest), "Best only " + extra);
                assertTrue(same(extra, VaultLoot.rollBestForPlayer(be, player, registries, pass).orElseThrow()),
                    "same player, same extra roll");
                if (!same(extra, own)) differs++;
            }
        }
        assertTrue(differs > PLAYERS / 4, "extra Best rolls are their own rolls, not copies: " + differs);
    }

    @Test
    @DisplayName("no Best tier, or Best 0-0: no extra Best roll, so Luck falls back to a Basic extra")
    void noBestGivesNothing() {
        for (ContainerContentsPool pool : List.of(tiered(0, 0), tiered(1, 1).withBest(null))) {
            VaultBlockEntity be = placed(pool);
            for (UUID player : players()) {
                assertTrue(VaultLoot.rollBestForPlayer(be, player, registries, 1).isEmpty(), "no Best for " + pool);
            }
        }
        VaultBlockEntity vanilla = new VaultBlockEntity(BlockPos.ZERO, Blocks.VAULT.defaultBlockState());
        assertEquals(java.util.Optional.empty(), VaultLoot.rollBestForPlayer(vanilla, UUID.randomUUID(), registries, 1));
    }

    @Test
    @DisplayName("Luck coin: fixed per vault and player, about half heads, and set for a vanilla vault too")
    void luckCoinIsFixedPerPlayer() {
        VaultBlockEntity be = placed(tiered(1, 2));
        VaultBlockEntity vanilla = new VaultBlockEntity(new BlockPos(10, 64, -3), Blocks.VAULT.defaultBlockState());
        int heads = 0;
        int vanillaHeads = 0;
        for (UUID player : players()) {
            boolean coin = VaultLoot.luckCoin(be, player);
            assertEquals(coin, VaultLoot.luckCoin(be, player), "same player, same coin");
            assertEquals(VaultLoot.luckCoin(vanilla, player), VaultLoot.luckCoin(vanilla, player));
            if (coin) heads++;
            if (VaultLoot.luckCoin(vanilla, player)) vanillaHeads++;
        }
        assertTrue(heads > PLAYERS * 0.35 && heads < PLAYERS * 0.65, "heads " + heads + "/" + PLAYERS);
        assertTrue(vanillaHeads > PLAYERS * 0.35 && vanillaHeads < PLAYERS * 0.65, "vanilla heads " + vanillaHeads);
    }
}
