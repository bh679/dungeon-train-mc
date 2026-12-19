package games.brennan.dungeontrain.client.social;

import games.brennan.dungeontrain.client.social.SocialPlatform.Kind;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the list of switched-off platforms ({@code ClientDisplayConfig.socialsOff()}): every switch is on unless its
 * {@link SocialPlatform#key} is in it. Pure, apart from {@link #waiting}, the relay's word on where we can't stream yet.
 */
public final class SocialSwitches {

    /** Where we need more followers before we can stream, until the relay has said. */
    private static final Set<String> WAITING_UNTIL_TOLD = Set.of("facebook", "instagram", "tiktok");

    @Nullable private static volatile Set<String> waiting;

    private SocialSwitches() {}

    public static boolean isOn(Collection<String> off, SocialPlatform platform, Kind kind) {
        return !off.contains(platform.key(kind));
    }

    /** {@code off} with one switch set; entries this version doesn't know are kept. */
    public static List<String> with(Collection<String> off, SocialPlatform platform, Kind kind, boolean on) {
        Set<String> out = new LinkedHashSet<>(off);
        if (on) out.remove(platform.key(kind));
        else out.add(platform.key(kind));
        return List.copyOf(out);
    }

    /** Only the switches this version knows, in the section's order: what the relay is told. */
    public static List<String> known(Collection<String> off) {
        return Arrays.stream(SocialPlatform.values())
            .flatMap(p -> Arrays.stream(Kind.values()).filter(p::has).map(p::key))
            .filter(off::contains)
            .toList();
    }

    /** Whether nothing of this player goes to {@code platform}. Public posts off counts every Posts switch as off. */
    public static boolean allOff(Collection<String> off, boolean publicPosts, SocialPlatform platform) {
        boolean streams = platform.has(Kind.STREAM) && isOn(off, platform, Kind.STREAM);
        boolean posts = platform.has(Kind.POST) && publicPosts && isOn(off, platform, Kind.POST);
        return !streams && !posts;
    }

    /** The ids of the platforms this player doesn't stream to, as the live claim sends them. */
    public static List<String> streamOff(Collection<String> off) {
        return Arrays.stream(SocialPlatform.values())
            .filter(p -> p.has(Kind.STREAM) && !isOn(off, p, Kind.STREAM))
            .map(SocialPlatform::id)
            .toList();
    }

    /** Where this player's stream goes: switched on, and not one still {@linkplain #isWaiting waiting on followers}. */
    public static List<SocialPlatform> streamsTo(Collection<String> off) {
        Set<String> told = waiting;
        Set<String> notYet = told != null ? told : WAITING_UNTIL_TOLD;
        return Arrays.stream(SocialPlatform.values())
            .filter(p -> p.has(Kind.STREAM) && isOn(off, p, Kind.STREAM) && !notYet.contains(p.id()))
            .toList();
    }

    /** Whether the relay says we can't stream to {@code platform} until we have more followers. False until it has answered. */
    public static boolean isWaiting(SocialPlatform platform) {
        Set<String> told = waiting;
        return told != null && told.contains(platform.id());
    }

    public static boolean waitingKnown() {
        return waiting != null;
    }

    /** The relay's answer; null forgets it. */
    static void setWaiting(@Nullable Collection<String> ids) {
        waiting = ids == null ? null : Set.copyOf(ids);
    }
}
