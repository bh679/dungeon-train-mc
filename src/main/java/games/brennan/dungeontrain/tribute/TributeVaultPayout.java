package games.brennan.dungeontrain.tribute;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * What a tribute vault pays out of the opener's Tribute Chest: random stacks, whole or split, until the
 * next one would take the total trade value over the cap. Pure: stacks are described by their slot,
 * count and the value of one item, so the rule is unit-tested without a Minecraft bootstrap.
 *
 * <p>The cap is {@value #BASE_EMERALDS} emeralds plus {@value #EMERALDS_PER_STEP} per
 * {@value #CARRIAGES_PER_STEP} carriages from spawn (twice the first version, Brennan, 2026-12-15),
 * doubled with a Trial Key (the Tribute Key it replaced was removed 2026-12-14).</p>
 */
public final class TributeVaultPayout {

    /** The cap at spawn, in emeralds. */
    static final int BASE_EMERALDS = 50;
    /** The cap grows once for every this many carriages from spawn. */
    static final int CARRIAGES_PER_STEP = 5;
    /** How many emeralds each of those steps adds. */
    static final int EMERALDS_PER_STEP = 2;
    /** A Trial Key multiplies the cap by this. */
    static final int KEY_MULTIPLIER = 2;
    /** Trade values are counted in sixteenths of an emerald. */
    static final int SIXTEENTHS_PER_EMERALD = 16;

    /** One chest slot: its count, and what one of its items is worth in sixteenths (at least 1). */
    public record Slot(int slot, int count, long unitValue) {
        public Slot {
            count = Math.max(0, count);
            unitValue = Math.max(1, unitValue);
        }
    }

    /** How many items to take out of {@code slot}. */
    public record Take(int slot, int count) {}

    private TributeVaultPayout() {}

    /** The cap in sixteenths of an emerald for a vault {@code depth} carriages from spawn. */
    public static long capSixteenths(int depth, boolean keyed) {
        long emeralds = BASE_EMERALDS + (long) (Math.max(0, depth) / CARRIAGES_PER_STEP) * EMERALDS_PER_STEP;
        return emeralds * SIXTEENTHS_PER_EMERALD * (keyed ? KEY_MULTIPLIER : 1);
    }

    /**
     * The first carriage from spawn whose vault pays one item worth {@code unitValue} sixteenths without a
     * key: the smallest step depth whose plain cap covers it. 0 when every vault does.
     */
    public static int keylessCarriage(long unitValue) {
        long base = capSixteenths(0, false);
        if (unitValue <= base) return 0;
        long perStep = (long) EMERALDS_PER_STEP * SIXTEENTHS_PER_EMERALD;
        long steps = (unitValue - base + perStep - 1) / perStep;
        return (int) Math.min(Integer.MAX_VALUE, steps * CARRIAGES_PER_STEP);
    }

    /** Whether any single item in {@code slots} fits under {@code cap}: the vault has something to pay. */
    public static boolean anyFits(List<Slot> slots, long cap) {
        for (Slot s : slots) {
            if (s.count() > 0 && s.unitValue() <= cap) return true;
        }
        return false;
    }

    /** What a Trial Key would do at a tribute vault: only {@link #UNLOCKS} lets it be used. */
    public enum KeyVerdict {
        /** An item is worth more than the plain cap but no more than the keyed one. */
        UNLOCKS,
        /** The chest holds nothing. */
        EMPTY,
        /** Nothing in reach needs the key, and something is out of reach even with it: a deeper vault pays more. */
        TOO_VALUABLE,
        /** Everything in the chest is within the plain cap. */
        NOT_NEEDED
    }

    /**
     * Whether a Trial Key would reach something the vault can't pay without it: one item worth more than
     * {@code capWithout} but no more than {@code capWith}. A key is refused otherwise (Brennan, 2026-12-10),
     * and the verdict says why.
     */
    public static KeyVerdict keyVerdict(List<Slot> slots, long capWithout, long capWith) {
        boolean any = false;
        boolean tooValuable = false;
        for (Slot s : slots) {
            if (s.count() <= 0) continue;
            any = true;
            if (s.unitValue() > capWith) tooValuable = true;
            else if (s.unitValue() > capWithout) return KeyVerdict.UNLOCKS;
        }
        if (!any) return KeyVerdict.EMPTY;
        return tooValuable ? KeyVerdict.TOO_VALUABLE : KeyVerdict.NOT_NEEDED;
    }

    /**
     * The payout under {@code cap}: the slots in an order shuffled by {@code seed}, each taking as many of
     * its items as still fit. Empty when nothing fits.
     */
    public static List<Take> draw(List<Slot> slots, long cap, long seed) {
        List<Slot> order = new ArrayList<>(slots);
        java.util.Collections.shuffle(order, new Random(seed));
        long remaining = Math.max(0, cap);
        List<Take> out = new ArrayList<>();
        for (Slot s : order) {
            if (s.count() <= 0 || s.unitValue() > remaining) continue;
            int take = (int) Math.min(s.count(), remaining / s.unitValue());
            out.add(new Take(s.slot(), take));
            remaining -= take * s.unitValue();
        }
        return List.copyOf(out);
    }
}
