package games.brennan.dungeontrain.tribute;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * What a tribute vault pays out of the opener's Tribute Chest: one or two stacks, three
 * or four with a Trial Key, each a different item, with as many of each as fit under a cap on their total trade value. Pure: stacks are described by their slot,
 * count, the value of one item and which item it is, so the rule is unit-tested without a Minecraft bootstrap.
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

    /** The fewest stacks an opening draws without a key, each a different item (Brennan, 2026-12-26). */
    static final int MIN_STACKS = 1;
    /** ... and with a Trial Key. */
    static final int MIN_STACKS_KEYED = 3;
    /** Either way it is that many or one more, as likely. */
    static final int STACK_CHOICES = 2;

    /**
     * One chest slot: its count, what one of its items is worth in sixteenths (at least 1), and its kind:
     * slots whose stacks would merge share one, and only one of them is paid at a time.
     */
    public record Slot(int slot, int count, long unitValue, int kind) {
        public Slot {
            count = Math.max(0, count);
            unitValue = Math.max(1, unitValue);
        }

        /** A slot whose item is in no other slot. */
        public Slot(int slot, int count, long unitValue) {
            this(slot, count, unitValue, slot);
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

    /** {@link #draw(List, long, long, long)} for an opening without a key. */
    public static List<Take> draw(List<Slot> slots, long cap, long seed) {
        return draw(slots, cap, cap, seed);
    }

    /**
     * The payout under {@code cap}: one or two stacks, or three or four with a key (even odds), each a different
     * item, drawn in an order shuffled by {@code seed}, with as many of each as still fit. The stacks are chosen before any
     * is filled up, so a big one never crowds out another. Fewer come out when no more fit together, and
     * nothing when nothing fits. When {@code cap} is over {@code plainCap} (a key was used), the first is an
     * item worth more than {@code plainCap}, if there is one: a key is never spent on what an empty hand reaches.
     */
    public static List<Take> draw(List<Slot> slots, long cap, long plainCap, long seed) {
        Random random = new Random(seed);
        List<Slot> order = shuffled(slots, random);
        // Rolled after the shuffle: a Random's first number follows its seed too closely.
        boolean keyed = cap > plainCap;
        int stacks = (keyed ? MIN_STACKS_KEYED : MIN_STACKS) + random.nextInt(STACK_CHOICES);
        if (keyed) order = keyItemFirst(order, cap, plainCap);

        List<Slot> chosen = choose(order, cap, stacks);
        // One of each chosen item is already paid for.
        long spare = cap - chosen.stream().mapToLong(Slot::unitValue).sum();
        List<Take> out = new ArrayList<>();
        for (Slot s : chosen) {
            int take = (int) Math.min(s.count(), 1 + spare / s.unitValue());
            out.add(new Take(s.slot(), take));
            spare -= (take - 1) * s.unitValue();
        }
        return List.copyOf(out);
    }

    private static List<Slot> shuffled(List<Slot> slots, Random random) {
        List<Slot> order = new ArrayList<>(slots);
        Collections.shuffle(order, random);
        return order;
    }

    /** {@code order} with its first slot worth more than {@code plainCap}, but within {@code cap}, at the front. */
    private static List<Slot> keyItemFirst(List<Slot> order, long cap, long plainCap) {
        for (Slot s : order) {
            if (s.count() <= 0 || s.unitValue() <= plainCap || s.unitValue() > cap) continue;
            List<Slot> out = new ArrayList<>(order);
            out.remove(s);
            out.add(0, s);
            return out;
        }
        return order;
    }

    /** Up to {@code max} slots in {@code order}, no two of one kind, one item of each fitting under {@code cap}. */
    private static List<Slot> choose(List<Slot> order, long cap, int max) {
        List<Slot> chosen = new ArrayList<>();
        Set<Integer> kinds = new HashSet<>();
        long left = cap;
        for (Slot s : order) {
            if (chosen.size() >= max) break;
            if (s.count() <= 0 || s.unitValue() > left || !kinds.add(s.kind())) continue;
            chosen.add(s);
            left -= s.unitValue();
        }
        return chosen;
    }
}
