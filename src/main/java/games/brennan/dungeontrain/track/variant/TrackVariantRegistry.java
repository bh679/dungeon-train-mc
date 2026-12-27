package games.brennan.dungeontrain.track.variant;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.Template;
import games.brennan.dungeontrain.template.TemplateKind;
import games.brennan.dungeontrain.template.TemplateRegistry;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.tunnel.TunnelPlacer.TunnelVariant;
import games.brennan.dungeontrain.util.BundledNbtScanner;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Per-{@link TrackKind} sorted set of available variant names. Mirrors
 * {@link games.brennan.dungeontrain.train.CarriageVariantRegistry} but indexed
 * by kind — each kind has its own namespace so a "default" tunnel section and
 * a "default" pillar top don't collide.
 *
 * <p>Discovery on {@link ServerStartingEvent}: scans
 * {@code config/dungeontrain/<kind.subdir>/*.nbt} and adds each basename to
 * the kind's set. {@link TrackKind#DEFAULT_NAME} is always present as a
 * synthetic entry — even on a fresh install with no NBTs, the registry
 * answers a single "default" name per kind so the per-tile picker has at
 * least one variant to pick (the legacy hardcoded fallback covers the actual
 * placement until the user authors one).</p>
 *
 * <p>Names follow the same {@code [a-z0-9_]{{1,32}}} pattern as carriage
 * variants — keeps shell command tokens unambiguous and filesystem-safe.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrackVariantRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Same pattern as {@link games.brennan.dungeontrain.train.CarriageVariant#NAME_PATTERN}. */
    public static final Pattern NAME_PATTERN = Pattern.compile("^[a-z0-9_]{1,32}$");

    private static final Map<TrackKind, TreeSet<String>> NAMES = new EnumMap<>(TrackKind.class);
    static {
        for (TrackKind k : TrackKind.values()) NAMES.put(k, new TreeSet<>());
    }

    private TrackVariantRegistry() {}

    /**
     * All names registered for {@code kind}, alphabetical, with
     * {@link TrackKind#DEFAULT_NAME} guaranteed first. Returns a snapshot —
     * safe to iterate without locking.
     */
    public static synchronized List<String> namesFor(TrackKind kind) {
        TreeSet<String> set = NAMES.get(kind);
        java.util.ArrayList<String> out = new java.util.ArrayList<>(set.size() + 1);
        out.add(TrackKind.DEFAULT_NAME);
        for (String n : set) {
            if (!TrackKind.DEFAULT_NAME.equals(n)) out.add(n);
        }
        return Collections.unmodifiableList(out);
    }

    /** True if {@code name} is registered for {@code kind} (or is the synthetic default). */
    public static synchronized boolean contains(TrackKind kind, String name) {
        if (name == null) return false;
        String key = name.toLowerCase(Locale.ROOT);
        if (TrackKind.DEFAULT_NAME.equals(key)) return true;
        return NAMES.get(kind).contains(key);
    }

    /**
     * Add a custom name for {@code kind}. Returns false if the name is
     * invalid, equals {@link TrackKind#DEFAULT_NAME} (reserved), or is
     * already registered. Caller writes the backing NBT file.
     */
    public static synchronized boolean register(TrackKind kind, String name) {
        if (name == null) return false;
        String key = name.toLowerCase(Locale.ROOT);
        if (!NAME_PATTERN.matcher(key).matches()) return false;
        if (TrackKind.DEFAULT_NAME.equals(key)) return false;
        return NAMES.get(kind).add(key);
    }

    /**
     * Remove a custom name. Returns false for unknown names or for
     * {@link TrackKind#DEFAULT_NAME} (the synthetic default cannot be
     * unregistered). Caller deletes the backing files.
     */
    public static synchronized boolean unregister(TrackKind kind, String name) {
        if (name == null) return false;
        String key = name.toLowerCase(Locale.ROOT);
        if (TrackKind.DEFAULT_NAME.equals(key)) return false;
        return NAMES.get(kind).remove(key);
    }

    public static synchronized Optional<String> find(TrackKind kind, String name) {
        if (name == null) return Optional.empty();
        String key = name.toLowerCase(Locale.ROOT);
        if (TrackKind.DEFAULT_NAME.equals(key)) return Optional.of(key);
        if (NAMES.get(kind).contains(key)) return Optional.of(key);
        return Optional.empty();
    }

    /** Reload every kind's name set from disk. Safe to call outside event handlers. */
    public static synchronized void reload() {
        // Migrate legacy single-file paths first so the directory scan below
        // picks up the renamed default.nbt as the synthetic "default" entry
        // instead of registering "track" as a custom name. Idempotent.
        TrackVariantStore.migrateLegacyPaths();
        int bundled = 0;
        int custom = 0;
        for (TrackKind kind : TrackKind.values()) {
            TreeSet<String> set = NAMES.get(kind);
            set.clear();
            // Bundled scan first so the per-install config dir's customs land
            // alphabetically *after* the shipped variants in the same TreeSet
            // (TreeSet sorts globally, so order is alphabetical regardless —
            // the count split is what we care about for the log line).
            bundled += scanBundled(kind, set);
            custom += scanDir(kind, set);
        }
        LOGGER.info("[DungeonTrain] Track variant registry loaded — {} bundled + {} custom names across {} kinds",
            bundled, custom, TrackKind.values().length);
    }

    /**
     * Add every {@code .nbt} basename shipped in the mod jar at
     * {@code /data/dungeontrain/<kind.subdir>/} to the kind's name set,
     * skipping {@link TrackKind#DEFAULT_NAME} (synthetic, always-present
     * entry) and any name that fails {@link #NAME_PATTERN}.
     *
     * <p>This closes the discovery gap that left {@code TILE} and
     * {@code ADJUNCT_STAIRS} with only the synthetic default — bundled
     * variants like {@code sleeperless.nbt} and {@code ladder.nbt} now show
     * up in the in-world block-variant editor menu without a hand-maintained
     * manifest file.</p>
     */
    private static int scanBundled(TrackKind kind, TreeSet<String> into) {
        Set<String> scanned = BundledNbtScanner.scanBasenames(
            TrackVariantRegistry.class, kind.bundledResourcePrefix(), LOGGER);
        int added = 0;
        for (String basename : scanned) {
            if (TrackKind.DEFAULT_NAME.equals(basename)) continue;
            if (!NAME_PATTERN.matcher(basename).matches()) {
                LOGGER.warn("[DungeonTrain] Ignoring bundled track variant '{}' for kind {} — invalid name",
                    basename, kind.id());
                continue;
            }
            if (into.add(basename)) added++;
        }
        return added;
    }

    private static int scanDir(TrackKind kind, TreeSet<String> into) {
        // Walks user/<kind.subdir>/ + every imported/<pkg>/<kind.subdir>/.
        // Load-time resolution prefers user/ first via UserContentPaths.findFile,
        // so a player-edited variant with the same id as an imported one
        // still wins on read — registry just needs to know the id exists.
        java.util.Set<String> ids = games.brennan.dungeontrain.editor.UserContentPaths
            .listBasenamesAcrossSearchDirs(kind.subdir(), TrackKind.NBT_EXT);
        int added = 0;
        for (String basename : ids) {
            if (TrackKind.DEFAULT_NAME.equals(basename)) continue;
            if (!NAME_PATTERN.matcher(basename).matches()) {
                LOGGER.warn("[DungeonTrain] Ignoring track variant '{}' — invalid name", basename);
                continue;
            }
            if (into.add(basename)) added++;
        }
        return added;
    }

    public static synchronized void clear() {
        for (TreeSet<String> set : NAMES.values()) set.clear();
        ZERO_WARNED.clear();
        GATE_EMPTY_WARNED.clear();
        GROUP_WARNED.clear();
        // Room sizes are read off templates, so they belong to the world that was just closed.
        games.brennan.dungeontrain.portal.PortalRoomSizes.clear();
        FreeSizeTemplates.clear();
    }

    /**
     * Deterministic weighted pick of a name for the tile at {@code tileIndex}.
     * Same {@code (worldSeed, tileIndex, kind)} input always yields the same
     * name across server restarts and rolling-window re-renders. If every name
     * in the pool has weight 0 the function falls back to a uniform pick.
     *
     * <p>Mirrors {@code CarriagePlacer.weightedSeededPick} but with kind-id
     * mixed into the seed so the same tile index in two adjacent kinds
     * (e.g. tunnel section vs portal at the same X) doesn't pick correlated
     * names.</p>
     */
    /**
     * The pool the train rolls from: tribute rooms sit out while perks are off
     * ({@link games.brennan.dungeonperks.perks.PerksGate}), so every other world rolls exactly the
     * rooms it did before tribute rooms existed.
     */
    static List<String> withoutHeldRooms(TrackKind kind, List<String> pool) {
        if (kind != TrackKind.PORTAL_ROOM || games.brennan.dungeonperks.perks.PerksGate.isOn()) return pool;
        return heldOut(pool);
    }

    /** {@code pool} without the tribute room templates. */
    static List<String> heldOut(List<String> pool) {
        List<String> out = new ArrayList<>(pool.size());
        for (String name : pool) {
            if (!name.startsWith(games.brennan.dungeontrain.portal.tribute.TributeRooms.TEMPLATE)) out.add(name);
        }
        return out;
    }

    public static String pickName(TrackKind kind, long worldSeed, long tileIndex) {
        return pickName(kind, worldSeed, tileIndex, null);
    }

    /**
     * Gate-aware {@link #pickName(TrackKind, long, long)}: when {@code gateCtx} is non-null, names
     * whose per-template gate excludes its Diff-Level / phase are dropped from the pool before the
     * weighted draw (an emptied pool falls back to the ungated pool, warned once per kind).
     * {@code null} skips gating.
     */
    public static String pickName(TrackKind kind, long worldSeed, long tileIndex, GateContext gateCtx) {
        return pickName(kind, worldSeed, tileIndex, gateCtx, null);
    }

    /**
     * Group-aware {@link #pickName(TrackKind, long, long, GateContext)}: when {@code group} is
     * non-null the gated pool is narrowed to that group's members (for
     * {@link games.brennan.dungeontrain.template.TemplateGroup#UNGROUPED}, the names in no group)
     * before the weighted draw. If the group has no member left after gating, the gated pool is used
     * as-is (warned once per kind + group) so a spawn never goes without a template.
     *
     * <p>The random stream is untouched by the filter, so a pool where every name matches the group —
     * e.g. a world where nothing is grouped, drawing {@code UNGROUPED} — picks exactly what the
     * ungrouped overload would.</p>
     */
    public static String pickName(TrackKind kind, long worldSeed, long tileIndex, GateContext gateCtx,
                                  games.brennan.dungeontrain.template.TemplateGroup group) {
        return pickName(kind, worldSeed, tileIndex, gateCtx, group, null);
    }

    /**
     * {@link #pickName(TrackKind, long, long, GateContext, games.brennan.dungeontrain.template.TemplateGroup)}
     * rolled for one player: {@code visits} answers how many times they have visited a sub-variant,
     * and a group whose members carry {@link VisitRules} draws through {@link OrderedGroupRoll}.
     * {@code null} (or a group with no rules) draws exactly as before.
     */
    public static String pickName(TrackKind kind, long worldSeed, long tileIndex, GateContext gateCtx,
                                  games.brennan.dungeontrain.template.TemplateGroup group,
                                  java.util.function.ToIntFunction<String> visits) {
        // Sub-variants are reached through their parent, never beside it — a member in the top-level
        // pool would be drawn twice over, once on its own and once through the group.
        List<String> pool = withoutHeldRooms(kind, games.brennan.dungeontrain.editor.TrackVariantGroupStore.topLevelNames(kind));
        int n = pool.size();
        if (n == 0) return TrackKind.DEFAULT_NAME;

        List<String> effective = pool;
        String groupId = null;
        if (gateCtx != null) {
            List<String> gated = new ArrayList<>(n);
            for (String name : pool) {
                if (gateCtx.allows(TrackVariantWeights.gateFor(kind, name))) gated.add(name);
            }
            if (!gated.isEmpty()) {
                effective = gated;
            } else {
                warnGateEmptyOnce(kind);
                // Last resort keeps the date gate: never an out-of-season variant.
                effective = GateContext.withoutOutOfSeason(pool, name -> TrackVariantWeights.gateFor(kind, name));
            }
        }
        if (group != null) {
            List<String> inGroup = new ArrayList<>(effective.size());
            for (String name : effective) {
                if (group.matches(TrackVariantWeights.groupsFor(kind, name))) inGroup.add(name);
            }
            if (!inGroup.isEmpty()) {
                effective = inGroup;
                // Inside a named group each member draws at its weight in that group.
                if (!group.isUngrouped()) groupId = group.id();
            } else {
                warnGroupEmptyOnce(kind, group);
            }
        }

        int en = effective.size();
        int[] cumulative = new int[en];
        int total = 0;
        for (int i = 0; i < en; i++) {
            total += groupId == null
                ? TrackVariantWeights.weightFor(kind, effective.get(i))
                : TrackVariantWeights.groupWeightFor(kind, effective.get(i), groupId);
            cumulative[i] = total;
        }
        long mixed = worldSeed
            ^ (tileIndex * 0x9E3779B97F4A7C15L)
            ^ ((long) kind.id().hashCode() * 0xBF58476D1CE4E5B9L);
        Random rng = new Random(mixed);
        if (total <= 0) {
            warnAllZeroOnce(kind);
            return resolveGroup(kind, effective.get(rng.nextInt(en)), rng, gateCtx, visits);
        }
        int r = rng.nextInt(total);
        for (int i = 0; i < en; i++) {
            if (r < cumulative[i]) return resolveGroup(kind, effective.get(i), rng, gateCtx, visits);
        }
        return resolveGroup(kind, effective.get(en - 1), rng, gateCtx, visits);
    }

    /**
     * Every name {@link #pickName(TrackKind, long, long, GateContext)} could answer under
     * {@code gateCtx}, with the probability it does — both hops, so a group's members appear in
     * place of (and beside) their parent.
     *
     * <p>Read-only, and deliberately a second walk of the pool rather than a refactor of the pick:
     * the pick's draw order is what keeps existing worlds on the rooms they have, and nothing here
     * may disturb it. It mirrors the pick's fallbacks instead — an emptied gate falls back to the
     * ungated pool, an all-zero pool is uniform, a group whose members are all gated out (or all
     * weightless) answers its parent, and an unregistered member's share goes to the parent.</p>
     *
     * <p>Probabilities sum to 1 for a non-empty pool. Iteration order is the pool's.</p>
     */
    public static java.util.Map<String, Double> leafOdds(TrackKind kind, GateContext gateCtx) {
        java.util.Map<String, Double> odds = new java.util.LinkedHashMap<>();
        List<String> pool = withoutHeldRooms(kind, games.brennan.dungeontrain.editor.TrackVariantGroupStore.topLevelNames(kind));
        if (pool.isEmpty()) return odds;

        List<String> effective = pool;
        if (gateCtx != null) {
            List<String> gated = new ArrayList<>(pool.size());
            for (String name : pool) {
                if (gateCtx.allows(TrackVariantWeights.gateFor(kind, name))) gated.add(name);
            }
            if (!gated.isEmpty()) effective = gated;
        }

        int total = 0;
        for (String name : effective) total += TrackVariantWeights.weightFor(kind, name);
        for (String name : effective) {
            double share = total <= 0
                ? 1.0 / effective.size()
                : (double) TrackVariantWeights.weightFor(kind, name) / total;
            if (share > 0.0) addGroupOdds(kind, name, share, gateCtx, odds);
        }
        return odds;
    }

    /**
     * The group the train's roll draws {@code parent}'s sub-variants from. The tribute room's is not one:
     * its members are the rooms a player's own can start as ({@code TributeRoomStarts}), and on the train
     * the room stands as itself, holding somebody's saved room.
     */
    static Optional<TrackVariantGroup> drawnGroup(TrackKind kind, String parent) {
        if (kind == TrackKind.PORTAL_ROOM
            && games.brennan.dungeontrain.portal.tribute.TributeRooms.TEMPLATE.equals(parent)) return Optional.empty();
        return games.brennan.dungeontrain.editor.TrackVariantGroupStore.get(kind, parent);
    }

    /** {@code parent}'s {@code share} of the pool, split the way {@link #resolveGroup} would draw it. */
    private static void addGroupOdds(TrackKind kind, String parent, double share, GateContext gateCtx,
                                     java.util.Map<String, Double> odds) {
        Optional<TrackVariantGroup> groupOpt = drawnGroup(kind, parent);
        List<TrackVariantGroup.Member> eligible = new ArrayList<>();
        if (groupOpt.isPresent()) {
            for (TrackVariantGroup.Member m : groupOpt.get().members()) {
                if (gateCtx == null || gateCtx.allows(effectiveGateOf(kind, m))) eligible.add(m);
            }
        }
        int total = groupOpt.map(TrackVariantGroup::selfWeight).orElse(0);
        for (TrackVariantGroup.Member m : eligible) total += m.weight();
        if (eligible.isEmpty() || total <= 0) {
            odds.merge(parent, share, Double::sum);
            return;
        }
        double toParent = (double) groupOpt.get().selfWeight() / total;
        for (TrackVariantGroup.Member m : eligible) {
            double memberShare = (double) m.weight() / total;
            if (contains(kind, m.id())) {
                if (memberShare > 0.0) odds.merge(m.id(), share * memberShare, Double::sum);
            } else {
                toParent += memberShare;
            }
        }
        if (toParent > 0.0) odds.merge(parent, share * toParent, Double::sum);
    }

    /**
     * Second hop of the pick: if {@code picked} has a group sidecar, draw one of its weighted
     * sub-variants against the parent's own {@code selfWeight}.
     *
     * <p>The draw continues the <b>same</b> {@code rng} the parent was picked from, so the whole
     * two-hop answer stays a pure function of {@code (worldSeed, tileIndex, kind)} — a portal pair
     * re-stamped further down the track lands on the same room, which is the invariant the illusion
     * rests on. A name with no group consumes nothing extra from the stream, so worlds that predate
     * groups keep the exact variant they had.</p>
     *
     * <p>Single-hop only: a member that is itself a parent is treated as a leaf and logged, matching
     * {@code CarriageContentsRegistry}. Anything unresolvable falls back to {@code picked}.</p>
     */
    private static String resolveGroup(TrackKind kind, String picked, Random rng, GateContext gateCtx,
                                       java.util.function.ToIntFunction<String> visits) {
        Optional<TrackVariantGroup> groupOpt = drawnGroup(kind, picked);
        if (groupOpt.isEmpty() || groupOpt.get().isEmpty()) return picked;
        TrackVariantGroup group = groupOpt.get();

        List<TrackVariantGroup.Member> eligible = group.members();
        if (gateCtx != null) {
            List<TrackVariantGroup.Member> gated = new ArrayList<>(eligible.size());
            for (TrackVariantGroup.Member m : eligible) {
                if (gateCtx.allows(effectiveGateOf(kind, m))) gated.add(m);
            }
            if (gated.isEmpty()) {
                // Every sub-variant is gated out here. The parent itself is still a real variant, so
                // it stands in rather than the pick failing.
                warnGroupGateEmptyOnce(kind, picked);
                return picked;
            }
            eligible = gated;
        }

        // Visit rules only bite when the roll is for a player; without one the group draws by weight.
        TrackVariantGroup.Member chosen = visits != null && group.usesVisitRules()
            ? OrderedGroupRoll.pick(rng, OrderedGroupRoll.pool(group.selfWeight(), eligible, group.members(), visits))
            : group.pick(rng, eligible);
        if (chosen == null) return picked; // self entry won, or every weight is 0
        if (!contains(kind, chosen.id())) {
            warnUnknownMemberOnce(kind, picked, chosen.id());
            return picked;
        }
        if (games.brennan.dungeontrain.editor.TrackVariantGroupStore.exists(kind, chosen.id())) {
            warnNestedGroupOnce(kind, picked, chosen.id());
        }
        return chosen.id();
    }

    /**
     * {@code parent}'s sub-variants that {@code gateCtx} allows and that are registered — what
     * {@link #resolveGroup} would draw among, for a caller that draws among them itself. Empty when
     * {@code parent} has no group or every member is gated out. A {@code null} context gates nothing.
     */
    public static List<TrackVariantGroup.Member> eligibleMembers(TrackKind kind, String parent,
                                                                 GateContext gateCtx) {
        Optional<TrackVariantGroup> groupOpt =
            games.brennan.dungeontrain.editor.TrackVariantGroupStore.get(kind, parent);
        if (groupOpt.isEmpty()) return List.of();
        List<TrackVariantGroup.Member> out = new ArrayList<>();
        for (TrackVariantGroup.Member m : groupOpt.get().members()) {
            if (!contains(kind, m.id())) continue;
            if (gateCtx == null || gateCtx.allows(effectiveGateOf(kind, m))) out.add(m);
        }
        return out;
    }

    /**
     * A member's effective gate — the union of its linked Stages' gates, else its inline gate — plus
     * the member template's own date periods. Dates belong to the template, not to the slot it is
     * reached through: a room dated in its {@code weights.json} entry stays seasonal as a group
     * member, unless the member entry carries dates of its own.
     */
    private static games.brennan.dungeontrain.template.TemplateGate effectiveGateOf(TrackKind kind, TrackVariantGroup.Member m) {
        games.brennan.dungeontrain.template.TemplateGate g = !m.isStageLinked()
            ? m.gate()
            // Any linked Stage allowing the context is enough, so take the first that does; the caller
            // only asks a yes/no question of the gate it gets back.
            : games.brennan.dungeontrain.editor.StageStore.effectiveGate(m.gate(), m.stageIds().get(0));
        if (g.isSeasonal()) return g;
        games.brennan.dungeontrain.template.TemplateGate own = TrackVariantWeights.gateFor(kind, m.id());
        return own.isSeasonal() ? g.withPeriods(own.periods()) : g;
    }

    private static final Set<String> GROUP_WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void warnGroupGateEmptyOnce(TrackKind kind, String parent) {
        if (!GROUP_WARNED.add("gate:" + kind.id() + ":" + parent)) return;
        LOGGER.warn("[DungeonTrain] Track variant group {}:{} — per-member gates excluded every sub-variant for this pick; using the parent. Check the members' level bands and phases.",
            kind.id(), parent);
    }

    private static void warnUnknownMemberOnce(TrackKind kind, String parent, String child) {
        if (!GROUP_WARNED.add("unknown:" + kind.id() + ":" + parent + ":" + child)) return;
        LOGGER.warn("[DungeonTrain] Track variant group {}:{} references unknown sub-variant '{}' — using the parent for this pick.",
            kind.id(), parent, child);
    }

    private static void warnNestedGroupOnce(TrackKind kind, String parent, String child) {
        if (!GROUP_WARNED.add("nested:" + kind.id() + ":" + parent + ":" + child)) return;
        LOGGER.error("[DungeonTrain] Track variant group {}:{} has nested-group member '{}' — nested groups are NOT resolved. Treating as leaf.",
            kind.id(), parent, child);
    }

    private static final java.util.EnumSet<TrackKind> ZERO_WARNED = java.util.EnumSet.noneOf(TrackKind.class);

    private static synchronized void warnAllZeroOnce(TrackKind kind) {
        if (!ZERO_WARNED.add(kind)) return;
        LOGGER.warn("[DungeonTrain] Every track variant in pool {} has weight 0 — falling back to uniform pick. Check weights.json.",
            kind.id());
    }

    private static final java.util.EnumSet<TrackKind> GATE_EMPTY_WARNED = java.util.EnumSet.noneOf(TrackKind.class);

    private static final java.util.Set<String> WARNED_GROUP_EMPTY = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** One warning per (kind, group) whose members are all gated out — the gated pool stands in. */
    private static void warnGroupEmptyOnce(TrackKind kind, games.brennan.dungeontrain.template.TemplateGroup group) {
        if (WARNED_GROUP_EMPTY.add(kind.id() + "|" + group.id())) {
            LOGGER.warn("[DungeonTrain] Track kind {} has no template in group {} allowed here — "
                + "drawing from the whole pool instead.", kind.id(), group);
        }
    }

    private static synchronized void warnGateEmptyOnce(TrackKind kind) {
        if (!GATE_EMPTY_WARNED.add(kind)) return;
        LOGGER.warn("[DungeonTrain] Min/max-level + phase gates emptied track pool {} — falling back to the ungated pool. Check the variants' level bands and phases.",
            kind.id());
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        reload();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }

    /**
     * Phase-2 adapter — exposes a slice of the per-{@link TrackKind}
     * registry through the unified {@link TemplateRegistry} surface.
     * Wraps each registered name (a bare {@code String} in the underlying
     * map) into the appropriate {@link Template} subtype via the
     * supplied {@code wrap} function.
     *
     * <p>{@link TemplateRegistry#builtins()} is the synthetic
     * {@link TrackKind#DEFAULT_NAME} entry — every kind has a
     * "default" sentinel even on a fresh install. {@link #customs()}
     * is the rest, alphabetical.</p>
     */
    private static <T extends Template> TemplateRegistry<T> makeAdapter(
        TrackKind backingKind, TemplateKind reportedKind, Function<String, T> wrap
    ) {
        return new TemplateRegistry<>() {
            @Override public TemplateKind kind() { return reportedKind; }

            @Override
            public List<T> all() {
                List<String> names = namesFor(backingKind);
                List<T> out = new ArrayList<>(names.size());
                for (String n : names) out.add(wrap.apply(n));
                return out;
            }

            @Override
            public List<T> builtins() {
                return List.of(wrap.apply(TrackKind.DEFAULT_NAME));
            }

            @Override
            public List<T> customs() {
                List<String> all = namesFor(backingKind);
                List<T> out = new ArrayList<>(Math.max(0, all.size() - 1));
                for (String n : all) {
                    if (TrackKind.DEFAULT_NAME.equals(n)) continue;
                    out.add(wrap.apply(n));
                }
                return out;
            }

            @Override
            public Optional<T> find(String id) {
                return TrackVariantRegistry.find(backingKind, id).map(wrap);
            }

            @Override public void reload() { TrackVariantRegistry.reload(); }
            @Override public void clear() { TrackVariantRegistry.clear(); }
        };
    }

    private static final TemplateRegistry<Template.Track> TRACK_ADAPTER =
        makeAdapter(TrackKind.TILE, TemplateKind.TRACK, Template.Track::new);

    private static final EnumMap<PillarSection, TemplateRegistry<Template.Pillar>> PILLAR_ADAPTERS
        = new EnumMap<>(PillarSection.class);
    static {
        PILLAR_ADAPTERS.put(PillarSection.TOP,
            makeAdapter(TrackKind.PILLAR_TOP, TemplateKind.PILLAR,
                n -> new Template.Pillar(PillarSection.TOP, n)));
        PILLAR_ADAPTERS.put(PillarSection.MIDDLE,
            makeAdapter(TrackKind.PILLAR_MIDDLE, TemplateKind.PILLAR,
                n -> new Template.Pillar(PillarSection.MIDDLE, n)));
        PILLAR_ADAPTERS.put(PillarSection.BOTTOM,
            makeAdapter(TrackKind.PILLAR_BOTTOM, TemplateKind.PILLAR,
                n -> new Template.Pillar(PillarSection.BOTTOM, n)));
    }

    private static final EnumMap<PillarAdjunct, TemplateRegistry<Template.Adjunct>> ADJUNCT_ADAPTERS
        = new EnumMap<>(PillarAdjunct.class);
    static {
        ADJUNCT_ADAPTERS.put(PillarAdjunct.STAIRS,
            makeAdapter(TrackKind.ADJUNCT_STAIRS, TemplateKind.STAIRS,
                n -> new Template.Adjunct(PillarAdjunct.STAIRS, n)));
        ADJUNCT_ADAPTERS.put(PillarAdjunct.STAIRS_ENTRANCE,
            makeAdapter(TrackKind.ADJUNCT_STAIRS_ENTRANCE, TemplateKind.STAIRS_ENTRANCE,
                n -> new Template.Adjunct(PillarAdjunct.STAIRS_ENTRANCE, n)));
        ADJUNCT_ADAPTERS.put(PillarAdjunct.STAIRS_PLATFORM,
            makeAdapter(TrackKind.ADJUNCT_STAIRS_PLATFORM, TemplateKind.STAIRS_PLATFORM,
                n -> new Template.Adjunct(PillarAdjunct.STAIRS_PLATFORM, n)));
    }

    private static final EnumMap<TunnelVariant, TemplateRegistry<Template.Tunnel>> TUNNEL_ADAPTERS
        = new EnumMap<>(TunnelVariant.class);
    static {
        TUNNEL_ADAPTERS.put(TunnelVariant.SECTION,
            makeAdapter(TrackKind.TUNNEL_SECTION, TemplateKind.TUNNEL,
                n -> new Template.Tunnel(TunnelVariant.SECTION, n)));
        TUNNEL_ADAPTERS.put(TunnelVariant.PORTAL,
            makeAdapter(TrackKind.TUNNEL_PORTAL, TemplateKind.TUNNEL,
                n -> new Template.Tunnel(TunnelVariant.PORTAL, n)));
    }

    private static final TemplateRegistry<Template.PortalRoom> PORTAL_ROOM_ADAPTER =
        makeAdapter(TrackKind.PORTAL_ROOM, TemplateKind.PORTAL_ROOM, Template.PortalRoom::new);

    public static TemplateRegistry<Template.Track> adapterForTrack() { return TRACK_ADAPTER; }
    public static TemplateRegistry<Template.PortalRoom> adapterForPortalRoom() { return PORTAL_ROOM_ADAPTER; }
    public static TemplateRegistry<Template.Pillar> adapterForPillar(PillarSection section) {
        return PILLAR_ADAPTERS.get(section);
    }
    public static TemplateRegistry<Template.Adjunct> adapterForAdjunct(PillarAdjunct adjunct) {
        return ADJUNCT_ADAPTERS.get(adjunct);
    }
    public static TemplateRegistry<Template.Tunnel> adapterForTunnel(TunnelVariant variant) {
        return TUNNEL_ADAPTERS.get(variant);
    }

    // ─── Phase-3 record-shaped overloads ────────────────────────────────
    // Underlying EnumMap cache keys stay the bare enums; the id record is a
    // callsite shape only, so the per-discriminator singleton instances are
    // reused.

    public static TemplateRegistry<Template.Pillar> adapterForPillar(games.brennan.dungeontrain.template.PillarTemplateId id) {
        return PILLAR_ADAPTERS.get(id.section());
    }
    public static TemplateRegistry<Template.Adjunct> adapterForAdjunct(games.brennan.dungeontrain.template.PillarAdjunctTemplateId id) {
        return ADJUNCT_ADAPTERS.get(id.adjunct());
    }
    public static TemplateRegistry<Template.Tunnel> adapterForTunnel(games.brennan.dungeontrain.template.TunnelTemplateId id) {
        return TUNNEL_ADAPTERS.get(id.variant());
    }
}
