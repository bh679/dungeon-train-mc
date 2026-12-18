package games.brennan.dungeontrain.client.links;

import java.util.List;

/**
 * Dungeon Train's own social accounts, in the order the pause menu's icon row shows them. The list
 * matches the dungeon.training homepage footer (Discord is left out: it has its own icon and its
 * own rotating invite, {@link OfficialLinks#discord()}).
 *
 * <p>Each URL is baked and can be replaced from the relay under {@code social_<id>}, the same way
 * the other {@link OfficialLinks} are, so a renamed account reaches shipped jars without a release.
 * The handle shown on hover is baked only: it names the account, it doesn't lead anywhere.</p>
 */
public final class SocialLinks {

    /**
     * One account. {@code handle} is null where the profile has no public handle (Facebook's page
     * link is a number), and the hover shows the platform name alone.
     */
    public record Social(String id, String name, String handle, String bakedUrl) {

        /** "TikTok @dungeontrain", or "Facebook" when there is no handle. */
        public String label() {
            return handle == null ? name : name + " @" + handle;
        }

        /** The relay's link for this account if it served a valid one, else the baked one. */
        public String url() {
            return OfficialLinks.social(id, bakedUrl);
        }
    }

    public static final List<Social> ALL = List.of(
            new Social("youtube", "YouTube", "dungeontrain", "https://www.youtube.com/@dungeontrain"),
            new Social("tiktok", "TikTok", "dungeontrain", "https://www.tiktok.com/@dungeontrain"),
            new Social("instagram", "Instagram", "dungeontrain", "https://www.instagram.com/dungeontrain"),
            new Social("x", "X", "dungeontraining", "https://x.com/dungeontraining"),
            new Social("facebook", "Facebook", null, "https://www.facebook.com/100746411470742"),
            new Social("threads", "Threads", "dungeontrain", "https://www.threads.com/@dungeontrain"),
            new Social("bluesky", "Bluesky", "dungeon.training", "https://bsky.app/profile/dungeon.training"),
            new Social("twitch", "Twitch", "dungeontrainmc", "https://www.twitch.tv/dungeontrainmc"),
            new Social("kick", "Kick", "dungeontrain", "https://kick.com/dungeontrain"));

    private SocialLinks() {}
}
