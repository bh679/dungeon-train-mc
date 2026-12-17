package games.brennan.dungeontrain.mail;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Taking a letter out of the mailbox does not make it held: only the owner having it does. */
class MailSourcesTakeTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void unregister() {
        MailSources.register(null);
        MailSources.registerNotes(null);
        MailSources.registerFlowers(null);
    }

    private static final class Recording implements MailSource {
        final List<String> held = new ArrayList<>();
        final List<String> travelling = new ArrayList<>();
        final boolean knowsTransit;

        Recording(boolean knowsTransit) {
            this.knowsTransit = knowsTransit;
        }

        @Override public boolean hasUnheldMail(ServerPlayer player) { return true; }
        @Override public List<MailLetter> unheldMailFor(ServerPlayer player) {
            return List.of(new MailLetter("42", "Re:\"x\"", "a", 0L));
        }
        @Override public ItemStack toBook(MailLetter letter, ServerPlayer player) {
            return new ItemStack(Items.WRITTEN_BOOK);
        }
        @Override public void markHeld(ServerPlayer player, String letterId) { held.add(letterId); }
        @Override public void markInTransit(ServerPlayer player, String letterId) {
            if (knowsTransit) travelling.add(letterId); else MailSource.super.markInTransit(player, letterId);
        }
    }

    @Test
    void takeMarksNothing() {
        Recording src = new Recording(true);
        MailSources.register(src);
        Optional<MailSources.Taken> t = MailSources.take(null);
        assertTrue(t.isPresent());
        assertEquals("42", t.get().letterId());
        assertTrue(src.held.isEmpty(), "not held until the owner has it");
        assertTrue(src.travelling.isEmpty());
    }

    @Test
    void shotOutIsInTransitAndIntoTheInventoryIsHeld() {
        Recording src = new Recording(true);
        MailSources.register(src);
        MailSources.inTransit(null, "42");
        assertEquals(List.of("42"), src.travelling);
        assertTrue(src.held.isEmpty());
        MailSources.held(null, "42");
        assertEquals(List.of("42"), src.held);
    }

    @Test
    void aSourceThatCannotTrackTransitTreatsItAsHeld() {
        Recording src = new Recording(false);
        MailSources.register(src);
        MailSources.inTransit(null, "42");
        assertEquals(List.of("42"), src.held);
    }

    /** A source with a fixed list of letters; ignores ids that aren't in it; empty books for {@code blank}. */
    private static final class Letters implements MailSource {
        final List<String> ids;
        final List<String> blank;
        final List<String> held = new ArrayList<>();

        Letters(List<String> ids, List<String> blank) {
            this.ids = new ArrayList<>(ids);
            this.blank = blank;
        }

        @Override public boolean hasUnheldMail(ServerPlayer player) { return !ids.isEmpty(); }
        @Override public List<MailLetter> unheldMailFor(ServerPlayer player) {
            return ids.stream().map(id -> new MailLetter(id, "t", "a", 0L)).toList();
        }
        @Override public ItemStack toBook(MailLetter letter, ServerPlayer player) {
            if (blank.contains(letter.letterId())) {
                ids.remove(letter.letterId()); // as NoteStoryMailSource does: skipped this life
                return ItemStack.EMPTY;
            }
            return new ItemStack(Items.WRITTEN_BOOK);
        }
        @Override public void markHeld(ServerPlayer player, String letterId) {
            if (ids.remove(letterId)) held.add(letterId);
        }
    }

    @Test
    void noteStoriesComeBeforeReplies() {
        MailSources.register(new Letters(List.of("7"), List.of()));
        MailSources.registerNotes(new Letters(List.of("note-3"), List.of()));
        assertEquals("note-3", MailSources.take(null).orElseThrow().letterId());
    }

    @Test
    void flowerBooksComeLastAndAloneAreEnough() {
        Letters flowers = new Letters(List.of("flowers-5"), List.of());
        MailSources.registerFlowers(flowers);
        assertTrue(MailSources.hasUnheldMail(null));
        assertEquals("flowers-5", MailSources.take(null).orElseThrow().letterId());
        MailSources.register(new Letters(List.of("7"), List.of()));
        assertEquals("7", MailSources.take(null).orElseThrow().letterId());
        MailSources.held(null, "7");
        MailSources.held(null, "flowers-5");
        assertEquals(List.of("flowers-5"), flowers.held);
        assertTrue(MailSources.take(null).isEmpty());
    }

    @Test
    void flowerLetterIds() {
        assertEquals(java.util.OptionalInt.of(5), FlowerTributeMailSource.bookId("flowers-5"));
        for (String other : new String[] {"5", "note-5", "stub-5", "flowers-", "flowers-0", "flowers-x", null}) {
            assertEquals(java.util.OptionalInt.empty(), FlowerTributeMailSource.bookId(other));
        }
    }

    @Test
    void heldGoesOnlyToTheSourceThatOwnsTheLetter() {
        Letters replies = new Letters(List.of("7"), List.of());
        Letters notes = new Letters(List.of("note-3"), List.of());
        MailSources.register(replies);
        MailSources.registerNotes(notes);
        MailSources.held(null, "note-3");
        assertEquals(List.of("note-3"), notes.held);
        assertTrue(replies.held.isEmpty());
        assertEquals("7", MailSources.take(null).orElseThrow().letterId(), "replies next");
    }

    @Test
    void aStoryWithNoBookIsPassedOverAndDoesNotJam() {
        MailSources.register(new Letters(List.of("7"), List.of()));
        Letters notes = new Letters(List.of("note-3", "note-4"), List.of("note-3"));
        MailSources.registerNotes(notes);
        assertEquals("note-4", MailSources.take(null).orElseThrow().letterId());
        MailSources.held(null, "note-4");
        assertEquals("7", MailSources.take(null).orElseThrow().letterId());
    }

    @Test
    void aSourceThatKeepsOfferingAnEmptyBookFallsThroughToTheNext() {
        MailSources.register(new Letters(List.of("7"), List.of()));
        MailSources.registerNotes(new MailSource() {
            @Override public boolean hasUnheldMail(ServerPlayer player) { return true; }
            @Override public List<MailLetter> unheldMailFor(ServerPlayer player) {
                return List.of(new MailLetter("note-9", "t", "a", 0L));
            }
            @Override public ItemStack toBook(MailLetter letter, ServerPlayer player) { return ItemStack.EMPTY; }
            @Override public void markHeld(ServerPlayer player, String letterId) {}
        });
        assertEquals("7", MailSources.take(null).orElseThrow().letterId());
    }
}
