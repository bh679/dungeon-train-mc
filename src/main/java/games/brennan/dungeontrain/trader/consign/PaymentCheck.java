package games.brennan.dungeontrain.trader.consign;

import java.util.ArrayList;
import java.util.List;

/**
 * What the payment slots hold against a listing's exact ask, which decides the button: nothing yet,
 * exactly the ask (Trade), the whole ask plus extra stacks (Overpay: the seller keeps the extra), or
 * anything else (Offer). Each asked stack must be met by its own slot of the same item, components and
 * count, as the market matches a payment; a bigger stack in an asked slot is an offer, not an overpay.
 * A barter listing (no ask) is always an offer.
 *
 * <p>An emerald price ({@link EmeraldPrice}) isn't in the slots: Trade takes it from the inventory, so
 * {@link #classify(List, List, int, long)} only asks whether the inventory holds that much.</p>
 */
public final class PaymentCheck {

    /** {@code NEED_EMERALDS}: the slots would do, but the inventory can't cover the emerald price. */
    public enum Result { EMPTY, EXACT, OVER, SHORT, NEED_EMERALDS }

    /** One stack: item id, components hash (the market's match key) and count. */
    public record Stack(String id, String hash, int count) {
        boolean sameKind(Stack o) {
            return id.equals(o.id) && hash.equals(o.hash);
        }
    }

    private PaymentCheck() {}

    /**
     * With an emerald {@code price} the buyer has {@code have} of (emeralds + blocks x 9 in the inventory).
     * Price only: empty slots trade (or need emeralds); anything in the slots is an offer. Price and item
     * ask: the slots are judged as above, and a trade or overpay also needs the inventory to cover the price.
     */
    public static Result classify(List<Stack> ask, List<Stack> slots, int price, long have) {
        if (price <= 0) return classify(ask, slots);
        boolean slotsEmpty = slots.stream().noneMatch(s -> s != null && s.count() > 0);
        if (ask.isEmpty()) {
            if (!slotsEmpty) return Result.SHORT;
            return have >= price ? Result.EXACT : Result.NEED_EMERALDS;
        }
        Result items = classify(ask, slots);
        if (items == Result.EMPTY || items == Result.SHORT) return items;
        return have >= price ? items : Result.NEED_EMERALDS;
    }

    public static Result classify(List<Stack> ask, List<Stack> slots) {
        List<Stack> paid = slots.stream().filter(s -> s != null && s.count() > 0).toList();
        if (paid.isEmpty()) return Result.EMPTY;
        if (ask.isEmpty()) return Result.SHORT;
        List<Stack> left = new ArrayList<>(paid);
        for (Stack want : ask) {
            Stack match = null;
            for (Stack s : left) if (s.sameKind(want) && s.count() == want.count()) { match = s; break; }
            if (match == null) return Result.SHORT;
            left.remove(match);
        }
        return left.isEmpty() ? Result.EXACT : Result.OVER;
    }
}
