package games.brennan.dungeontrain.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ChatSpawnTest {

    private static final Map<String, String> CODES = Map.of("rose", "\uD83C\uDF39", "smile", "\uD83D\uDE00");

    private static ChatSpawn in(String line) {
        return ChatSpawn.firstIn(line, CODES::get);
    }

    @Test
    @DisplayName("the first plant in a line counts, alone, among words, with a variation selector or as a short code")
    void first() {
        assertEquals(ChatSpawn.TULIP, in("\uD83C\uDF37"));
        assertEquals(ChatSpawn.SUNFLOWER, in("for you \uD83D\uDE00 \uD83C\uDF3B\uFE0F and \uD83C\uDF39"));
        assertEquals(ChatSpawn.ROSE, in("hi :rose: \uD83C\uDF37"));
        assertEquals(ChatSpawn.PALM, in("\uD83C\uDF34"));
        assertEquals(ChatSpawn.CANDLE, in("\uD83D\uDD6F\uFE0F"));
        assertEquals(ChatSpawn.SNOWMAN, in("\u2603\uFE0F"));
        assertTrue(in("\u26C4").isSnowman());
    }

    @Test
    @DisplayName("a mushroom is red, the brown one is brown")
    void mushrooms() {
        assertEquals(ChatSpawn.MUSHROOM, in("\uD83C\uDF44"));
        assertEquals(ChatSpawn.BROWN_MUSHROOM, in("a \uD83C\uDF44\u200D\uD83D\uDFEB"));
    }

    @Test
    @DisplayName("words, other emoji and unknown codes plant nothing")
    void nothing() {
        for (String line : new String[] {null, "", "rose", ":smile:", ":nope:", "\uD83D\uDE00", "10:30:00"}) assertNull(in(line), line);
    }

    @Test
    @DisplayName("the bouquet is only flowers no other emoji gives, and nothing hurts")
    void bouquet() {
        Set<String> others = Stream.of(ChatSpawn.values()).filter(p -> p != ChatSpawn.BOUQUET)
            .flatMap(p -> p.ids().stream()).collect(Collectors.toSet());
        for (String block : ChatSpawn.BOUQUET.ids()) assertFalse(others.contains(block), block);
        assertTrue(Stream.of(ChatSpawn.values()).noneMatch(p -> p.ids().contains("wither_rose")));
    }

    @Test
    @DisplayName("a message is only plants when nothing else is said")
    void only() {
        for (ChatSpawn spawn : ChatSpawn.values()) {
            assertEquals(spawn, in(spawn.emoji()));
            assertTrue(ChatSpawn.isOnly(" " + spawn.emoji() + "\uFE0F " + spawn.emoji(), CODES::get), spawn.name());
        }
        assertTrue(ChatSpawn.isOnly(":rose:", CODES::get));
        for (String line : new String[] {null, "", "hi", "hi :rose:", "\uD83C\uDF39 \uD83D\uDE00", ":smile:"}) assertFalse(ChatSpawn.isOnly(line, CODES::get), line);
    }
}
