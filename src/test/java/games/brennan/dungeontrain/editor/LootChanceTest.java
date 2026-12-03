package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.net.ContainerContentsSyncPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The loot (C) menu's % cell: the chance a pool's roll, or a whole two-tier vault, gives an item. */
final class LootChanceTest {

    private static final ResourceLocation DIAMOND = ResourceLocation.withDefaultNamespace("diamond");
    private static final ResourceLocation EMERALD = ResourceLocation.withDefaultNamespace("emerald");

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ContainerContentsEntry entry(ResourceLocation id, int weight) {
        return new ContainerContentsEntry(id, 1, weight);
    }

    @Test
    @DisplayName("a lone entry is certain; a 50/50 pool rolled once is a coin flip, twice 75%")
    void basics() {
        ContainerContentsPool lone = new ContainerContentsPool(List.of(entry(DIAMOND, 3)), 1, 1);
        assertEquals(1.0, LootChance.tierChance(lone, ContainerContentsPool.Tier.BASIC, 0, 27, false), 1e-9);
        ContainerContentsPool half = new ContainerContentsPool(List.of(entry(DIAMOND, 1), entry(EMERALD, 1)), 2, 2);
        assertEquals(0.75, LootChance.tierChance(half, ContainerContentsPool.Tier.BASIC, 0, 27, false), 1e-9);
        ContainerContentsPool once = half.withFillMin(1).withFillMax(1);
        assertEquals(0.5, LootChance.allChance(once, once.entries().get(0), 27, false), 1e-9);
    }

    @Test
    @DisplayName("FILL_ALL rolls the slot count; a chest may roll nothing, a vault's Basic tier never")
    void fillRules() {
        ContainerContentsPool all = new ContainerContentsPool(List.of(entry(DIAMOND, 1), entry(EMERALD, 1)),
            2, ContainerContentsPool.FILL_ALL);
        assertEquals(1 - Math.pow(0.5, 2), LootChance.tierChance(all, ContainerContentsPool.Tier.BASIC, 0, 2, false), 1e-9);
        ContainerContentsPool maybe = new ContainerContentsPool(List.of(entry(DIAMOND, 1)), 0, 1);
        assertEquals(0.5, LootChance.tierChance(maybe, ContainerContentsPool.Tier.BASIC, 0, 27, false), 1e-9);
        assertEquals(1.0, LootChance.tierChance(maybe, ContainerContentsPool.Tier.BASIC, 0, 27, true), 1e-9);
    }

    @Test
    @DisplayName("all combines both tiers; Best 0-0 adds nothing; the same item counts once per tier")
    void twoTiers() {
        ContainerContentsPool best = new ContainerContentsPool(List.of(entry(DIAMOND, 1), entry(EMERALD, 3)), 1, 1);
        ContainerContentsPool vault = new ContainerContentsPool(List.of(entry(DIAMOND, 1), entry(EMERALD, 1)), 1, 1,
            VaultLoot.GREEN_KEY, best);
        ContainerContentsEntry diamond = vault.entries().get(0);
        assertEquals(0.25, LootChance.tierChance(vault, ContainerContentsPool.Tier.BEST, 0, 9, true), 1e-9);
        assertEquals(1 - 0.5 * 0.75, LootChance.allChance(vault, diamond, 9, true), 1e-9);
        ContainerContentsPool none = vault.withBest(best.withFillMin(0).withFillMax(0));
        assertEquals(0.5, LootChance.allChance(none, diamond, 9, true), 1e-9);
        assertEquals(0.0, LootChance.tierChance(none, ContainerContentsPool.Tier.BEST, 0, 9, true), 1e-9);
    }

    @Test
    @DisplayName("the bundled green vault: a one-roll Best row's tier % is its weight share, and its all % never less")
    void greenVaultTiersAgree() {
        // Weights change with every editor pass, so this checks relationships, not the tuned numbers.
        ContainerContentsPool green = VaultLoot.defaultPool(VaultLoot.GREEN_KEY);
        ContainerContentsPool best = green.tier(ContainerContentsPool.Tier.BEST);
        assertEquals(1, best.fillMin());
        assertEquals(1, best.fillMax());
        int total = best.totalWeight();
        for (int i = 0; i < best.size(); i++) {
            ContainerContentsEntry e = best.entries().get(i);
            double tier = LootChance.tierChance(green, ContainerContentsPool.Tier.BEST, i, VaultLoot.VAULT_SLOTS, true);
            assertEquals((double) e.weight() / total, tier, 1e-9, e.itemId().toString());
            assertTrue(LootChance.allChance(green, e, VaultLoot.VAULT_SLOTS, true) >= tier - 1e-9, e.itemId().toString());
        }
    }

    @Test
    @DisplayName("the sync packet carries each row's tier and all chance")
    void syncCarriesPercents() {
        ContainerContentsSyncPacket.Entry row = new ContainerContentsSyncPacket.Entry("minecraft:diamond", 1, 1, 5,
            false, 100, false, 100, -1, "", true, 0, "", 0, 0, 0, 0, null, false, "", 2210, 2800);
        ContainerContentsSyncPacket sync = new ContainerContentsSyncPacket("plot", net.minecraft.core.BlockPos.ZERO,
            List.of(row), 1, 1, 9, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3.ZERO,
            net.minecraft.world.phys.Vec3.ZERO, null);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sync.encode(buf);
        ContainerContentsSyncPacket.Entry back = ContainerContentsSyncPacket.decode(buf).entries().get(0);
        assertEquals(2210, back.tierPct());
        assertEquals(2800, back.allPct());
        assertEquals(10_000, LootChance.basisPoints(1.2));
    }
}
