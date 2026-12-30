package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class LiveHonourChatTest {

    private static final Path LANG = RepoPaths.resources().resolve("assets/dungeontrain/lang");

    private static Honour honour(String flower, int verb, int phrase) {
        return new Honour("Alice", "Steve", flower, null, verb, phrase);
    }

    /** {@code c} as the lang file reads it, nested lines and all. */
    private static String render(JsonObject lang, Component c) {
        if (!(c.getContents() instanceof TranslatableContents t)) return c.getString();
        Object[] args = new Object[t.getArgs().length];
        for (int i = 0; i < args.length; i++) args[i] = t.getArgs()[i] instanceof Component a ? render(lang, a) : t.getArgs()[i];
        return String.format(lang.get(t.getKey()).getAsString(), args);
    }

    private static JsonObject lang(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test
    @DisplayName("English matches the relay's sentences, article and all")
    void english() throws IOException {
        JsonObject en = lang(LANG.resolve("en_us.json"));
        assertEquals("Alice planted a Poppy to honour Steve", render(en, LiveHonourChat.sentence(honour("Poppy", 0, 0), k -> false)));
        assertEquals("Alice offered an Allium to pay respects to Steve", render(en, LiveHonourChat.sentence(honour("Allium", 1, 2), k -> false)));
        assertEquals("Alice presented a Poppy to give Steve safe passage", render(en, LiveHonourChat.sentence(honour("Poppy", 2, 6), k -> false)));
    }

    @Test
    @DisplayName("a mushroom's tribute doubts itself, by key or by name")
    void mushrooms() throws IOException {
        JsonObject en = lang(LANG.resolve("en_us.json"));
        assertEquals("Alice planted a Red Mushroom to honour Steve, or so they say",
            render(en, LiveHonourChat.sentence(honour("Red Mushroom", 0, 0), k -> false)));
        assertEquals("Alice offered a Toadstool to pay respects to Steve, if that's what this is",
            render(en, LiveHonourChat.sentence(new Honour("Alice", "Steve", "Toadstool", "block.biomesoplenty.toadstool", 1, 2), k -> false)));
    }

    @Test
    @DisplayName("in every language all 21 sentences are different, for a flower and for a mushroom, and name the planter, the flower and the honoured")
    void everyLanguage() throws IOException {
        List<Path> files;
        try (var s = Files.list(LANG)) {
            files = s.filter(p -> p.toString().endsWith(".json")).toList();
        }
        for (Path file : files) {
            JsonObject lang = lang(file);
            Set<String> seen = new HashSet<>();
            for (String plant : List.of("Poppy", "Toadstool"))
            for (int v = 0; v < LiveHonourChat.VERBS; v++) {
                for (int p = 0; p < LiveHonourChat.PHRASES; p++) {
                    String s = render(lang, LiveHonourChat.sentence(honour(plant, v, p), k -> false));
                    for (String part : List.of("Alice", "Steve", plant)) assertEquals(2, s.split(part, -1).length, file + ": " + s);
                    assertFalse(s.contains("%"), s);
                    seen.add(s);
                }
            }
            assertEquals(2 * LiveHonourChat.VERBS * LiveHonourChat.PHRASES, seen.size(), file.toString());
        }
    }

    @Test
    @DisplayName("a death line ends in an invitation, five ways in every language")
    void hints() throws IOException {
        List<Path> files;
        try (var s = Files.list(LANG)) {
            files = s.filter(p -> p.toString().endsWith(".json")).toList();
        }
        for (Path file : files) {
            JsonObject lang = lang(file);
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < LiveHonourChat.HINTS; i++) {
                String s = render(lang, LiveHonourChat.withHint(Component.literal("DIED"), i));
                assertEquals(0, s.indexOf("DIED"), file + ": " + s);
                assertFalse(s.contains("%"), s);
                seen.add(s);
            }
            assertEquals(LiveHonourChat.HINTS, seen.size(), file.toString());
        }
        JsonObject en = lang(LANG.resolve("en_us.json"));
        assertEquals("DIED. Plant a flower to pay respects to them", render(en, LiveHonourChat.withHint(Component.literal("DIED"), 2)));
        assertEquals("DIED. Plant a flower to acknowledge them", render(en, LiveHonourChat.withHint(Component.literal("DIED"), -1)));
    }

    @Test
    @DisplayName("words this build hasn't got fall back to the relay's English; a known flower is translated")
    void unknownWords() {
        assertNull(LiveHonourChat.sentence(honour("Poppy", 3, 0), k -> false));
        assertNull(LiveHonourChat.sentence(honour("Poppy", 0, 7), k -> false));
        assertNull(LiveHonourChat.sentence(honour("Poppy", -1, 0), k -> false));
        Honour keyed = new Honour("Alice", "Steve", "Poppy", "block.minecraft.poppy", 0, 0);
        Component flower = (Component) ((TranslatableContents) ((Component) ((TranslatableContents) LiveHonourChat
            .sentence(keyed, k -> true).getContents()).getArgs()[1]).getContents()).getArgs()[0];
        assertEquals("block.minecraft.poppy", ((TranslatableContents) flower.getContents()).getKey());
    }

    @Test
    @DisplayName("a click of any other shape is no button")
    void clicks() {
        assertEquals(4, LiveHonourChat.buttonOf(List.of("4", "token")));
        assertEquals(-1, LiveHonourChat.buttonOf(List.of("4")));
        assertEquals(-1, LiveHonourChat.buttonOf(List.of("4", "")));
        assertEquals(-1, LiveHonourChat.buttonOf(List.of("x", "token")));
        assertEquals(-1, LiveHonourChat.buttonOf(List.of("-9", "token")));
    }
}
