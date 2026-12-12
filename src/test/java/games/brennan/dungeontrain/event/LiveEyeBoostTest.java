package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.editor.ContainerContentsEntry;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Live Eye boost: x10 Live Eye loot while nobody is live, until the first eye turns up. */
final class LiveEyeBoostTest {

    private static final ResourceLocation EYE = LiveEyeBoost.LIVE_EYE_ENTRY;
    private static final ResourceLocation DIRT = ResourceLocation.withDefaultNamespace("dirt");

    private static ContainerContentsPool mainLoot() {
        // loot.json: the Live Eye entry is 32 of 1383.
        return new ContainerContentsPool(List.of(
            new ContainerContentsEntry(DIRT, 1, 1351),
            new ContainerContentsEntry(EYE, 1, 32)));
    }

    @Test
    @DisplayName("boosted: only Live Eye entries weigh ten times as much; the pool itself is untouched")
    void boostsOnlyTheEye() {
        ContainerContentsPool pool = mainLoot();
        ContainerContentsPool boosted = LiveEyeBoost.boost(pool, true);
        assertEquals(1351, boosted.entries().get(0).weight());
        assertEquals(320, boosted.entries().get(1).weight());
        assertEquals(32, pool.entries().get(1).weight(), "the authored pool is never changed");
    }

    @Test
    @DisplayName("off, or a pool with no Live Eye: the same pool back")
    void offIsUnchanged() {
        ContainerContentsPool pool = mainLoot();
        assertSame(pool, LiveEyeBoost.boost(pool, false));
        ContainerContentsPool noEye = new ContainerContentsPool(List.of(new ContainerContentsEntry(DIRT, 1, 5)));
        assertSame(noEye, LiveEyeBoost.boost(noEye, true));
    }

    @Test
    @DisplayName("a vault's Best tier is boosted too")
    void bestTierBoosted() {
        ContainerContentsPool best = new ContainerContentsPool(List.of(new ContainerContentsEntry(EYE, 1, 3)));
        ContainerContentsPool vault = new ContainerContentsPool(List.of(new ContainerContentsEntry(DIRT, 1, 5)),
            0, ContainerContentsPool.FILL_ALL, ContainerContentsPool.DEFAULT_VAULT_KEY, best);
        assertEquals(30, LiveEyeBoost.boost(vault, true).best().entries().get(0).weight());
    }

    @Test
    @DisplayName("main loot chest: 2.31% a roll normally, 19.15% boosted")
    void mainLootRates() {
        assertEquals(0.0231, share(mainLoot()), 0.0001);
        assertEquals(0.1915, share(LiveEyeBoost.boost(mainLoot(), true)), 0.0001);
    }

    @Test
    @DisplayName("arms when a stream ends, disarms on the first eye, holds otherwise")
    void armedTransitions() {
        assertTrue(LiveEyeBoost.nextArmed(false, true, false, false), "stream ended: re-armed");
        assertFalse(LiveEyeBoost.nextArmed(true, false, false, true), "first eye found: off");
        assertFalse(LiveEyeBoost.nextArmed(false, false, false, false), "still nobody live, already spent");
        assertTrue(LiveEyeBoost.nextArmed(true, false, true, false), "someone goes live: stays armed");
        assertFalse(LiveEyeBoost.nextArmed(false, false, true, false), "someone goes live: stays off");
    }

    @Test
    @DisplayName("a boosted spare stays a Live Eye one time in ten")
    void spareKeepChance() {
        assertTrue(LiveEyeBoost.keepBoostedSpare(0.05f));
        assertFalse(LiveEyeBoost.keepBoostedSpare(0.1f));
        assertFalse(LiveEyeBoost.keepBoostedSpare(0.5f));
    }

    @Test
    @DisplayName("no server running: nothing is boosted")
    void noServerNoBoost() {
        ContainerContentsPool pool = mainLoot();
        assertSame(pool, LiveEyeBoost.forCarriage(pool, 7));
        assertFalse(LiveEyeBoost.boostedFor(7));
        assertFalse(LiveEyeBoost.isActive());
    }

    private static double share(ContainerContentsPool pool) {
        double eye = pool.entries().stream().filter(e -> EYE.equals(e.itemId())).mapToInt(ContainerContentsEntry::weight).sum();
        return eye / pool.totalWeight();
    }
}
