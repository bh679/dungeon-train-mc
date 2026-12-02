package games.brennan.dungeontrain.market;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The Riding Trader's advancements, all {@code dungeontrain:gameplay_action} ids. Listing, offering and
 * accepting are granted when the market confirms the player's own action ({@code MarketService#sell},
 * {@code #offer}, {@code #accept}); "your offer was accepted"
 * happens while the buyer is away, so it is read off the Collect box: the relay marks a lot that
 * arrived from an accepted offer with {@code viaOffer: true} (an exact-price purchase left in the box
 * carries the same {@code bought} reason without it). Market answers complete off the server thread,
 * so every grant is scheduled onto it. "Your offer was accepted" is AFK-exempt
 * ({@code AfkAdvancementGate#EXEMPT}): it arrives on the other player's schedule, often while this one is idle.
 */
public final class MarketAdvancements {

    /** Business Time: a listing went up. */
    public static final String LISTED = "market_listed";
    /** Name Your Price: an offer was left on someone's listing. */
    public static final String MADE_OFFER = "market_made_offer";
    /** Done Deal: the player accepted an offer on one of their listings. */
    public static final String ACCEPTED_OFFER = "market_accepted_offer";
    /** A Successful Business Relationship: someone accepted the player's offer. */
    public static final String OFFER_ACCEPTED = "market_offer_accepted";

    private MarketAdvancements() {}

    /** Grant {@code actionId} to the player on the server thread, if they are still online. */
    public static void grant(@Nullable MinecraftServer server, UUID player, String actionId) {
        if (server == null) return;
        server.execute(() -> {
            ServerPlayer p = server.getPlayerList().getPlayer(player);
            if (p != null) ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(p, actionId);
        });
    }

    /** After a {@code /market/box} read: grant {@link #OFFER_ACCEPTED} when a lot came from an accepted offer. */
    static void onBox(@Nullable MinecraftServer server, UUID player, @Nullable JsonObject box) {
        if (hasAcceptedOffer(box)) grant(server, player, OFFER_ACCEPTED);
    }

    /** Does this box answer hold a lot that arrived from one of the player's offers being accepted? Pure. */
    static boolean hasAcceptedOffer(@Nullable JsonObject box) {
        if (box == null || !box.has("box") || !box.get("box").isJsonArray()) return false;
        for (JsonElement e : box.getAsJsonArray("box")) {
            if (!e.isJsonObject()) continue;
            JsonObject lot = e.getAsJsonObject();
            JsonElement via = lot.get("viaOffer");
            if (via != null && via.isJsonPrimitive() && via.getAsJsonPrimitive().isBoolean() && via.getAsBoolean()) {
                return true;
            }
        }
        return false;
    }
}
