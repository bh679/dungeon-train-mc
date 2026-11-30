package games.brennan.dungeontrain.trader.consign;

import java.util.ArrayList;
import java.util.List;

/**
 * What the payment slots hold against a listing's exact ask, which decides the button: nothing yet,
 * exactly the ask (Trade), the whole ask plus extra stacks (Overpay: the seller keeps the extra), or
 * anything else (Offer). Each asked stack must be met by its own slot of the same item, components and
 * count, as the market matches a payment; a bigger stack in an asked slot is an offer, not an overpay.
 * A barter listing (no ask) is always an offer.
 */
public final class PaymentCheck {

    public enum Result { EMPTY, EXACT, OVER, SHORT }

    /** One stack: item id, components hash (the market's match key) and count. */
    public record Stack(String id, String hash, int count) {
        boolean sameKind(Stack o) {
            return id.equals(o.id) && hash.equals(o.hash);
        }
    }

    private PaymentCheck() {}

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
