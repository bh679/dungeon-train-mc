package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The pages the photo screens turn through: <i>Now</i>, the current set, then <i>Before</i>, one page for
 * each earlier set ({@link EarnedPhotoSets}), newest first. A page of old photos lists only photos that
 * exist, so it never says what a hidden tier asks for.
 */
final class EarnedPhotoPages {

    private static final String KEY = "gui.dungeontrain.earned_photos.page.";

    private EarnedPhotoPages() {}

    static EarnedPhotoAlbumScreen.Kind kindOf(ResourceLocation album) {
        if (EnchiridionAdvancements.isBiomeAlbum(album.getPath())) return EarnedPhotoAlbumScreen.Kind.BIOME;
        return EnchiridionAdvancements.isCountAlbum(album.getPath())
            ? EarnedPhotoAlbumScreen.Kind.COUNT : EarnedPhotoAlbumScreen.Kind.ENTITY;
    }

    private static Component now() {
        return Component.translatable(KEY + "now");
    }

    /** "Before", numbered (1 = the latest) when there is more than one such page. */
    private static Component before(int index, int of) {
        return of == 1 ? Component.translatable(KEY + "before") : Component.translatable(KEY + "before_n", index + 1);
    }

    /** {@code advancement}'s album: {@code slots} as the current page, then each earlier set's photos of it. */
    static List<EarnedPhotoAlbumScreen.Page> album(ResourceLocation advancement, List<EarnedPhotos.Entry> slots,
                                                   EarnedPhotoAlbumScreen.Kind kind) {
        List<List<EarnedPhotos.Entry>> earlier = new ArrayList<>();
        for (int set : EarnedPhotos.earlierSets()) {
            List<EarnedPhotos.Entry> photos = earlierEntries(advancement, set, kind);
            if (!photos.isEmpty()) earlier.add(photos);
        }
        List<EarnedPhotoAlbumScreen.Page> out = new ArrayList<>();
        out.add(new EarnedPhotoAlbumScreen.Page(now(), slots, kind, Map.of()));
        for (int i = 0; i < earlier.size(); i++) {
            out.add(new EarnedPhotoAlbumScreen.Page(before(i, earlier.size()), earlier.get(i), kind, Map.of()));
        }
        return List.copyOf(out);
    }

    /** Set {@code set}'s photos for {@code advancement}'s album, with those it borrows from another collection's. */
    private static List<EarnedPhotos.Entry> earlierEntries(ResourceLocation advancement, int set,
                                                           EarnedPhotoAlbumScreen.Kind kind) {
        List<EarnedPhotos.Entry> own = EarnedPhotos.entries(advancement, set);
        if (kind == EarnedPhotoAlbumScreen.Kind.COUNT) return EarnedPhotos.countSlots(own);
        ResourceLocation fallback = EarnedPhotos.fallbackAlbum(advancement);
        AdvancementHolder holder = fallback == null ? null : holder(advancement);
        if (holder == null) return own;
        Set<String> wanted = holder.value().criteria().keySet();
        return EarnedPhotos.withFallback(own, EarnedPhotos.albumEntries(fallback, set), id -> wanted.contains(id.toString()));
    }

    /** {@code advancement}'s own photo: the current one if {@code now}, then each earlier set's. */
    static List<EarnedPhotoScreen.Page> own(ResourceLocation advancement, boolean now) {
        List<Integer> sets = EarnedPhotos.earlierSets().stream().filter(set -> EarnedPhotos.has(advancement, set)).toList();
        List<EarnedPhotoScreen.Page> out = new ArrayList<>();
        if (now) out.add(new EarnedPhotoScreen.Page(now(), EarnedPhotos.file(advancement, EarnedPhotoSets.NOW)));
        for (int i = 0; i < sets.size(); i++) {
            out.add(new EarnedPhotoScreen.Page(before(i, sets.size()), EarnedPhotos.file(advancement, sets.get(i))));
        }
        return List.copyOf(out);
    }

    /** The latest photo an earlier set keeps for {@code advancement}, its own or its album's; {@code null} for none. */
    static Path latestEarlier(ResourceLocation advancement) {
        for (int set : EarnedPhotos.earlierSets()) {
            if (EarnedPhotos.has(advancement, set)) return EarnedPhotos.file(advancement, set);
            List<EarnedPhotos.Entry> album = EarnedPhotos.entries(advancement, set);
            if (!album.isEmpty()) return album.get(album.size() - 1).file();
        }
        return null;
    }

    /** Every advancement an earlier set keeps a photo for, its own or its album's. */
    static Set<ResourceLocation> withEarlier() {
        Set<ResourceLocation> out = new HashSet<>();
        for (int set : EarnedPhotos.earlierSets()) {
            for (String name : EarnedPhotos.kept(set)) {
                ResourceLocation own = EarnedPhotos.entryId(name);
                ResourceLocation album = own == null ? EarnedPhotos.entryId(name + ".png") : null;
                if (own != null) out.add(own);
                else if (album != null && !EarnedPhotos.albumEntries(album, set).isEmpty()) out.add(album);
            }
        }
        return Set.copyOf(out);
    }

    /**
     * Open every photo of every earlier set in one album, a page per set. The Darkroom tab hides until a
     * photo is earned again, so this is how its old photos are reached meanwhile. False when there are none.
     */
    static boolean openAllEarlier(Component title) {
        List<Integer> sets = EarnedPhotos.earlierSets();
        List<EarnedPhotoAlbumScreen.Page> found = new ArrayList<>();
        for (int set : sets) {
            EarnedPhotoAlbumScreen.Page page = everything(set);
            if (!page.entries().isEmpty()) found.add(page);
        }
        if (found.isEmpty()) return false;
        List<EarnedPhotoAlbumScreen.Page> pages = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            EarnedPhotoAlbumScreen.Page p = found.get(i);
            pages.add(new EarnedPhotoAlbumScreen.Page(before(i, found.size()), p.entries(), p.kind(), p.labels()));
        }
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.screen;
        mc.execute(() -> mc.setScreen(new EarnedPhotoAlbumScreen(parent, title, List.copyOf(pages))));
        return true;
    }

    /** Set {@code set} whole: each advancement's own photo under its title, then each album's. */
    private static EarnedPhotoAlbumScreen.Page everything(int set) {
        List<EarnedPhotos.Entry> entries = new ArrayList<>();
        Map<Path, Component> labels = new HashMap<>();
        List<ResourceLocation> albums = new ArrayList<>();
        for (String name : new TreeSet<>(EarnedPhotos.kept(set))) {
            ResourceLocation photo = EarnedPhotos.entryId(name);
            if (photo != null) {
                Path file = EarnedPhotos.file(photo, set);
                entries.add(new EarnedPhotos.Entry(photo, file));
                labels.put(file, titleOf(photo));
                continue;
            }
            ResourceLocation album = EarnedPhotos.entryId(name + ".png");
            if (album != null) albums.add(album);
        }
        for (ResourceLocation album : albums) {
            EarnedPhotoAlbumScreen.Kind kind = kindOf(album);
            List<EarnedPhotos.Entry> photos = EarnedPhotos.albumEntries(album, set);
            if (kind == EarnedPhotoAlbumScreen.Kind.COUNT) photos = EarnedPhotos.countSlots(photos);
            for (EarnedPhotos.Entry e : photos) {
                entries.add(e);
                labels.put(e.file(), EarnedPhotoAlbumScreen.nameOf(kind, e.id(), 0));
            }
        }
        return new EarnedPhotoAlbumScreen.Page(now(), List.copyOf(entries), EarnedPhotoAlbumScreen.Kind.COUNT, Map.copyOf(labels));
    }

    /**
     * An advancement's title. The server stops sending a hidden one once it is reset, so ours falls back to
     * its lang key.
     */
    private static Component titleOf(ResourceLocation id) {
        AdvancementHolder holder = holder(id);
        if (holder != null && holder.value().display().isPresent()) {
            return holder.value().display().map(DisplayInfo::getTitle).get();
        }
        if (!DungeonTrain.MOD_ID.equals(id.getNamespace())) return Component.literal(id.getPath());
        return Component.translatable(titleKey(id));
    }

    /** {@code dungeontrain:enchiridion/say_cheese} → {@code advancements.dungeontrain.enchiridion.say_cheese.title}. */
    static String titleKey(ResourceLocation id) {
        return "advancements." + id.getNamespace() + "." + id.getPath().replace('/', '.') + ".title";
    }

    private static AdvancementHolder holder(ResourceLocation id) {
        var connection = Minecraft.getInstance().getConnection();
        return connection == null ? null : connection.getAdvancements().get(id);
    }
}
