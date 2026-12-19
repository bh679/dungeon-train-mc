package games.brennan.dungeontrain.client.social;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicPostsRelayTest {

    @Test
    void parsesLinksListAndFallsBackToSingleUrl() {
        List<PublicPostsRelay.Featured> items = PublicPostsRelay.parseFeatured("""
            {"items":[
              {"id":"social-death-7","kind":"death","carriage":412,"title":null,"ts":1,
               "platform":"instagram","url":"https://www.instagram.com/stories/dungeontrain/1/",
               "links":[{"platform":"instagram","url":"https://www.instagram.com/stories/dungeontrain/1/"},
                        {"platform":"facebook","url":"https://www.facebook.com/100746411470742"},
                        {"platform":"facebook","url":"http://not-https.test/"}]},
              {"id":"social-tribute-9","kind":"tribute","platform":"facebook",
               "url":"https://www.facebook.com/100746411470742","carriage":null,"title":"Sunset Bridge","ts":2}
            ]}""");
        assertEquals(2, items.size());
        assertTrue(items.get(0).isDeath());
        assertEquals(412, items.get(0).carriage());
        assertNull(items.get(0).title());
        assertEquals(List.of("instagram", "facebook"), items.get(0).links().stream().map(PublicPostsRelay.Link::platform).toList());
        assertEquals("Sunset Bridge", items.get(1).title());
        assertEquals(List.of(new PublicPostsRelay.Link("facebook", "https://www.facebook.com/100746411470742")), items.get(1).links());
    }

    @Test
    void skipsItemsWithoutIdOrHttpsLink() {
        List<PublicPostsRelay.Featured> items = PublicPostsRelay.parseFeatured("""
            {"items":[{"kind":"death","url":"https://x.test/a"},
                      {"id":"a","url":"http://x.test/a"},
                      {"id":"b","url":"javascript:alert(1)"}]}""");
        assertTrue(items.isEmpty());
    }

    @Test
    void unreadableBodyIsEmpty() {
        assertTrue(PublicPostsRelay.parseFeatured("not json").isEmpty());
        assertTrue(PublicPostsRelay.parseFeatured("{}").isEmpty());
    }

    @Test
    void aReelNamesEveryPlatformAsALink() {
        PublicPostsRelay.Featured reel = PublicPostsRelay.parseFeatured("""
            {"items":[{"id":"social-reel-1","kind":"reel","links":[
              {"platform":"instagram","url":"https://ig.test/1"},
              {"platform":"youtube","url":"https://yt.test/1"},
              {"platform":"bluesky","url":"https://bsky.test/1"}]}]}""").get(0);
        Component line = PublicPostNotifier.message(reel);
        assertTrue(line.toString().contains(PublicPostNotifier.REEL_KEY));
        Component names = (Component) ((TranslatableContents) line.getSiblings().get(1).getContents()).getArgs()[0];
        assertEquals("Instagram, YouTube, Bluesky", names.getString());
        assertEquals(List.of("https://ig.test/1", "https://yt.test/1", "https://bsky.test/1"), names.getSiblings().stream()
            .map(c -> c.getStyle().getClickEvent()).filter(Objects::nonNull).map(ClickEvent::getValue).toList());
    }

    @Test
    void sendsTheSwitchesThatAreOffAndOnlyOnesItKnows() {
        assertEquals("{\"uuid\":\"u\",\"on\":true,\"off\":[]}", PublicPostsRelay.switchesBody("u", true, List.of()).toString());
        assertEquals("{\"uuid\":\"u\",\"on\":false,\"off\":[\"kick:stream\",\"discord:post\"]}",
            PublicPostsRelay.switchesBody("u", false, List.of("discord:post", "mastodon:post", "kick:stream", "kick:post")).toString());
    }

    @Test
    void readsWhetherTheRelayWantsAProof() {
        assertTrue(PublicPostsRelay.needsProof("{\"ok\":true,\"needsProof\":true}"));
        for (String no : List.of("{\"ok\":true,\"needsProof\":false}", "{\"ok\":true}", "", "[]", "not json")) assertFalse(PublicPostsRelay.needsProof(no), no);
    }

    @Test
    void readsWhichPlatformsAreWaitingOnFollowers() {
        assertEquals(List.of("facebook", "tiktok"), PublicPostsRelay.parseWaiting("{\"ok\":true,\"waiting\":[\"facebook\",\"tiktok\"]}"));
        assertEquals(List.of(), PublicPostsRelay.parseWaiting("{\"ok\":true,\"waiting\":[]}"));
        for (String bad : List.of("{\"error\":\"not_found\"}", "", "nope")) assertNull(PublicPostsRelay.parseWaiting(bad), bad);
    }
}
