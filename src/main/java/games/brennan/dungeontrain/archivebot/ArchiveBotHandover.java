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
import games.brennan.dungeontrain.moderation.LiveModerationScope;
import games.brennan.dungeontrain.moderation.LiveWordList;
import games.brennan.dungeontrain.moderation.PatternCensor;
import games.brennan.dungeontrain.moderation.TextCensor;
import games.brennan.dungeontrain.narrative.reply.ReplyTag;
import games.brennan.dungeontrain.player.ServerLiveStatus;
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
        // Never uploaded: a copy (the relay treats a repeat as a re-upload and pauses the writer), or a
        // reply (it would arrive without the book it answers).
        boolean copy = written && content.generation() != 0;
        boolean reply = ReplyTag.readSource(held).isPresent() || ReplyTag.readDraft(held).isPresent();
        boolean canShare = SharedBookGate.canContribute(player) && !BookUploadSuspensions.isSuspended(player.getUUID());
        return new ArchiveBotBooks.Held(
            held.is(Items.WRITABLE_BOOK),
            written,
            PlayerWrittenBookTag.isPlayerWritten(held),
            ownAuthor,
            EditorAuthoredBookTag.isAuthored(held),
            ArchivedBookTag.isArchived(held),
            noteTitle || copy || reply,
            canShare);
    }

    /** Submit {@code held} (the player's own signed book) to the shared archive. No-throw. */
    static void upload(ServerPlayer player, ItemStack held) {
        WrittenBookContent content = held.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null) return;
        String title = content.title().raw();
        List<String> pages = content.pages().stream().map(page -> page.raw().getString()).toList();
        // While anyone is live, mask listed words the same way signing does (no strike: the book was
        // written earlier, and signing already judged it).
        if (LiveModerationScope.serverActive(ServerLiveStatus.isAnyoneLive(player.getServer()))) {
            title = mask(title);
            pages = pages.stream().map(ArchiveBotHandover::mask).toList();
        }
        SharedBookReporter.submit(player.getUUID(), content.author(), title, pages,
            WorldInfoReporter.clientLanguage(player), false);
        // Their own author page no longer counts everything they have written.
        PortalRoomAuthorLocks.forgetSelf(player);
    }

    private static String mask(String text) {
        try {
            TextCensor.Result words = TextCensor.censor(text, LiveWordList.effective(), LiveWordList.mild());
            return PatternCensor.censor(words.text()).text();
        } catch (Throwable t) {
            return text;
        }
    }
}
