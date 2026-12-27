package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.block.VaultGreen;
import games.brennan.dungeontrain.block.VaultTribute;
import games.brennan.dungeontrain.item.VariantClipboardItem;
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
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vaults as loot containers: the vault is authorable, its pool carries the key that unlocks it,
 * placement stores the pool (not rolled items) plus the key in vanilla's config, and the key picks
 * the vault type and its default loot.
 */
final class VaultLootTest {

    private static final ResourceLocation DIAMOND = ResourceLocation.withDefaultNamespace("diamond");
    private static final ResourceLocation EMERALD = ResourceLocation.withDefaultNamespace("emerald");
    private static final BlockPos CELL = new BlockPos(3, 0, 2);
    private static final long SEED = 12345L;

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    private static ContainerContentsPool diamondPool(String key) {
        return new ContainerContentsPool(List.of(new ContainerContentsEntry(DIAMOND, 2, 1)), 1, 3, key);
    }

    private static final ResourceLocation TOTEM = ResourceLocation.withDefaultNamespace("totem_of_undying");

    @Test
    @DisplayName("a vault reward rolled above the item's stack size pays out as several items; a chest roll cuts it to one")
    void vaultSplitsOverflow() {
        ContainerContentsPool totems = new ContainerContentsPool(
            List.of(new ContainerContentsEntry(TOTEM, 7, 1).withMinCount(3)), 1, 1);
        for (long seed = 1; seed <= 40; seed++) {
            List<ItemStack> vault = ContainerContentsRoller.rollStacks(totems, VaultLoot.VAULT_SLOTS, CELL, seed,
                0, 0, true, registries);
            int total = vault.stream().mapToInt(ItemStack::getCount).sum();
            assertTrue(total >= 3 && total <= 7, "vault totems " + total);
            assertTrue(vault.stream().allMatch(st -> st.getCount() == 1), "every totem is its own stack");

            List<ItemStack> chest = ContainerContentsRoller.rollStacks(totems, VaultLoot.VAULT_SLOTS, CELL, seed,
                0, 0, registries);
            assertEquals(1, chest.size());
            assertEquals(1, chest.get(0).getCount());
        }
    }

    @Test
    @DisplayName("overflow splits into full stacks, and nothing is added when the roll fit")
    void overflowStacks() {
        ItemStack apples = new ItemStack(Items.GOLDEN_APPLE, 64);
        List<ItemStack> extra = ContainerContentsRoller.overflowStacks(apples, 150);
        assertEquals(2, extra.size());
        assertEquals(64, extra.get(0).getCount());
        assertEquals(22, extra.get(1).getCount());
        assertTrue(ContainerContentsRoller.overflowStacks(new ItemStack(Items.GOLDEN_APPLE, 5), 5).isEmpty());
        assertTrue(ContainerContentsRoller.overflowStacks(new ItemStack(Items.TOTEM_OF_UNDYING), 1).isEmpty());
    }

    @Test
    @DisplayName("a vault is loot-authorable with the vault slot count, but is not a Container")
    void authorable() {
        BlockState vault = Blocks.VAULT.defaultBlockState();
        assertTrue(ContainerContentsRoller.isLootAuthorable(vault));
        assertFalse(ContainerContentsRoller.isContainerState(vault));
        assertEquals(VaultLoot.VAULT_SLOTS, ContainerContentsRoller.slotsForContainer(vault));
    }

    @Test
    @DisplayName("rolling a vault stores the pool and writes the key into vanilla's config")
    void rollWritesKeyAndPool() {
        CompoundTag nbt = ContainerContentsRoller.roll(diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY),
            Blocks.VAULT.defaultBlockState(), CELL, SEED, 7, null, registries, null);
        assertNotNull(nbt);
        CompoundTag config = nbt.getCompound("config");
        assertEquals("minecraft:trial_key", config.getCompound("key_item").getString("id"));
        assertEquals("minecraft:chests/trial_chambers/reward", config.getString("loot_table"));
        CompoundTag vault = nbt.getCompound("NeoForgeData").getCompound(VaultLoot.TAG_VAULT);
        ContainerContentsPool stored = LootPrefabStore.poolFromText(vault.getString("pool")).orElseThrow();
        assertTrue(VaultLoot.sameLoot(diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY), stored));
        assertFalse(nbt.contains("Items"), "a vault rolls per player, never at placement");
    }

    @Test
    @DisplayName("the ominous key makes an ominous vault with the ominous table; the trial key makes a trial vault")
    void keyPicksVaultType() {
        BlockState plain = Blocks.VAULT.defaultBlockState().setValue(VaultBlock.OMINOUS, false);
        CompoundTag ominous = ContainerContentsRoller.roll(diamondPool(VaultLoot.OMINOUS_KEY),
            plain, CELL, SEED, 0, null, registries, null);
        assertEquals("minecraft:ominous_trial_key",
            ominous.getCompound("config").getCompound("key_item").getString("id"));
        assertEquals("minecraft:chests/trial_chambers/reward_ominous", ominous.getCompound("config").getString("loot_table"));
        assertTrue(VaultLoot.stateForNbt(plain, ominous).getValue(VaultBlock.OMINOUS));

        BlockState wasOminous = plain.setValue(VaultBlock.OMINOUS, true);
        CompoundTag trial = ContainerContentsRoller.roll(diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY),
            wasOminous, CELL, SEED, 0, null, registries, null);
        assertFalse(VaultLoot.stateForNbt(wasOminous, trial).getValue(VaultBlock.OMINOUS));
    }

    @Test
    @DisplayName("the green key takes the ominous table, and a green vault is never ominous")
    void greenKeyConfig() {
        BlockState wasOminous = Blocks.VAULT.defaultBlockState().setValue(VaultBlock.OMINOUS, true);
        CompoundTag green = ContainerContentsRoller.roll(diamondPool(VaultLoot.GREEN_KEY),
            wasOminous, CELL, SEED, 0, null, registries, null);
        assertEquals(VaultLoot.GREEN_KEY, green.getCompound("config").getCompound("key_item").getString("id"));
        assertEquals("minecraft:chests/trial_chambers/reward_ominous", green.getCompound("config").getString("loot_table"));
        BlockState typed = VaultLoot.stateForNbt(wasOminous, green);
        assertFalse(typed.getValue(VaultBlock.OMINOUS));
        assertTrue(VaultGreen.isGreen(typed));
    }

    @Test
    @DisplayName("the vault has a green property, off by default, that follows the key")
    void greenPropertyFollowsKey() {
        BlockState vault = Blocks.VAULT.defaultBlockState();
        assertTrue(vault.hasProperty(VaultGreen.GREEN));
        assertFalse(VaultGreen.isGreen(vault));
        BlockState green = VaultLoot.stateFor(vault.setValue(VaultBlock.OMINOUS, true), diamondPool(VaultLoot.GREEN_KEY));
        assertTrue(VaultGreen.isGreen(green));
        assertFalse(green.getValue(VaultBlock.OMINOUS));
        BlockState ominous = VaultLoot.stateFor(green, diamondPool(VaultLoot.OMINOUS_KEY));
        assertFalse(VaultGreen.isGreen(ominous));
        assertTrue(ominous.getValue(VaultBlock.OMINOUS));
    }

    @Test
    @DisplayName("the vault has a tribute property, off by default, that follows the key alone")
    void tributePropertyFollowsKey() {
        BlockState vault = Blocks.VAULT.defaultBlockState();
        assertTrue(vault.hasProperty(VaultTribute.TRIBUTE));
        assertFalse(VaultTribute.isTribute(vault));
        BlockState green = VaultLoot.stateFor(vault, diamondPool(VaultLoot.GREEN_KEY));
        BlockState tribute = VaultLoot.stateFor(green.setValue(VaultBlock.OMINOUS, true), diamondPool(VaultLoot.TRIBUTE_KEY));
        assertTrue(VaultTribute.isTribute(tribute));
        assertFalse(VaultGreen.isGreen(tribute));
        assertFalse(tribute.getValue(VaultBlock.OMINOUS));
        assertFalse(VaultTribute.isTribute(VaultLoot.stateFor(tribute, diamondPool(VaultLoot.GREEN_KEY))));
        assertEquals(VaultLoot.TRIBUTE_KEY, VaultLoot.defaultPool(VaultLoot.TRIBUTE_KEY).vaultKey());
    }

    @Test
    @DisplayName("a tribute vault takes a Trial Key, and its stamped NBT still makes a tribute vault")
    void tributeVaultNbtRoundTrip() {
        assertSame(Items.TRIAL_KEY, VaultLoot.keyItem(VaultLoot.TRIBUTE_KEY));
        CompoundTag placed = VaultLoot.writeVault(diamondPool(VaultLoot.TRIBUTE_KEY), CELL, SEED, 0, 0, null, registries);
        assertEquals("minecraft:trial_key", placed.getCompound("config").getCompound("key_item").getString("id"));
        BlockState stamped = VaultLoot.stateForNbt(Blocks.VAULT.defaultBlockState(), placed);
        assertTrue(VaultTribute.isTribute(stamped));
        // A plain trial vault takes the same key and stays plain.
        CompoundTag trial = VaultLoot.writeVault(diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY), CELL, SEED, 0, 0,
            null, registries);
        assertFalse(VaultTribute.isTribute(VaultLoot.stateForNbt(Blocks.VAULT.defaultBlockState(), trial)));
    }

    @Test
    @DisplayName("a placed vault does not wait for the clock of the world it was saved in")
    void savedClockDropped() {
        CompoundTag serverData = new CompoundTag();
        serverData.putLong("state_updating_resumes_at", 166228L);
        serverData.putInt("total_ejections_needed", 2);
        CompoundTag saved = new CompoundTag();
        saved.put("server_data", serverData);
        CompoundTag placed = VaultLoot.writeVault(diamondPool(VaultLoot.TRIBUTE_KEY), CELL, SEED, 0, 0, saved, registries);
        assertFalse(placed.getCompound("server_data").contains("state_updating_resumes_at"));
        assertEquals(2, placed.getCompound("server_data").getInt("total_ejections_needed"));
        assertEquals(166228L, saved.getCompound("server_data").getLong("state_updating_resumes_at"));
    }

    @Test
    @DisplayName("vault NBT that DT never wrote keeps its block state")
    void foreignVaultNbtUntouched() {
        BlockState ominous = Blocks.VAULT.defaultBlockState().setValue(VaultBlock.OMINOUS, true);
        assertSame(ominous, VaultLoot.stateForNbt(ominous, new CompoundTag()));
        assertSame(ominous, VaultLoot.stateForNbt(ominous, null));
    }

    @Test
    @DisplayName("the Key row cycles trial -> ominous -> green -> tribute -> trial")
    void keyCycle() {
        assertEquals(VaultLoot.OMINOUS_KEY, VaultLoot.nextKey(ContainerContentsPool.DEFAULT_VAULT_KEY));
        assertEquals(VaultLoot.GREEN_KEY, VaultLoot.nextKey(VaultLoot.OMINOUS_KEY));
        assertEquals(VaultLoot.TRIBUTE_KEY, VaultLoot.nextKey(VaultLoot.GREEN_KEY));
        assertEquals(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.nextKey(VaultLoot.TRIBUTE_KEY));
        assertEquals(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.nextKey("minecraft:stick"));
    }

    @Test
    @DisplayName("an unedited default pool follows the key to the other default; an edited one keeps its items")
    void defaultLootFollowsKey() {
        ContainerContentsPool trialDefault = VaultLoot.defaultPool(ContainerContentsPool.DEFAULT_VAULT_KEY);
        ContainerContentsPool ominousDefault = VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY);
        assertFalse(trialDefault.isEmpty());
        assertFalse(ominousDefault.isEmpty());
        assertFalse(VaultLoot.sameLoot(trialDefault, ominousDefault));

        ContainerContentsPool greenDefault = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        assertEquals(VaultLoot.GREEN_KEY, greenDefault.vaultKey());
        assertFalse(greenDefault.isEmpty());
        assertFalse(VaultLoot.sameLoot(ominousDefault, greenDefault), "the green vault has its own loot");
        ContainerContentsPool toGreen = VaultLoot.withKey(ominousDefault, VaultLoot.GREEN_KEY);
        assertEquals(VaultLoot.GREEN_KEY, toGreen.vaultKey());
        assertTrue(VaultLoot.sameLoot(greenDefault, toGreen));
        assertTrue(VaultLoot.sameLoot(trialDefault, VaultLoot.withKey(toGreen, ContainerContentsPool.DEFAULT_VAULT_KEY)));

        ContainerContentsPool switched = VaultLoot.withKey(trialDefault, VaultLoot.OMINOUS_KEY);
        assertEquals(VaultLoot.OMINOUS_KEY, switched.vaultKey());
        assertTrue(VaultLoot.sameLoot(ominousDefault, switched));
        assertTrue(VaultLoot.sameLoot(trialDefault, VaultLoot.withKey(switched, ContainerContentsPool.DEFAULT_VAULT_KEY)));

        ContainerContentsPool edited = diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY);
        ContainerContentsPool editedSwitched = VaultLoot.withKey(edited, VaultLoot.OMINOUS_KEY);
        assertEquals(VaultLoot.OMINOUS_KEY, editedSwitched.vaultKey());
        assertTrue(VaultLoot.sameLoot(edited, editedSwitched));
    }

    @Test
    @DisplayName("the trial and ominous vaults can drop the Dungeon Trial Key, from either tier")
    void defaultVaultsDropTheGreenKey() {
        for (String key : List.of(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.OMINOUS_KEY)) {
            ContainerContentsPool pool = VaultLoot.defaultPool(key);
            assertTrue(java.util.stream.Stream.concat(pool.entries().stream(),
                        pool.tier(ContainerContentsPool.Tier.BEST).entries().stream())
                    .anyMatch(e -> e.itemId().toString().equals(VaultLoot.GREEN_KEY)),
                key + " vault has no Dungeon Trial Key");
        }
    }

    @Test
    @DisplayName("the green vault rolls 3-5 items, with no low-tier items and the agreed Mace and Heavy Core odds")
    void greenVaultRewardBalance() {
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        assertEquals(3, green.fillMin());
        assertEquals(5, green.fillMax());

        Set<ResourceLocation> lowTier = Set.of(
            ResourceLocation.withDefaultNamespace("diamond"),
            ResourceLocation.withDefaultNamespace("emerald"),
            ResourceLocation.withDefaultNamespace("tipped_arrow"),
            ResourceLocation.withDefaultNamespace("wind_charge"));
        assertTrue(green.entries().stream().noneMatch(e -> lowTier.contains(e.itemId())));

        // Expected items per unlock: average fill (4) x weight / total weight.
        // Raised from 0.5% / 1.0% when the 2026-11-10 rebalance removed four items and kept the rest's weights;
        // lowered in the 2026-12-03 editor pass (Mace 20 -> 15, Heavy Core 40 -> 30).
        // Cut to weights 5 / 10 in the 2026-12-03 tier pass: the Best tier carries them too now.
        assertEquals(0.0020, expectedPerUnlock(green, "mace"), 0.0005);
        assertEquals(0.0041, expectedPerUnlock(green, "heavy_core"), 0.0005);
    }

    @Test
    @DisplayName("the ominous vault has no Wind Charges or Emeralds, rolls 2-4 items, and has all diamond gear")
    void ominousVaultRewardBalance() {
        ContainerContentsPool ominous = VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY);
        assertEquals(2, ominous.fillMin());
        assertEquals(4, ominous.fillMax());
        assertEquals(2327, ominous.totalWeight()); // 2345 less the Mirror (weight 1, 2026-11-12), less 63 from the camera/backpack cut (2026-11-22), plus 43 for the diamond spear (2026-11-25), less 18 in the 2026-12-03 tier pass (mace, trident, key, heavy core), plus 10 for the Zombification and Morphing potions (5 each, 2026-12-04), plus 25 for the tribute key (2026-12-09), less those 25 when it was removed (2026-12-14), plus 5 for the green key (10 -> 15, 2026-12-18)
        assertEquals(0.0013, expectedPerUnlock(ominous, "heavy_core"), 0.0005);

        Set<ResourceLocation> removed = Set.of(
            ResourceLocation.withDefaultNamespace("emerald"),
            ResourceLocation.withDefaultNamespace("wind_charge"));
        assertTrue(ominous.entries().stream().noneMatch(e -> removed.contains(e.itemId())));

        for (String piece : List.of("helmet", "chestplate", "leggings", "boots", "sword", "axe", "pickaxe", "shovel", "hoe")) {
            ResourceLocation id = ResourceLocation.withDefaultNamespace("diamond_" + piece);
            assertTrue(ominous.entries().stream().anyMatch(e -> e.itemId().equals(id)), id + " missing");
        }
    }

    @Test
    @DisplayName("Ender Blocks drop 1 to 3 from the ominous vault, rarer than Golden Apples; the green vault has none")
    void enderBlockRewards() {
        ContainerContentsEntry ominous = entry(VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY), "betterend", "ender_block");
        assertEquals(1, ominous.minCount());
        assertEquals(3, ominous.count());
        assertEquals(100, ominous.weight());
        assertTrue(ominous.weight() < entry(VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY), "minecraft", "golden_apple").weight());

        ResourceLocation ender = ResourceLocation.fromNamespaceAndPath("betterend", "ender_block");
        assertTrue(VaultLoot.defaultPool(VaultLoot.GREEN_KEY).entries().stream().noneMatch(e -> e.itemId().equals(ender)));
    }

    @Test
    @DisplayName("the green vault's 2026-12-03 counts: apples 20-64, enchanted apples 12-32, keys 1-2, XP 20-64, carrots 20-64")
    void greenVaultCounts() {
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        String[][] items = {
            {"minecraft", "golden_apple"}, {"minecraft", "enchanted_golden_apple"}, {"dungeontrain", "dungeon_trial_key"},
            {"minecraft", "experience_bottle"}, {"minecraft", "golden_carrot"}};
        int[][] ranges = {{20, 64}, {12, 32}, {1, 2}, {20, 64}, {20, 64}};
        for (int i = 0; i < items.length; i++) {
            ContainerContentsEntry e = entry(green, items[i][0], items[i][1]);
            assertEquals(ranges[i][0], e.minCount(), items[i][1]);
            assertEquals(ranges[i][1], e.count(), items[i][1]);
        }
    }

    @Test
    @DisplayName("the green vault's enchanted books come 2-4 at a time with 1-2 enchantments each")
    void greenVaultBooksSpreadOut() {
        ContainerContentsEntry books = entry(VaultLoot.defaultPool(VaultLoot.GREEN_KEY), "minecraft", "book");
        assertEquals(2, books.minCount());
        assertEquals(4, books.count());
        assertEquals(493, books.weight()); // about a 20% chance per vault
        assertEquals(1, books.enchants().randomMin());
        assertEquals(2, books.enchants().randomMax());
    }

    @Test
    @DisplayName("the green vault keeps the heavy core and mace at their per-opening odds, and the spawn eggs at their weights")
    void greenVaultRaritiesKeepTheirOdds() {
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        assertEquals(9957, green.totalWeight()); // 2026-12-26: plus 60 for the Riding Trader egg; 2026-12-03 editor passes: key and three shulkers added, books 20% per vault, weights retuned with the Best tier; carrot, crossbow, golden backpack, random totem and flow banner back at half weight; plus 400 for the Zombification and Morphing potions (200 each, 2026-12-04)
        assertEquals(10, entry(green, "minecraft", "heavy_core").weight());
        assertEquals(5, entry(green, "minecraft", "mace").weight());
        assertEquals(22, otherEggWeight(green));
    }

    @Test
    @DisplayName("about one green vault in twenty gives the Riding Trader egg, both tiers counted")
    void greenVaultRidingTraderEggOdds() {
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        double missMain = 1 - eggShare(green);
        // The main tier drops three to five items; the Best tier drops one.
        double missAllMain = (Math.pow(missMain, 3) + Math.pow(missMain, 4) + Math.pow(missMain, 5)) / 3;
        assertEquals(0.05, 1 - missAllMain * (1 - eggShare(green.best())), 0.001);
    }

    /** The chance one drop from {@code pool} is the Riding Trader egg. */
    private static double eggShare(ContainerContentsPool pool) {
        return entry(pool, "dungeontrain", "riding_trader_spawn_egg").weight() / (double) pool.totalWeight();
    }

    /** The weight of every spawn egg in {@code pool} but the Riding Trader's. */
    private static int otherEggWeight(ContainerContentsPool pool) {
        return pool.entries().stream().filter(e -> e.itemId().getPath().endsWith("_spawn_egg"))
            .filter(e -> !e.itemId().getPath().equals("riding_trader_spawn_egg"))
            .mapToInt(ContainerContentsEntry::weight).sum();
    }

    @Test
    @DisplayName("the 2026-11-10 rebalance: green drops five items, gains a bow, fewer cameras, more enchanted apples")
    void greenVaultRebalance() {
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        Set<ResourceLocation> removed = Set.of(
            ResourceLocation.fromNamespaceAndPath("dungeontrain", "live_headpiece"),
            ResourceLocation.withDefaultNamespace("emerald_block"),
            ResourceLocation.withDefaultNamespace("flow_armor_trim_smithing_template"),
            ResourceLocation.withDefaultNamespace("music_disc_creator"),
            ResourceLocation.fromNamespaceAndPath("vista", "mirror"));
        assertTrue(green.entries().stream().noneMatch(e -> removed.contains(e.itemId())));
        // The instant camera moved into the lime shulker's loot (shulkerloot) on 2026-12-03.
        ContainerContentsEntry gapples = entry(green, "minecraft", "enchanted_golden_apple");
        assertEquals(12, gapples.minCount()); // 10-20 until 2026-12-03
        assertEquals(32, gapples.count());
        // The Creator disc lives on in the ominous vault.
        entry(VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY), "minecraft", "music_disc_creator");
    }

    @Test
    @DisplayName("the ominous vault's staples drop in their 2026-11-10 ranges")
    void ominousVaultCounts() {
        ContainerContentsPool ominous = VaultLoot.defaultPool(VaultLoot.OMINOUS_KEY);
        int[][] ranges = {{12, 32}, {4, 15}, {3, 8}};
        String[] items = {"golden_carrot", "experience_bottle", "diamond"};
        for (int i = 0; i < items.length; i++) {
            ContainerContentsEntry e = entry(ominous, "minecraft", items[i]);
            assertEquals(ranges[i][0], e.minCount(), items[i]);
            assertEquals(ranges[i][1], e.count(), items[i]);
        }
    }

    private static ContainerContentsEntry entry(ContainerContentsPool pool, String namespace, String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, path);
        return pool.entries().stream().filter(e -> e.itemId().equals(id)).findFirst().orElseThrow();
    }

    private static double expectedPerUnlock(ContainerContentsPool pool, String item) {
        ResourceLocation id = ResourceLocation.withDefaultNamespace(item);
        int weight = pool.entries().stream().filter(e -> e.itemId().equals(id)).mapToInt(ContainerContentsEntry::weight).sum();
        return (pool.fillMin() + pool.fillMax()) / 2.0 * weight / pool.totalWeight();
    }

    @Test
    @DisplayName("a vault linked to a default prefab relinks to the next key's default; other prefabs never swap")
    void linkedDefaultsRelink() {
        assertEquals(VaultLoot.OMINOUS_PREFAB, VaultLoot.otherDefaultPrefab(VaultLoot.DEFAULT_PREFAB));
        assertEquals(VaultLoot.GREEN_PREFAB, VaultLoot.otherDefaultPrefab(VaultLoot.OMINOUS_PREFAB));
        assertEquals(VaultLoot.TRIBUTE_PREFAB, VaultLoot.otherDefaultPrefab(VaultLoot.GREEN_PREFAB));
        assertEquals(VaultLoot.DEFAULT_PREFAB, VaultLoot.otherDefaultPrefab(VaultLoot.TRIBUTE_PREFAB));
        assertEquals(null, VaultLoot.otherDefaultPrefab("pot"));
    }

    @Test
    @DisplayName("each player gets their own reward salt, stable across calls")
    void playerSaltPerPlayer() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID b = UUID.fromString("00000000-0000-0000-0000-000000000002");
        assertEquals(VaultLoot.playerSalt(a), VaultLoot.playerSalt(a));
        assertNotEquals(VaultLoot.playerSalt(a), VaultLoot.playerSalt(b));
    }

    @Test
    @DisplayName("pass 0 keeps the original per-player seed; a lucky pass rolls on a seed of its own")
    void luckyPassSeed() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        assertEquals(SEED ^ VaultLoot.playerSalt(a), VaultLoot.rollSeed(SEED, a, 0));
        assertNotEquals(VaultLoot.rollSeed(SEED, a, 0), VaultLoot.rollSeed(SEED, a, 1));
        assertEquals(VaultLoot.rollSeed(SEED, a, 1), VaultLoot.rollSeed(SEED, a, 1));
    }

    @Test
    @DisplayName("the key survives the store, prefab and clipboard formats; the default is never written")
    void keyRoundTrips() {
        ContainerContentsPool ominous = diamondPool(VaultLoot.OMINOUS_KEY);
        ContainerContentsPool trial = diamondPool(ContainerContentsPool.DEFAULT_VAULT_KEY);

        ContainerContentsStore store = ContainerContentsStore.detached("test");
        store.putPool(CELL, ominous);
        store.putPool(CELL.east(), trial);
        String text = store.asJsonText();
        assertEquals(1, text.split("vaultKey", -1).length - 1, "only the non-default key is written");
        ContainerContentsStore back = ContainerContentsStore.fromJsonText("test", text);
        assertEquals(VaultLoot.OMINOUS_KEY, back.poolAt(CELL).vaultKey());
        assertEquals(ContainerContentsPool.DEFAULT_VAULT_KEY, back.poolAt(CELL.east()).vaultKey());

        assertEquals(VaultLoot.OMINOUS_KEY,
            LootPrefabStore.poolFromText(LootPrefabStore.poolText(ominous, ResourceLocation.withDefaultNamespace("vault")))
                .orElseThrow().vaultKey());

        CompoundTag clip = new CompoundTag();
        clip.put(VariantClipboardItem.NBT_POOL, VariantClipboardItem.encodePool(ominous));
        assertEquals(VaultLoot.OMINOUS_KEY, VariantClipboardItem.decodePool(clip).vaultKey());
        assertFalse(VariantClipboardItem.encodePool(trial).contains("vkey"));
    }

    @Test
    @DisplayName("a pool with no key, or a blank one, takes the trial key")
    void blankKeyDefaults() {
        assertEquals(ContainerContentsPool.DEFAULT_VAULT_KEY,
            new ContainerContentsPool(List.of(), 0, ContainerContentsPool.FILL_ALL).vaultKey());
        assertEquals(ContainerContentsPool.DEFAULT_VAULT_KEY,
            new ContainerContentsPool(List.of(), 0, ContainerContentsPool.FILL_ALL, " ").vaultKey());
        assertTrue(diamondPool(null).isDefaultVaultKey());
    }

    @Test
    @DisplayName("a green vault rolls 2000 carriages further from spawn, either side of it")
    void greenDiffMovesAwayFromSpawn() {
        assertEquals(2000, VaultLoot.greenDiff(0));
        assertEquals(2150, VaultLoot.greenDiff(150));
        assertEquals(-2150, VaultLoot.greenDiff(-150));
    }

    @Test
    @DisplayName("the shown item's entries weigh ten times as much; every other entry, the range, key and Best tier are kept")
    void shownItemWeightTimesTen() {
        ContainerContentsEntry diamond = new ContainerContentsEntry(DIAMOND, 2, 3).withEnchantmentChance(77);
        ContainerContentsEntry diamondAgain = new ContainerContentsEntry(DIAMOND, 5, 4);
        ContainerContentsEntry emerald = new ContainerContentsEntry(EMERALD, 1, 5);
        ContainerContentsPool best = new ContainerContentsPool(List.of(new ContainerContentsEntry(DIAMOND, 1, 2)), 1, 1);
        ContainerContentsPool pool = new ContainerContentsPool(
            List.of(diamond, emerald, diamondAgain), 1, 3, VaultLoot.GREEN_KEY, best);

        ContainerContentsPool boosted = VaultLoot.withShownItemBoosted(pool, new ItemStack(Items.DIAMOND));

        assertEquals(List.of(diamond.withWeight(30), emerald, diamondAgain.withWeight(40)), boosted.entries());
        assertEquals(1, boosted.fillMin());
        assertEquals(3, boosted.fillMax());
        assertEquals(VaultLoot.GREEN_KEY, boosted.vaultKey());
        assertEquals(best, boosted.best(), "the Best tier is not boosted");
        assertEquals(List.of(diamond, emerald, diamondAgain), pool.entries(), "the stored pool is not touched");
    }

    @Test
    @DisplayName("nothing on show, or an item the pool lacks, changes no weight")
    void noShownItemNoBoost() {
        ContainerContentsPool pool = new ContainerContentsPool(
            List.of(new ContainerContentsEntry(DIAMOND, 1, 1), ContainerContentsEntry.air(2)));
        assertSame(pool, VaultLoot.withShownItemBoosted(pool, ItemStack.EMPTY));
        assertEquals(pool.entries(), VaultLoot.withShownItemBoosted(pool, new ItemStack(Items.EMERALD)).entries());
    }

    @Test
    @DisplayName("of two equal items, the one on show lands ten times in eleven")
    void shownItemWinsTenInEleven() {
        ContainerContentsPool pool = new ContainerContentsPool(List.of(
            new ContainerContentsEntry(DIAMOND, 1, 1), new ContainerContentsEntry(EMERALD, 1, 1)));
        ContainerContentsPool boosted = VaultLoot.withShownItemBoosted(pool, new ItemStack(Items.EMERALD));

        int rolls = 30_000;
        int emeralds = 0;
        for (int seed = 0; seed < rolls; seed++) {
            ContainerContentsEntry picked = ContainerContentsRoller.pickFiltered(boosted, e -> true, CELL, seed, 0, 0);
            if (picked.itemId().equals(EMERALD)) emeralds++;
        }
        assertEquals(10.0 / 11.0, emeralds / (double) rolls, 0.02);
    }

    /** Share of 3000 players whose one-item reward from a real vault showing {@code shown} is an emerald. */
    private static double emeraldShare(ItemStack shown) {
        ContainerContentsPool pool = new ContainerContentsPool(List.of(
            new ContainerContentsEntry(DIAMOND, 1, 1), new ContainerContentsEntry(EMERALD, 1, 1)),
            1, 1, ContainerContentsPool.DEFAULT_VAULT_KEY);
        CompoundTag placed = VaultLoot.writeVault(pool, CELL, SEED, 0, 0, null, registries);
        VaultBlockEntity vault = new VaultBlockEntity(BlockPos.ZERO, Blocks.VAULT.defaultBlockState());
        vault.getPersistentData().put(VaultLoot.TAG_VAULT,
            placed.getCompound("NeoForgeData").getCompound(VaultLoot.TAG_VAULT));
        vault.getSharedData().setDisplayItem(shown);

        int players = 3000;
        int emeralds = 0;
        for (int i = 0; i < players; i++) {
            List<ItemStack> reward = VaultLoot.rollForPlayer(vault, new UUID(i * 31L, i), registries).orElseThrow();
            if (reward.get(0).is(Items.EMERALD)) emeralds++;
        }
        return emeralds / (double) players;
    }

    @Test
    @DisplayName("a real vault's reward leans hard to the item it is showing, and is even with nothing on show")
    void rollReadsTheVaultsShownItem() {
        assertEquals(0.5, emeraldShare(ItemStack.EMPTY), 0.05);
        assertEquals(10.0 / 11.0, emeraldShare(new ItemStack(Items.EMERALD)), 0.03);
        assertEquals(1.0 / 11.0, emeraldShare(new ItemStack(Items.DIAMOND)), 0.03);
    }

    @Test
    @DisplayName("a reward keeps at most two keys, across separate drops, and every other item in order")
    void rewardKeyLimit() {
        List<ItemStack> reward = List.of(new ItemStack(Items.TRIAL_KEY, 1), new ItemStack(Items.DIAMOND, 5),
            new ItemStack(Items.TRIAL_KEY, 2), new ItemStack(Items.EMERALD), new ItemStack(Items.TRIAL_KEY, 2));
        List<ItemStack> limited = VaultLoot.limitItem(reward, Items.TRIAL_KEY, VaultLoot.GREEN_KEY_LIMIT);
        assertEquals(List.of(Items.TRIAL_KEY, Items.DIAMOND, Items.TRIAL_KEY, Items.EMERALD),
            limited.stream().map(ItemStack::getItem).toList());
        assertEquals(List.of(1, 5, 1, 1), limited.stream().map(ItemStack::getCount).toList());
        assertEquals(2, reward.get(2).getCount()); // the rolled stacks are left alone
    }

    @Test
    @DisplayName("a reward with two keys or fewer is unchanged by the key limit")
    void rewardKeyLimitLeavesTwoAlone() {
        List<ItemStack> limited = VaultLoot.limitItem(
            List.of(new ItemStack(Items.TRIAL_KEY, 2), new ItemStack(Items.DIAMOND)), Items.TRIAL_KEY, 2);
        assertEquals(List.of(2, 1), limited.stream().map(ItemStack::getCount).toList());
    }
}
