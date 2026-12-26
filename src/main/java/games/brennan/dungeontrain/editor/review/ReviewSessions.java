package games.brennan.dungeontrain.editor.review;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who is reviewing right now. In memory only: a review does not outlive the player's visit. */
public final class ReviewSessions {

    private static final Map<UUID, ReviewSession> SESSIONS = new ConcurrentHashMap<>();

    private ReviewSessions() {}

    @Nullable
    public static ReviewSession get(UUID player) {
        return SESSIONS.get(player);
    }

    static void put(ReviewSession session) {
        SESSIONS.put(session.player(), session);
    }

    /** End {@code player}'s session, answering it once: a second caller gets null. */
    @Nullable
    static ReviewSession take(UUID player) {
        return SESSIONS.remove(player);
    }

    static List<ReviewSession> all() {
        return List.copyOf(SESSIONS.values());
    }

    /** Whether {@code pos} in the overworld is inside somebody's See Build plot, cage included. */
    public static boolean inSeePlot(BlockPos pos) {
        if (SESSIONS.isEmpty()) return false;
        for (ReviewSession session : SESSIONS.values()) {
            ReviewSession.See see = session.scene().see();
            if (see != null && see.box().isInside(pos)) return true;
        }
        return false;
    }
}
