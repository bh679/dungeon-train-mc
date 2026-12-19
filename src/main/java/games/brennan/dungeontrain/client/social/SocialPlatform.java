package games.brennan.dungeontrain.client.social;

import games.brennan.dungeontrain.client.links.OfficialLinks;
import games.brennan.dungeontrain.client.links.SocialLinks;

/**
 * The platforms Dungeon Train streams or posts to, in the order the Account tab's Socials section lists them.
 * The ids are the relay's ({@code public-posts.js}).
 */
public enum SocialPlatform {

    TWITCH("twitch", "Twitch", true, false),
    YOUTUBE("youtube", "YouTube", true, true),
    KICK("kick", "Kick", true, false),
    FACEBOOK("facebook", "Facebook", true, true),
    INSTAGRAM("instagram", "Instagram", true, true),
    TIKTOK("tiktok", "TikTok", true, true),
    THREADS("threads", "Threads", false, true),
    BLUESKY("bluesky", "Bluesky", false, true),
    DISCORD("discord", "Discord", false, true);

    /** What a switch covers: our live broadcast there, or everything else we put there. */
    public enum Kind {
        STREAM("stream"), POST("post");

        private final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    private final String id;
    private final String displayName;
    private final boolean streams;
    private final boolean posts;

    SocialPlatform(String id, String displayName, boolean streams, boolean posts) {
        this.id = id;
        this.displayName = displayName;
        this.streams = streams;
        this.posts = posts;
    }

    public String id() {
        return id;
    }

    /** The platform's own name, which stays untranslated. */
    public String displayName() {
        return displayName;
    }

    public boolean has(Kind kind) {
        return kind == Kind.STREAM ? streams : posts;
    }

    /** The name of one of this platform's switches, in the config and to the relay: {@code youtube:stream}. */
    public String key(Kind kind) {
        return id + ":" + kind.key;
    }

    /** What we put there, one short line. */
    public String hintKey() {
        return "gui.dungeontrain.options.socials." + id + ".hint";
    }

    /** "TikTok @dungeontrain", as the pause menu's icons say it. */
    public String label() {
        return this == DISCORD ? displayName : account().label();
    }

    /** Our page there; Discord's is the invite. */
    public String url() {
        return this == DISCORD ? OfficialLinks.discord() : account().url();
    }

    private SocialLinks.Social account() {
        return SocialLinks.ALL.stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }
}
