package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.narrative.BookFactory;
import games.brennan.dungeontrain.narrative.Letter;
import games.brennan.dungeontrain.narrative.RandomBookFactory;
import games.brennan.dungeontrain.narrative.RandomBookRegistry;
import games.brennan.dungeontrain.narrative.StartingBookFactory;
import games.brennan.dungeontrain.narrative.StartingBookRegistry;
import games.brennan.dungeontrain.narrative.StoryFile;
import games.brennan.dungeontrain.narrative.StoryRegistry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.List;
import java.util.Optional;

/**
 * Builds a book on My Reads again from its {@link ArchiveRead.Rebuild} ref, using the same factories
 * that made it first. A print is a plain copy of the result: title, author and pages only, generation 1
 * (so no vote or report page, see {@code BookCopy}), and marked as a print so reading it adds no new
 * row. No DT identity tags ride along, so a printed random book is never re-rolled and a printed letter
 * credits no story progress.
 */
public final class ArchiveBookRebuild {

    private static final String PRINT_MARK = "dt_archive_print";
    private static final int COPY_GENERATION = 1;

    private ArchiveBookRebuild() {}

    /** The book as its factory makes it, or empty when its source is gone. */
    public static Optional<ItemStack> original(ArchiveRead.Rebuild ref) {
        try {
            return switch (ref.kind()) {
                case RANDOM -> RandomBookRegistry.getByBasename(ref.name())
                    .map(b -> RandomBookFactory.buildVanillaBook(b, variant(b.variants(), ref.variant()), clamp(b.variants(), ref.variant())));
                case STARTING -> StartingBookRegistry.getByBasename(ref.name())
                    .map(b -> StartingBookFactory.buildUnstampedBook(b, variant(b.variants(), ref.variant()), clamp(b.variants(), ref.variant())));
                case LETTER -> StoryRegistry.getByBasename(ref.name()).flatMap(story -> letter(story, ref.index())
                    .map(l -> BookFactory.buildFromBody(story, l, variant(l.variants(), ref.variant()), clamp(l.variants(), ref.variant()))));
                case NONE -> Optional.empty();
            };
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** A printed copy of {@code ref}, or empty when it can't be built. */
    public static Optional<ItemStack> print(ArchiveRead.Rebuild ref) {
        return original(ref).flatMap(ArchiveBookRebuild::copyOf);
    }

    static Optional<ItemStack> copyOf(ItemStack built) {
        WrittenBookContent content = built.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null) return Optional.empty();
        ItemStack copy = new ItemStack(Items.WRITTEN_BOOK);
        copy.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(content.title(), content.author(),
            COPY_GENERATION, content.pages(), content.resolved()));
        CustomData.update(DataComponents.CUSTOM_DATA, copy, tag -> tag.putBoolean(PRINT_MARK, true));
        return Optional.of(copy);
    }

    public static boolean isPrint(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        return cd != null && !cd.isEmpty() && cd.copyTag().contains(PRINT_MARK, Tag.TAG_BYTE);
    }

    private static Optional<Letter> letter(StoryFile story, int index) {
        return story.letters().stream().filter(l -> l.index() == index).findFirst();
    }

    static int clamp(List<String> variants, int v) {
        return v >= 0 && v < variants.size() ? v : 0;
    }

    private static String variant(List<String> variants, int v) {
        return variants.get(clamp(variants, v));
    }

}
