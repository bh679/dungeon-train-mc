package games.brennan.dungeontrain.client.report;

import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Objects;

/**
 * One row of a {@link ReportReasonPicker}: either a reason the player can pick ({@link Leaf}, sent as its
 * {@code wire} string) or a row that opens a page of further reasons ({@link Page}). A caller's whole
 * picker is a list of these, flat (the trader's listing report) or nested (the photo report's text and
 * "something else" topics).
 */
public sealed interface ReportReason permits ReportReason.Leaf, ReportReason.Page {

    /** The row's label. */
    Component label();

    /** A pickable reason; {@code wire} is what the caller's send receives. */
    record Leaf(String wire, Component label) implements ReportReason {
        public Leaf {
            Objects.requireNonNull(wire, "wire");
            Objects.requireNonNull(label, "label");
        }
    }

    /** A row that opens a page titled {@code title} listing {@code children}; drawn with a trailing {@code >}. */
    record Page(Component label, Component title, List<ReportReason> children) implements ReportReason {
        public Page {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(title, "title");
            children = List.copyOf(children);
            if (children.isEmpty()) throw new IllegalArgumentException("a report page needs at least one reason");
        }
    }

    static Leaf leaf(String wire, Component label) {
        return new Leaf(wire, label);
    }

    static Page page(Component label, Component title, List<ReportReason> children) {
        return new Page(label, title, children);
    }
}
