package games.brennan.dungeontrain.ship.sable;

import java.io.IOException;

/**
 * Put on Sable's {@code SubLevelStorageFile} by {@code mixin/SubLevelStorageFileNoDsyncMixin} so the
 * autosave's prune ({@code mixin/SubLevelStoragePruneMixin}) can close a file without waiting for the disk.
 */
public interface DeferredCloseFile {

    /**
     * Does what Sable's {@code close()} does, in the same order, but hands the sync and the channel close
     * to {@code closer}. Everything that changes the file happens before this returns. The file must
     * not be used again afterwards.
     *
     * @return false when the closer was full and the file was synced and closed here instead
     */
    boolean dungeontrain$closeInBackground(SableFileCloser closer) throws IOException;
}
