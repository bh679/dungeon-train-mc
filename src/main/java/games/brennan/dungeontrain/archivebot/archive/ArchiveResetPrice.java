package games.brennan.dungeontrain.archivebot.archive;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * What a player has handed in towards resetting their perks, and the random list of books they were asked
 * for. The price itself follows the Advancement Points they have used: a tenth in Cosmic Apples and a
 * fortieth in books, both rounded up. The list only grows while points are used, so nothing already
 * handed in is lost. Paying in full books the reset ({@link #withBooked}): the price is spent then, and the
 * perks are reset when the player next dies ({@link #afterDeath}). While one is booked nothing more is asked
 * for. Apples counted beyond the price (a Celestial Bite or Violet Core counts for several) are kept and
 * count towards the next one. A single level is reversed for {@link ArchiveReversals#APPLES} of the apples
 * handed in; it is booked too, and carried out at the same death. Immutable.
 *
 * @param resets times a price was spent or settled; the copy with more is the newer one ({@link #newerOf})
 * @param apples Cosmic Apples handed in, by value; may be more than the price asks
 * @param slots  the books asked for, in the order they were rolled; one slot is one book of the price
 * @param booked a reset is paid for and waits for the player's next death
 * @param bookedFor the Advancement Points the booked reset was paid for; 0 with none booked, or one
 *                  booked before this was kept
 * @param reversals single levels to reverse at the next death: a perk id for each, in the order they were
 *                  booked. Always empty while a whole reset is booked
 */
public record ArchiveResetPrice(int resets, int apples, List<Slot> slots, boolean booked, int bookedFor,
                                List<String> reversals) {

    public static final ArchiveResetPrice NONE = new ArchiveResetPrice(0, 0, List.of());

    /** A price with no reset booked. */
    public ArchiveResetPrice(int resets, int apples, List<Slot> slots) {
        this(resets, apples, slots, false, 0);
    }

    /** A price with no single reversals booked. */
    public ArchiveResetPrice(int resets, int apples, List<Slot> slots, boolean booked, int bookedFor) {
        this(resets, apples, slots, booked, bookedFor, List.of());
    }

    /** A price whose booked reset, if any, does not say what it was paid for. */
    public ArchiveResetPrice(int resets, int apples, List<Slot> slots, boolean booked) {
        this(resets, apples, slots, booked, 0);
    }

    static final int POINTS_PER_APPLE = 10;
    static final int POINTS_PER_BOOK = 40;

    /** One book of the price: {@code amount} of one item, with {@code have} handed in. */
    public record Slot(ArchiveResetItem item, int amount, int have) {
        public Slot {
            amount = Math.max(1, amount);
            have = Math.max(0, Math.min(have, amount));
        }

        public boolean done() {
            return have >= amount;
        }
    }

    /** One line on the screen: every slot asking for {@code item}, added up. */
    public record Line(ArchiveResetItem item, int amount, int have) {}

    public ArchiveResetPrice {
        resets = Math.max(0, resets);
        apples = Math.max(0, apples);
        slots = List.copyOf(slots);
        bookedFor = booked ? Math.max(0, bookedFor) : 0;
        reversals = booked ? List.of() : List.copyOf(reversals);
    }

    // ---- the price ----

    public static int applesFor(int pointsUsed) {
        return ceilDiv(pointsUsed, POINTS_PER_APPLE);
    }

    public static int booksFor(int pointsUsed) {
        return ceilDiv(pointsUsed, POINTS_PER_BOOK);
    }

    private static int ceilDiv(int n, int by) {
        return (Math.max(0, n) + by - 1) / by;
    }

    /**
     * This price with a slot rolled for every book {@code pointsUsed} asks for. A list longer than that puts
     * its finished books first, then its started ones, so what was handed in still counts.
     */
    public ArchiveResetPrice withSlotsFor(int pointsUsed, RandomSource random) {
        if (booked) return this;
        int need = booksFor(pointsUsed);
        if (slots.size() == need) return this;
        if (slots.size() > need) return withStartedFirst();
        List<Slot> next = new ArrayList<>(slots);
        while (next.size() < need) next.add(roll(random));
        return new ArchiveResetPrice(resets, apples, next, booked, bookedFor, reversals);
    }

    private ArchiveResetPrice withStartedFirst() {
        List<Slot> sorted = slots.stream()
            .sorted(Comparator.comparingInt(s -> s.done() ? 0 : s.have() > 0 ? 1 : 2)).toList();
        return sorted.equals(slots) ? this : new ArchiveResetPrice(resets, apples, sorted, booked, bookedFor, reversals);
    }

    /** One of the single books, or (as likely as any one of them) a whole print request. */
    static Slot roll(RandomSource random) {
        int i = random.nextInt(ArchiveResetItem.SINGLES.size() + 1);
        if (i < ArchiveResetItem.SINGLES.size()) return new Slot(ArchiveResetItem.SINGLES.get(i), 1, 0);
        ArchivePrintRequest.Kind k = ArchivePrintRequest.KINDS.get(random.nextInt(ArchivePrintRequest.KINDS.size()));
        return new Slot(itemOf(k.item()), k.min() + random.nextInt(k.max() - k.min() + 1), 0);
    }

    /** The list line a print request's item counts for: a Written Book is any signed book. Null for anything else. */
    static ArchiveResetItem itemOf(Item item) {
        if (item == Items.WRITTEN_BOOK) return ArchiveResetItem.ANY;
        if (item == Items.WRITABLE_BOOK) return ArchiveResetItem.QUILL;
        if (item == Items.BOOK) return ArchiveResetItem.BOOK;
        if (item == Items.INK_SAC) return ArchiveResetItem.INK;
        if (item == Items.GLOW_INK_SAC) return ArchiveResetItem.GLOW;
        if (item == Items.PAPER) return ArchiveResetItem.PAPER;
        if (item == Items.LEATHER) return ArchiveResetItem.LEATHER;
        return null;
    }

    // ---- progress ----

    /** The slots {@code pointsUsed} asks for; any beyond them (points since given back) wait unused. */
    private List<Slot> due(int pointsUsed) {
        return slots.subList(0, Math.min(slots.size(), booksFor(pointsUsed)));
    }

    /** One line per item, in the order each was first rolled. */
    public List<Line> lines(int pointsUsed) {
        Map<ArchiveResetItem, Line> byItem = new java.util.LinkedHashMap<>();
        for (Slot s : due(pointsUsed)) {
            byItem.merge(s.item(), new Line(s.item(), s.amount(), s.have()),
                (a, b) -> new Line(a.item(), a.amount() + b.amount(), a.have() + b.have()));
        }
        return List.copyOf(byItem.values());
    }

    public int booksDone(int pointsUsed) {
        return (int) due(pointsUsed).stream().filter(Slot::done).count();
    }

    public int applesWanted(int pointsUsed) {
        return booked ? 0 : Math.max(0, applesFor(pointsUsed) - apples);
    }

    /** How many more of {@code item} the list asks for. */
    public int wanted(ArchiveResetItem item, int pointsUsed) {
        if (booked) return 0;
        return due(pointsUsed).stream().filter(s -> s.item() == item).mapToInt(s -> s.amount() - s.have()).sum();
    }

    /**
     * Every apple and book handed in. Never true with no points used (there is nothing to reset), nor
     * while a reset is booked (it is paid for already).
     */
    public boolean paid(int pointsUsed) {
        return !booked && pointsUsed > 0 && applesWanted(pointsUsed) == 0 && booksDone(pointsUsed) >= booksFor(pointsUsed);
    }

    public ArchiveResetPrice withApples(int n) {
        return n <= 0 ? this : new ArchiveResetPrice(resets, apples + n, slots, booked, bookedFor, reversals);
    }

    /** {@code n} more of {@code item} handed in, filling its slots in order; what does not fit is ignored. */
    public ArchiveResetPrice withItem(ArchiveResetItem item, int n, int pointsUsed) {
        int left = Math.min(n, wanted(item, pointsUsed));
        if (left <= 0) return this;
        List<Slot> next = new ArrayList<>(slots);
        for (int i = 0; i < next.size() && left > 0; i++) {
            Slot s = next.get(i);
            if (s.item() != item || s.done()) continue;
            int add = Math.min(left, s.amount() - s.have());
            next.set(i, new Slot(item, s.amount(), s.have() + add));
            left -= add;
        }
        return new ArchiveResetPrice(resets, apples, next, booked, bookedFor, reversals);
    }

    /**
     * The price for {@code pointsUsed} is spent and a reset is booked: no list, nothing asked for until it
     * happens. Apples counted beyond that price are kept for the next one, and so are those paid for single
     * reversals, which the reset makes pointless.
     */
    public ArchiveResetPrice withBooked(int pointsUsed) {
        return new ArchiveResetPrice(resets + 1, Math.max(0, apples - applesFor(pointsUsed)) + reversalApples(),
            List.of(), true, pointsUsed);
    }

    /**
     * Whether a reset about to clear {@code pointsUsed} clears more than its booking paid for. Never true
     * for a booking that does not say what it was paid for.
     */
    public boolean coversMoreThanPaid(int pointsUsed) {
        return booked && bookedFor > 0 && pointsUsed > bookedFor;
    }

    /** The booked reset happened: a new price starts once points are used again, with any kept apples on it. */
    public ArchiveResetPrice afterDeath() {
        return booked ? new ArchiveResetPrice(resets + 1, apples, List.of(), false) : this;
    }

    /** Apples paid for the single reversals booked. */
    private int reversalApples() {
        return reversals.size() * ArchiveReversals.APPLES;
    }

    /** Whether the apples handed in pay for one more single reversal. Never while a whole reset is booked. */
    public boolean canPayReversal() {
        return !booked && apples >= ArchiveReversals.APPLES;
    }

    /** One level of {@code perkId} booked for reversal and its apple spent; unchanged when it can't be paid. */
    public ArchiveResetPrice withReversal(String perkId) {
        if (!canPayReversal()) return this;
        List<String> next = new ArrayList<>(reversals);
        next.add(perkId);
        return new ArchiveResetPrice(resets + 1, apples - ArchiveReversals.APPLES, slots, false, 0, next);
    }

    /** The booked reversals were carried out, except {@code failed} of them, whose apples come back. */
    public ArchiveResetPrice afterReversals(int failed) {
        if (reversals.isEmpty()) return this;
        int back = Math.max(0, Math.min(failed, reversals.size())) * ArchiveReversals.APPLES;
        return new ArchiveResetPrice(resets + 1, apples + back, slots, booked, bookedFor, List.of());
    }

    /**
     * The newer of two copies, {@code this} on a tie. A price already spent on a reset has a lower count,
     * so an old copy can never bring it back; on a tie a booked reset is never dropped, nor what it was paid for.
     */
    public ArchiveResetPrice newerOf(ArchiveResetPrice other) {
        if (other.resets > resets) return other;
        if (other.resets == resets && booked != other.booked) return booked ? this : other;
        if (other.resets == resets && bookedFor != other.bookedFor) return bookedFor > other.bookedFor ? this : other;
        boolean blank = apples == 0 && slots.isEmpty() && reversals.isEmpty();
        return other.resets == resets && blank ? other : this;
    }
}
