package games.brennan.dungeontrain.client.report;

import games.brennan.dungeontrain.compat.photo.PhotoReportReason;
import games.brennan.dungeontrain.trader.consign.ListingReportReason;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shared report picker's reason lists offer exactly the wire reasons the relay accepts. */
class ReportReasonTreesTest {

    private static void collect(List<ReportReason> reasons, List<String> into) {
        for (ReportReason r : reasons) {
            if (r instanceof ReportReason.Page p) collect(p.children(), into);
            else into.add(((ReportReason.Leaf) r).wire());
        }
    }

    private static List<String> wires(List<ReportReason> reasons) {
        List<String> out = new ArrayList<>();
        collect(reasons, out);
        return out;
    }

    private static String key(Component c) {
        return ((TranslatableContents) c.getContents()).getKey();
    }

    @Test
    @DisplayName("every photo reason is one PhotoReportReason accepts, each offered once")
    void photoLeavesAreValid() {
        List<String> wires = wires(ReportReasonTrees.photo());
        wires.forEach(w -> assertTrue(PhotoReportReason.isValid(w), w));
        assertEquals(2 * PhotoReportReason.TOPICS.size() + 1, wires.size());
        assertEquals(wires.size(), new HashSet<>(wires).size());
    }

    @Test
    @DisplayName("photo picker keeps its pages: text topics, hate symbol, something else topics")
    void photoShape() {
        List<ReportReason> root = ReportReasonTrees.photo();
        assertEquals(3, root.size());
        ReportReason.Page text = assertInstanceOf(ReportReason.Page.class, root.get(0));
        assertEquals("gui.dungeontrain.photo_report.text_title", key(text.title()));
        assertTrue(wires(text.children()).stream().allMatch(w -> w.startsWith(PhotoReportReason.TEXT_PREFIX)));
        assertEquals(PhotoReportReason.HATE_SYMBOL, assertInstanceOf(ReportReason.Leaf.class, root.get(1)).wire());
        ReportReason.Page other = assertInstanceOf(ReportReason.Page.class, root.get(2));
        assertTrue(wires(other.children()).stream().allMatch(w -> w.startsWith(PhotoReportReason.OTHER_PREFIX)));
    }

    @Test
    @DisplayName("listing picker is flat, in ListingReportReason order, with its own labels")
    void listingIsFlatAndValid() {
        List<ReportReason> root = ReportReasonTrees.listing();
        root.forEach(r -> assertInstanceOf(ReportReason.Leaf.class, r));
        List<String> wires = wires(root);
        assertEquals(ListingReportReason.ALL, wires);
        wires.forEach(w -> assertTrue(ListingReportReason.isValid(w), w));
        Set<String> keys = new HashSet<>();
        root.forEach(r -> keys.add(key(r.label())));
        assertTrue(keys.contains("gui.dungeontrain.broker.report.reason.scam"));
        assertTrue(keys.contains("gui.dungeontrain.photo_report.topic.sexual"));
    }

    @Test
    @DisplayName("an empty page is refused")
    void emptyPageRefused() {
        assertThrows(IllegalArgumentException.class,
            () -> ReportReason.page(Component.literal("a"), Component.literal("b"), List.of()));
    }
}
