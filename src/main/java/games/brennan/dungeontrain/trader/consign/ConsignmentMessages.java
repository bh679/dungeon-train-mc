package games.brennan.dungeontrain.trader.consign;

import java.util.Set;

/**
 * Market outcome codes as player text: each known code has its own lang key
 * ({@code gui.dungeontrain.broker.error.<code>}), anything else the generic one. Successes have one key
 * per action ({@code gui.dungeontrain.broker.done.<action>}).
 */
public final class ConsignmentMessages {

    public static final String PREFIX_ERROR = "gui.dungeontrain.broker.error.";
    public static final String PREFIX_DONE = "gui.dungeontrain.broker.done.";
    public static final String GENERIC = PREFIX_ERROR + "generic";

    /** Codes with their own text. Keep in step with the lang files (ConsignmentMessagesTest checks). */
    public static final Set<String> KNOWN = Set.of(
        "unavailable", "unreachable", "not_signed_in", "need_emeralds", "too_many_listings", "fee_changed",
        "listing_closed", "no_listing", "wrong_payment", "missing_items", "own_listing", "too_many_offers",
        "listing_full", "inventory_full", "world_closed", "pending", "no_terms", "no_items", "bad_items",
        "bad_ask", "no_visit", "offer_closed", "text_refused", "text_too_long");

    private ConsignmentMessages() {}

    public static String errorKey(String code) {
        return code != null && KNOWN.contains(code) ? PREFIX_ERROR + code : GENERIC;
    }

    public static String doneKey(ConsignmentAction action) {
        return PREFIX_DONE + action.name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The done line for an answer: a listing or offer whose writing the market holds for review
     * ({@code screen: "pending"}) says that nobody else sees it yet, instead of the plain "done".
     */
    public static String doneKey(ConsignmentAction action, @org.jetbrains.annotations.Nullable com.google.gson.JsonObject answer) {
        boolean held = answer != null && answer.has("screen") && answer.get("screen").isJsonPrimitive()
            && "pending".equals(answer.get("screen").getAsString());
        if (held && (action == ConsignmentAction.LIST || action == ConsignmentAction.OFFER)) return doneKey(action) + "_pending";
        return doneKey(action);
    }

    /** Actions that say something when they work (selecting a row and filling ghosts are silent). */
    public static boolean saysDone(ConsignmentAction action) {
        return switch (action) {
            case SELECT, FILL, FILL_ALL, PICK, BOOK -> false;
            default -> true;
        };
    }
}
