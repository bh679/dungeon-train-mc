package games.brennan.dungeontrain.trader.consign;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The text of a barter book: what a seller wrote in a book and quill (or a signed book). */
public final class ConsignmentBooks {

    /** Pages are joined with a blank line; the relay keeps the first 16384 characters. */
    static final String PAGE_BREAK = "\n\n";

    private ConsignmentBooks() {}

    /** The pages, blank ones dropped, joined by a blank line. Null for anything else or an empty book. */
    @Nullable
    public static String text(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        WritableBookContent writable = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (writable != null) return join(writable.pages().stream().map(Filterable::raw).toList());
        WrittenBookContent written = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (written != null) return join(written.pages().stream().map(p -> p.raw().getString()).toList());
        return null;
    }

    @Nullable
    static String join(List<String> pages) {
        String text = String.join(PAGE_BREAK, pages.stream().map(String::strip).filter(p -> !p.isEmpty()).toList());
        return text.isBlank() ? null : text;
    }
}
