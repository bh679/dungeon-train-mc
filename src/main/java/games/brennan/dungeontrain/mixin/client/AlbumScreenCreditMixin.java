package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.compat.photo.album.PhotoCredit;
import io.github.mortuusars.exposure.client.gui.screen.album.AlbumScreen;
import io.github.mortuusars.exposure.util.Side;
import io.github.mortuusars.exposure.world.inventory.AlbumMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * A credited photo's caption ("Photo by Steve", {@code PhotoCredit}) is read-only in the album: the
 * note box on that page cannot be clicked into or typed in, and no change is sent. Exposure picks
 * an editable or read-only note per album, not per page, so the lock is applied as the spread turns.
 * The server refuses a change anyway ({@code AlbumSyncNoteC2SPMixin}).
 */
@Mixin(value = AlbumScreen.class, remap = false)
public abstract class AlbumScreenCreditMixin {

    /** {@code List<AlbumScreen.Page>}: the page class is protected, so it is read through {@link AlbumScreenPageAccessor}. */
    @Shadow @Final protected List<Object> pages;

    /** Which sides were locked last tick: a side that changes is redrawn, since the note box caches its text. */
    @Unique
    private final java.util.Set<Side> dungeontrain$lockedSides = java.util.EnumSet.noneOf(Side.class);

    @Unique
    private boolean dungeontrain$isLocked(Side side) {
        AlbumMenu menu = ((AlbumScreen) (Object) this).getMenu();
        return PhotoCredit.isLocked(menu.getPage(side));
    }

    @Inject(method = "onNoteChanged", at = @At("HEAD"), cancellable = true, require = 0)
    private void dungeontrain$keepCredit(Side side, String text, CallbackInfo ci) {
        if (dungeontrain$isLocked(side)) ci.cancel();
    }

    @Inject(method = "containerTick", at = @At("TAIL"), require = 0)
    private void dungeontrain$lockCreditedNotes(CallbackInfo ci) {
        for (Object entry : pages) {
            AlbumScreenPageAccessor page = (AlbumScreenPageAccessor) entry;
            Side side = page.dungeontrain$side();
            boolean locked = dungeontrain$isLocked(side);
            boolean changed = locked ? dungeontrain$lockedSides.add(side) : dungeontrain$lockedSides.remove(side);
            page.dungeontrain$noteWidget().ifLeft(box -> {
                box.active = !locked;
                if (locked && box.isFocused()) box.setFocused(false);
                if (changed) box.refresh();
            });
        }
    }
}
