package games.brennan.dungeontrain.train;

/**
 * Marks the block changes a digging mob makes ({@code combat.MobDigGoal}), so the shared-carriage
 * hook in {@code SableBlockChangeGuardMixin} can tell them from a player's edit. Server thread only;
 * set around one break and cleared in a {@code finally}.
 */
public final class MobBreakContext {

    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private MobBreakContext() {}

    /** Whether the block change being handled right now is a mob's dig. */
    public static boolean isActive() {
        return ACTIVE.get();
    }

    private static final ThreadLocal<Boolean> PLACING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Whether the block change being handled right now is a mob placing a block ({@code combat.MobBuildGoal}). */
    public static boolean isPlacing() {
        return PLACING.get();
    }

    /** Run {@code placeAction} as a mob placing a block; returns what it returns. */
    public static boolean runPlacing(java.util.function.BooleanSupplier placeAction) {
        PLACING.set(Boolean.TRUE);
        try {
            return placeAction.getAsBoolean();
        } finally {
            PLACING.set(Boolean.FALSE);
        }
    }

    /** Run {@code breakAction} as a mob's dig; returns what it returns. */
    public static boolean run(java.util.function.BooleanSupplier breakAction) {
        ACTIVE.set(Boolean.TRUE);
        try {
            return breakAction.getAsBoolean();
        } finally {
            ACTIVE.set(Boolean.FALSE);
        }
    }
}
