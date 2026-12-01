package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.compat.photo.PhotoReportReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The reasons a player can give when reporting a trader listing, as the wire strings the relay's
 * {@code POST /market/report} accepts (dp-relay {@code market.js REPORT_REASONS}). Scam and spam come first,
 * as the ones a trade is most likely to earn, then the moderation topics a photo report offers.
 * The reason rides the REPORT action's {@code note} field, so the packet's shape is unchanged.
 */
public final class ListingReportReason {

    public static final String SCAM = "scam";
    public static final String SPAM = "spam";

    /** Picker order. */
    public static final List<String> ALL;

    static {
        List<String> all = new ArrayList<>(List.of(SCAM, SPAM));
        all.addAll(PhotoReportReason.TOPICS);
        ALL = Collections.unmodifiableList(all);
    }

    private ListingReportReason() {}

    public static boolean isValid(String reason) {
        return reason != null && ALL.contains(reason);
    }

    /** Lang key for a reason's label: the photo report's topic labels, plus two of the trader's own. */
    public static String labelKey(String reason) {
        return SCAM.equals(reason) || SPAM.equals(reason)
            ? "gui.dungeontrain.broker.report.reason." + reason
            : "gui.dungeontrain.photo_report.topic." + reason;
    }
}
