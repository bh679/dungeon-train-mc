package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VaultBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rare-find list Brennan picked (2026-11-07), and which vaults number their finds. */
final class VaultRarityTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ResourceLocation id(String s) {
        return ResourceLocation.parse(s);
    }

    @Test
    @DisplayName("mace, heavy core, trident and every spawn egg are rare finds")
    void rareFinds() {
        assertTrue(VaultRarity.isRare(id("minecraft:mace")));
        assertTrue(VaultRarity.isRare(id("minecraft:heavy_core")));
        assertTrue(VaultRarity.isRare(id("minecraft:trident")));
        assertTrue(VaultRarity.isRare(id("minecraft:fox_spawn_egg")));
        assertTrue(VaultRarity.isRare(id("minecraft:creaking_spawn_egg")));
    }

    @Test
    @DisplayName("netherite and the Vista mirror were left out on purpose, as is everyday loot")
    void notRare() {
        assertFalse(VaultRarity.isRare(id("minecraft:netherite_sword")));
        assertFalse(VaultRarity.isRare(id("minecraft:netherite_block")));
        assertFalse(VaultRarity.isRare(id("minecraft:netherite_ingot")));
        assertFalse(VaultRarity.isRare(id("vista:mirror")));
        assertFalse(VaultRarity.isRare(id("minecraft:diamond")));
        assertFalse(VaultRarity.isRare(id("minecraft:spawner")));
    }

    @Test
    @DisplayName("ominous finds are numbered; a plain trial vault's are only counted")
    void numberedVaults() {
        var trial = Blocks.VAULT.defaultBlockState();
        var ominous = trial.setValue(VaultBlock.OMINOUS, true);
        assertEquals(VaultRarity.Kind.TRIAL, VaultRarity.kindOf(trial));
        assertEquals(VaultRarity.Kind.OMINOUS, VaultRarity.kindOf(ominous));
        assertFalse(VaultRarity.Kind.TRIAL.numbered());
        assertTrue(VaultRarity.Kind.OMINOUS.numbered());
        assertTrue(VaultRarity.Kind.GREEN.numbered());
        assertEquals("green", VaultRarity.Kind.GREEN.wire());
        // A tribute vault pays the player's own items back: nothing it gives is a find.
        assertFalse(VaultRarity.Kind.TRIBUTE.numbered());
        assertEquals(VaultRarity.Kind.TRIBUTE,
            VaultRarity.kindOf(trial.setValue(games.brennan.dungeontrain.block.VaultTribute.TRIBUTE, true)));
    }

    @Test
    @DisplayName("a plain trial vault numbers its tridents, and only those")
    void trialVaultTridentsNumbered() {
        assertTrue(VaultRarity.isNumbered(VaultRarity.Kind.TRIAL, id("minecraft:trident")));
        assertFalse(VaultRarity.isNumbered(VaultRarity.Kind.TRIAL, id("minecraft:mace")));
        assertFalse(VaultRarity.isNumbered(VaultRarity.Kind.TRIAL, id("minecraft:heavy_core")));
        assertFalse(VaultRarity.isNumbered(VaultRarity.Kind.TRIAL, id("minecraft:fox_spawn_egg")));
        assertFalse(VaultRarity.isNumbered(VaultRarity.Kind.TRIBUTE, id("minecraft:trident")));
        for (VaultRarity.Kind kind : new VaultRarity.Kind[] {VaultRarity.Kind.OMINOUS, VaultRarity.Kind.GREEN}) {
            assertTrue(VaultRarity.isNumbered(kind, id("minecraft:trident")));
            assertTrue(VaultRarity.isNumbered(kind, id("minecraft:mace")));
            assertTrue(VaultRarity.isNumbered(kind, id("minecraft:fox_spawn_egg")));
        }
    }

    @Test
    @DisplayName("the rare item list holds the fixed three, and only spawn eggs besides")
    void rareItemList() {
        java.util.List<String> all = VaultRarity.rareItems();
        assertTrue(all.containsAll(VaultRarity.RARE_IDS));
        assertTrue(all.stream().allMatch(i -> VaultRarity.RARE_IDS.contains(i) || i.endsWith(VaultRarity.SPAWN_EGG_SUFFIX)));
        assertTrue(all.equals(all.stream().sorted().distinct().toList()));
    }
}
