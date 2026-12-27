package games.brennan.dungeontrain.compat.photo.album;

import games.brennan.dungeontrain.compat.photo.SharedPhotos;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.inventory.AlbumMenu;
import io.github.mortuusars.exposure.world.item.component.album.AlbumPage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.Optional;

/**
 * Someone else's photo in a player's album is credited to its photographer: when it is put on a
 * page the page's note becomes "Photo by Steve" ({@link AlbumCaptionText}) and the photo is tagged
 * {@link #TAG}. A tagged page's note cannot be changed, and the photo is shown to anyone who finds
 * the album ({@link PlayerAlbums#mayShare}). Pages from before the tag existed are left alone.
 */
public final class PhotoCredit {

    /** Frame extra-data key: the name the page's caption credits. */
    static final String TAG = "dt_album_credit";

    private PhotoCredit() {}

    /**
     * Who a photo should be credited to in {@code ownerName}'s album: the found photo's author, else
     * the photographer. Empty for the owner's own photo or when nobody is named.
     */
    static Optional<String> creditFor(String sharedAuthor, String photographer, String ownerName) {
        String name = sharedAuthor != null && !sharedAuthor.isBlank() ? sharedAuthor : photographer;
        if (name == null || name.isBlank()) return Optional.empty();
        String trimmed = name.trim();
        if (ownerName != null && trimmed.toLowerCase(Locale.ROOT).equals(ownerName.trim().toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }
        return Optional.of(trimmed);
    }

    /** Who {@code photograph} should be credited to in {@code ownerName}'s album, if anyone. */
    public static Optional<String> creditFor(ItemStack photograph, String ownerName) {
        Frame frame = frame(photograph);
        if (frame == null) return Optional.empty();
        return creditFor(frame.extraData().getString(SharedPhotos.SHARED_AUTHOR_KEY),
                frame.photographer().name(), ownerName);
    }

    /** The name a tagged photo's caption credits; empty for an untagged one. */
    public static Optional<String> credited(ItemStack photograph) {
        Frame frame = frame(photograph);
        if (frame == null) return Optional.empty();
        String name = frame.extraData().getString(TAG);
        return name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /** A copy of {@code photograph} tagged as credited to {@code name}. */
    public static ItemStack tagged(ItemStack photograph, String name) {
        return withFrame(photograph, frame -> frame.toMutable().updateExtraData(data -> data.putString(TAG, name)).toImmutable());
    }

    /** A copy of {@code photograph} without the tag (it went into its own photographer's album). */
    public static ItemStack untagged(ItemStack photograph) {
        if (credited(photograph).isEmpty()) return photograph;
        return withFrame(photograph, frame -> frame.toMutable().updateExtraData(data -> data.remove(TAG)).toImmutable());
    }

    // ---- on the album menu (server) ------------------------------------------------

    /**
     * A photograph just landed on (or left) page {@code pageIndex} of the player's own album.
     * Someone else's photo is tagged and captioned; the owner's own loses any tag; a credited photo
     * taken out ({@code hadCredit}: the menu remembers, because Exposure empties the page's stack
     * before it says so) takes its caption with it. Returns whether the page is credited now.
     */
    public static boolean onPageChanged(ServerPlayer player, AlbumMenu menu, int pageIndex, boolean hadCredit) {
        if (!AlbumOwnership.isOwnedBy(player.getInventory().getItem(menu.getAlbumSlot()), player.getUUID())) return false;
        AlbumPage page = menu.getPage(pageIndex).orElse(AlbumPage.EMPTY);
        ItemStack photo = page.photograph();
        if (photo.isEmpty()) {
            if (hadCredit) menu.updatePage(pageIndex, p -> p.setNote(""));
            return false;
        }
        Optional<String> credit = creditFor(photo, player.getGameProfile().getName());
        if (credit.isPresent()) {
            String caption = AlbumCaptionText.photoBy(player.clientInformation().language(), credit.get());
            ItemStack tagged = tagged(photo, credit.get());
            menu.updatePage(pageIndex, p -> p.setPhotograph(tagged).setNote(caption));
            return true;
        }
        if (credited(photo).isPresent()) {
            ItemStack plain = untagged(photo);
            menu.updatePage(pageIndex, p -> p.setPhotograph(plain));
        }
        return false;
    }

    /** Whether page {@code pageIndex} of {@code menu} holds a credited photo, so its note is locked. */
    public static boolean isLocked(AlbumMenu menu, int pageIndex) {
        return isLocked(menu.getPage(pageIndex));
    }

    /** Whether {@code page} holds a credited photo, so its note is locked. */
    public static boolean isLocked(Optional<AlbumPage> page) {
        return page.map(p -> credited(p.photograph()).isPresent()).orElse(false);
    }

    private static ItemStack withFrame(ItemStack photograph, java.util.function.UnaryOperator<Frame> change) {
        Frame frame = frame(photograph);
        if (frame == null) return photograph;
        ItemStack copy = photograph.copy();
        copy.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, change.apply(frame));
        return copy;
    }

    private static Frame frame(ItemStack photograph) {
        if (photograph == null || photograph.isEmpty()) return null;
        return photograph.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
    }
}
