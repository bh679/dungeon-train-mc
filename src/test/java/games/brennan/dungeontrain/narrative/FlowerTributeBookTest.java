package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The relay's answer read into books, and a book's pages as an English reader sees them. */
class FlowerTributeBookTest {

    private static JsonObject en;

    @BeforeAll
    static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        en = JsonParser.parseString(Files.readString(
            RepoPaths.resources().resolve("assets/dungeontrain/lang/en_us.json"))).getAsJsonObject();
    }

    private static String render(Component c) {
        StringBuilder out = new StringBuilder();
        if (c.getContents() instanceof TranslatableContents t) {
            Object[] args = new Object[t.getArgs().length];
            for (int i = 0; i < args.length; i++) args[i] = t.getArgs()[i] instanceof Component a ? render(a) : t.getArgs()[i];
            String pattern = en.has(t.getKey()) ? en.get(t.getKey()).getAsString()
                : t.getKey().equals("death.attack.mob") ? "%1$s was slain by %2$s"
                : t.getFallback() != null ? t.getFallback() : t.getKey();
            out.append(String.format(pattern, args));
        } else if (c.getContents() instanceof PlainTextContents p) {
            out.append(p.text());
        }
        c.getSiblings().forEach(s -> out.append(render(s)));
        return out.toString();
    }

    private static List<String> pages(FlowerTributePool.Book book) {
        return FlowerTributeBook.pages(book, "en_us", RegistryAccess.EMPTY).stream().map(FlowerTributeBookTest::render).toList();
    }

    private static FlowerTributePool.Book book(int id, int flowers) {
        List<Honour> planted = new ArrayList<>();
        for (int i = 0; i < flowers; i++) planted.add(new Honour("Alice", "Steve", "Poppy", "block.minecraft.poppy", 0, 0));
        return new FlowerTributePool.Book(id, 1_000L * id, "Steve", "Steve drowned", null, planted);
    }

    private static FlowerTributePool.Book mixed(int id, int flowers, int mushrooms) {
        List<Honour> planted = new ArrayList<>(flowers == 0 ? List.of() : book(id, flowers).flowers());
        for (int i = 0; i < mushrooms; i++) {
            planted.add(new Honour("Bo", "Steve", "Red Mushroom", "block.minecraft.red_mushroom", 0, 0));
        }
        return new FlowerTributePool.Book(id, 1_000L * id, "Steve", "Steve drowned", null, planted);
    }

    @Test
    @DisplayName("mushrooms are counted apart, as a question; a book of nothing else closes in doubt")
    void mushrooms() {
        String only = pages(mixed(1, 0, 2)).get(0);
        assertTrue(only.startsWith("Flowers for Steve\n\n") && only.endsWith("\n\n2 mushrooms were planted?"), only);
        assertTrue(pages(mixed(1, 0, 1)).get(0).endsWith("\n\n1 mushroom was planted?"));
        String both = pages(mixed(1, 3, 2)).get(0);
        assertTrue(both.endsWith("\n\n3 flowers were planted.\nand ... 2 mushrooms were planted?"), both);
        assertTrue(pages(mixed(1, 0, 1)).get(1).equals("Bo planted a Red Mushroom to honour Steve, or so they say"));

        Set<String> doubts = new HashSet<>();
        for (int i = 0; i < FlowerTributeBook.MUSHROOM_ENDINGS; i++) {
            doubts.add(en.get(FlowerTributeBook.KEY + "mushroom_ending." + i).getAsString());
        }
        Set<String> seen = new HashSet<>();
        for (int id = 1; id < 300; id++) {
            List<String> pages = pages(mixed(id, 0, 1));
            seen.add(pages.get(pages.size() - 1));
            List<String> mixed = pages(mixed(id, 1, 1));
            assertFalse(doubts.contains(mixed.get(mixed.size() - 1)));
            assertTrue(FlowerTributeBook.ending(mixed(id, 1, 5)) > 0, "one flower never gets the line about several");
        }
        assertEquals(doubts, seen);
        assertFalse(en.has(FlowerTributeBook.KEY + "mushroom_ending." + FlowerTributeBook.MUSHROOM_ENDINGS));
    }

    private static final String ANSWER = """
        {"ok":true,"books":[
          {"id":7,"ts":1000,"name":"Steve","text":"Steve was slain by Zombie",
           "message":{"translate":"death.attack.mob","with":[{"text":"Steve","clickEvent":{"action":"run_command","value":"/op me"}},"Zombie"]},
           "flowers":[
             {"name":"Alice","flower":"Poppy","flowerKey":"block.minecraft.poppy","verb":0,"phrase":0},
             {"name":"Bo","flower":"Allium","verb":1,"phrase":2},
             {"name":"","flower":"Allium","verb":1,"phrase":2},
             {"name":"Maya","flower":"Odd Bloom","verb":9,"phrase":9}]},
          {"id":8,"ts":1000,"name":"Steve","text":"x","flowers":[]},
          {"nonsense":true}]}""";

    @Test
    @DisplayName("the relay's answer becomes a cover, the flowers and a closing line")
    void wholeBook() {
        List<FlowerTributePool.Book> books = FlowerTributePool.parse(ANSWER);
        assertEquals(1, books.size(), "no flowers or no sense: no book");
        assertEquals(3, books.get(0).flowers().size());
        List<String> pages = pages(books.get(0));
        assertEquals("Flowers for Steve\n\nSteve was slain by Zombie while watching the stream\n\n3 flowers were planted.", pages.get(0));
        assertEquals("Alice planted a Poppy to honour Steve\n\nBo offered an Allium to pay respects to Steve\n\n"
            + "Maya planted an Odd Bloom to honour Steve", pages.get(1));
        assertEquals(3, pages.size());
    }

    @Test
    @DisplayName("a streamer's book says they were streaming, not watching")
    void streamerBook() {
        String answer = ANSWER.replace("\"id\":7,", "\"id\":7,\"streamer\":true,");
        assertEquals("Flowers for Steve\n\nSteve was slain by Zombie while streaming\n\n3 flowers were planted.",
            pages(FlowerTributePool.parse(answer).get(0)).get(0));
    }

    @Test
    @DisplayName("no click travels from the death message into the book")
    void noClicks() {
        for (Component page : FlowerTributeBook.pages(FlowerTributePool.parse(ANSWER).get(0), "en_us", RegistryAccess.EMPTY)) {
            assertNoClick(page);
        }
    }

    private static void assertNoClick(Component c) {
        assertNull(c.getStyle().getClickEvent());
        c.getSiblings().forEach(FlowerTributeBookTest::assertNoClick);
        if (c.getContents() instanceof TranslatableContents t) {
            for (Object a : t.getArgs()) if (a instanceof Component x) assertNoClick(x);
        }
    }

    @Test
    @DisplayName("one flower is counted as one and never gets the closing line about several")
    void oneFlower() {
        assertTrue(pages(book(1, 1)).get(0).endsWith("\n\n1 flower was planted."));
        for (int id = 1; id < 300; id++) assertTrue(FlowerTributeBook.ending(book(id, 1)) > 0);
    }

    @Test
    @DisplayName("every closing line comes up, and a book keeps its own")
    void endings() {
        Set<Integer> seen = new HashSet<>();
        for (int id = 1; id < 300; id++) {
            seen.add(FlowerTributeBook.ending(book(id, 2)));
            assertEquals(FlowerTributeBook.ending(book(id, 2)), FlowerTributeBook.ending(book(id, 5)));
        }
        assertEquals(FlowerTributeBook.ENDINGS, seen.size());
        for (int i = 0; i < FlowerTributeBook.ENDINGS; i++) assertTrue(en.has(FlowerTributeBook.KEY + "ending." + i));
        assertFalse(en.has(FlowerTributeBook.KEY + "ending." + FlowerTributeBook.ENDINGS));
    }

    @Test
    @DisplayName("long names get fewer to a page, and the closing page survives any number of flowers")
    void layout() {
        assertEquals(1 + 2 + 1, pages(book(1, 4)).size());
        Honour wide = new Honour("SixteenLettersXX", "SixteenLettersYY", "A Flower With A Name Of Forty Characters", null, 2, 6);
        List<String> pages = pages(new FlowerTributePool.Book(1, 1, "SixteenLettersYY", "x", null, List.of(wide, wide, wide)));
        assertEquals(1 + 2 + 1, pages.size());
        List<String> many = pages(book(1, 1000));
        assertEquals(BookFactory.MAX_PAGES, many.size());
        assertFalse(many.get(many.size() - 1).contains("Alice"));
    }

    @Test
    @DisplayName("a death message that does not read is told in the relay's English")
    void brokenMessage() {
        FlowerTributePool.Book b = new FlowerTributePool.Book(1, 1, "Steve", "Steve drowned", "{\"nope\":1}", book(1, 1).flowers());
        assertTrue(pages(b).get(0).contains("Steve drowned while watching the stream"));
    }

    @Test
    @DisplayName("an answer that is not one is no answer; asking stops once no book can come")
    void asking() {
        assertNull(FlowerTributePool.parse("{\"ok\":true}"));
        assertNull(FlowerTributePool.parse("[]"));
        assertEquals(List.of(), FlowerTributePool.parse("{\"books\":[]}"));
        long now = 10_000_000;
        assertTrue(FlowerTributePool.due(now, now, 0));
        assertFalse(FlowerTributePool.due(now, now - 1, 0));
        assertFalse(FlowerTributePool.due(now, now, now - FlowerTributePool.POLL_MS + 1));
        assertTrue(FlowerTributePool.ASK_MS > 6 * 60_000L, "past the relay's five minutes");
    }
}
