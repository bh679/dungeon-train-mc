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
public record MarketPlayerData(List<Escrow> escrows, List<String> delivered) {

    /** Bound on remembered tokens; acks normally clear them within seconds. */
    public static final int MAX_DELIVERED = 256;

    public static final MarketPlayerData EMPTY = new MarketPlayerData(List.of(), List.of());

    /**
     * One unconfirmed request. {@code kind} is {@code list|buy|offer}; {@code fee} is the emeralds
     * taken for a listing (returned with the item if the relay refuses); {@code request} is the rest of
     * the request body as JSON (listing id, ask, book, fee basis).
     */
    public record Escrow(String idem, String kind, List<ItemStack> items, int fee, String request, long ts) {
        public static final Codec<Escrow> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("idem").forGetter(Escrow::idem),
            Codec.STRING.fieldOf("kind").forGetter(Escrow::kind),
            ItemStack.CODEC.listOf().fieldOf("items").forGetter(Escrow::items),
            Codec.INT.optionalFieldOf("fee", 0).forGetter(Escrow::fee),
            Codec.STRING.optionalFieldOf("request", "{}").forGetter(Escrow::request),
            Codec.LONG.optionalFieldOf("ts", 0L).forGetter(Escrow::ts)
        ).apply(i, Escrow::new));

        public Escrow {
            items = List.copyOf(items.stream().map(ItemStack::copy).toList());
        }
    }

    public static final Codec<MarketPlayerData> CODEC = RecordCodecBuilder.create(i -> i.group(
        Escrow.CODEC.listOf().optionalFieldOf("escrows", List.of()).forGetter(MarketPlayerData::escrows),
        Codec.STRING.listOf().optionalFieldOf("delivered", List.of()).forGetter(MarketPlayerData::delivered)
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
        return delivered.contains(token);
    }

    public MarketPlayerData withDelivered(String token) {
        if (delivered.contains(token)) return this;
        List<String> next = new ArrayList<>(delivered);
        next.add(token);
        while (next.size() > MAX_DELIVERED) next.remove(0);
        return new MarketPlayerData(escrows, next);
    }

    public MarketPlayerData withoutDelivered(List<String> tokens) {
        List<String> next = new ArrayList<>(delivered);
        next.removeAll(tokens);
        return new MarketPlayerData(escrows, next);
    }
}
