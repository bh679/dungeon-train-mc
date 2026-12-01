package games.brennan.dungeontrain.market;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A player's market items in flight, kept on the player (a data attachment) so it is saved in the
 * SAME file as their inventory. That is the whole point: taking an item out of the inventory and
 * recording it here, or giving a delivered item and recording its token, land in one write, so a
 * crash leaves both or neither.
 *
 * <ul>
 *   <li>{@link Escrow}: items taken from the player for a request the relay hasn't confirmed yet
 *       (a listing, a payment, an offer). Retried with the same idempotency key until the relay
 *       answers; handed back if it refuses.</li>
 *   <li>{@code delivered}: tokens of lots already given to this player but not yet acknowledged to the
 *       relay. A redelivery of one of these is a no-op.</li>
 * </ul>
 *
 * <p>Immutable: every change returns a new value. {@code copyOnDeath}, so nothing in flight is lost
 * when the player dies.</p>
 */
public record MarketPlayerData(List<Escrow> escrows, List<Delivered> delivered) {

    /** Bound on remembered tokens; acks normally clear them within seconds. */
    public static final int MAX_DELIVERED = 256;

    public static final MarketPlayerData EMPTY = new MarketPlayerData(List.of(), List.of());

    /**
     * One unconfirmed request. {@code kind} is {@code list|buy|offer}; {@code fee} is the emeralds
     * taken for a listing (returned with the item if the relay refuses); {@code request} is the rest of
     * the request body as JSON (listing id, ask, book, fee basis). {@code account} is the relay account
     * it was first sent as: the relay keys idempotency by account, so a retry as any other account
     * (a proven host relaunched offline) would be a new request, and could list the item twice.
     */
    public record Escrow(String idem, String account, String kind, List<ItemStack> items, int fee, String request, long ts) {
        public static final Codec<Escrow> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("idem").forGetter(Escrow::idem),
            Codec.STRING.fieldOf("account").forGetter(Escrow::account),
            Codec.STRING.fieldOf("kind").forGetter(Escrow::kind),
            ItemStack.CODEC.listOf().fieldOf("items").forGetter(Escrow::items),
            Codec.INT.optionalFieldOf("fee", 0).forGetter(Escrow::fee),
            Codec.STRING.optionalFieldOf("request", "{}").forGetter(Escrow::request),
            Codec.LONG.optionalFieldOf("ts", 0L).forGetter(Escrow::ts)
        ).apply(i, Escrow::new));

        public Escrow {
            items = List.copyOf(items.stream().map(ItemStack::copy).toList());
        }

        /** This escrow bound to the account it is sent as (empty {@code account} = not sent yet). */
        public Escrow withAccount(String key) {
            return new Escrow(idem, key, kind, items, fee, request, ts);
        }
    }

    /** A lot given to this player under {@code account}, not yet acknowledged (acks go as that account). */
    public record Delivered(String account, String token) {
        public static final Codec<Delivered> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("account").forGetter(Delivered::account),
            Codec.STRING.fieldOf("token").forGetter(Delivered::token)
        ).apply(i, Delivered::new));
    }

    public static final Codec<MarketPlayerData> CODEC = RecordCodecBuilder.create(i -> i.group(
        Escrow.CODEC.listOf().optionalFieldOf("escrows", List.of()).forGetter(MarketPlayerData::escrows),
        Delivered.CODEC.listOf().optionalFieldOf("delivered", List.of()).forGetter(MarketPlayerData::delivered)
    ).apply(i, MarketPlayerData::new));

    public MarketPlayerData {
        escrows = List.copyOf(escrows);
        delivered = List.copyOf(delivered);
    }

    public boolean isEmpty() {
        return escrows.isEmpty() && delivered.isEmpty();
    }

    public MarketPlayerData withEscrow(Escrow e) {
        List<Escrow> next = new ArrayList<>(escrows);
        next.removeIf(x -> x.idem().equals(e.idem()));
        next.add(e);
        return new MarketPlayerData(next, delivered);
    }

    public MarketPlayerData withoutEscrow(String idem) {
        List<Escrow> next = new ArrayList<>(escrows);
        next.removeIf(x -> x.idem().equals(idem));
        return new MarketPlayerData(next, delivered);
    }

    public boolean hasDelivered(String token) {
        return delivered.stream().anyMatch(d -> d.token().equals(token));
    }

    public MarketPlayerData withDelivered(String account, String token) {
        if (hasDelivered(token)) return this;
        List<Delivered> next = new ArrayList<>(delivered);
        next.add(new Delivered(account, token));
        while (next.size() > MAX_DELIVERED) next.remove(0);
        return new MarketPlayerData(escrows, next);
    }

    public MarketPlayerData withoutDelivered(List<String> tokens) {
        List<Delivered> next = new ArrayList<>(delivered);
        next.removeIf(d -> tokens.contains(d.token()));
        return new MarketPlayerData(escrows, next);
    }

    /** Unacknowledged tokens delivered under {@code account}. */
    public List<String> deliveredFor(String account) {
        return delivered.stream().filter(d -> d.account().equals(account)).map(Delivered::token).toList();
    }
}
