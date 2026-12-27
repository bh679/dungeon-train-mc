package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import games.brennan.dungeontrain.chat.LiveChatTexts;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * "Flowers for Steve", by The Live Chat: how they died and how many flowers came, every flower and who planted it,
 * and one closing line. Its pages are lang keys, so it reads in the reader's language; the title and author are plain
 * strings and stay English.
 */
public final class FlowerTributeBook {

    static final String KEY = "book.dungeontrain.flower_tribute.";
    static final String AUTHOR = "The Live Chat";
    /** Closing lines {@code ending.0} on. The first speaks of several flowers, so one flower never gets it. */
    static final int ENDINGS = 5;

    static final int PER_PAGE = 3;
    private static final int PAGE_LINES = 14;
    /** Letters to a line, kept low: a page must hold in every language, and some run a third longer than English. */
    private static final int LINE_CHARS = 18;
    /** The cover and the closing page always fit under vanilla's page cap. */
    private static final int MAX_FLOWER_PAGES = BookFactory.MAX_PAGES - 2;

    private FlowerTributeBook() {}

    /** {@code locale}: the reader's, for the plural form of the count. */
    public static ItemStack build(FlowerTributePool.Book book, String locale, HolderLookup.Provider registries) {
        return BookFactory.buildPlainBookComponents("Flowers for " + book.name(), AUTHOR, pages(book, locale, registries));
    }

    static List<Component> pages(FlowerTributePool.Book book, String locale, HolderLookup.Provider registries) {
        List<Component> pages = new ArrayList<>();
        pages.add(Component.empty()
            .append(Component.translatable(KEY + "cover", book.name())).append("\n\n")
            .append(Component.translatable(LiveChatTexts.diedKey(book.streamer()), death(book, registries))).append("\n\n")
            .append(PluralRules.clause(locale, KEY + "count", book.flowers().size())));
        pages.addAll(flowerPages(book.flowers()));
        pages.add(Component.translatable(KEY + "ending." + ending(book)));
        return pages;
    }

    /** The same book always closes the same way. */
    static int ending(FlowerTributePool.Book book) {
        int first = book.flowers().size() > 1 ? 0 : 1;
        // The time too: ids alone would walk through the endings in order.
        return first + (int) Math.floorMod((book.id() * 31L + book.ts()) * 0x9E3779B97F4A7C15L >>> 33, (long) (ENDINGS - first));
    }

    private static List<Component> flowerPages(List<Honour> flowers) {
        List<Component> pages = new ArrayList<>();
        MutableComponent page = null;
        int on = 0;
        int lines = 0;
        for (Honour h : flowers) {
            int need = lines(h);
            if (page == null || on == PER_PAGE || lines + 1 + need > PAGE_LINES) {
                if (pages.size() == MAX_FLOWER_PAGES) break;
                page = Component.empty();
                pages.add(page);
                on = 0;
                lines = 0;
            } else {
                page.append("\n\n");
                lines++;
            }
            page.append(flower(h));
            on++;
            lines += need;
        }
        return pages;
    }

    /** How many lines one tribute may take: its names and flower, and about 24 letters of wording. */
    private static int lines(Honour h) {
        return (h.name().length() + h.flower().length() + h.target().length() + 24) / LINE_CHARS + 1;
    }

    /** "Alice planted a Poppy to honour Steve"; words from a newer relay fall back to the first ones. */
    private static Component flower(Honour h) {
        Component flower = h.flowerKey() == null ? Component.literal(h.flower())
            : Component.translatableWithFallback(h.flowerKey(), h.flower());
        MutableComponent line = LiveChatTexts.tribute(h, flower, h.flower());
        return line != null ? line
            : LiveChatTexts.tribute(new Honour(h.name(), h.target(), h.flower(), h.flowerKey(), 0, 0), flower, h.flower());
    }

    /**
     * Vanilla's death message, its styles dropped: it came from a game client, and a book runs the commands it is
     * given to click. The relay's English when it does not read.
     */
    private static Component death(FlowerTributePool.Book book, HolderLookup.Provider registries) {
        Component message = book.message() == null ? null : read(book.message(), registries);
        if (message != null) return LiveChatTexts.plain(message);
        return Component.literal(book.text().isBlank() ? book.name() + " died" : book.text());
    }

    @Nullable
    private static Component read(String json, HolderLookup.Provider registries) {
        try {
            return ComponentSerialization.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE),
                JsonParser.parseString(json)).result().orElse(null);
        } catch (RuntimeException e) {
            return null; // its English text tells it instead
        }
    }
}
