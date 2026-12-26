package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.block.VaultGreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * Which vault rewards are rare finds ({@code VaultFinds}): the relay numbers every one per item id, the
 * first ever is told so in chat, and those from an ominous or green vault carry their number, as do
 * tridents from a plain trial vault ({@link #isNumbered}).
 *
 * <p>A hand-picked list rather than a weight threshold: netherite and the Vista mirror are rare by
 * weight too, and were left out on purpose (Brennan, 2026-11-07).</p>
 */
public final class VaultRarity {

    static final Set<String> RARE_IDS = Set.of("minecraft:mace", "minecraft:heavy_core", "minecraft:trident");
    static final String SPAWN_EGG_SUFFIX = "_spawn_egg";
    /** Finds a plain trial vault numbers too; its other finds only count (Brennan, 2026-12-13). */
    static final Set<String> TRIAL_NUMBERED_IDS = Set.of("minecraft:trident");

    /** The vault's type, as the relay names it. */
    public enum Kind {
        TRIAL("trial"), OMINOUS("ominous"), GREEN("green"), TRIBUTE("tribute");

        private final String wire;

        Kind(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        /** Ominous and green finds show their number; a plain trial vault's only count ({@link #isNumbered}). */
        public boolean numbered() {
            return this != TRIAL && this != TRIBUTE;
        }
    }

    private VaultRarity() {}

    public static boolean isRare(ResourceLocation itemId) {
        return RARE_IDS.contains(itemId.toString()) || itemId.getPath().endsWith(SPAWN_EGG_SUFFIX);
    }

    /**
     * Every rare item a vault can give: the fixed three, and each spawn egg in the bundled reward pools
     * (both tiers of the trial, ominous and green vaults). Sorted, so lists built from it are stable.
     */
    public static java.util.List<String> rareItems() {
        java.util.TreeSet<String> out = new java.util.TreeSet<>(RARE_IDS);
        for (String key : java.util.List.of(ContainerContentsPool.DEFAULT_VAULT_KEY, VaultLoot.OMINOUS_KEY, VaultLoot.GREEN_KEY)) {
            try {
                collect(VaultLoot.defaultPool(key), out);
            } catch (RuntimeException e) {
                // An unreadable pool only shortens the list.
            }
        }
        return java.util.List.copyOf(out);
    }

    static void collect(ContainerContentsPool pool, java.util.Set<String> out) {
        for (ContainerContentsPool p = pool; p != null; p = p.best()) {
            for (ContainerContentsEntry e : p.entries()) {
                if (e.itemId() != null && isRare(e.itemId())) out.add(e.itemId().toString());
            }
        }
    }

    /** Whether a rare find of {@code itemId} from a {@code kind} vault carries its number. */
    public static boolean isNumbered(Kind kind, ResourceLocation itemId) {
        return kind.numbered() || (kind == Kind.TRIAL && TRIAL_NUMBERED_IDS.contains(itemId.toString()));
    }

    /** Green wins: a green vault never sets ominous, but a hand-edited state might set both. */
    public static Kind kindOf(BlockState state) {
        if (VaultGreen.isGreen(state)) return Kind.GREEN;
        if (games.brennan.dungeontrain.block.VaultTribute.isTribute(state)) return Kind.TRIBUTE;
        if (state.hasProperty(VaultBlock.OMINOUS) && state.getValue(VaultBlock.OMINOUS)) return Kind.OMINOUS;
        return Kind.TRIAL;
    }
}
