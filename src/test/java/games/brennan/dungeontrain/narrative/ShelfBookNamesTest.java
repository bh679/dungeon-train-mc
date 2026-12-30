package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.player.RunBooks;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which book counts as named when a shelf slot is looked at, and how long that is remembered. */
final class ShelfBookNamesTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack book() {
        return new ItemStack(Items.WRITTEN_BOOK);
    }

    @Test
    @DisplayName("a shelf's pick is named by its community id, once")
    void shelfPick() {
        RunBooks books = new PlayerRunState().books();
        ItemStack stack = book();
        RandomBookTag.stamp(stack, "stand_in", 0);
        ShelfPickTag.stamp(stack, new ShelfPickTag.Pick(901, true, false, "A", ""));
        assertTrue(ShelfBookNames.record(books, stack));
        assertFalse(ShelfBookNames.record(books, stack), "looking again is not news");
        assertTrue(books.isNamed(901));
        assertFalse(books.isNamed("stand_in", 0), "the stand-in's own name was not shown");
    }

    @Test
    @DisplayName("one of the mod's own books is named by title and variant; anything else is ignored")
    void builtInAndOthers() {
        RunBooks books = new PlayerRunState().books();
        ItemStack stack = book();
        RandomBookTag.stamp(stack, "a_book", 2);
        assertTrue(ShelfBookNames.record(books, stack));
        assertTrue(books.isNamed("a_book", 2));
        assertFalse(books.isNamed("a_book", 1));
        assertFalse(ShelfBookNames.record(books, book()));
        assertFalse(ShelfBookNames.record(books, ItemStack.EMPTY));
    }

    @Test
    @DisplayName("quitting and rejoining keeps the run's books; dying clears them")
    void savedWithTheRunAndClearedOnDeath() {
        PlayerRunState run = new PlayerRunState();
        run.markServed(7, 1_798_000_000);
        run.books().markNamed(901);
        PlayerRunState back = PlayerRunState.CODEC.parse(NbtOps.INSTANCE,
            PlayerRunState.CODEC.encodeStart(NbtOps.INSTANCE, run).getOrThrow()).getOrThrow();
        assertTrue(back.wasServed(7));
        assertTrue(back.books().isNamed(901));
        back.resetDeathStats();
        assertFalse(back.wasServed(7));
        assertFalse(back.books().isNamed(901));
    }
}
