package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.narrative.EditorAuthoredBookTag;
import games.brennan.dungeontrain.narrative.LeaderboardBookTag;
import games.brennan.dungeontrain.narrative.NarrativeBookTag;
import games.brennan.dungeontrain.narrative.RunStatBookTag;
import games.brennan.dungeontrain.narrative.StartingBookTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/** Reads which lines of a perk reset's list ({@link ArchiveResetItem}) a held item could fill. */
final class ArchiveResetBooks {

    private ArchiveResetBooks() {}

    /** Every line {@code stack} fits, most particular first; empty for an item no list asks for. */
    static List<ArchiveResetItem> fits(ItemStack stack, String playerName) {
        if (!stack.is(Items.WRITTEN_BOOK)) {
            ArchiveResetItem item = ArchiveResetPrice.itemOf(stack.getItem());
            return item == null ? List.of() : List.of(item);
        }
        WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        boolean own = content != null && content.author().equals(playerName) && !EditorAuthoredBookTag.isAuthored(stack);
        return signed(NarrativeBookTag.read(stack).isPresent(), LeaderboardBookTag.is(stack), own,
            RunStatBookTag.is(stack), StartingBookTag.isStartingBook(stack));
    }

    /** The lines a signed book fits, from plain facts. Any signed book fits {@link ArchiveResetItem#ANY}, last. */
    static List<ArchiveResetItem> signed(boolean letter, boolean tally, boolean own, boolean note, boolean starting) {
        List<ArchiveResetItem> out = new ArrayList<>();
        if (letter) out.add(ArchiveResetItem.LETTER);
        if (tally) out.add(ArchiveResetItem.TALLY);
        if (own) out.add(ArchiveResetItem.OWN);
        if (note) out.add(ArchiveResetItem.NOTE);
        if (starting) out.add(ArchiveResetItem.START);
        out.add(ArchiveResetItem.ANY);
        return List.copyOf(out);
    }
}
