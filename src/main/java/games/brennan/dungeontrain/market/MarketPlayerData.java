package games.brennan.dungeontrain.market;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.Tag;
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
 *   <li>{@code delivered}: tokens of lots already given to this player but not yet confirmed by the
 *       relay. A redelivery of one of these is a no-op, and they are only forgotten when the relay
 *       says so ({@link MarketDelivery}), so they are never dropped to make room.</li>
 *   <li>{@code worldId} + {@code seq}: the stamp {@link MarketSave} writes with every market save, and
 *       which {@link MarketLedger} remembers per player. A player file older than the ledger (a
 *       restored backup) or from another world reads as closed ({@link MarketLedger#admits}).</li>
 * </ul>
 *
 * <p>Read leniently ({@link LenientList}): an item or record that can't be read is kept as raw NBT and
 * written back, never dropped with everything around it. Immutable: every change returns a new value.
 * {@code copyOnDeath}, so nothing in flight is lost when the player dies.</p>
 */
public record MarketPlayerData(List<Escrow> escrows, List<Tag> rawEscrows, List<Delivered> delivered,
                               List<Tag> rawDelivered, String worldId, long seq) {

    /** Bound on remembered tokens. A claim takes no more than fits ({@link #deliveryRoom}). */
    public static final int MAX_DELIVERED = 256;

    public static final MarketPlayerData EMPTY = new MarketPlayerData(List.of(), List.of(), List.of(), List.of(), "", 0L);

    /**
     * One unconfirmed request. {@code kind} is {@code list|buy|offer}; {@code fee} is the emeralds
     * taken for a listing (returned with the item if the relay refuses); {@code request} is the rest of
     * the request body as JSON (listing id, ask, book, fee basis). {@code account} is the relay account
     * it was first sent as: the relay keys idempotency by account, so a retry as any other account
     * (a proven host relaunched offline) would be a new request, and could list the item twice.
     * {@code unreadable}: stacks that can't be read in this game right now (their mod is missing); while
     * there are any, the escrow is neither sent nor refunded.
     */
    public record Escrow(String idem, String account, String kind, List<ItemStack> items, List<Tag> unreadable,
                         int fee, String request, long ts) {
        public static final Codec<Escrow> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("idem").forGetter(Escrow::idem),
            Codec.STRING.fieldOf("account").forGetter(Escrow::account),
            Codec.STRING.fieldOf("kind").forGetter(Escrow::kind),
            LenientList.codec(ItemStack.CODEC).fieldOf("items").forGetter(e -> new LenientList<>(e.items(), e.unreadable())),
            Codec.INT.optionalFieldOf("fee", 0).forGetter(Escrow::fee),
            Codec.STRING.optionalFieldOf("request", "{}").forGetter(Escrow::request),
            Codec.LONG.optionalFieldOf("ts", 0L).forGetter(Escrow::ts)
        ).apply(i, (idem, account, kind, items, fee, request, ts) ->
            new Escrow(idem, account, kind, items.good(), items.raw(), fee, request, ts)));

        public Escrow {
            items = List.copyOf(items.stream().map(ItemStack::copy).toList());
            unreadable = unreadable.stream().map(Tag::copy).toList();
        }

        public Escrow(String idem, String account, String kind, List<ItemStack> items, int fee, String request, long ts) {
            this(idem, account, kind, items, List.of(), fee, request, ts);
        }

        /** Every stack reads in this game, so it may be sent or handed back. */
        public boolean readable() {
            return unreadable.isEmpty();
        }
    }

    /** A lot given to this player under {@code account}, not yet confirmed (acks go as that account). */
    public record Delivered(String account, String token) {
        public static final Codec<Delivered> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("account").forGetter(Delivered::account),
            Codec.STRING.fieldOf("token").forGetter(Delivered::token)
        ).apply(i, Delivered::new));
    }

    public static final Codec<MarketPlayerData> CODEC = RecordCodecBuilder.create(i -> i.group(
        LenientList.codec(Escrow.CODEC).optionalFieldOf("escrows", LenientList.of(List.of()))
            .forGetter(d -> new LenientList<>(d.escrows(), d.rawEscrows())),
        LenientList.codec(Delivered.CODEC).optionalFieldOf("delivered", LenientList.of(List.of()))
            .forGetter(d -> new LenientList<>(d.delivered(), d.rawDelivered())),
        Codec.STRING.optionalFieldOf("worldId", "").forGetter(MarketPlayerData::worldId),
        Codec.LONG.optionalFieldOf("seq", 0L).forGetter(MarketPlayerData::seq)
    ).apply(i, (escrows, delivered, worldId, seq) ->
        new MarketPlayerData(escrows.good(), escrows.raw(), delivered.good(), delivered.raw(), worldId, seq)));

    public MarketPlayerData {
        escrows = List.copyOf(escrows);
        rawEscrows = rawEscrows.stream().map(Tag::copy).toList();
        delivered = List.copyOf(delivered);
        rawDelivered = rawDelivered.stream().map(Tag::copy).toList();
        worldId = worldId == null ? "" : worldId;
    }

    /** Nothing to save: no record of any kind and never stamped. A stamped player always saves its stamp. */
    public boolean isEmpty() {
        return escrows.isEmpty() && rawEscrows.isEmpty() && delivered.isEmpty() && rawDelivered.isEmpty()
            && worldId.isEmpty() && seq == 0L;
    }

    private MarketPlayerData withEscrows(List<Escrow> next) {
        return new MarketPlayerData(next, rawEscrows, delivered, rawDelivered, worldId, seq);
    }

    private MarketPlayerData withDeliveredList(List<Delivered> next) {
        return new MarketPlayerData(escrows, rawEscrows, next, rawDelivered, worldId, seq);
    }

    /** Stamped by {@link MarketSave} with the world and this player's save sequence. */
    public MarketPlayerData withStamp(String world, long nextSeq) {
        return new MarketPlayerData(escrows, rawEscrows, delivered, rawDelivered, world, nextSeq);
    }

    public MarketPlayerData withEscrow(Escrow e) {
        List<Escrow> next = new ArrayList<>(escrows);
        next.removeIf(x -> x.idem().equals(e.idem()));
        next.add(e);
        return withEscrows(next);
    }

    public MarketPlayerData withoutEscrow(String idem) {
        List<Escrow> next = new ArrayList<>(escrows);
        next.removeIf(x -> x.idem().equals(idem));
        return withEscrows(next);
    }

    public boolean hasDelivered(String token) {
        return delivered.stream().anyMatch(d -> d.token().equals(token));
    }

    /** Every escrow that names no account, now under {@code account}. */
    MarketPlayerData withOwnerNamed(String account) {
        return withEscrows(escrows.stream().map(e -> !e.account().isEmpty() ? e
            : new Escrow(e.idem(), account, e.kind(), e.items(), e.unreadable(), e.fee(), e.request(), e.ts())).toList());
    }

    /**
     * Remember a token. Never evicts: a token forgotten before the relay confirmed it could let the lot
     * be handed to this world again. Callers claim only what {@link #deliveryRoom} allows.
     */
    public MarketPlayerData withDelivered(String account, String token) {
        if (hasDelivered(token)) return this;
        List<Delivered> next = new ArrayList<>(delivered);
        next.add(new Delivered(account, token));
        return withDeliveredList(next);
    }

    /** How many more tokens may be remembered. */
    public int deliveryRoom() {
        return Math.max(0, MAX_DELIVERED - delivered.size());
    }

    public MarketPlayerData withoutDelivered(List<String> tokens) {
        List<Delivered> next = new ArrayList<>(delivered);
        next.removeIf(d -> tokens.contains(d.token()));
        return withDeliveredList(next);
    }

    /** Unconfirmed tokens delivered under {@code account}. */
    public List<String> deliveredFor(String account) {
        return delivered.stream().filter(d -> d.account().equals(account)).map(Delivered::token).toList();
    }
}
