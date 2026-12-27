package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import games.brennan.dungeontrain.advancement.TerraOmnia;
import games.brennan.dungeontrain.compat.photo.PhotoPngCodec;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import io.github.mortuusars.exposure.ExposureClient;
import io.github.mortuusars.exposure.client.image.renderable.RenderableImage;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import io.github.mortuusars.exposure.world.level.storage.RequestedPalettedExposure;
import io.github.mortuusars.exposure.client.render.photograph.PhotographStyle;
import io.github.mortuusars.exposure.client.render.photograph.PhotographStyles;
import io.github.mortuusars.exposure.world.photograph.PhotographType;
import com.mojang.blaze3d.platform.NativeImage;
import games.brennan.dungeontrain.discord.PhotoPaperComposite;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The photo behind each Enchiridion camera advancement, kept on this computer.
 *
 * <p>When the server reports an earn ({@code EarnedPhotoPacket}), the image is fetched from Exposure by
 * id and written as a PNG to {@code <gameDir>/dungeontrain/user/advancement-photos/}. Exposure keeps its
 * images per world, while DT carries earned advancements across worlds, so the copy here is what lets
 * the photo follow the advancement. Clicking an earned advancement with a photo opens
 * {@link EarnedPhotoScreen}; its tooltip shows a small print ({@link EarnedPhotoThumbnails}). All access is on the client thread.</p>
 *
 * <p>An advancement reset puts every photo away as an earlier set and starts a new one ({@link #startNewSet},
 * {@link EarnedPhotoSets}); the pages of old photos are built in {@link EarnedPhotoPages}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EarnedPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String DIR = "advancement-photos";
    /** How long to keep asking Exposure for an image that is still on its way (it uploads after the shot). */
    private static final int FETCH_TIMEOUT_TICKS = 20 * 30;

    /** How often to ask again while the image is on its way, and how long before the first ask. */
    private static final int RETRY_TICKS = 20;

    /** Where a photo goes: an advancement's own photo ({@code entry} empty), or one entry of its album. */
    record Slot(ResourceLocation advancement, String entry, int set) {}

    record Pending(String exposureId, ResourceLocation type, int ticksLeft, int nextTry) {}

    private static final Map<Slot, Pending> PENDING = new LinkedHashMap<>();

    /** One slot of an album: the entity or biome id it was logged for, and its file — both null while missing. */
    public record Entry(ResourceLocation id, Path file) {}

    private EarnedPhotos() {}

    /**
     * The server says {@code advancement} was earned with this photo, printed on {@code type}'s paper:
     * fetch it and keep a copy, laid on that paper the way the game draws the print.
     */
    public static void capture(ResourceLocation advancement, String exposureId, ResourceLocation type, String entry) {
        if (advancement == null || exposureId == null || exposureId.isBlank()) return;
        ResourceLocation album = entry == null || entry.isEmpty() ? null : albumOf(advancement);
        if (album != null && EnchiridionAdvancements.isBiomeAlbum(album.getPath())) PHOTOGRAPHED_BIOMES.add(entry);
        if (album != null && EnchiridionAdvancements.isCountAlbum(album.getPath())) countLogged(album.getPath(), entry);
        PENDING.put(new Slot(advancement, entry == null ? "" : entry, EarnedPhotoSets.NOW),
                new Pending(exposureId, type, FETCH_TIMEOUT_TICKS, RETRY_TICKS));
    }

    /**
     * The server says this player reset their advancements: put every photo away as an earlier set, with any
     * still arriving from Exposure to follow it there.
     */
    public static void startNewSet() {
        int set = EarnedPhotoSets.archive(root(), !PENDING.isEmpty());
        if (set != EarnedPhotoSets.NOW) {
            Map<Slot, Pending> arriving = new LinkedHashMap<>(PENDING);
            PENDING.clear();
            arriving.forEach((slot, p) -> PENDING.put(slot.set() == EarnedPhotoSets.NOW
                ? new Slot(slot.advancement(), slot.entry(), set) : slot, p));
        }
        KEPT.clear();
        ALBUMS.clear();
        earlierSets = null;
        EarnedPhotoThumbnails.forgetAll();
        PhotoAlbumReportClient.sendEarlier();
    }

    /** The folder every photo set lives under. */
    static Path root() {
        return PlayerDataPaths.dir(PlayerDataPaths.USER).resolve(DIR);
    }

    /** The earlier sets' numbers, newest first; read once. */
    static List<Integer> earlierSets() {
        if (earlierSets == null) earlierSets = EarnedPhotoSets.earlier(root());
        return earlierSets;
    }

    private static List<Integer> earlierSets;

    /** File names each set keeps, read once — {@link #has} runs every frame a tooltip is hovered. */
    private static final Map<Integer, Set<String>> KEPT = new java.util.HashMap<>();

    /** Whether set {@code set} keeps a photo for {@code advancement}. */
    static boolean has(ResourceLocation advancement, int set) {
        return advancement != null && kept(set).contains(fileName(advancement));
    }

    static Set<String> kept(int set) {
        return KEPT.computeIfAbsent(set, n -> {
            Set<String> names = new java.util.HashSet<>();
            Path dir = EarnedPhotoSets.dir(root(), n);
            if (Files.isDirectory(dir)) {
                try (var files = Files.list(dir)) {
                    files.forEach(f -> names.add(f.getFileName().toString()));
                } catch (IOException e) {
                    LOGGER.warn("[DungeonTrain] Couldn't list advancement photos: {}", e.toString());
                }
            }
            return names;
        });
    }

    /** The album {@code advancement} shows, or {@code null} for an advancement with one photo. */
    static ResourceLocation albumOf(ResourceLocation advancement) {
        if (advancement == null || !DungeonTrain.MOD_ID.equals(advancement.getNamespace())) return null;
        String album = EnchiridionAdvancements.albumOf(advancement.getPath());
        return album == null ? null : ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, album);
    }

    /** {@code advancement}'s album entries in the current set, oldest first; empty when it has no album or nothing logged yet. */
    public static List<Entry> entries(ResourceLocation advancement) {
        return entries(advancement, EarnedPhotoSets.NOW);
    }

    /** {@code advancement}'s album entries in set {@code set}, oldest first. */
    static List<Entry> entries(ResourceLocation advancement, int set) {
        ResourceLocation album = albumOf(advancement);
        return album == null ? List.of() : albumEntries(album, set);
    }

    static List<Entry> albumEntries(ResourceLocation album, int set) {
        return ALBUMS.computeIfAbsent(new AlbumKey(album, set), EarnedPhotos::listAlbum);
    }

    private record AlbumKey(ResourceLocation album, int set) {}

    /** Album listings, read once each — the tooltip asks every frame it is hovered. */
    private static final Map<AlbumKey, List<Entry>> ALBUMS = new java.util.HashMap<>();

    private static List<Entry> listAlbum(AlbumKey key) {
        ResourceLocation album = key.album();
        Path dir = albumDir(album, key.set());
        if (!Files.isDirectory(dir)) return List.of();
        List<Path> files = new ArrayList<>();
        try (var listing = Files.list(dir)) {
            listing.filter(f -> f.getFileName().toString().endsWith(".png")).forEach(files::add);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't list the album {}: {}", album, e.toString());
        }
        files.sort(java.util.Comparator.comparingLong(EarnedPhotos::modified));
        List<Entry> out = new ArrayList<>(files.size());
        for (Path f : files) {
            ResourceLocation id = entryId(f.getFileName().toString());
            if (id != null) out.add(new Entry(id, f));
        }
        return List.copyOf(out);
    }

    /**
     * The album entries this run's progress backs: an animal or mob counts once its criterion is ticked,
     * a biome once this world's photographed set has it, a counted photo while its number is within this
     * world's count for its category (a later run reaching that number overwrites it). The album folder outlives worlds (and Free Play
     * runs, which never carry progress over), so a photo from a run that no longer counts stays hidden
     * until the subject is photographed again here.
     */
    public static List<Entry> visibleEntries(ResourceLocation advancement, AdvancementProgress progress) {
        List<Entry> own = ownVisibleEntries(advancement, progress);
        ResourceLocation fallback = fallbackAlbum(advancement);
        if (fallback == null || progress == null) return own;
        return withFallback(own, entries(fallback), id -> isTicked(progress, id));
    }

    /**
     * {@code own}, plus a {@code fallback} photo for each ticked entry {@code own} has none of — a mob that
     * reached Family Photo or Skeleton Crew from Most Wanted brings no photo of its own. Its own photo always wins.
     */
    static List<Entry> withFallback(List<Entry> own, List<Entry> fallback,
                                    java.util.function.Predicate<ResourceLocation> ticked) {
        Set<ResourceLocation> have = new java.util.HashSet<>();
        own.forEach(e -> have.add(e.id()));
        List<Entry> out = new ArrayList<>(own);
        for (Entry e : fallback) {
            if (have.add(e.id()) && ticked.test(e.id())) out.add(e);
        }
        return out.size() == own.size() ? own : List.copyOf(out);
    }

    /** The album a collection borrows a missing photo from ({@link EnchiridionAdvancements#photoFallbackAlbum}). */
    static ResourceLocation fallbackAlbum(ResourceLocation advancement) {
        if (advancement == null || !DungeonTrain.MOD_ID.equals(advancement.getNamespace())) return null;
        String path = EnchiridionAdvancements.photoFallbackAlbum(advancement.getPath());
        return path == null ? null : ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path);
    }

    private static boolean isTicked(AdvancementProgress progress, ResourceLocation id) {
        var criterion = progress == null ? null : progress.getCriterion(id.toString());
        return criterion != null && criterion.isDone();
    }

    private static List<Entry> ownVisibleEntries(ResourceLocation advancement, AdvancementProgress progress) {
        List<Entry> all = entries(advancement);
        if (all.isEmpty()) return all;
        String album = albumOf(advancement).getPath();
        boolean biomes = EnchiridionAdvancements.isBiomeAlbum(album);
        String category = EnchiridionAdvancements.countCategoryOf(album);
        List<Entry> out = new ArrayList<>(all.size());
        for (Entry e : all) {
            boolean counts;
            if (category != null) {
                int n = EnchiridionAdvancements.countEntryNumber(e.id().getPath());
                counts = n >= 1 && n <= PHOTO_COUNTS.getOrDefault(category, 0);
            } else {
                counts = biomes ? PHOTOGRAPHED_BIOMES.contains(e.id().toString()) : isTicked(progress, e.id());
            }
            if (counts) out.add(e);
        }
        return out;
    }

    /** Biomes photographed in this world, from the server ({@code PhotoBiomesPacket}) plus each new one logged. */
    private static final java.util.Set<String> PHOTOGRAPHED_BIOMES = new java.util.HashSet<>();

    /** The server's photographed-biome set for this world — sent on join and respawn. */
    public static void setPhotographedBiomes(List<String> biomes) {
        PHOTOGRAPHED_BIOMES.clear();
        PHOTOGRAPHED_BIOMES.addAll(biomes);
    }

    /** Photos counted per category in this world, from the server ({@code PhotoBiomesPacket}) plus each one logged. */
    private static final Map<String, Integer> PHOTO_COUNTS = new java.util.HashMap<>();

    /** The server's photo counts for this world — sent on join and respawn. */
    public static void setPhotoCounts(Map<String, Integer> counts) {
        PHOTO_COUNTS.clear();
        PHOTO_COUNTS.putAll(counts);
    }

    /** A counted photo arrived for {@code album}: this world's count is at least its number now. */
    private static void countLogged(String album, String entry) {
        String category = EnchiridionAdvancements.countCategoryOf(album);
        ResourceLocation id = ResourceLocation.tryParse(entry);
        if (category == null || id == null) return;
        int n = EnchiridionAdvancements.countEntryNumber(id.getPath());
        if (n > 0) PHOTO_COUNTS.merge(category, n, Math::max);
    }

    /**
     * The picture for {@code advancement}'s tooltip: its own photo once earned, else the album's latest that
     * counts. One with no photo in the current set shows its latest from before a reset, earned or not.
     */
    public static Path thumbnail(ResourceLocation advancement, AdvancementProgress progress) {
        boolean earned = progress != null && progress.isDone();
        if (earned && has(advancement, EarnedPhotoSets.NOW)) return file(advancement, EarnedPhotoSets.NOW);
        List<Entry> album = visibleEntries(advancement, progress);
        if (!album.isEmpty()) return album.get(album.size() - 1).file();
        return EarnedPhotoPages.latestEarlier(advancement);
    }

    /**
     * Open what {@code advancement} has kept: the current set first, then a page for each earlier set holding
     * any. A collection always opens its album — every slot it asks for, photographed or still missing —
     * earned or not; anything else opens its own photo once earned. Returns whether anything opened.
     *
     * @param earlierAlone open even when only an earlier set has a photo
     */
    public static boolean tryOpen(ResourceLocation advancement, net.minecraft.network.chat.Component title,
                                  AdvancementProgress progress, boolean earlierAlone) {
        ResourceLocation album = albumOf(advancement);
        if (album == null) return openOwn(advancement, title, progress, earlierAlone);
        EarnedPhotoAlbumScreen.Kind kind = EarnedPhotoPages.kindOf(album);
        List<Entry> slots = albumSlots(advancement, progress, kind);
        // A count album with nothing kept yet (photos from before albums) falls back to the tier's own photo.
        if (kind == EarnedPhotoAlbumScreen.Kind.COUNT && slots.isEmpty()
                && openOwn(advancement, title, progress, false)) return true;
        List<EarnedPhotoAlbumScreen.Page> pages = EarnedPhotoPages.album(advancement, slots, kind);
        if (kind == EarnedPhotoAlbumScreen.Kind.COUNT && slots.isEmpty() && pages.size() == 1) return false;
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.screen;
        mc.execute(() -> mc.setScreen(new EarnedPhotoAlbumScreen(parent, title, pages)));
        return true;
    }

    /** Open {@code advancement}'s own photo, one page per set that has it; false when there is none. */
    private static boolean openOwn(ResourceLocation advancement, net.minecraft.network.chat.Component title,
                                   AdvancementProgress progress, boolean earlierAlone) {
        boolean now = progress != null && progress.isDone() && has(advancement, EarnedPhotoSets.NOW);
        if (!now && !earlierAlone) return false;
        List<EarnedPhotoScreen.Page> pages = EarnedPhotoPages.own(advancement, now);
        if (pages.isEmpty()) return false;
        Minecraft mc = Minecraft.getInstance();
        Screen parent = mc.screen;
        mc.execute(() -> mc.setScreen(new EarnedPhotoScreen(parent, title, pages)));
        return true;
    }

    /**
     * Every slot of {@code advancement}'s album: the photos this run counts, then an empty slot
     * ({@code file} null) for each still missing. A creature collection lists its criteria in order; a
     * biome tier asks for its target number, Coffee Table Book for every biome there is. A count tier
     * lists only the photos kept, never its missing ones ({@link #countSlots}).
     */
    static List<Entry> albumSlots(ResourceLocation advancement, AdvancementProgress progress,
                                  EarnedPhotoAlbumScreen.Kind kind) {
        List<Entry> visible = visibleEntries(advancement, progress);
        List<Entry> out = new ArrayList<>();
        if (kind == EarnedPhotoAlbumScreen.Kind.COUNT) return countSlots(visible);
        if (kind == EarnedPhotoAlbumScreen.Kind.BIOME) {
            Set<ResourceLocation> every = everyBiome(advancement);
            for (Entry e : visible) if (every == null || every.contains(e.id())) out.add(e);
            int target = every != null ? every.size() : biomeTarget(advancement);
            for (int i = out.size(); i < target; i++) out.add(new Entry(null, null));
            return out;
        }
        Map<String, Entry> byId = new LinkedHashMap<>();
        visible.forEach(e -> byId.put(e.id().toString(), e));
        var connection = Minecraft.getInstance().getConnection();
        var holder = connection == null ? null : connection.getAdvancements().get(advancement);
        if (holder == null) return visible;
        for (List<String> group : holder.value().requirements().requirements()) {
            for (String criterion : group) {
                ResourceLocation id = ResourceLocation.tryParse(criterion);
                out.add(slot(byId.get(criterion), id, id != null && isTicked(progress, id)));
            }
        }
        return out;
    }

    /**
     * One creature slot: its photo when one is kept; a ticked entry with no photo anywhere keeps its name over
     * an empty frame; only an entry still to earn hides as "???" ({@code id} null).
     */
    static Entry slot(Entry photo, ResourceLocation id, boolean ticked) {
        if (photo != null) return photo;
        return new Entry(ticked ? id : null, null);
    }

    /**
     * Only the photos kept, in the order they were counted — no empty slots, so a count album never
     * gives away how many photos its hidden tiers ask for.
     */
    static List<Entry> countSlots(List<Entry> visible) {
        List<Entry> out = new ArrayList<>(visible);
        out.sort(java.util.Comparator.comparingInt(e -> EnchiridionAdvancements.countEntryNumber(e.id().getPath())));
        return out;
    }

    private static int biomeTarget(ResourceLocation advancement) {
        Integer target = EnchiridionAdvancements.BIOME_TIER_TARGETS.get(advancement.getPath());
        return target != null ? target : 0;
    }

    /**
     * Coffee Table Book's biomes: the ones Terra Omnia asks for ({@link TerraOmnia#ordered}), so a biome no
     * rider can reach never holds a slot. {@code null} for a biome tier with a target number instead.
     */
    private static Set<ResourceLocation> everyBiome(ResourceLocation advancement) {
        if (EnchiridionAdvancements.BIOME_TIER_TARGETS.containsKey(advancement.getPath())) return null;
        var level = Minecraft.getInstance().level;
        return level == null ? Set.of()
                : TerraOmnia.ordered(level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME)).keySet();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        List<Slot> done = new ArrayList<>();
        Map<Photo, List<Slot>> ready = new LinkedHashMap<>();
        for (Map.Entry<Slot, Pending> e : new ArrayList<>(PENDING.entrySet())) {
            Pending p = e.getValue();
            if (p.ticksLeft() <= 1) {
                LOGGER.warn("[DungeonTrain] Photo {} for {} never arrived; none kept.", p.exposureId(), e.getKey());
                done.add(e.getKey());
                continue;
            }
            if (p.nextTry() > 0) {
                PENDING.put(e.getKey(), new Pending(p.exposureId(), p.type(), p.ticksLeft() - 1, p.nextTry() - 1));
                continue;
            }
            ready.computeIfAbsent(photoOf(p), k -> new ArrayList<>()).add(e.getKey());
        }
        for (Map.Entry<Photo, List<Slot>> group : ready.entrySet()) {
            // One photo may back several advancements at once: it is read and encoded once for all of them.
            if (tryKeep(group.getKey(), group.getValue())) {
                done.addAll(group.getValue());
                continue;
            }
            for (Slot slot : group.getValue()) {
                Pending p = PENDING.get(slot);
                PENDING.put(slot, new Pending(p.exposureId(), p.type(), p.ticksLeft() - 1, RETRY_TICKS));
            }
        }
        done.forEach(PENDING::remove);
    }

    /** One exposure on one paper: the unit of work, however many slots want it. */
    record Photo(String exposureId, ResourceLocation type) {}

    /** The photo a pending slot waits for; two slots earned by one shot share it. */
    static Photo photoOf(Pending pending) {
        return new Photo(pending.exposureId(), pending.type() == null ? PhotographType.REGULAR.id() : pending.type());
    }

    /** The pixels read off the render thread, ready to lay on paper and encode anywhere. */
    private record Picture(int width, int height, int[] argb, Optional<int[]> paper) {}

    /**
     * Try to read the image and hand it off to be kept for every slot in {@code slots}; false while it
     * isn't there yet. The shot reaches the server a moment after the advancement is earned, so an
     * early ask comes back "not found" — Exposure caches that answer, so it is cleared before the next
     * ask. Only the read touches Exposure's caches, so only the read runs here, on the render thread;
     * laying the picture on its paper, encoding the PNG and writing it took a few hundred milliseconds a
     * frame and now run in the background.
     */
    private static boolean tryKeep(Photo photo, List<Slot> slots) {
        Picture picture;
        try {
            picture = read(photo);
        } catch (RuntimeException ex) {
            LOGGER.warn("[DungeonTrain] Couldn't read the photo {} yet: {}", photo.exposureId(), ex.toString());
            return false;
        }
        if (picture == null) return false;
        List<Slot> copy = List.copyOf(slots);
        Util.backgroundExecutor().execute(() -> keepInBackground(photo, picture, copy));
        return true;
    }

    /** The styled pixels and paper for {@code photo}, or {@code null} while Exposure has no image yet. */
    private static Picture read(Photo photo) {
        String exposureId = photo.exposureId();
        RequestedPalettedExposure requested = ExposureClient.exposureStore().getOrRequest(exposureId);
        if (requested.isError()) {
            ExposureClient.exposureStore().refresh(exposureId);
            ExposureClient.renderedExposures().clearCacheOf(exposureId);
            return null;
        }
        if (requested.getData().isEmpty()) return null;
        Frame frame = Frame.create().setIdentifier(ExposureIdentifier.id(exposureId)).toImmutable();
        RenderableImage image = ExposureClient.renderedExposures().getOrCreate(frame);
        if (image == RenderableImage.MISSING) {
            ExposureClient.renderedExposures().clearCacheOf(exposureId);
            return null;
        }
        if (image.isEmpty() || image.width() <= 0 || image.height() <= 0) return null;
        ResourceLocation type = photo.type();
        PhotographStyle style = PhotographStyles.get(new PhotographType(type == null ? PhotographType.REGULAR.id() : type));
        RenderableImage styled = style.process(image);
        int w = styled.width(), h = styled.height();
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) argb[y * w + x] = styled.getPixelARGB(x, y) | 0xFF000000;
        }
        return new Picture(w, h, argb, paper(style.paperTexture()));
    }

    /** Off the render thread: lay the picture on its paper, encode it once, write it for every slot. */
    private static void keepInBackground(Photo photo, Picture picture, List<Slot> slots) {
        Minecraft mc = Minecraft.getInstance();
        try {
            int w = picture.width(), h = picture.height();
            int[] argb = picture.argb();
            if (picture.paper().isPresent()) {
                PhotoPaperComposite.Composite print = PhotoPaperComposite.compose(picture.paper().get(), argb, w, h);
                w = print.width();
                h = print.height();
                argb = print.argb();
            }
            byte[] png = PhotoPngCodec.encodeArgb(w, h, argb);
            List<Slot> written = new ArrayList<>(slots.size());
            for (Slot slot : slots) {
                Path target = fileOf(slot);
                if (target == null) continue;
                Files.createDirectories(target.getParent());
                Files.write(target, png);
                written.add(slot);
            }
            int width = w, height = h;
            mc.execute(() -> noteKept(photo.exposureId(), width, height, written));
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("[DungeonTrain] Couldn't keep the photo {} for {}: {}", photo.exposureId(), slots, ex.toString());
        }
    }

    /** Back on the client thread: the listings and thumbnails learn about each file written. */
    private static void noteKept(String exposureId, int w, int h, List<Slot> written) {
        for (Slot slot : written) {
            ResourceLocation advancement = slot.advancement();
            Path target = fileOf(slot);
            // A folder made by an album's first photo counts too: the album of old photos lists them.
            if (slot.entry().isEmpty()) kept(slot.set()).add(fileName(advancement));
            else {
                KEPT.remove(slot.set());
                ALBUMS.remove(new AlbumKey(albumOf(advancement), slot.set()));
            }
            EarnedPhotoThumbnails.forget(target);
            LOGGER.info("[DungeonTrain] Kept photo {} ({}x{}) for {}{}", exposureId, w, h, advancement,
                    slot.entry().isEmpty() ? "" : " [" + slot.entry() + "]");
        }
        // One that was still arriving at the reset.
        if (written.stream().anyMatch(slot -> slot.set() != EarnedPhotoSets.NOW)) PhotoAlbumReportClient.sendEarlier();
    }

    /** The paper texture, {@code PAPER_SIZE²} ARGB, from the resource packs; empty when it can't be read. */
    private static Optional<int[]> paper(ResourceLocation texture) {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(texture);
             NativeImage image = NativeImage.read(in)) {
            int size = PhotoPaperComposite.PAPER_SIZE;
            if (image.getWidth() != size || image.getHeight() != size) return Optional.empty();
            int[] argb = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) argb[y * size + x] = abgrToArgb(image.getPixelRGBA(x, y));
            }
            return Optional.of(argb);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read photo paper {}: {}", texture, e.toString());
            return Optional.empty();
        }
    }

    /** {@link NativeImage} stores ABGR; the compositor works in ARGB. */
    private static int abgrToArgb(int abgr) {
        return (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
    }

    /** Where {@code slot}'s photo is kept, or {@code null} for an entry with no album / a bad id. */
    private static Path fileOf(Slot slot) {
        return slot.entry().isEmpty() ? file(slot.advancement(), slot.set())
            : entryFile(slot.advancement(), slot.entry(), slot.set());
    }

    static Path file(ResourceLocation advancement, int set) {
        return EarnedPhotoSets.dir(root(), set).resolve(fileName(advancement));
    }

    /** {@code dungeontrain:enchiridion/say_cheese} → {@code dungeontrain__enchiridion.say_cheese.png}. */
    static String fileName(ResourceLocation advancement) {
        return advancement.getNamespace() + "__" + advancement.getPath().replace('/', '.') + ".png";
    }

    /** The folder an album's entries live in, beside the advancement photos. */
    static Path albumDir(ResourceLocation album, int set) {
        String name = fileName(album);
        return EarnedPhotoSets.dir(root(), set).resolve(name.substring(0, name.length() - 4));
    }

    /** Where {@code entry} of {@code advancement}'s album is kept, or {@code null} for no album / a bad id. */
    static Path entryFile(ResourceLocation advancement, String entry, int set) {
        ResourceLocation album = albumOf(advancement);
        ResourceLocation id = ResourceLocation.tryParse(entry);
        if (album == null || id == null) return null;
        return albumDir(album, set).resolve(fileName(id));
    }

    /** The entity or biome id an album file was kept for: the reverse of {@link #fileName}. */
    static ResourceLocation entryId(String fileName) {
        if (!fileName.endsWith(".png")) return null;
        String stem = fileName.substring(0, fileName.length() - 4);
        int split = stem.indexOf("__");
        if (split <= 0) return null;
        return ResourceLocation.tryBuild(stem.substring(0, split), stem.substring(split + 2).replace('.', '/'));
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }
}
