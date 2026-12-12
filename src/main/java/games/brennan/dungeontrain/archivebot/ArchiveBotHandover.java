package games.brennan.dungeontrain.archivebot;

import games.brennan.dungeontrain.discord.SharedBookReporter;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.narrative.ArchivedBookTag;
import games.brennan.dungeontrain.narrative.BookUploadSuspensions;
import games.brennan.dungeontrain.narrative.DeathNoteTitleLocalization;
import games.brennan.dungeontrain.narrative.EditorAuthoredBookTag;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.narrative.PlayerWrittenBookTag;
import games.brennan.dungeontrain.portal.PortalRoomAuthorLocks;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.List;

/**
 * The server side of a book hand-over: reads a held stack into {@link ArchiveBotBooks.Held} and
 * uploads a player's own book through the same path signing uses ({@link SharedBookReporter}), so
 * consent, upload pauses, moderation and language all apply exactly as they do there.
 */
final class ArchiveBotHandover {

    private ArchiveBotHandover() {}

    static ArchiveBotBooks.Held read(ServerPlayer player, ItemStack held) {
        WrittenBookContent content = held.get(DataComponents.WRITTEN_BOOK_CONTENT);
        boolean written = held.is(Items.WRITTEN_BOOK) && content != null;
        boolean ownAuthor = written && content.author().equals(player.getName().getString());
        boolean noteTitle = written && NoteKind.of(content.title().raw(),
            DeathNoteTitleLocalization.all(NoteKind.DEATH), DeathNoteTitleLocalization.all(NoteKind.LOVE)) != null;
        boolean canShare = SharedBookGate.canContribute(player) && !BookUploadSuspensions.isSuspended(player.getUUID());
        return new ArchiveBotBooks.Held(
            held.is(Items.WRITABLE_BOOK),
            written,
            PlayerWrittenBookTag.isPlayerWritten(held),
            ownAuthor,
            EditorAuthoredBookTag.isAuthored(held),
            ArchivedBookTag.isArchived(held),
            noteTitle,
            canShare);
    }

    /** Submit {@code held} (the player's own signed book) to the shared archive. No-throw. */
    static void upload(ServerPlayer player, ItemStack held) {
        WrittenBookContent content = held.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null) return;
        List<String> pages = content.pages().stream().map(page -> page.raw().getString()).toList();
        SharedBookReporter.submit(player.getUUID(), content.author(), content.title().raw(), pages,
            WorldInfoReporter.clientLanguage(player), false);
        // Their own author page no longer counts everything they have written.
        PortalRoomAuthorLocks.forgetSelf(player);
    }
}
