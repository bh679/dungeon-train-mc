package games.brennan.dungeontrain.echo;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A local echo drops one stack less each time, never fewer than one, picked at random. */
final class LocalEchoDropsTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("everything, then one less each kill, down to one")
    void countsDownToOne() {
        List<Integer> drops = IntStream.range(0, 7).mapToObj(k -> LocalEchoDrops.allowed(5, 5, k)).toList();
        assertEquals(List.of(5, 4, 3, 2, 1, 1, 1), drops);
    }

    @Test
    void anEchoWithOneStackKeepsDroppingIt() {
        assertEquals(1, LocalEchoDrops.allowed(1, 1, 0));
        assertEquals(1, LocalEchoDrops.allowed(1, 1, 50));
        assertEquals(0, LocalEchoDrops.allowed(0, 0, 3));
    }

    @Test
    @DisplayName("extra train gear drops the first time but never lifts a later drop")
    void trainGearDoesNotRaiseIt() {
        assertEquals(8, LocalEchoDrops.allowed(5, 8, 0));
        assertEquals(4, LocalEchoDrops.allowed(5, 8, 1));
    }

    @Test
    void whatIsHeldBackChanges() {
        List<ItemStack> stacks = IntStream.range(0, 6).mapToObj(i -> new ItemStack(Items.STICK)).toList();
        RandomSource random = RandomSource.create(7);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            Set<ItemStack> held = LocalEchoDrops.pickHeldBack(stacks, 5, random);
            assertEquals(1, held.size());
            for (int n = 0; n < stacks.size(); n++) if (held.contains(stacks.get(n))) seen.add(n);
        }
        assertEquals(6, seen.size());
    }

    @Test
    @DisplayName("items given to the echo are never among those held back")
    void givenItemsAreNotItsOwn() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        ItemStack bread = new ItemStack(Items.BREAD, 3);
        var own = LocalEchoDrops.signatures(List.of(sword, bread));
        sword.setDamageValue(40);   // worn since
        bread.shrink(1);            // eaten since
        ItemStack gift = new ItemStack(Items.DIAMOND);
        ItemStack secondSword = new ItemStack(Items.IRON_SWORD);
        List<ItemStack> mine = LocalEchoDrops.ownAmong(own, List.of(sword, bread, gift, secondSword));
        assertEquals(2, mine.size());
        assertSame(sword, mine.get(0));
        assertSame(bread, mine.get(1));
        assertTrue(LocalEchoDrops.pickHeldBack(mine, 1, RandomSource.create(1)).stream()
            .noneMatch(s -> s == gift || s == secondSword));
    }
}
