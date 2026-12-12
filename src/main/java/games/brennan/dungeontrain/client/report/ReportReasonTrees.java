package games.brennan.dungeontrain.client.report;

import games.brennan.dungeontrain.compat.photo.PhotoReportReason;
import games.brennan.dungeontrain.trader.consign.ListingReportReason;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The reason lists each report flow hands {@link ReportReasonPicker}. The wire strings come from the
 * server-side reason classes, which also validate them, so the picker can only offer what the relay accepts.
 */
public final class ReportReasonTrees {

    private static final String PHOTO = "gui.dungeontrain.photo_report.";

    private ReportReasonTrees() {}

    /** Photo report title. */
    public static Component photoTitle() {
        return Component.translatable(PHOTO + "title");
    }

    /** Photo report: "Text with an inappropriate message" › topics, "Hate symbol", "Something else" › topics. */
    public static List<ReportReason> photo() {
        return List.of(
            ReportReason.page(Component.translatable(PHOTO + "text"), Component.translatable(PHOTO + "text_title"),
                photoTopics(PhotoReportReason.TEXT_PREFIX)),
            ReportReason.leaf(PhotoReportReason.HATE_SYMBOL, Component.translatable(PHOTO + "hate_symbol")),
            ReportReason.page(Component.translatable(PHOTO + "something_else"),
                Component.translatable(PHOTO + "other_title"), photoTopics(PhotoReportReason.OTHER_PREFIX)));
    }

    private static List<ReportReason> photoTopics(String prefix) {
        return PhotoReportReason.TOPICS.stream()
            .<ReportReason>map(t -> ReportReason.leaf(prefix + t, Component.translatable(PHOTO + "topic." + t)))
            .toList();
    }

    /** Riding Trader listing report title. */
    public static Component listingTitle() {
        return Component.translatable("gui.dungeontrain.broker.report.title");
    }

    /** Riding Trader listing report: one flat page, scam and spam first. */
    public static List<ReportReason> listing() {
        return ListingReportReason.ALL.stream()
            .<ReportReason>map(r -> ReportReason.leaf(r, Component.translatable(ListingReportReason.labelKey(r))))
            .toList();
    }
}
