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
}
