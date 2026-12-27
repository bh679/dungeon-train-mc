package games.brennan.dungeontrain.client.links;

import games.brennan.dungeontrain.client.links.SocialLinks.Social;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocialLinksTest {

    @AfterEach
    void reset() {
        OfficialLinks.reset();
    }

    @Test
    void labelHasASpaceBeforeTheHandle() {
        assertEquals("TikTok @dungeontrain", new Social("tiktok", "TikTok", "dungeontrain", "https://x").label());
    }

    @Test
    void labelWithoutAHandleIsTheName() {
        assertEquals("Facebook", new Social("facebook", "Facebook", null, "https://x").label());
    }

    @Test
    void everyAccountHasAUniqueIdAGoodLinkAndASprite() {
        Set<String> ids = new HashSet<>();
        for (Social social : SocialLinks.ALL) {
            assertTrue(ids.add(social.id()), "duplicate id " + social.id());
            assertTrue(LinkPolicy.allowed("social_" + social.id(), social.bakedUrl()), social.bakedUrl());
            String sprite = "assets/dungeontrain/textures/gui/social/" + social.id() + ".png";
            assertNotNull(getClass().getClassLoader().getResource(sprite), "missing sprite " + sprite);
        }
        assertEquals(9, ids.size());
    }

    @Test
    void relayCanReplaceALink() {
        Social tiktok = SocialLinks.ALL.get(1);
        assertEquals("https://www.tiktok.com/@dungeontrain", tiktok.url());
        OfficialLinks.accept(Map.of("social_tiktok", "https://www.tiktok.com/@renamed"));
        assertEquals("https://www.tiktok.com/@renamed", tiktok.url());
    }
}
