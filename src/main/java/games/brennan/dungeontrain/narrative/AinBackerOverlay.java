package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.adventureitemnames.api.NameChain;
import games.brennan.adventureitemnames.api.NamePool;
import games.brennan.adventureitemnames.api.NameSegment;
import games.brennan.adventureitemnames.api.NamingConfig;
import games.brennan.adventureitemnames.internal.NameRegistry;
import games.brennan.adventureitemnames.internal.SegmentOverrides;
import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Injects the backer name pool ({@link BackerPool}) into AdventureItemNames, so a backer's name —
 * and optionally a short phrase they authored — turns up in generated item names, mob names,
 * PlayerMob names and NPC dialogue.
 *
 * <h2>Why {@code NamingConfig.addEntry} and not {@code putPoolInMemory}</h2>
 *
 * <p>{@code NameRegistry.putPoolInMemory} REPLACES a pool wholesale, so using it to add backers to
 * AIN's shipped {@code adventureitemnames:discord_people} would delete the community names already
 * in it. {@link NamingConfig#addEntry} instead writes to AIN's API override layer, which is
 * additive, kept separate from the player's own config edits, consulted on every roll via
 * {@code effectivePoolEntries}, and never cleared by a datapack reload. {@code clearEntryOverride}
 * touches only that layer, so re-pushing a refreshed pool is safe and idempotent.</p>
 *
 * <h2>Why the chain refs are wired at RUNTIME rather than shipped as JSON</h2>
 *
 * <p>This is the subtle one. AIN's composer skips a whole segment when its chosen ref resolves to
 * an empty string:</p>
 *
 * <pre>if (fragment == null || fragment.isEmpty()) continue;</pre>
 *
 * <p>That is good — it means an empty backer pool can never produce a dangling "Forged by " — but
 * it also means a <em>statically shipped</em> chain layer adding a backer ref at weight W would
 * silently delete that segment W/(W+total) of the time whenever the pool is empty. Empty is the
 * normal state: offline players, an unreachable relay, a first launch before the fetch lands. So
 * DT would be degrading naming for everyone in order to serve a handful of backers.</p>
 *
 * <p>Instead the ref is added only while the pool is non-empty, through
 * {@link NamingConfig#overrideSegment} (API layer, precedence API → user → shipped), and removed
 * again via {@code clearSegmentOverride} the moment it empties — restoring AIN's shipped behaviour
 * exactly.</p>
 *
 * <h2>Why segments are located by their existing {@code discord_people} ref</h2>
 *
 * <p>An override is keyed by (chain id, segment index), and hardcoding indices would couple DT to
 * AIN's internal chain layout and break silently on an AIN bump that reorders segments. Instead
 * each chain is scanned for the segment that already references AIN's community-names pool. That
 * targets exactly the right surfaces by construction, self-heals across AIN versions, and simply
 * finds nothing (a no-op) if AIN ever restructures those chains.</p>
 *
 * <p>Server-side, like the rest of naming. Everything here is no-throw: any failure leaves AIN
 * untouched and naming exactly as it would have been without the feature.</p>
 */
public final class AinBackerOverlay {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String AIN_NS = "adventureitemnames";
    private static final String DT_NS = "dungeontrain";

    /** AIN's shipped community-names pool. Used as the beacon for locating the right segments. */
    static final ResourceLocation DISCORD_PEOPLE =
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "discord_people");

    /** DT's own pools, shipped empty and filled at runtime. See {@code data/dungeontrain/naming/pools/}. */
    public static final ResourceLocation BACKERS_POOL =
            ResourceLocation.fromNamespaceAndPath(DT_NS, "backers");
    public static final ResourceLocation BACKER_PHRASES_POOL =
            ResourceLocation.fromNamespaceAndPath(DT_NS, "backer_phrases");

    /**
     * Chains whose backer-bearing segment carries a NAME. These are the four surfaces a name reads
     * naturally in: item titles, mob names, PlayerMob names, and the "of X" title construction.
     */
    static final List<ResourceLocation> NAME_CHAINS = List.of(
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "weapon_name_full"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "title_combinations"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "mob_name"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "playermob_name"));

    /**
     * Chains that read as lore / NPC dialogue, where an authored PHRASE fits. A phrase is
     * sentence-shaped and would read badly inside an item name that already carries two or three
     * other segments, so it deliberately does not go into {@link #NAME_CHAINS}.
     */
    static final List<ResourceLocation> PHRASE_CHAINS = List.of(
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "forged_by"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "looks_like_something"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "do_you_know_x"));

    /** DT's pool of Live Eye viewers, filled while somebody on this server streams. */
    public static final ResourceLocation STREAM_VIEWERS_POOL =
            ResourceLocation.fromNamespaceAndPath(DT_NS, "stream_viewers");

    /**
     * Item text that names people. The mob chains stay out: a mob is named after a viewer once a stream, by
     * {@code event/StreamViewerNameEvents}. So does the weapon title, where the name could be all there is.
     */
    static final Set<ResourceLocation> VIEWER_CHAINS = Set.of(
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "forged_by"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "do_you_know_x"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "looks_like_something"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "title_combinations"));

    /** The refs that yield a person's name, real or made up. */
    static final Set<ResourceLocation> PERSON_REFS = Set.of(
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "names"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "name_plus_ending"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "formula_name"),
            ResourceLocation.fromNamespaceAndPath(AIN_NS, "people"),
            DISCORD_PEOPLE,
            BACKERS_POOL);

    private static BackerPool.Snapshot backers = BackerPool.Snapshot.EMPTY;
    private static volatile List<String> streamViewers = List.of();

    /** Segment overrides currently installed, so they can be removed precisely. */
    private static final List<SegmentKey> installed = new ArrayList<>();

    private record SegmentKey(ResourceLocation chainId, int index) {}

    private AinBackerOverlay() {}

    /**
     * Push {@code snapshot} into AIN, replacing whatever was pushed before. An empty snapshot with no
     * stream viewers fully stands the overlay down, leaving AIN byte-identical to a build without it.
     */
    public static synchronized void apply(BackerPool.Snapshot snapshot) {
        try {
            backers = snapshot == null ? BackerPool.Snapshot.EMPTY : snapshot;
            clearSegmentOverrides();
            fillPool(BACKERS_POOL, backers.names());
            fillPool(BACKER_PHRASES_POOL, backers.phrases());
            fillPool(STREAM_VIEWERS_POOL, streamViewers);
            wire();
            LOGGER.debug("[DungeonTrain] backer overlay: {} names, {} phrases, {} viewers, {} segments wired",
                    backers.names().size(), backers.phrases().size(), streamViewers.size(), installed.size());
        } catch (Throwable t) {
            // Naming is cosmetic; never let it break a world.
            LOGGER.warn("[DungeonTrain] backer overlay failed — leaving AIN naming untouched: {}", t.toString());
        }
    }

    /**
     * The viewers of the Live Eye streams on this server, whose names item text may use wherever it uses a
     * person's name; empty while nobody is live. Kept apart from the backers but wired together with them:
     * an override replaces a segment's whole list, so two overlays on one segment would undo each other.
     */
    public static synchronized void setStreamViewers(List<String> names) {
        if (streamViewers.equals(names)) return;
        streamViewers = List.copyOf(names);
        apply(backers);
    }

    /** Whether {@code text} has a current viewer's name in it. */
    public static boolean namesStreamViewer(String text) {
        return containsName(text, streamViewers);
    }

    /** Whether one of {@code names} stands in {@code text} as a word of its own. Pure; unit-tested. */
    static boolean containsName(String text, List<String> names) {
        for (String name : names) {
            for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1)) {
                int end = at + name.length();
                boolean starts = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
                boolean ends = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
                if (starts && ends) return true;
            }
        }
        return false;
    }

    /** Drop the backers (server shutdown, or an empty pool). */
    public static synchronized void clear() {
        apply(BackerPool.Snapshot.EMPTY);
    }

    /** Replace DT's API-layer entries for one pool. Clearing first keeps repeat pushes idempotent. */
    private static void fillPool(ResourceLocation poolId, List<String> texts) {
        NamingConfig.clearEntryOverride(poolId);
        for (String text : texts) {
            NamingConfig.addEntry(poolId, NamePool.PoolEntry.universal(text));
        }
    }

    /**
     * Install one override per segment that gains a ref. A pool is only wired once it has something to
     * yield — see the class javadoc.
     */
    private static void wire() {
        float weight = backerWeight();
        // Weight 0 is the operator switching backers off: their refs are then not added at all.
        boolean names = weight > 0f && !backers.names().isEmpty();
        boolean phrases = weight > 0f && !backers.phrases().isEmpty();
        Set<ResourceLocation> chainIds = new LinkedHashSet<>(NAME_CHAINS);
        chainIds.addAll(PHRASE_CHAINS);
        for (ResourceLocation chainId : chainIds) {
            NameChain chain = NameRegistry.chain(chainId).orElse(null);
            if (chain == null || chain.segments() == null) continue;
            List<NameSegment> segments = chain.segments();
            List<Integer> community = targetSegments(segments);
            for (int i = 0; i < segments.size(); i++) {
                NameSegment segment = segments.get(i);
                if (segment == null || segment.refs() == null) continue;
                List<NameSegment.WeightedRef> refs = segment.refs();
                if (names && NAME_CHAINS.contains(chainId) && community.contains(i)) refs = withRef(refs, BACKERS_POOL, weight);
                if (phrases && PHRASE_CHAINS.contains(chainId) && community.contains(i)) refs = withRef(refs, BACKER_PHRASES_POOL, weight);
                float viewerWeight = !streamViewers.isEmpty() && VIEWER_CHAINS.contains(chainId) ? personWeight(refs) : 0f;
                if (viewerWeight > 0f) refs = withRef(refs, STREAM_VIEWERS_POOL, viewerWeight);
                if (refs.equals(segment.refs())) continue;
                NamingConfig.overrideSegment(chainId, i, SegmentOverrides.SegmentEdit.empty().withRefs(refs));
                installed.add(new SegmentKey(chainId, i));
            }
        }
    }

    /**
     * How much of a segment's weight goes to people's names, 0 for one that names nobody. A viewer ref of the
     * same weight makes about half the people named viewers and leaves everything else as likely, relative to
     * each other, as before. Pure; unit-tested.
     */
    static float personWeight(List<NameSegment.WeightedRef> refs) {
        float total = 0f;
        for (NameSegment.WeightedRef ref : refs) {
            if (ref != null && PERSON_REFS.contains(ref.ref())) total += ref.weight();
        }
        return total;
    }

    /**
     * Indices of the segments in {@code segments} that already reference AIN's community-names pool
     * — the ones a backer string belongs alongside. Pure; unit-tested.
     *
     * <p>Returning indices (rather than hardcoding them) is what keeps DT decoupled from AIN's chain
     * layout: an AIN release that reorders, inserts or removes segments moves the match with it, and
     * one that drops the pool from a chain simply yields no match and no override.</p>
     */
    static List<Integer> targetSegments(List<NameSegment> segments) {
        List<Integer> out = new ArrayList<>();
        if (segments == null) return out;
        for (int i = 0; i < segments.size(); i++) {
            NameSegment seg = segments.get(i);
            if (seg == null || seg.refs() == null) continue;
            for (NameSegment.WeightedRef ref : seg.refs()) {
                if (ref != null && DISCORD_PEOPLE.equals(ref.ref())) {
                    out.add(i);
                    break;
                }
            }
        }
        return out;
    }

    /**
     * {@code shipped} plus one more weighted ref. AIN's segment override REPLACES the refs list
     * rather than merging, so the shipped refs must be carried across or the segment would lose
     * every option it had. Pure; unit-tested.
     */
    static List<NameSegment.WeightedRef> withRef(List<NameSegment.WeightedRef> shipped,
                                                 ResourceLocation poolId, float weight) {
        List<NameSegment.WeightedRef> refs = new ArrayList<>(shipped == null ? List.of() : shipped);
        refs.add(new NameSegment.WeightedRef(poolId, weight));
        return List.copyOf(refs);
    }

    /** Remove every segment override we installed, restoring AIN's shipped refs. */
    private static void clearSegmentOverrides() {
        for (SegmentKey key : installed) {
            NamingConfig.clearSegmentOverride(key.chainId(), key.index());
        }
        installed.clear();
    }

    /**
     * How heavily a backer string is weighted against the other refs in the same segment. Config so
     * backer frequency is tunable independently of AIN's community pool — the whole reason DT uses
     * its own pool id rather than injecting into {@code discord_people}.
     */
    private static float backerWeight() {
        try {
            return (float) DungeonTrainCommonConfig.getBackerNameWeight();
        } catch (Throwable t) {
            return (float) DungeonTrainCommonConfig.DEFAULT_BACKER_NAME_WEIGHT;
        }
    }

    /**
     * Strip a relay-supplied string to something safe to bake into a Minecraft component, and clamp
     * it to {@code maxLen}. Pure — unit-tested without Minecraft.
     *
     * <p>AIN applies NO validation on the programmatic path (its 256-char cap covers only the JSON
     * config path), so this is the only guard. Delegates to {@link BookSafeText}, which strips the
     * same section sign and control characters this method always has, plus the bidi overrides,
     * zero-width characters and lone surrogates it used to let through — and, unlike the old
     * char-based clamp here, truncates without ever splitting a surrogate pair.</p>
     */
    public static String sanitize(String raw, int maxLen) {
        return BookSafeText.sanitizeAndClampName(raw, maxLen);
    }

    /** Tests only: how many segment overrides are currently installed. */
    static int installedCount() {
        return installed.size();
    }
}
