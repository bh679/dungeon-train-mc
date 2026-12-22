package games.brennan.dungeontrain.client.loadingnews;

/**
 * The loading changelog's play state over a {@link ChangelogTimeline}: auto-advancing on the loading
 * clock, or paused on a page the player stepped to with the arrows. Pure: every call takes the
 * clock's time, so the rules are unit-tested.
 *
 * <p>Stepping pauses. Back stops at the first page (or wraps, looping); forward past the last page
 * wraps when looping and otherwise ends the changelog, handing the line to the stories. Resuming
 * gives the page on screen its full time, then auto-advance carries on from there.</p>
 */
public final class ChangelogPlayer {

    private final ChangelogTimeline timeline;
    private final boolean loop;

    /** Auto time is {@code now - offsetMs}. */
    private long offsetMs;
    private int pausedPage = -1;
    /** Pages the player has stepped forward past (or onto the end of), for seen counting. */
    private int steppedPast;
    /** When a one-shot changelog was stepped past its end; -1 until then. */
    private long endedAtMs = -1L;

    public ChangelogPlayer(ChangelogTimeline timeline, boolean loop) {
        this.timeline = timeline;
        this.loop = loop;
    }

    public boolean paused() {
        return pausedPage >= 0;
    }

    /** The page on screen at {@code now}, or -1 once the changelog has handed back to the stories. */
    public int page(long now) {
        if (endedAtMs >= 0) return -1;
        if (paused()) return pausedPage;
        return timeline.indexAt(now - offsetMs);
    }

    /** Pause and step one page forward. */
    public void next(long now) {
        int current = page(now);
        if (current < 0) return;
        int target = current + 1;
        if (target >= timeline.size()) {
            if (!loop) {
                steppedPast = timeline.size();
                endedAtMs = now;
                pausedPage = -1;
                return;
            }
            target = 0;
        }
        steppedPast = Math.max(steppedPast, target);
        pausedPage = target;
    }

    /** Pause and step one page back. */
    public void prev(long now) {
        int current = page(now);
        if (current < 0) return;
        int target = current - 1;
        if (target < 0) target = loop ? timeline.size() - 1 : 0;
        pausedPage = target;
    }

    /** Carry on auto-advancing from the page on screen, giving it its full time. */
    public void resume(long now) {
        if (!paused()) return;
        offsetMs = now - timeline.startOf(pausedPage);
        pausedPage = -1;
    }

    /** Pages that have had their time or been stepped past, first pass only. */
    public int pagesDone(long now) {
        if (endedAtMs >= 0) return timeline.size();
        int auto = paused() ? 0 : timeline.completedAt(now - offsetMs);
        return Math.max(steppedPast, auto);
    }

    /** When the stories take over: never for a looping changelog (0, unused). */
    public long endedAt() {
        if (loop) return 0L;
        if (endedAtMs >= 0) return endedAtMs;
        return offsetMs + timeline.totalMs();
    }

    /** When the page on screen comes off, auto-advancing; {@code now} once the changelog has ended. */
    public long endOfPage(long now) {
        if (page(now) < 0) return now;
        return offsetMs + timeline.endOfLineAt(now - offsetMs);
    }
}
