package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.moderation.LiveWordList;
import games.brennan.dungeontrain.moderation.PatternCensor;
import games.brennan.dungeontrain.moderation.TextCensor;
import games.brennan.dungeontrain.narrative.BookSafeText;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Via;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Who has chatted on one Live Eye stream, and whose name a mob already carries.
 *
 * <p>A viewer is anyone who wrote in the stream's chat, on whichever platform: somebody who only watches
 * has no name the relay knows. One name is one viewer, ignoring case, so the same name on two platforms
 * counts once. A mob takes a name at most once per stream ({@link #takeForMob()}); item text may use any
 * of them, as often as it likes ({@link #names()}).</p>
 *
 * <p>Not thread-safe: used from the server thread only.</p>
 */
public final class StreamViewerNames {

    static final int MAX_NAME_LEN = 32;
    /** The most viewers kept for one stream. */
    static final int MAX_VIEWERS = 500;
    /** How many lines are remembered in case a moderator deletes one. */
    static final int MAX_LINES = 1000;

    /** Relay sources that are notices, not people. */
    private static final Set<String> NOT_PEOPLE = Set.of("admin", "system", "info", "poll", "other");
    /** Authors the relay or the parser writes under, and names that change how vanilla mobs behave or look. */
    private static final Set<String> RESERVED = Set.of(
        "someone", "developer", "dungeon train", "johnny", "dinnerbone", "grumm");

    /** Lower-case name → the name as written, first chatter first. */
    private final Map<String, String> viewers = new LinkedHashMap<>();
    private final Set<String> onMobs = new HashSet<>();
    /** Viewers whose line was deleted: out for the rest of the stream. */
    private final Set<String> barred = new HashSet<>();
    private final Map<Long, String> lineAuthors = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, String> eldest) {
            return size() > MAX_LINES;
        }
    };
    private final String streamer;

    public StreamViewerNames(String streamer) {
        this.streamer = key(streamer == null ? "" : streamer);
    }

    /** One page of the chat. True when {@link #names()} changed. */
    public boolean accept(List<ChatLine> lines, Collection<Long> deleted) {
        List<String> before = names();
        for (ChatLine line : lines) {
            if (!isPerson(line)) continue;
            usableName(line.author()).ifPresent(name -> {
                String key = key(name);
                if (key.equals(streamer)) return;
                lineAuthors.put(line.seq(), key);
                if (!barred.contains(key) && viewers.size() < MAX_VIEWERS) viewers.putIfAbsent(key, name);
            });
        }
        for (Long seq : deleted) {
            String key = lineAuthors.get(seq);
            if (key == null) continue;
            barred.add(key);
            viewers.remove(key);
        }
        return !before.equals(names());
    }

    /** Every viewer so far, first chatter first. */
    public List<String> names() {
        return List.copyOf(viewers.values());
    }

    public boolean hasNameForMob() {
        return viewers.keySet().stream().anyMatch(k -> !onMobs.contains(k));
    }

    /** The first chatter no mob has been named after yet, who is now used up for this stream. */
    public Optional<String> takeForMob() {
        for (Map.Entry<String, String> viewer : viewers.entrySet()) {
            if (onMobs.add(viewer.getKey())) return Optional.of(viewer.getValue());
        }
        return Optional.empty();
    }

    /** A line somebody watching wrote: not the streamer, and not one of the relay's own notices. */
    static boolean isPerson(ChatLine line) {
        if (line.via() == Via.EYE) return false;
        if (line.source() == Source.OTHER && (line.sourceId() == null || NOT_PEOPLE.contains(line.sourceId()))) return false;
        return line.moment() == null && line.logRequest() == null && line.poll() == null && line.restart() == null
            && line.death() == null && line.honour() == null && line.channel() == null;
    }

    /** {@code author} as a mob or item can carry it; empty when the Live Eye's filters would change it. */
    static Optional<String> usableName(@Nullable String author) {
        String name = BookSafeText.sanitizeAndClampName(author == null ? "" : author, MAX_NAME_LEN);
        if (name.isBlank() || RESERVED.contains(key(name))) return Optional.empty();
        if (TextCensor.censor(name, LiveWordList.effective(), LiveWordList.mild()).changed()) return Optional.empty();
        if (PatternCensor.censor(name).changed()) return Optional.empty();
        return Optional.of(name);
    }

    private static String key(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }
}
