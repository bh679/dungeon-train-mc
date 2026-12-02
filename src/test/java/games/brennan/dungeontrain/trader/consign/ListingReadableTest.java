package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.WritableBookContent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A buyer never pays for a listing whose item this world can't read back (it could never be collected). */
class ListingReadableTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    /** A blob written without {@link MarketWire#encode}'s read-back, as an older version could list it. */
    private static String rawBlob(ItemStack stack) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed((CompoundTag) stack.save(registries), out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static ItemStack unreadableBox() {
        List<Filterable<String>> pages = new ArrayList<>();
        for (int p = 0; p < 100; p++) pages.add(Filterable.passThrough("a".repeat(1024)));
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        book.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(pages));
        List<ItemStack> bundles = new ArrayList<>();
        for (int b = 0; b < 4; b++) {
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(Collections.nCopies(16, book)));
            bundles.add(bundle);
        }
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(bundles));
        return box;
    }

    @Test
    void anUnreadableListingIsRefused() throws IOException {
        String blob = rawBlob(unreadableBox());
        assertTrue(blob.length() <= MarketWire.MAX_BLOB_CHARS, "fits the lot cap, so only the read-back catches it");
        assertTrue(ConsignmentActions.unreadable(blob, registries));
    }

    @Test
    void aNormalListingIsNot() throws IOException {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 64))));
        assertFalse(ConsignmentActions.unreadable(rawBlob(box), registries));
    }

    @Test
    void noBlobYetIsLeftToTheMarket() {
        assertFalse(ConsignmentActions.unreadable(null, registries));
        assertFalse(ConsignmentActions.unreadable("", registries));
    }

    @Test
    void garbageIsRefused() {
        assertTrue(ConsignmentActions.unreadable("not-base64!!", registries));
    }
}
