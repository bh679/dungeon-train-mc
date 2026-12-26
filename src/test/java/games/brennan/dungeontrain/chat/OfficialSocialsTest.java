package games.brennan.dungeontrain.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfficialSocialsTest {

    private static List<String> ids(List<OfficialSocials.Social> socials) {
        return socials.stream().map(OfficialSocials.Social::id).toList();
    }

    @Test
    @DisplayName("no words picks all of them, in list order")
    void noWordsIsAll() {
        assertEquals(11, OfficialSocials.ALL.size());
        assertEquals(OfficialSocials.ALL, OfficialSocials.parse(null));
        assertEquals(OfficialSocials.ALL, OfficialSocials.parse("   "));
    }

    @Test
    @DisplayName("words pick those accounts, any case, list order, no repeats")
    void wordsPick() {
        assertEquals(List.of("tiktok"), ids(OfficialSocials.parse("TikTok")));
        assertEquals(List.of("youtube", "twitch"), ids(OfficialSocials.parse("twitch  youtube twitch")));
    }

    @Test
    @DisplayName("a word that picks nothing rejects the whole ask")
    void unknownWord() {
        assertNull(OfficialSocials.parse("tiktok myspace"));
    }

    @Test
    @DisplayName("the line is the labels joined by the separator")
    void line() {
        assertEquals("YouTube@dungeontrain · Twitch@dungeontrainmc",
            OfficialSocials.line(OfficialSocials.parse("youtube twitch")));
    }

    @Test
    @DisplayName("every label in a full line is found, each with its own account")
    void findsWholeLine() {
        String text = OfficialSocials.line(OfficialSocials.ALL);
        List<OfficialSocials.Span> spans = OfficialSocials.find(text);
        assertEquals(OfficialSocials.ALL, spans.stream().map(OfficialSocials.Span::social).toList());
        for (OfficialSocials.Span s : spans) assertEquals(s.social().label(), text.substring(s.start(), s.end()));
    }

    @Test
    @DisplayName("a label at the end of a sentence still links")
    void sentencePunctuation() {
        List<OfficialSocials.Span> spans = OfficialSocials.find("follow Bluesky@dungeon.training. and X@dungeontraining!");
        assertEquals(List.of("bluesky", "x"), spans.stream().map(s -> s.social().id()).toList());
    }

    @ParameterizedTest
    @DisplayName("look-alikes stay plain")
    @ValueSource(strings = {"TikTok@evil", "tiktok@dungeontrain", "MyTikTok@dungeontrain", "TikTok@dungeontrainer",
        "Bluesky@dungeon.training.evil.com", "TikTok@dungeontrain_x", "a/TikTok@dungeontrain", "me@dungeon.training", ""})
    void lookAlikes(String text) {
        assertTrue(OfficialSocials.find(text).isEmpty(), text);
    }
}
