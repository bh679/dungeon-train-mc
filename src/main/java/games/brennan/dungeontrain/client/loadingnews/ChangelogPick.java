package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.client.version.compare.ChangelogLedger;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.LedgerEntry;
import games.brennan.dungeontrain.config.LoadingChangelogMode;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Which changelog entries one loading screen shows, oldest first. Pure: no Minecraft, unit-tested.
 *
 * @param entries every entry in range, oldest release first, ledger order within a release
 * @param start   the first one to show ({@code ON} resumes where the last loading screen stopped)
 * @param loop    {@code ONLY}: start over after the last one instead of handing back to the stories
 * @param since   the version last played before this one; empty when this is the newest release's
 *                notes shown to a computer with no earlier version on record
 */
public record ChangelogPick(List<LedgerEntry> entries, int start, boolean loop, Optional<FullSemver> since) {

    public ChangelogPick {
        entries = List.copyOf(entries);
    }

    /** The entries from {@link #start} on. */
    public List<LedgerEntry> shown() {
        return entries.subList(start, entries.size());
    }

    /** What to show, or empty for the stories. */
    public static Optional<ChangelogPick> pick(LoadingChangelogMode mode, ChangelogLedger ledger,
                                               PlayedVersions.State played, FullSemver installed) {
        if (mode == null || mode == LoadingChangelogMode.OFF || ledger == null || installed == null) {
            return Optional.empty();
        }
        Optional<FullSemver> previous = played.previous().filter(installed::isNewerThan);
        List<LedgerEntry> since = previous
                .map(p -> oldestFirst(ledger.entriesReleasedBetween(p, installed)))
                .orElse(List.of());

        if (mode == LoadingChangelogMode.ON) {
            if (since.isEmpty() || played.seen() >= since.size()) return Optional.empty();
            return Optional.of(new ChangelogPick(since, played.seen(), false, previous));
        }
        // ONLY: the changes since the last version, or, with none, the newest release's own notes.
        if (!since.isEmpty()) {
            return Optional.of(new ChangelogPick(since, 0, true, previous));
        }
        return ledger.newestReleaseAtOrBefore(installed)
                .map(ledger::entriesReleasedIn)
                .filter(list -> !list.isEmpty())
                .map(list -> new ChangelogPick(list, 0, true, Optional.empty()));
    }

    /** One loading-screen line for an entry: its title, then its summary. */
    public static String lineText(LedgerEntry entry) {
        String title = entry.title() == null ? "" : entry.title().strip();
        String summary = entry.summary() == null ? "" : entry.summary().strip();
        if (summary.isEmpty()) return title;
        if (title.isEmpty()) return summary;
        return title + ": " + summary;
    }

    /** Most characters on one loading-screen page: two lines of the story slot, leaving room for the play button. */
    static final int PAGE_CHARS = 85;

    /**
     * {@link #lineText} cut into pages that fit the story slot, at sentence ends where it can, else
     * at spaces. A long change reads as several pages under the same counter.
     */
    public static List<String> pages(LedgerEntry entry) {
        List<String> pages = new java.util.ArrayList<>();
        StringBuilder page = new StringBuilder();
        for (String piece : pieces(lineText(entry))) {
            if (page.length() > 0 && page.length() + 1 + piece.length() > PAGE_CHARS) {
                pages.add(page.toString());
                page.setLength(0);
            }
            if (page.length() > 0) page.append(' ');
            page.append(piece);
        }
        if (page.length() > 0 || pages.isEmpty()) pages.add(page.toString());
        return List.copyOf(pages);
    }

    /** Sentences, with any sentence longer than a page broken into page-sized runs of words. */
    private static List<String> pieces(String text) {
        List<String> out = new java.util.ArrayList<>();
        for (String sentence : text.split("(?<=[.!?])\\s+")) {
            if (sentence.length() <= PAGE_CHARS) {
                out.add(sentence);
                continue;
            }
            StringBuilder run = new StringBuilder();
            for (String word : sentence.split("\\s+")) {
                if (run.length() > 0 && run.length() + 1 + word.length() > PAGE_CHARS) {
                    out.add(run.toString());
                    run.setLength(0);
                }
                if (run.length() > 0) run.append(' ');
                run.append(word);
            }
            if (run.length() > 0) out.add(run.toString());
        }
        return out;
    }

    private static List<LedgerEntry> oldestFirst(List<LedgerEntry> newestFirst) {
        // Stable: ledger order is kept within each release.
        return newestFirst.stream().sorted(Comparator.comparing(LedgerEntry::releasedIn)).toList();
    }
}
