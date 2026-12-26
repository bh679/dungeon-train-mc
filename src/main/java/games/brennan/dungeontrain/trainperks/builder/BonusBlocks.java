package games.brennan.dungeontrain.trainperks.builder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The arithmetic of <b>Bonus Blocks</b> ({@value #ID}), confirmed 2026-10-29
 * ({@code docs/design/perks-unbuilt-designs.md} § Builder): building blocks a
 * drifting carriage does not have ({@link BonusBlocksPool}), put in one shared chest by its entrance.
 *
 * <p>Kinds = 3 + r, no cap. Stack size is a random size in (2, 8) × 2^floor(r/5), both ends
 * capped at a full stack.
 * The design's table doubles at 5, 10 and 15 points (2 to 8, 4 to 16, 8 to 32, 16 to 64), so the
 * step is floor(r/5); its written formula floor((r−1)/5) disagrees with its own table and the table wins.</p>
 */
public final class BonusBlocks {

    public static final String ID = "bonus-blocks";

    /** Kinds before the first point is counted. */
    public static final int BASE_KINDS = 3;
    /** Stack size range at rank 1. */
    public static final int BASE_MIN = 2;
    public static final int BASE_MAX = 8;
    /** Points per doubling of the stack size range. */
    public static final int DOUBLING_STEP = 5;
    /** Neither end of the range goes past a full stack. */
    public static final int STACK_CAP = 64;
    /** A block worth more than this (sixteenths of an emerald, one emerald) is never handed out. */
    public static final int MAX_VALUE_SIXTEENTHS = 16;

    private BonusBlocks() {}

    /** How many block kinds a share holds; 0 when the perk is not active. */
    public static int kinds(int rank) {
        return rank <= 0 ? 0 : BASE_KINDS + rank;
    }

    /** Smallest and largest stack a kind can come in, {@code [min, max]}; {@code [0, 0]} when inactive. */
    public static int[] stackRange(int rank) {
        if (rank <= 0) return new int[] {0, 0};
        int doublings = Math.min(30, rank / DOUBLING_STEP);
        long factor = 1L << doublings;
        return new int[] {
            (int) Math.min(STACK_CAP, BASE_MIN * factor),
            (int) Math.min(STACK_CAP, BASE_MAX * factor)
        };
    }

    /**
     * {@code n} random entries of {@code pool} that {@code isPresent} does not match, fewer when it runs
     * out. The same {@code seed} and pool always give the same order, so what is present only skips entries.
     */
    public static <K> List<K> pickAbsent(List<K> pool, Predicate<K> isPresent, int n, long seed) {
        List<K> order = new ArrayList<>(pool);
        Collections.shuffle(order, new Random(seed));
        return order.stream().filter(isPresent.negate()).limit(Math.max(0, n)).toList();
    }

    /** The seed of a player's pick for a carriage: rejoining the world cannot reroll an untouched chest. */
    public static long pickSeed(String carriageKey, UUID player) {
        return 31L * carriageKey.hashCode() + (player.getMostSignificantBits() ^ player.getLeastSignificantBits());
    }

    /**
     * What a carriage is remembered by: its name id, kept from first spawn through upload and return,
     * else its relay id. Empty when it has neither, and then it cannot hand anything out.
     */
    public static String carriageKey(String nameId, Integer relayId) {
        if (nameId != null && !nameId.isEmpty()) return nameId;
        return relayId == null ? "" : String.valueOf(relayId);
    }

    /**
     * Whether this life's list already holds the carriage, because it paid out or because the player
     * made it. Relay ids are checked too: lists saved before name ids were used hold those.
     */
    public static boolean isSpent(List<String> spent, String nameId, Integer relayId) {
        return (nameId != null && !nameId.isEmpty() && spent.contains(nameId))
            || (relayId != null && spent.contains(String.valueOf(relayId)));
    }

    /** {@code spent} with {@code key} on it; the same list when there is nothing to add. */
    public static List<String> withSpent(List<String> spent, String key) {
        if (key.isEmpty() || spent.contains(key)) return spent;
        List<String> out = new ArrayList<>(spent);
        out.add(key);
        return List.copyOf(out);
    }

    /**
     * Whether a player at {@code distance} blocks from a carriage box (Chebyshev, along the deck) is
     * far enough for their share to go in unseen: outside it and outside the carriage beside it.
     */
    public static boolean isAway(double distance, int carriageLength) {
        return distance >= carriageLength;
    }

    /** Distance from {@code v} to the span {@code [lo, hi)}; 0 inside it. */
    public static double outside(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v >= hi) return v - hi;
        return 0.0;
    }
}
