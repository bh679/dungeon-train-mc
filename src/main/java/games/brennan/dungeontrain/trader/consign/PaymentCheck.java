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
 * <p>An emerald price ({@link EmeraldPrice}) is paid by value: plain emeralds and emerald blocks in
 * the slots, in any mix, as the market counts them ({@link #classify(List, List, int)}).</p>
 */
public final class PaymentCheck {

    public enum Result { EMPTY, EXACT, OVER, SHORT }

    /** One stack: item id, components hash (the market's match key) and count. */
    public record Stack(String id, String hash, int count) {
        boolean sameKind(Stack o) {
            return id.equals(o.id) && hash.equals(o.hash);
        }

        long money() {
            return EmeraldPrice.moneyValue(id, hash, count);
        }
    }

    private PaymentCheck() {}

    /**
     * With an emerald {@code price} (0 for none): the item rows are met stack for stack from the slots'
     * other stacks, and the plain emeralds and blocks must add up to the price. Exactly that is a trade;
     * more money or extra stacks an overpay.
     */
    public static Result classify(List<Stack> ask, List<Stack> slots, int price) {
        if (price <= 0) return classify(ask, slots);
        List<Stack> paid = slots.stream().filter(s -> s != null && s.count() > 0).toList();
        if (paid.isEmpty()) return Result.EMPTY;
        List<Stack> left = new ArrayList<>();
        long money = 0;
        for (Stack s : paid) {
            long v = s.money();
            if (v > 0) money += v;
            else left.add(s);
        }
        for (Stack want : ask) {
            Stack match = null;
            for (Stack s : left) if (s.sameKind(want) && s.count() == want.count()) { match = s; break; }
            if (match == null) return Result.SHORT;
            left.remove(match);
        }
        if (money < price) return Result.SHORT;
        return left.isEmpty() && money == price ? Result.EXACT : Result.OVER;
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
