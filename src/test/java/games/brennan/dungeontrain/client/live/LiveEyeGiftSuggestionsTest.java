package games.brennan.dungeontrain.client.live;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link LiveEyeGiftSuggestions}: the old name and /gift complete to /liveeye gift. */
class LiveEyeGiftSuggestionsTest {

    private static LiteralArgumentBuilder<Object> lit(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static LiteralArgumentBuilder<Object> forms(String name) {
        return lit(name).executes(c -> 1)
            .then(lit("all").executes(c -> 1))
            .then(RequiredArgumentBuilder.<Object, String>argument("viewer", StringArgumentType.word())
                .suggests((c, b) -> b.suggest("Bob").buildFuture()).executes(c -> 1));
    }

    /** The merged suggestion tree as the client has it: our commands beside the server's. */
    private static CommandDispatcher<Object> tree() {
        CommandDispatcher<Object> d = new CommandDispatcher<>();
        d.register(lit("liveeye").then(forms("gift")));
        d.register(forms("offereye"));
        d.register(lit("gift").executes(c -> 1));
        for (String other : List.of("give", "list", "op", "bug")) d.register(lit(other).executes(c -> 1));
        return d;
    }

    private static List<String> suggest(CommandDispatcher<Object> d, String typed) throws Exception {
        return d.getCompletionSuggestions(d.parse(typed, new Object())).get().getList()
            .stream().map(Suggestion::getText).sorted().toList();
    }

    @Test
    @DisplayName("Every start of offereye, gift and liveeye suggests 'liveeye gift', once, and no old name")
    void everyPrefix() throws Exception {
        CommandDispatcher<Object> d = tree();
        LiveEyeGiftSuggestions.install(d.getRoot());
        for (String word : List.of("offereye", "gift", "liveeye", "OFF")) {
            for (int i = 1; i <= word.length(); i++) {
                String typed = word.substring(0, i);
                List<String> got = suggest(d, typed);
                assertEquals(1, got.stream().filter("liveeye gift"::equals).count(), typed + " -> " + got);
                assertTrue(got.stream().noneMatch(s -> List.of("offereye", "gift", "liveeye").contains(s)), typed + " -> " + got);
            }
        }
        assertEquals(List.of("bug", "give", "list", "liveeye gift", "op"), suggest(d, ""));
        assertEquals(List.of("give", "liveeye gift"), suggest(d, "gi"));
        assertEquals(List.of("bug"), suggest(d, "b"));
        assertEquals(List.of(), suggest(d, "offx"));
    }

    @Test
    @DisplayName("/liveeye gift still parses and completes all and the viewers")
    void argumentsStillComplete() throws Exception {
        CommandDispatcher<Object> d = tree();
        LiveEyeGiftSuggestions.install(d.getRoot());
        assertEquals(List.of("gift"), suggest(d, "liveeye "));
        assertEquals(List.of("Bob", "all"), suggest(d, "liveeye gift "));
        assertEquals(1, d.execute("liveeye gift Bob", new Object()));
    }

    @Test
    @DisplayName("A server's own /gift with arguments stays suggested")
    void serversOwnGiftStays() throws Exception {
        CommandDispatcher<Object> d = tree();
        d.register(lit("gift").then(lit("claim").executes(c -> 1)));
        LiveEyeGiftSuggestions.install(d.getRoot());
        assertNotNull(d.getRoot().getChild("gift"));
        assertEquals(List.of("gift", "liveeye gift"), suggest(d, "gif"));
    }

    @Test
    @DisplayName("Installing twice, or without the command, is harmless")
    void idempotent() throws Exception {
        CommandDispatcher<Object> d = tree();
        LiveEyeGiftSuggestions.install(d.getRoot());
        LiveEyeGiftSuggestions.install(d.getRoot());
        assertEquals(List.of("liveeye gift", "op"), suggest(d, "o"));
        CommandDispatcher<Object> none = new CommandDispatcher<>();
        none.register(lit("op").executes(c -> 1));
        LiveEyeGiftSuggestions.install(none.getRoot());
        assertEquals(List.of("op"), suggest(none, "o"));
    }
}
