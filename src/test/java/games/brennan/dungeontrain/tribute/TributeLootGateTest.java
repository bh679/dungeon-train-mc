package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.editor.ContainerContentsEntry;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class TributeLootGateTest {

    private static final ResourceLocation DIAMOND = ResourceLocation.parse("minecraft:diamond");
    private static final ResourceLocation EMERALD = ResourceLocation.parse("minecraft:emerald");

    private static ContainerContentsPool vaultPool() {
        ContainerContentsPool best = new ContainerContentsPool(List.of(
            new ContainerContentsEntry(EMERALD, 1, 50),
            new ContainerContentsEntry(TributeLootGate.KEY, 1, 25)), 1, 1);
        return new ContainerContentsPool(List.of(
            new ContainerContentsEntry(DIAMOND, 1, 10),
            new ContainerContentsEntry(TributeLootGate.KEY, 1, 2)), 1, 3).withBest(best);
    }

    @Test
    void perksOffLeavesTheKeyOutOfBothTiers() {
        ContainerContentsPool gated = TributeLootGate.forWorld(vaultPool(), false);
        assertEquals(List.of(DIAMOND), gated.entries().stream().map(ContainerContentsEntry::itemId).toList());
        assertEquals(10, gated.totalWeight());
        assertEquals(List.of(EMERALD), gated.best().entries().stream().map(ContainerContentsEntry::itemId).toList());
        assertEquals(50, gated.best().totalWeight());
        assertEquals(1, gated.fillMin());
        assertEquals(3, gated.fillMax());
    }

    @Test
    void perksOnRollsThePoolUnchanged() {
        ContainerContentsPool pool = vaultPool();
        assertSame(pool, TributeLootGate.forWorld(pool, true));
    }

    @Test
    void aPoolWithoutTheKeyIsUntouched() {
        ContainerContentsPool pool = new ContainerContentsPool(List.of(new ContainerContentsEntry(DIAMOND, 1, 10)), 1, 1);
        assertSame(pool, TributeLootGate.forWorld(pool, false));
    }
}
