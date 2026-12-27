package games.brennan.dungeontrain.client.hack;

import games.brennan.dungeontrain.hack.HackFound;

import java.util.List;

/**
 * Where {@link HackReportFlowScreen} is and what it has: what kind of hack (category), how a hacked item was
 * found, when (drifting carriage or echo only), and the comment every report ends with. Immutable; each answer
 * returns a new flow. Pure, so the step order is unit-tested.
 *
 * <pre>
 *   CATEGORY ─ item ─▶ FOUND ─ carriage/echo ─▶ WHEN ─▶ COMMENT ─▶ item picker
 *            └ other ──────────────────────────────────▶ COMMENT ─▶ send
 * </pre>
 */
public record HackReportFlow(String category, String found, String when, String comment, String source,
                            List<Integer> slots) {

    public enum Step { CATEGORY, FOUND, WHEN, COMMENT }

    /** No slots picked beforehand: the picker starts on the held item. */
    public static final List<Integer> NO_SLOTS = List.of();

    /** The category that asks how the item was found and ends in the item picker. */
    public static final String ITEM = "item";

    public HackReportFlow {
        category = category == null ? "" : category;
        found = HackFound.how(found);
        when = HackFound.when(found, when);
        comment = comment == null ? "" : comment;
        source = source == null ? "command" : source;
        slots = slots == null ? List.of() : slots.stream().filter(s -> s != null && s >= 0).toList();
    }

    /** A new report; {@code category} "" asks for it first. */
    public static HackReportFlow start(String category, String comment, String source, List<Integer> slots) {
        return new HackReportFlow(category, "", "", comment, source, slots);
    }

    public boolean isItem() {
        return ITEM.equals(category);
    }

    public HackReportFlow withCategory(String c) {
        // A different kind of hack starts its questions over; the comment stays.
        return ITEM.equals(c) ? new HackReportFlow(c, found, when, comment, source, slots)
            : new HackReportFlow(c, "", "", comment, source, slots);
    }

    public HackReportFlow withFound(String f) {
        return new HackReportFlow(category, f, f.equals(found) ? when : "", comment, source, slots);
    }

    public HackReportFlow withWhen(String w) {
        return new HackReportFlow(category, found, w, comment, source, slots);
    }

    public HackReportFlow withComment(String c) {
        return new HackReportFlow(category, found, when, c, source, slots);
    }

    /** The step a flow opens on: the category when it is not known yet. */
    public Step first(boolean askCategory) {
        if (askCategory || category.isEmpty()) return Step.CATEGORY;
        return isItem() ? Step.FOUND : Step.COMMENT;
    }

    /** The step after {@code step}, or null when the report is ready to send (or pick items). */
    public Step next(Step step) {
        return switch (step) {
            case CATEGORY -> isItem() ? Step.FOUND : Step.COMMENT;
            case FOUND -> HackFound.needsWhen(found) ? Step.WHEN : Step.COMMENT;
            case WHEN -> Step.COMMENT;
            case COMMENT -> null;
        };
    }

    /** The step before {@code step}, or null when Back closes the flow. {@code askCategory} as for {@link #first}. */
    public Step prev(Step step, boolean askCategory) {
        Step back = switch (step) {
            case CATEGORY -> null;
            case FOUND -> Step.CATEGORY;
            case WHEN -> Step.FOUND;
            case COMMENT -> isItem() ? (HackFound.needsWhen(found) ? Step.WHEN : Step.FOUND) : Step.CATEGORY;
        };
        return back == Step.CATEGORY && !askCategory ? null : back;
    }

    /** Whether {@code step} has its answer: an option picked, or a comment that is not blank. */
    public boolean answered(Step step) {
        return switch (step) {
            case CATEGORY -> !category.isEmpty();
            case FOUND -> !found.isEmpty();
            case WHEN -> !when.isEmpty();
            case COMMENT -> !comment.isBlank();
        };
    }
}
