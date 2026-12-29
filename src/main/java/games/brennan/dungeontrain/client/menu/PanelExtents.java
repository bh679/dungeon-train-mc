package games.brennan.dungeontrain.client.menu;

/**
 * How far a panel's drawing reaches from its own origin, in panel-local units, each side counted
 * outward (so all four are zero or more).
 *
 * <p>A plain panel reaches half its width and half its height every way. One with something
 * hanging off it, such as the Z menu's option popups, reaches further on that side, and the screen
 * host has to know, or it fits the panel to the window and leaves the popup outside it.</p>
 */
public record PanelExtents(double left, double right, double down, double up) {

    /** A panel of this size centred on its origin, with nothing outside it. */
    public static PanelExtents ofPanel(double widthUnits, double heightUnits) {
        return new PanelExtents(widthUnits / 2.0, widthUnits / 2.0, heightUnits / 2.0, heightUnits / 2.0);
    }

    /** These extents grown to also cover the rectangle {@code {left, right, bottom, top}}. */
    public PanelExtents including(double rectLeft, double rectRight, double rectBottom, double rectTop) {
        return new PanelExtents(
            Math.max(left, -rectLeft), Math.max(right, rectRight),
            Math.max(down, -rectBottom), Math.max(up, rectTop));
    }

    public double width() {
        return left + right;
    }

    public double height() {
        return down + up;
    }
}
