package games.brennan.dungeontrain.player;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.client.social.SocialPlatform;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A relay "live" answer counts only while fresh; stale or never-fetched reads as not live. */
final class ServerLiveStatusTest {

    @Test
    @DisplayName("live only while the last relay answer is fresh")
    void freshness() {
        long at = 1_000_000L;
        assertTrue(ServerLiveStatus.isFresh(true, at, at + 1_000L));
        assertFalse(ServerLiveStatus.isFresh(true, at, at + ServerLiveStatus.STALE_MS));
        assertFalse(ServerLiveStatus.isFresh(false, at, at + 1_000L));
        assertFalse(ServerLiveStatus.isFresh(true, 0L, 1_000L));
    }

    @Test
    @DisplayName("someone else is live: another local streamer, or a fresh relay answer not naming you")
    void someoneElse() {
        java.util.UUID me = java.util.UUID.randomUUID();
        java.util.UUID other = java.util.UUID.randomUUID();
        assertTrue(ServerLiveStatus.someoneElseLive(other, me, false, null, false, null, "Dev"), "another streamer on this server");
        assertFalse(ServerLiveStatus.someoneElseLive(me, me, false, null, false, null, "Dev"), "only you, locally");
        assertTrue(ServerLiveStatus.someoneElseLive(null, me, true, "Alex", false, null, "Dev"), "relay names someone else");
        assertTrue(ServerLiveStatus.someoneElseLive(null, me, true, null, false, null, "Dev"), "relay gives no name");
        assertFalse(ServerLiveStatus.someoneElseLive(null, me, true, "dev", false, null, "Dev"), "relay names you");
        assertFalse(ServerLiveStatus.someoneElseLive(null, me, false, "Alex", false, null, "Dev"), "stale relay answer");
        assertFalse(ServerLiveStatus.someoneElseLive(null, me, false, null, false, null, "Dev"), "nobody live");
    }

    @Test
    @DisplayName("nobody live only when known: no local streamer and a fresh not-live relay answer")
    void nobodyLive() {
        long at = 1_000_000L;
        assertTrue(ServerLiveStatus.nobodyLive(null, false, at, at + 1_000L));
        assertFalse(ServerLiveStatus.nobodyLive(java.util.UUID.randomUUID(), false, at, at + 1_000L), "a streamer here");
        assertFalse(ServerLiveStatus.nobodyLive(null, true, at, at + 1_000L), "relay says live");
        assertFalse(ServerLiveStatus.nobodyLive(null, false, at, at + ServerLiveStatus.STALE_MS), "stale answer");
        assertFalse(ServerLiveStatus.nobodyLive(null, false, 0L, 1_000L), "never asked");
    }

    @Test
    void secondStreamCountsAsSomeoneElse() {
        java.util.UUID me = java.util.UUID.randomUUID();
        assertTrue(ServerLiveStatus.someoneElseLive(null, me, true, "Dev", true, "Alex", "Dev"), "you hold the first, Alex the second");
        assertTrue(ServerLiveStatus.someoneElseLive(null, me, true, "Dev", true, null, "Dev"), "nameless second");
        assertTrue(ServerLiveStatus.someoneElseLive(null, me, true, "Alex", true, "dev", "Dev"), "first is Alex");
        assertFalse(ServerLiveStatus.someoneElseLive(null, me, false, "Alex", true, "Dev", "Dev"), "only your own second stream");
        assertFalse(ServerLiveStatus.someoneElseLive(null, me, true, "Dev", false, "Alex", "Dev"), "stale second");
    }

    @Test
    void secondStreamLiveNeedsAFreshRelayAnswer() {
        long at = 1_000_000L, now = at + 1_000L, stale = at + ServerLiveStatus.STALE_MS;
        long asked = at - 200L, both = at - 5_000L;
        assertTrue(ServerLiveStatus.secondStreamLive(0, 0L, true, true, at, asked, now), "relay says second");
        assertFalse(ServerLiveStatus.secondStreamLive(0, 0L, true, false, at, asked, now), "relay says no second");
        assertFalse(ServerLiveStatus.secondStreamLive(2, both, false, false, 0L, 0L, now), "two here, relay never answered");
        assertFalse(ServerLiveStatus.secondStreamLive(2, at + 500L, true, false, at, asked, stale), "two here, relay answer stale");
        assertFalse(ServerLiveStatus.secondStreamLive(2, at + 500L, false, false, at, asked, now), "two here, relay says nobody live");
        assertFalse(ServerLiveStatus.secondStreamLive(1, 0L, true, true, at, asked, stale), "failed polls: stale after STALE_MS");
    }

    @Test
    @DisplayName("two local streamers bridge only until the relay answers without a second stream")
    void localPairBridgesOnlyUntilTheRelayAnswers() {
        long at = 1_000_000L, now = at + 1_000L;
        // The second claim landed after the poll behind the last answer was sent: the relay cannot know yet.
        assertTrue(ServerLiveStatus.secondStreamLive(2, at - 100L, true, false, at, at - 200L, now), "poll sent before the claim");
        // A poll sent after both started came back with no second: the pair is stale, Stream 2 goes.
        assertFalse(ServerLiveStatus.secondStreamLive(2, at - 5_000L, true, false, at, at - 200L, now), "answered since, no second");
        assertFalse(ServerLiveStatus.secondStreamLive(2, at - 200L, true, false, at, at - 200L, now), "asked the same instant");
        // Fewer than two streamers here: no start time for a pair, never bridged.
        assertFalse(ServerLiveStatus.secondStreamLive(1, 0L, true, false, at, at - 200L, now), "one streamer");
        // The relay's own second always counts, whatever the local pair.
        assertTrue(ServerLiveStatus.secondStreamLive(2, at - 5_000L, true, true, at, at - 200L, now), "relay names the second");
    }

    @Test
    void secondChannelFreeNeedsAFreshTwoStreamsAnswerAndNoSecondStream() {
        long at = 1_000_000L, now = at + 1_000L, stale = at + ServerLiveStatus.STALE_MS + 1L;
        assertTrue(ServerLiveStatus.secondChannelFree(1, true, false, at, now), "one streamer, Two Streams on");
        assertTrue(ServerLiveStatus.secondChannelFree(0, true, false, at, now), "nobody here, Two Streams on");
        assertFalse(ServerLiveStatus.secondChannelFree(1, false, false, at, now), "Two Streams off (or an older relay)");
        assertFalse(ServerLiveStatus.secondChannelFree(1, true, true, at, now), "second stream on air");
        assertFalse(ServerLiveStatus.secondChannelFree(2, true, false, at, now), "two streaming here");
        assertFalse(ServerLiveStatus.secondChannelFree(1, true, false, at, stale), "stale answer");
        assertFalse(ServerLiveStatus.secondChannelFree(1, true, false, 0L, now), "never answered");
    }

    @Test
    void twoStreamsFlagReadsDefensively() {
        JsonObject on = new JsonObject();
        on.addProperty("twoStreams", true);
        JsonObject bad = new JsonObject();
        bad.add("twoStreams", new JsonObject());
        assertTrue(ServerLiveStatus.twoStreamsIn(on));
        assertFalse(ServerLiveStatus.twoStreamsIn(new JsonObject()), "absent");
        assertFalse(ServerLiveStatus.twoStreamsIn(bad), "malformed");
        assertFalse(ServerLiveStatus.twoStreamsIn(null));
    }

    @Test
    @DisplayName("the platforms a stream keeps off; with two streams, only those both keep off")
    void platformsOffInAStatus() {
        assertEquals(Set.of("tiktok", "kick"), off("{'streamOff':['kick','tiktok']}", false));
        String both = "{'streamOff':['kick','tiktok'],'second':{'streamOff':['tiktok','twitch']}}";
        assertEquals(Set.of("tiktok"), off(both, true));
        assertEquals(Set.of("tiktok", "kick"), off(both, false), "no second stream: its block is not read");
        assertEquals(Set.of(), off("{'streamOff':['tiktok'],'second':{}}", true), "the second goes everywhere");
        assertEquals(Set.of(), off("{'streamOff':['tiktok']}", true), "second block missing");
    }

    @Test
    void platformsOffReadsDefensively() {
        assertEquals(Set.of(), ServerLiveStatus.platformsOffIn(null, true));
        assertEquals(Set.of(), off("{}", false), "absent");
        assertEquals(Set.of(), off("{'streamOff':'tiktok'}", false), "not a list");
        assertEquals(Set.of(), off("{'streamOff':null}", false));
        assertEquals(Set.of("tiktok"), off("{'streamOff':['tiktok','tiktok','myspace',null,3,{},[]]}", false));
        assertEquals(Set.of(), off("{'streamOff':['tiktok'],'second':7}", true), "malformed second");
    }

    @Test
    @DisplayName("a platform counts only while we are connected to it")
    void platformsOffNeedAConnection() {
        String off = "'streamOff':['facebook','instagram','tiktok','twitch']";
        assertEquals(Set.of("twitch"), connectedOff("{" + off + ",'connected':['twitch','youtube','kick']}", false));
        assertEquals(Set.of("twitch", "tiktok"), connectedOff("{" + off + ",'connected':['tiktok','twitch']}", false));
        assertEquals(Set.of(), connectedOff("{'connected':['twitch']}", false), "connected and not kept off");
        for (String none : new String[] {"", ",'connected':[]", ",'connected':null", ",'connected':'twitch'", ",'connected':{'twitch':true}"}) {
            assertEquals(Set.of(), connectedOff("{" + off + none + "}", false), none);
        }
        String two = "{" + off + ",'connected':['twitch','tiktok'],'second':{'streamOff':['facebook','twitch'],'connected':['facebook']}}";
        assertEquals(Set.of("twitch"), connectedOff(two, true), "both keep off Facebook, and we are not there");
    }

    @Test
    void platformsOffNeedsAFreshLiveAnswer() {
        long at = 1_000_000L;
        Set<String> tiktok = Set.of("tiktok");
        assertEquals(tiktok, ServerLiveStatus.platformsOff(tiktok, true, at, at + 1_000L));
        assertEquals(Set.of(), ServerLiveStatus.platformsOff(tiktok, true, at, at + ServerLiveStatus.STALE_MS), "stale");
        assertEquals(Set.of(), ServerLiveStatus.platformsOff(tiktok, false, at, at + 1_000L), "nobody live");
    }

    @Test
    @DisplayName("the known platforms are exactly those with a Streams switch")
    void streamPlatformsMatchTheSwitches() {
        assertEquals(Arrays.stream(SocialPlatform.values()).filter(p -> p.has(SocialPlatform.Kind.STREAM))
            .map(SocialPlatform::id).collect(Collectors.toSet()), ServerLiveStatus.STREAM_PLATFORMS);
    }

    /** {@link #connectedOff} while we are connected everywhere. */
    private static Set<String> off(String json, boolean secondLive) {
        JsonObject body = JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject();
        JsonArray all = new JsonArray();
        ServerLiveStatus.STREAM_PLATFORMS.forEach(all::add);
        body.add("connected", all);
        return ServerLiveStatus.platformsOffIn(body, secondLive);
    }

    private static Set<String> connectedOff(String json, boolean secondLive) {
        return ServerLiveStatus.platformsOffIn(JsonParser.parseString(json.replace('\'', '"')).getAsJsonObject(), secondLive);
    }
}
