package games.brennan.dungeontrain.train.visits;

/**
 * The one thing a visit is remembered for, picked from everything done in it: dying there first, then
 * building, leaving something, taking something, feeding the engine, and at last just passing through.
 *
 * @param subject what it was done with or by, as a block, item or entity type id; "" when that is unknown
 */
public record VisitSentence(Kind kind, String subject) {

    /** Sent to the client by position: add new ones at the end. */
    public enum Kind { PASSED, DIED, FLOOR, WALLS, ROOF, ADDED, BROKE, CHANGED, LEFT, TOOK, FUELLED }

    public static VisitSentence of(VisitRecord v) {
        if (v.died() || VisitRecord.PAST_DEATH.equals(v.past())) return new VisitSentence(Kind.DIED, v.killer());
        if (VisitRecord.PAST_EDIT.equals(v.past())) return new VisitSentence(Kind.CHANGED, "");
        if (v.placed() + v.broken() > 0) return built(v);
        if (v.gave() > 0) return new VisitSentence(Kind.LEFT, v.gaveItem());
        if (v.took() > 0) return new VisitSentence(Kind.TOOK, v.tookItem());
        return new VisitSentence(v.fuel() > 0 ? Kind.FUELLED : Kind.PASSED, "");
    }

    private static VisitSentence built(VisitRecord v) {
        return switch (v.area()) {
            case VisitArea.FLOOR -> new VisitSentence(Kind.FLOOR, "");
            case VisitArea.WALLS -> new VisitSentence(Kind.WALLS, "");
            case VisitArea.ROOF -> new VisitSentence(Kind.ROOF, "");
            default -> v.block().isEmpty() ? new VisitSentence(Kind.CHANGED, "")
                    : new VisitSentence(v.placed() >= v.broken() ? Kind.ADDED : Kind.BROKE, v.block());
        };
    }
}
