package games.brennan.dungeontrain.editor.review;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * The reserved Workbench shelf ids a build under review is kept at. The test copy and the See Build plot
 * both read a build off that shelf, so a review borrows a place on it rather than growing a second store.
 *
 * <p>An ordinary staged id always ends in its relay id ({@code name-4271}), so a build somebody called
 * {@code review_5} is shelved as {@code review_5-12} and never matches here.</p>
 */
public final class ReviewShelf {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PREFIX = "review_";
    private static final Pattern ID = Pattern.compile(PREFIX + "[0-9]+");

    private ReviewShelf() {}

    /** Where relay build {@code relayId} is shelved while somebody reviews it. */
    public static String idFor(int relayId) {
        return PREFIX + relayId;
    }

    public static boolean isReviewId(String stagedId) {
        return stagedId != null && ID.matcher(stagedId).matches();
    }

    /** Take {@code relayId} off the shelf. A failure costs only the folder, which the next start sweeps. */
    static void remove(int relayId) {
        delete(idFor(relayId));
    }

    /** Take down every build on loan: at server start for a crash mid-review, and at stop. */
    static void wipe() {
        WorkbenchStagingStore.reviewIds().forEach(ReviewShelf::delete);
    }

    private static void delete(String stagedId) {
        try {
            WorkbenchStagingStore.delete(stagedId);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Review: could not take '{}' off the shelf: {}", stagedId, e.toString());
        }
    }
}
