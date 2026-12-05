package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * The name a market row shows, in the viewer's language where the row allows it. Rows come from
 * strangers through the relay, so a row's key is only trusted when it names this very item.
 *
 * <ol>
 *   <li>A plain item (its {@code hash} is the hash of a fresh stack of that id): the game's own name
 *   for it. Also covers rows listed before rows carried a key.</li>
 *   <li>A row {@code key} the viewer's language knows, that is the item's own name key or one under it
 *   ({@code item.minecraft.potion} → {@code item.minecraft.potion.effect.healing}).</li>
 *   <li>Otherwise the row's {@code name} as written (custom and AIN names, old rows).</li>
 * </ol>
 */
public final class ItemNames {

    private ItemNames() {}

    /**
     * @param standIn   the bare stack of the row's id ({@code ConsignUi.stackOf})
     * @param registries for the plain-item hash; null skips that step
     * @param known     whether the viewer's language has a key
     */
    public static Component resolve(ConsignmentView.Item item, ItemStack standIn,
                                    @Nullable HolderLookup.Provider registries, Predicate<String> known) {
        if (standIn.isEmpty()) return Component.literal(item.name());
        if (registries != null && !item.hash().isEmpty()
            && item.hash().equals(MarketWire.componentHash(standIn, registries))) {
            return standIn.getHoverName();
        }
        String key = item.key();
        if (trustedKey(key, standIn.getItem().getDescriptionId(), known)) return Component.translatable(key);
        return Component.literal(item.name());
    }

    static boolean trustedKey(@Nullable String key, String ownKey, Predicate<String> known) {
        if (key == null || key.isEmpty() || !MarketWire.KEY_PATTERN.matcher(key).matches()) return false;
        if (!key.equals(ownKey) && !key.startsWith(ownKey + ".")) return false;
        return known.test(key);
    }
}
