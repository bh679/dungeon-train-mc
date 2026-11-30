package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;

/**
 * The outcome of a market call, handed back on the server thread. {@code error} is a short machine
 * code ({@code listing_closed}, {@code need_emeralds}, {@code unavailable}, {@code pending} …) the
 * screen turns into player text; {@code data} is the relay's answer when there is one.
 *
 * <p>{@code pending} means the relay couldn't be reached: the items are safe in escrow and the
 * request is retried in the background.</p>
 */
public record MarketResult(boolean ok, String error, JsonObject data) {

    public static MarketResult success(JsonObject data) {
        return new MarketResult(true, "", data == null ? new JsonObject() : data);
    }

    public static MarketResult failure(String error) {
        return new MarketResult(false, error, new JsonObject());
    }
}
