package games.brennan.dungeontrain.config;

import games.brennan.dungeontrain.util.DiskSpace;

/**
 * How much of the low-storage warning a player sees ({@link ClientDisplayConfig#getLowDiskWarningMode()}).
 * Decides only what is shown: {@code client.LowDiskSpaceWarning} checks the drive and logs in every mode.
 */
public enum LowDiskWarningMode {
    /** Chat line and popup at both levels. */
    ALL,
    /** Chat line and popup, but only once the drive is critically full. */
    CRITICAL_ONLY,
    /** The popup at both levels, with no chat line. */
    POPUP_ONLY,
    /** Nothing on screen. */
    OFF;

    public boolean showsChat(DiskSpace.Level level) {
        return switch (this) {
            case ALL -> level != DiskSpace.Level.OK;
            case CRITICAL_ONLY -> level == DiskSpace.Level.CRITICAL;
            case POPUP_ONLY, OFF -> false;
        };
    }

    public boolean showsPopup(DiskSpace.Level level) {
        return switch (this) {
            case ALL, POPUP_ONLY -> level != DiskSpace.Level.OK;
            case CRITICAL_ONLY -> level == DiskSpace.Level.CRITICAL;
            case OFF -> false;
        };
    }
}
