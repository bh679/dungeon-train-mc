package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * The Tribute Key comes with perks, as tribute rooms do ({@link PerksGate}). While perks are off, every
 * loot roll leaves the key out before it sums the weights, so those worlds roll exactly as they did
 * before the key existed. The wandering trader's stock and the creative tab follow the same rule.
 */
public final class TributeLootGate {

    static final ResourceLocation KEY = ResourceLocation.parse(VaultLoot.TRIBUTE_KEY);

    private TributeLootGate() {}

    /** {@code pool} as this world rolls it: without the Tribute Key while perks are off. */
    @Nullable
    public static ContainerContentsPool forThisWorld(@Nullable ContainerContentsPool pool) {
        return forWorld(pool, PerksGate.isOn());
    }

    /** {@code pool} as a world with perks {@code perksOn} rolls it. Pure for the tests. */
    @Nullable
    static ContainerContentsPool forWorld(@Nullable ContainerContentsPool pool, boolean perksOn) {
        return pool == null || perksOn ? pool : pool.without(KEY);
    }
}
