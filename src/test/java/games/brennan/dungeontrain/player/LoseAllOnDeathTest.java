package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.player.EnderChestOlderItems.Entry;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where death takes everything, and when a new run asks first. */
class LoseAllOnDeathTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("The rule holds only with perks on, on a legit run")
    void appliesOnlyWithPerksOnLegit() {
        assertTrue(LoseAllOnDeath.applies(true, false));
        assertFalse(LoseAllOnDeath.applies(true, true), "Free Play keeps the old rules");
        assertFalse(LoseAllOnDeath.applies(false, false), "perks off keeps the old rules");
        assertFalse(LoseAllOnDeath.applies(false, true));
    }

    @Test
    @DisplayName("A new run warns only when the rule holds and something would be lost")
    void warnsOnlyWithSomethingToLose() {
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 3, 0), "carried items");
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 0, 1), "Ender Chest items");
        assertTrue(LoseAllOnDeath.warnBeforeNewRun(true, 2, 5));
        assertFalse(LoseAllOnDeath.warnBeforeNewRun(true, 0, 0), "nothing to lose, no prompt");
        assertFalse(LoseAllOnDeath.warnBeforeNewRun(false, 4, 4), "rule off, no prompt");
    }

    @Test
    @DisplayName("A new run leaves older items until the tribute room has been visited, then nothing")
    void whatANewRunLeaves() {
        List<ItemStack> chest = List.of(new ItemStack(Items.DIAMOND, 5), new ItemStack(Items.DIRT, 3));
        Optional<Entry> older = Optional.of(new Entry(false, List.of(new ItemStack(Items.DIAMOND, 5))));

        assertEquals(8, LoseAllOnDeath.whatStays(chest, false, Optional.empty()).keptCount(), "never noted: all of it");
        assertEquals(5, LoseAllOnDeath.whatStays(chest, false, older).keptCount(), "only the older ones");
        assertEquals(0, LoseAllOnDeath.whatStays(chest, true, older).keptCount(), "visited");
        assertEquals(0, LoseAllOnDeath.whatStays(chest, true, Optional.empty()).keptCount(), "visited, never noted");
        assertEquals(0, LoseAllOnDeath.whatStays(chest, false, Optional.of(Entry.RELEASED)).keptCount(), "visited before");
    }

    @Test
    @DisplayName("Played before perks: decided once from older notes, then set by a chest first noted full")
    void playedBeforeNow() {
        Optional<Boolean> never = Optional.empty();
        assertEquals(Optional.of(true), LoseAllOnDeath.playedBeforeNow(never, true, true, false), "noted under perks before");
        assertEquals(Optional.of(true), LoseAllOnDeath.playedBeforeNow(never, false, false, true), "first note finds items");
        assertEquals(Optional.of(false), LoseAllOnDeath.playedBeforeNow(never, false, false, false), "new player, empty chest");
        assertEquals(Optional.of(false), LoseAllOnDeath.playedBeforeNow(never, false, true, true),
            "a chest noted before says nothing new");
        assertEquals(Optional.of(true), LoseAllOnDeath.playedBeforeNow(Optional.of(false), true, false, true),
            "another chest first noted full");
        assertEquals(Optional.empty(), LoseAllOnDeath.playedBeforeNow(Optional.of(false), true, true, true),
            "items added since the note are not from before");
        assertEquals(Optional.empty(), LoseAllOnDeath.playedBeforeNow(Optional.of(false), false, false, false));
        assertEquals(Optional.empty(), LoseAllOnDeath.playedBeforeNow(Optional.of(true), false, false, false), "never unset");
    }

    @Test
    @DisplayName("A room visit is left to the server thread, player lookup included")
    void visitIsNotedOnTheServerThread() {
        List<Runnable> serverTasks = new ArrayList<>();
        AtomicInteger lookups = new AtomicInteger();
        LoseAllOnDeath.noteVisit(serverTasks::add, () -> {
            lookups.incrementAndGet();
            return null;
        });
        assertEquals(1, serverTasks.size(), "queued at once");
        assertEquals(0, lookups.get(), "nothing of the server's is read by the caller");
        serverTasks.forEach(Runnable::run);
        assertEquals(1, lookups.get(), "a player who has left by then is no trouble");
    }
}
