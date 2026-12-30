package games.brennan.dungeontrain.template;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.UserContentPaths;
import games.brennan.dungeontrain.util.BundledNbtScanner;
import org.slf4j.Logger;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The registry for a kind whose templates are plain {@code .nbt} files named by their id: what the
 * mod ships under one bundled directory, plus what is on disk under one user subdirectory across
 * the active package and every enabled import.
 *
 * <p>Bundled ids come first, then user-authored ones, alphabetical within each tier. An id in both
 * is listed once, as a built-in — the user copy shadows the bundled template at load time.</p>
 *
 * <p>{@code D} is the kind's own handle ({@code WholeCarriage}, {@code CarriageGroup}); {@code T} is
 * the {@link Template} record wrapping it. The typed facades ({@code WholeCarriageRegistry}, …) keep
 * their static signatures, own the server events that call {@link #reload} and {@link #clear}, and
 * delegate here. Every list returned is an unmodifiable snapshot — safe to iterate without
 * locking.</p>
 */
public final class IdTemplateRegistry<D, T extends Template> implements TemplateRegistry<T> {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NBT_EXT = ".nbt";

    /**
     * Everything that differs between two kinds.
     *
     * @param label          names the registry in the reload summary, e.g. {@code "WholeCarriage"}
     * @param noun           names one template in warnings, e.g. {@code "whole carriage"}
     * @param resourcePrefix bundled classpath directory, with leading and trailing slashes
     * @param subdir         user-tier subdirectory — save format, never rename
     */
    public record Spec<D, T extends Template>(
        TemplateKind kind,
        String label,
        String noun,
        String resourcePrefix,
        String subdir,
        Predicate<String> validName,
        Function<String, D> item,
        Function<D, T> template
    ) {
        public Spec {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(noun, "noun");
            Objects.requireNonNull(resourcePrefix, "resourcePrefix");
            Objects.requireNonNull(subdir, "subdir");
            Objects.requireNonNull(validName, "validName");
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(template, "template");
        }
    }

    private final Spec<D, T> spec;
    private final TreeSet<String> bundled = new TreeSet<>();
    private final TreeSet<String> user = new TreeSet<>();

    public IdTemplateRegistry(Spec<D, T> spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    // ---- the kind's own handles ----------------------------------------------------------------

    /** Every id, bundled first then custom. */
    public synchronized List<String> ids() {
        return Stream.concat(bundled.stream(), userOnly()).toList();
    }

    /** Every handle, in {@link #ids()} order. */
    public List<D> items() {
        return ids().stream().map(spec.item()).toList();
    }

    public synchronized Optional<D> findItem(String id) {
        if (id == null) return Optional.empty();
        String key = id.toLowerCase(Locale.ROOT);
        return bundled.contains(key) || user.contains(key) ? Optional.of(spec.item().apply(key)) : Optional.empty();
    }

    /** True iff the mod jar ships {@code id}. */
    public synchronized boolean isBundled(String id) {
        return id != null && bundled.contains(id.toLowerCase(Locale.ROOT));
    }

    /**
     * Register a user-authored id. False when already registered — the normal case for a re-save.
     * The caller writes the backing {@code .nbt} first.
     */
    public synchronized boolean register(String id) {
        if (!spec.validName().test(id)) {
            LOGGER.warn("[DungeonTrain] Ignoring {} '{}' — invalid name", spec.noun(), id);
            return false;
        }
        return user.add(id);
    }

    /** Remove a user id. The caller deletes the backing {@code .nbt}. Built-ins cannot be removed. */
    public synchronized boolean unregister(String id) {
        return id != null && user.remove(id.toLowerCase(Locale.ROOT));
    }

    // ---- TemplateRegistry ----------------------------------------------------------------------

    @Override
    public TemplateKind kind() {
        return spec.kind();
    }

    @Override
    public List<T> all() {
        return items().stream().map(spec.template()).toList();
    }

    @Override
    public synchronized List<T> builtins() {
        return bundled.stream().map(spec.item()).map(spec.template()).toList();
    }

    @Override
    public synchronized List<T> customs() {
        return userOnly().map(spec.item()).map(spec.template()).toList();
    }

    @Override
    public Optional<T> find(String id) {
        return findItem(id).map(spec.template());
    }

    /** Re-scan the bundled tier, the active package and every enabled import. */
    @Override
    public synchronized void reload() {
        load(BundledNbtScanner.scanBasenames(IdTemplateRegistry.class, spec.resourcePrefix(), LOGGER),
            UserContentPaths.listBasenamesAcrossSearchDirs(spec.subdir(), NBT_EXT));
    }

    @Override
    public synchronized void clear() {
        bundled.clear();
        user.clear();
    }

    /** Replace both tiers with the scanned names, dropping invalid ones. Test seam for {@link #reload}. */
    synchronized void load(Set<String> bundledNames, Set<String> userNames) {
        clear();
        for (String id : bundledNames) {
            if (spec.validName().test(id)) bundled.add(id);
            else LOGGER.warn("[DungeonTrain] Ignoring bundled {} '{}' — invalid name", spec.noun(), id);
        }
        for (String id : userNames) register(id);
        LOGGER.info("[DungeonTrain] {} registry: {} bundled + {} user template(s)",
            spec.label(), bundled.size(), user.size());
    }

    /** User ids the jar does not also ship. */
    private Stream<String> userOnly() {
        return user.stream().filter(id -> !bundled.contains(id));
    }
}
