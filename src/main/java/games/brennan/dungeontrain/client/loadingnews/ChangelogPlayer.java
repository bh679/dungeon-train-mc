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
    /** The most pages, from the first, that have been on screen. */
    private int furthest;
    /** Stepped back from the first page to the last: pages between weren't shown, so stop counting. */
    private boolean wrappedBack;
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
                endedAtMs = now;
                pausedPage = -1;
                return;
            }
            target = 0;
        }
        pausedPage = target;
        pagesShown(now);
    }

    /** Pause and step one page back. */
    public void prev(long now) {
        int current = page(now);
        if (current < 0) return;
        pagesShown(now);
        int target = current - 1;
        if (target < 0) {
            target = loop ? timeline.size() - 1 : 0;
            wrappedBack = loop;
        }
        pausedPage = target;
    }

    /** Carry on auto-advancing from the page on screen, giving it its full time. */
    public void resume(long now) {
        if (!paused()) return;
        offsetMs = now - timeline.startOf(pausedPage);
        pausedPage = -1;
    }

    /** Pages, from the first, that have been on screen by {@code now}, the one there now included. */
    public int pagesShown(long now) {
        if (endedAtMs >= 0) return timeline.size();
        if (!wrappedBack) {
            int reached = paused() ? pausedPage + 1
                    : Math.min(timeline.size(), timeline.completedAt(now - offsetMs) + 1);
            furthest = Math.max(furthest, reached);
        }
        return furthest;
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

    /** When {@code lastPage}, the page on screen or a later one in this pass, comes off, auto-advancing. */
    public long endOfPages(long now, int lastPage) {
        int page = page(now);
        if (page < 0) return now;
        return endOfPage(now) + timeline.startOf(lastPage + 1) - timeline.startOf(page + 1);
    }
}
