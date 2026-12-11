package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the broker's window shows, as the {@link ConsignmentSession} last read it from the market.
 * Built from the JSON the state packet carries (the market's own row shapes, so nothing is renamed on
 * the way), read defensively: a missing or odd field reads as empty, never throws.
 *
 * @param status     {@code ok}, or the market's error code when it can't be reached ({@code unavailable} …)
 * @param buy        the broker's picks (up to 10), a sold one kept in place, greyed, until deselected
 * @param selected   the Buy listing in detail, or null
 * @param mine       the viewer's own open listings, each with its pending offers
 * @param myOffers   the viewer's own pending offers on other people's listings
 * @param box        what waits to be collected
 * @param shown      offer ids this visit showed (decide now); any other offer waits for the next visit
 * @param message    lang key of the last action's outcome, or empty
 * @param messageSeq rises with each new message, so the same message twice shows twice
 * @param flash      per payment slot, the last ghost fill's flash (0 none, 1 short, 2 missing)
 * @param flashSeq   rises with each ghost fill, so the client flashes once per fill
 * @param book       the item book (item ids) once the player asked for it, else null
 * @param offerDetail the offer on one of your listings open in detail, with its stacks in full, or null
 */
public record ConsignmentView(String status, List<Listing> buy, @Nullable Selected selected, List<Listing> mine,
                              List<Offer> myOffers, List<BoxEntry> box, int open, int maxOpen,
                              @Nullable Quote quote, Set<String> shown, String message, boolean messageOk,
                              int messageSeq, int[] flash, int flashSeq, @Nullable List<String> book,
                              @Nullable OfferDetail offerDetail) {

    /** A market display row: {@code {id, count, hash, name, summary, value}}. */
    /**
     * {@code key}: the translation key of the item's own name ("" when it has none, or a custom name),
     * so the screen can show it in the viewer's language; {@code name} is the text to fall back on.
     */
    public record Item(String id, int count, String hash, String name, String summary, int value, String key) {}

    /** An offer; {@code listing} is set on the viewer's own offers (the listing it is on), else null. */
    public record Offer(String id, String listingId, String buyer, List<Item> items, @Nullable Listing listing) {}

    /** {@code price}: the emerald price, paid in the payment slots ({@link EmeraldPrice}), 0 for none. */
    public record Listing(String id, String seller, @Nullable Item item, List<Item> ask, int price, @Nullable String book,
                          List<Offer> offers, boolean sold) {
        /** Offers only: no item ask and no emerald price. */
        public boolean isBarter() {
            return ask.isEmpty() && price <= 0;
        }

        /** What the payment slots show: the asked items, then the price as its stacks of emeralds and blocks. */
        public List<Item> cost() {
            if (price <= 0) return ask;
            List<Item> out = new java.util.ArrayList<>(ask);
            for (com.google.gson.JsonObject r : EmeraldPrice.rows(price)) {
                out.add(new Item(str(r, "id"), (int) num(r, "count"), str(r, "hash"), str(r, "name"), "", 0, str(r, "key")));
            }
            return out;
        }

        /** Whether payment slot {@code i} shows part of the emerald price rather than an asked item. */
        public boolean isPriceSlot(int i) {
            return price > 0 && i >= ask.size() && i < cost().size();
        }
    }

    /** The selected Buy listing: {@code blob} is the full stack (for the tooltip), null once closed. */
    public record Selected(String id, String state, @Nullable String blob, int offerCount, List<Offer> myOffers,
                           boolean sold) {}

    /**
     * An offer on one of your listings, opened in detail: {@code blobs} are its stacks in full, in the
     * offer's order (null where the market sent none: an older relay, or too large to send).
     */
    public record OfferDetail(String id, List<String> blobs) {
        /** Stack {@code i}'s full item, or null. */
        @Nullable
        public String blob(int i) {
            return i >= 0 && i < blobs.size() ? blobs.get(i) : null;
        }
    }

    public record BoxEntry(String id, String reason, @Nullable Item item) {}

    public record Quote(int open, int max, int percent, int fee, long value) {}

    public static final ConsignmentView EMPTY = new ConsignmentView("loading", List.of(), null, List.of(),
        List.of(), List.of(), 0, 0, null, Set.of(), "", true, 0, new int[0], 0, null, null);

    public boolean ok() {
        return "ok".equals(status);
    }

    @Nullable
    public Listing buyListing(String id) {
        for (Listing l : buy) if (l.id.equals(id)) return l;
        return null;
    }

    /** A listing on show: one of the trader's picks, else the listing one of your offers is on. */
    @Nullable
    public Listing anyListing(String id) {
        Listing l = buyListing(id);
        if (l != null) return l;
        for (Offer o : myOffers) if (o.listing != null && o.listing.id.equals(id)) return o.listing;
        return null;
    }

    @Nullable
    public Listing mineListing(String id) {
        for (Listing l : mine) if (l.id.equals(id)) return l;
        return null;
    }

    public static ConsignmentView parse(String json) {
        try {
            return of(JsonParser.parseString(json).getAsJsonObject());
        } catch (RuntimeException e) {
            return EMPTY;
        }
    }

    public static ConsignmentView of(JsonObject o) {
        Set<String> shown = new HashSet<>();
        for (JsonElement e : arr(o, "shown")) shown.add(e.getAsString());
        JsonObject q = obj(o, "quote");
        Quote quote = q == null ? null
            : new Quote(num(q, "open"), num(q, "max"), num(q, "percent"), num(q, "fee"), (long) num(q, "value"));
        JsonObject s = obj(o, "sel");
        Selected sel = s == null ? null : new Selected(str(s, "id"), str(s, "state"), nullableStr(s, "blob"),
            num(s, "offerCount"), offers(arr(s, "myOffers")), bool(s, "sold"));
        List<BoxEntry> box = new ArrayList<>();
        for (JsonElement e : arr(o, "box")) {
            JsonObject b = e.getAsJsonObject();
            // A payment stack whose writing the market hasn't cleared yet can't be collected. It stays
            // out of sight until it can: players are never told anything is being checked.
            if ("pending".equals(str(b, "screen"))) continue;
            box.add(new BoxEntry(str(b, "id"), str(b, "reason"), item(obj(b, "item"))));
        }
        return new ConsignmentView(str(o, "status"), listings(arr(o, "buy")), sel, listings(arr(o, "mine")),
            offers(arr(o, "offers")), List.copyOf(box), num(o, "open"), num(o, "maxOpen"), quote, Set.copyOf(shown),
            str(o, "message"), !o.has("messageOk") || bool(o, "messageOk"), num(o, "messageSeq"),
            flashes(arr(o, "flash")), num(o, "flashSeq"), o.has("book") ? strings(arr(o, "book")) : null,
            offerDetail(obj(o, "offerSel")));
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : a) if (e.isJsonPrimitive()) out.add(e.getAsString());
        return List.copyOf(out);
    }

    private static int[] flashes(JsonArray a) {
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) {
            try {
                out[i] = a.get(i).getAsInt();
            } catch (RuntimeException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static List<Listing> listings(JsonArray a) {
        List<Listing> out = new ArrayList<>();
        for (JsonElement e : a) {
            if (!e.isJsonObject()) continue;
            JsonObject l = e.getAsJsonObject();
            List<Item> ask = new ArrayList<>();
            for (JsonElement x : arr(l, "ask")) if (x.isJsonObject()) ask.add(item(x.getAsJsonObject()));
            out.add(new Listing(str(l, "id"), SellerText.plain(str(l, "seller")), item(obj(l, "item")), List.copyOf(ask),
                EmeraldPrice.clamp(num(l, "price")), SellerText.plain(nullableStr(l, "book")), offers(arr(l, "offers")), bool(l, "sold")));
        }
        return List.copyOf(out);
    }

    /** The {@code offerSel} block: {@code {id, items: [{..., blob}]}}; a blob the market left out reads as null. */
    @Nullable
    static OfferDetail offerDetail(@Nullable JsonObject o) {
        if (o == null || str(o, "id").isEmpty()) return null;
        List<String> blobs = new ArrayList<>();
        for (JsonElement e : arr(o, "items")) {
            blobs.add(e.isJsonObject() ? nullableStr(e.getAsJsonObject(), "blob") : null);
        }
        return new OfferDetail(str(o, "id"), java.util.Collections.unmodifiableList(blobs));
    }

    private static List<Offer> offers(JsonArray a) {
        List<Offer> out = new ArrayList<>();
        for (JsonElement e : a) {
            if (!e.isJsonObject()) continue;
            JsonObject x = e.getAsJsonObject();
            List<Item> items = new ArrayList<>();
            for (JsonElement i : arr(x, "items")) if (i.isJsonObject()) items.add(item(i.getAsJsonObject()));
            JsonObject on = obj(x, "listing");
            Listing listing = on == null ? null : listings(wrap(on)).stream().findFirst().orElse(null);
            out.add(new Offer(str(x, "id"), str(x, "listingId"), SellerText.plain(str(x, "buyer")), List.copyOf(items), listing));
        }
        return List.copyOf(out);
    }

    @Nullable
    private static Item item(@Nullable JsonObject d) {
        if (d == null) return null;
        return new Item(str(d, "id"), Math.max(1, num(d, "count")), str(d, "hash"), SellerText.plain(str(d, "name")),
            str(d, "summary"), num(d, "value"), str(d, "key"));
    }

    private static JsonArray wrap(JsonObject o) {
        JsonArray a = new JsonArray();
        a.add(o);
        return a;
    }

    static JsonArray arr(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    @Nullable
    static JsonObject obj(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    static String str(JsonObject o, String k) {
        String s = nullableStr(o, k);
        return s == null ? "" : s;
    }

    @Nullable
    static String nullableStr(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    static int num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        try {
            return e != null && e.isJsonPrimitive() ? (int) Math.min(Integer.MAX_VALUE, e.getAsLong()) : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }
}
