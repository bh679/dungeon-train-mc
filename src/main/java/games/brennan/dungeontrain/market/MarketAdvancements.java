package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The Riding Trader's advancements, all {@code dungeontrain:gameplay_action} ids. Listing and offering
 * are granted when the market confirms the player's own action ({@code MarketService#sell},
 * {@code #offer}). The two that close a deal are granted when its lots are collected
 * ({@code MarketDelivery#give}): the relay's signed claim marks a lot that changed hands through an
 * accepted offer {@code won} (the item, for the buyer) or {@code paid} (the payment, for the seller); an
 * exact-price buy moves lots without the mark. Grants are scheduled onto the server thread.
 */
public final class MarketAdvancements {

    /** Business Time: a listing went up. */
    public static final String LISTED = "market_listed";
    /** Name Your Price: an offer was left on someone's listing. */
    public static final String MADE_OFFER = "market_made_offer";
    /** Done Deal: the player collected the payment from an offer they accepted. */
    public static final String ACCEPTED_OFFER = "market_accepted_offer";
    /** A Successful Business Relationship: the player collected what their accepted offer won. */
    public static final String OFFER_ACCEPTED = "market_offer_accepted";

    /** A claimed lot's {@code offer} mark: the item an accepted offer won. */
    static final String WON = "won";
    /** A claimed lot's {@code offer} mark: the payment from an offer the player accepted. */
    static final String PAID = "paid";

    private MarketAdvancements() {}

    /** Grant {@code actionId} to the player on the server thread, if they are still online. */
    public static void grant(@Nullable MinecraftServer server, UUID player, String actionId) {
        if (server == null) return;
        server.execute(() -> {
            ServerPlayer p = server.getPlayerList().getPlayer(player);
            if (p != null) ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(p, actionId);
        });
    }

    /** The advancement collecting a lot with this {@code offer} mark earns; null for an unmarked lot. Pure. */
    @Nullable
    static String forCollected(@Nullable String offer) {
        if (WON.equals(offer)) return OFFER_ACCEPTED;
        if (PAID.equals(offer)) return ACCEPTED_OFFER;
        return null;
    }
}
