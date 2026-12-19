package games.brennan.dungeontrain.client.social;

import games.brennan.dungeontrain.client.social.SocialPlatform.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocialSwitchesTest {

    @AfterEach
    void forget() {
        SocialSwitches.setWaiting(null);
    }

    @Test
    void everySwitchIsOnUntilTurnedOffAndComesBack() {
        assertTrue(SocialSwitches.isOn(List.of(), SocialPlatform.KICK, Kind.STREAM));
        List<String> off = SocialSwitches.with(List.of("later:thing"), SocialPlatform.KICK, Kind.STREAM, false);
        assertEquals(List.of("later:thing", "kick:stream"), off);
        assertFalse(SocialSwitches.isOn(off, SocialPlatform.KICK, Kind.STREAM));
        assertEquals(off, SocialSwitches.with(off, SocialPlatform.KICK, Kind.STREAM, false));
        assertEquals(List.of("later:thing"), SocialSwitches.with(off, SocialPlatform.KICK, Kind.STREAM, true));
    }

    @Test
    void aRowFadesOnlyWhenNothingGoesThere() {
        List<String> posts = List.of("youtube:post");
        assertFalse(SocialSwitches.allOff(posts, true, SocialPlatform.YOUTUBE), "still streams there");
        assertTrue(SocialSwitches.allOff(List.of("youtube:post", "youtube:stream"), true, SocialPlatform.YOUTUBE));
        assertTrue(SocialSwitches.allOff(List.of("kick:stream"), true, SocialPlatform.KICK));
        assertTrue(SocialSwitches.allOff(List.of(), false, SocialPlatform.DISCORD), "Public posts off covers every Posts switch");
        assertFalse(SocialSwitches.allOff(List.of(), false, SocialPlatform.TWITCH), "and no Streams switch");
    }

    @Test
    void streamsGoWhereTheyAreOnAndPossible() {
        assertEquals(List.of(SocialPlatform.TWITCH, SocialPlatform.YOUTUBE, SocialPlatform.KICK), SocialSwitches.streamsTo(List.of()),
            "before the relay has said which are waiting");
        assertFalse(SocialSwitches.isWaiting(SocialPlatform.TIKTOK), "no tooltip without its answer");
        SocialSwitches.setWaiting(List.of("instagram", "tiktok"));
        assertTrue(SocialSwitches.isWaiting(SocialPlatform.TIKTOK));
        assertEquals(List.of(SocialPlatform.TWITCH, SocialPlatform.YOUTUBE, SocialPlatform.FACEBOOK), SocialSwitches.streamsTo(List.of("kick:stream")));
        assertEquals(List.of("kick"), SocialSwitches.streamOff(List.of("kick:stream", "youtube:post")));
    }

    @Test
    void everyPlatformHasAPageAndAMark() {
        for (SocialPlatform p : SocialPlatform.values()) {
            assertTrue(p.url().startsWith("https://"), p.id());
            assertTrue(p.label().startsWith(p.displayName()), p.id());
            assertNotNull(getClass().getResource("/assets/dungeontrain/textures/gui/social/mark/" + p.id() + ".png"), p.id());
        }
    }
}
