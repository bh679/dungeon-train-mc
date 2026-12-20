package games.brennan.dungeontrain.compat.photo.album;

import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.item.component.StackedPhotographs;
import io.github.mortuusars.exposure.world.item.component.album.AlbumContent;
import io.github.mortuusars.exposure.world.item.component.album.AlbumPage;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The walk that gives every photo a stack is or holds its kept picture. */
class StashPhotosMapTest {

    private static final String MARK = "marked";

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Paper stands in for Exposure's item: only the component matters. */
    private static ItemStack photo() {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, Frame.EMPTY);
        return stack;
    }

    private static Frame mark(Frame frame) {
        if (frame.extraData().getBoolean(MARK)) return frame;
        return frame.toMutable().updateExtraData(e -> e.putBoolean(MARK, true)).toImmutable();
    }

    private static ItemStack marked(ItemStack stack) {
        return StashPhotos.mapStack(stack, 0, StashPhotosMapTest::mark);
    }

    private static List<ItemStack> holders() {
        ItemStack stacked = new ItemStack(Items.PAPER);
        stacked.set(Exposure.DataComponents.STACKED_PHOTOGRAPHS, new StackedPhotographs(List.of(photo())));
        ItemStack album = new ItemStack(Items.BOOK);
        album.set(Exposure.DataComponents.ALBUM_CONTENT, new AlbumContent(List.of(new AlbumPage(photo(), "note"))));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(photo())));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(album.copy(), new ItemStack(Items.BREAD))));
        return List.of(photo(), stacked, album, bundle, box);
    }

    @Test
    void everyPhotoIsReachedWhateverHoldsIt() {
        for (ItemStack holder : holders()) {
            List<Boolean> seen = new ArrayList<>();
            StashPhotos.mapStack(marked(holder), 0, frame -> {
                seen.add(frame.extraData().getBoolean(MARK));
                return frame;
            });
            assertEquals(List.of(true), seen, () -> "in " + holder);
        }
    }

    @Test
    void aSecondPassChangesNothing() {
        for (ItemStack holder : holders()) {
            ItemStack once = marked(holder);
            assertSame(once, marked(once), () -> "in " + holder);
        }
    }
}
