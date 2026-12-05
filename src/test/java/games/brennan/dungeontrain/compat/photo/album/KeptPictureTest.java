package games.brennan.dungeontrain.compat.photo.album;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KeptPictureTest {

    private static final String A = "a".repeat(64);
    private static final String B = "0123456789abcdef".repeat(4);

    private static CompoundTag photo(String hash) {
        CompoundTag extra = new CompoundTag();
        extra.putString(KeptPicture.HASH_KEY, hash);
        CompoundTag frame = new CompoundTag();
        frame.put("extra_data", extra);
        CompoundTag components = new CompoundTag();
        components.put("exposure:photograph_frame", frame);
        CompoundTag stack = new CompoundTag();
        stack.putString("id", "exposure:photograph");
        stack.put("components", components);
        return stack;
    }

    @Test
    @DisplayName("finds notes in a stack inside a bundle inside a box, in a player or locker tag")
    void collectsNested() {
        ListTag bundle = new ListTag();
        bundle.add(photo(A));
        CompoundTag bundleStack = new CompoundTag();
        bundleStack.put("bundle_contents", bundle);
        ListTag box = new ListTag();
        box.add(bundleStack);
        box.add(photo(B));
        CompoundTag locker = new CompoundTag();
        CompoundTag partition = new CompoundTag();
        partition.put("Items", box);
        locker.put("normal", partition);

        Set<String> out = new HashSet<>();
        KeptPicture.collect(locker, out);
        assertEquals(Set.of(A, B), out);
    }

    @Test
    @DisplayName("ignores notes that are not a picture hash, and other keys holding hashes")
    void ignoresNonHashes() {
        CompoundTag tag = new CompoundTag();
        tag.put("p1", photo("not-a-hash"));
        tag.put("p2", photo(A.toUpperCase()));
        tag.putString("something_else", A);
        Set<String> out = new HashSet<>();
        KeptPicture.collect(tag, out);
        assertEquals(Set.of(), out);
    }
}
