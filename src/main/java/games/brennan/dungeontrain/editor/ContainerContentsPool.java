package games.brennan.dungeontrain.editor;

import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ordered list of {@link ContainerContentsEntry} candidates plus a
 * {@code fillMin}/{@code fillMax} range that bounds how many of the
 * container's slots get rolled at spawn time.
 *
 * <p>Roll order:
 * <ol>
 *   <li>{@code K = random in [fillMin, effectiveMax]} (inclusive), where
 *       {@code effectiveMax = fillMax == FILL_ALL ? containerSize : min(fillMax, containerSize)}.</li>
 *   <li>{@link ContainerContentsRoller} picks {@code K} slot indices via
 *       seeded Fisher–Yates and rolls the weighted pool for each.</li>
 *   <li>For each picked slot, the entry's stack count is rolled in
 *       {@code [1, entry.count()]} — entry count is a *maximum*, not an
 *       absolute.</li>
 * </ol>
 *
 * <p>Defaults: {@code fillMin = 0}, {@code fillMax = FILL_ALL} (every
 * slot rolls). Invariant maintained at edit time: {@code fillMin ≤ fillMax}
 * (when {@code fillMax != FILL_ALL}).</p>
 *
 * <p>{@code vaultKey} only means something on a vault: the item id that unlocks it
 * ({@link #DEFAULT_VAULT_KEY} unless the author picked another). Every other container
 * carries the default and never writes it.</p>
 *
 * <p>{@code best} is a vault's second tier ({@link Tier#BEST}): its own entries and roll range, rolled
 * after this pool's own picks so its items always come out last ({@code VaultLoot#rollForPlayer}).
 * Null means no Best tier. Its own {@code best} and key are never used. Every other container ignores it.</p>
 */
public record ContainerContentsPool(List<ContainerContentsEntry> entries, int fillMin, int fillMax,
                                    String vaultKey, @Nullable ContainerContentsPool best) {

    /** A vault's two loot tiers: Basic rolls first, Best rolls last. */
    public enum Tier {
        BASIC, BEST;

        /** The tier with wire id {@code id}; anything unknown is {@link #BASIC}. */
        public static Tier byId(int id) {
            return id == BEST.ordinal() ? BEST : BASIC;
        }
    }

    /** A fresh Best tier's roll range: exactly one pick. */
    public static final int BEST_DEFAULT_FILL = 1;

    /** The editor's add cap. Raised from 64 when spears and copper joined the bundled pools (largest: 75). */
    public static final int MAX_ENTRIES = 96;
    /** Sentinel for {@code fillMax}: "fill up to the container's full slot count". */
    public static final int FILL_ALL = -1;
    public static final int MAX_FILL_BOUND = 64;
    /** The key a vault takes unless its author chose another: vanilla's trial key. */
    public static final String DEFAULT_VAULT_KEY = "minecraft:trial_key";

    public ContainerContentsPool {
        if (vaultKey == null || vaultKey.isBlank()) vaultKey = DEFAULT_VAULT_KEY;
        if (entries == null) entries = Collections.emptyList();
        else entries = List.copyOf(entries);
        if (fillMin < 0) fillMin = 0;
        if (fillMin > MAX_FILL_BOUND) fillMin = MAX_FILL_BOUND;
        if (fillMax < FILL_ALL) fillMax = FILL_ALL;
        if (fillMax > MAX_FILL_BOUND) fillMax = MAX_FILL_BOUND;
        // Enforce min ≤ max (FILL_ALL is treated as +∞).
        if (fillMax != FILL_ALL && fillMin > fillMax) fillMin = fillMax;
        if (best != null) {
            best = best.best() == null && best.isDefaultVaultKey() ? best
                : new ContainerContentsPool(best.entries(), best.fillMin(), best.fillMax(), DEFAULT_VAULT_KEY, null);
            if (best.isEmpty() && best.fillMin() == BEST_DEFAULT_FILL && best.fillMax() == BEST_DEFAULT_FILL) best = null;
        }
    }

    /** No-Best overload: every pool saved before the Best tier existed. */
    public ContainerContentsPool(List<ContainerContentsEntry> entries, int fillMin, int fillMax, String vaultKey) {
        this(entries, fillMin, fillMax, vaultKey, null);
    }

    /** Default-key overload — every non-vault pool. */
    public ContainerContentsPool(List<ContainerContentsEntry> entries, int fillMin, int fillMax) {
        this(entries, fillMin, fillMax, DEFAULT_VAULT_KEY);
    }

    /** Default-range overload — min 0, max FILL_ALL. */
    public ContainerContentsPool(List<ContainerContentsEntry> entries) {
        this(entries, 0, FILL_ALL);
    }

    public static ContainerContentsPool empty() {
        return new ContainerContentsPool(Collections.emptyList(), 0, FILL_ALL);
    }

    public boolean isEmpty() { return entries.isEmpty(); }

    /** True when this pool carries a Best tier with something in it. */
    public boolean hasBest() { return best != null && !best.isEmpty(); }

    /** The pool for {@code tier}: this pool's own entries for Basic, the Best tier (empty, 1-1, when unset) for Best. */
    public ContainerContentsPool tier(Tier tier) {
        if (tier == Tier.BASIC) return withBest(null);
        return best != null ? best : new ContainerContentsPool(List.of(), BEST_DEFAULT_FILL, BEST_DEFAULT_FILL);
    }

    /** This pool with {@code tier} replaced by {@code pool}'s entries and range (Basic keeps this pool's key and Best). */
    public ContainerContentsPool withTier(Tier tier, ContainerContentsPool pool) {
        if (tier == Tier.BEST) return withBest(pool);
        return new ContainerContentsPool(pool.entries(), pool.fillMin(), pool.fillMax(), vaultKey, best);
    }

    public ContainerContentsPool withBest(@Nullable ContainerContentsPool newBest) {
        return new ContainerContentsPool(entries, fillMin, fillMax, vaultKey, newBest);
    }
    public int size() { return entries.size(); }

    public int totalWeight() {
        int total = 0;
        for (ContainerContentsEntry e : entries) total += e.weight();
        return total;
    }

    public boolean isDefaultRange() {
        return fillMin == 0 && fillMax == FILL_ALL;
    }

    public boolean isDefaultVaultKey() {
        return DEFAULT_VAULT_KEY.equals(vaultKey);
    }

    public ContainerContentsPool added(ContainerContentsEntry entry) {
        List<ContainerContentsEntry> next = new ArrayList<>(entries.size() + 1);
        next.addAll(entries);
        if (next.size() < MAX_ENTRIES) next.add(entry);
        return new ContainerContentsPool(next, fillMin, fillMax, vaultKey, best);
    }

    public ContainerContentsPool removed(int index) {
        if (index < 0 || index >= entries.size()) return this;
        List<ContainerContentsEntry> next = new ArrayList<>(entries);
        next.remove(index);
        return new ContainerContentsPool(next, fillMin, fillMax, vaultKey, best);
    }

    public ContainerContentsPool replaced(int index, ContainerContentsEntry entry) {
        if (index < 0 || index >= entries.size()) return this;
        List<ContainerContentsEntry> next = new ArrayList<>(entries);
        next.set(index, entry);
        return new ContainerContentsPool(next, fillMin, fillMax, vaultKey, best);
    }

    public ContainerContentsPool withFillMin(int newMin) {
        return new ContainerContentsPool(entries, newMin, fillMax, vaultKey, best);
    }

    public ContainerContentsPool withFillMax(int newMax) {
        return new ContainerContentsPool(entries, fillMin, newMax, vaultKey, best);
    }

    public ContainerContentsPool withVaultKey(String newKey) {
        return new ContainerContentsPool(entries, fillMin, fillMax, newKey, best);
    }

    /** This pool, Best tier included, with every entry for {@code itemId} left out; itself when it has none. */
    public ContainerContentsPool without(ResourceLocation itemId) {
        List<ContainerContentsEntry> kept = entries.stream().filter(e -> !itemId.equals(e.itemId())).toList();
        ContainerContentsPool keptBest = best == null ? null : best.without(itemId);
        if (kept.size() == entries.size() && keptBest == best) return this;
        return new ContainerContentsPool(kept, fillMin, fillMax, vaultKey, keptBest);
    }
}
