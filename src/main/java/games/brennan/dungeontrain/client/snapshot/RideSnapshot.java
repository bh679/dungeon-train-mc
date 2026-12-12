package games.brennan.dungeontrain.client.snapshot;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * One captured third-person ride photo for the death screen.
 *
 * <p>Identity-keyed: no {@code equals}/{@code hashCode} override, so every capture is a distinct
 * object — matching the {@code IdentityHashMap}/{@code ==} that {@link DeathBackgroundAssigner}
 * relies on. The descriptive fields ({@code tag}, {@code width}, {@code height},
 * {@code createdTick}) are immutable.</p>
 *
 * <p>Only the <b>backing resource handle</b> is mutable (the texture lifecycle was already
 * mutable, owned by {@link RideSnapshotGallery}): a shot is either</p>
 * <ul>
 *   <li><b>in memory</b> — holds the live {@link DynamicTexture} and its registered
 *       {@link ResourceLocation}; or</li>
 *   <li><b>on disk</b> — holds a {@link Path}; its texture has been released to free VRAM/RAM.
 *       {@link #texture()} lazily reloads it from disk on demand (at the death screen) and caches
 *       the result.</li>
 * </ul>
 */
public final class RideSnapshot {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final SnapshotTag tag;
    private final SnapshotMeta meta;
    private final int width;
    private final int height;
    private final long createdTick;
    /** Stable client-generated id (dashless UUID) that travels with the photo to the relay so a later
     *  gallery "Save" can address this exact uploaded row (see {@code ShotSavedClient}). */
    private final String photoId = java.util.UUID.randomUUID().toString().replace("-", "");

    // ── mutable backing (single client thread; see RideSnapshotGallery) ──
    private DynamicTexture liveTexture;   // non-null while in memory (or after a lazy disk reload)
    private ResourceLocation textureId;   // registered id for liveTexture; null once released without a reload
    private Path diskPath;                 // non-null once flushed to disk
    private boolean loadFailed;            // a disk reload that failed — don't retry every frame
    private CompletableFuture<NativeImage> preload; // off-thread disk decode awaiting its GPU upload in texture()
    /** Background PNG write of a pixel copy; the texture stays live until it lands (see {@link #startFlush}). */
    private final OffloadWrite<Path> write = new OffloadWrite<>();
    private int failedWrites;              // background writes that failed; see OffloadOrder

    /** Live (in-memory) capture: keeps the {@link DynamicTexture} so its pixels can be flushed later. */
    public RideSnapshot(DynamicTexture texture, ResourceLocation textureId,
                        SnapshotTag tag, SnapshotMeta meta, int width, int height, long createdTick) {
        this.liveTexture = texture;
        this.textureId = textureId;
        this.tag = tag;
        this.meta = meta == null ? SnapshotMeta.EMPTY : meta;
        this.width = width;
        this.height = height;
        this.createdTick = createdTick;
    }

    /** A photo already on disk (carried through a nap): no texture until {@link #texture()} loads it. */
    public static RideSnapshot onDisk(Path diskPath, SnapshotTag tag, SnapshotMeta meta, int width, int height, long createdTick) {
        RideSnapshot shot = new RideSnapshot(null, null, tag, meta, width, height, createdTick);
        shot.diskPath = diskPath;
        return shot;
    }

    /** Id-only capture (no live texture handle) — used by tests and any caller that won't flush. */
    public RideSnapshot(ResourceLocation textureId, SnapshotTag tag, int width, int height, long createdTick) {
        this(null, textureId, tag, SnapshotMeta.EMPTY, width, height, createdTick);
    }

    public SnapshotTag tag() { return tag; }

    /** Stable client-generated id (dashless UUID) uploaded with this photo; keys the relay "user-saved" mark. */
    public String photoId() { return photoId; }

    /** Per-photo context (biome/band/difficulty/cart) sampled at capture; never null. */
    public SnapshotMeta meta() { return meta; }
    public int width() { return width; }
    public int height() { return height; }
    public long createdTick() { return createdTick; }

    /** Width / height; falls back to 16:9 if height is degenerate. */
    public float aspect() {
        return height <= 0 ? 16.0f / 9.0f : (float) width / (float) height;
    }

    /** Already offloaded to disk (its in-run texture released)? */
    public boolean isFlushed() {
        return diskPath != null;
    }

    /**
     * The offload cache file backing this photo, or {@code null} if it was never flushed to disk.
     * Lets a consumer (e.g. the gallery's save-to-{@code screenshots/}) copy the existing PNG
     * instead of re-reading the released texture.
     */
    public Path diskPath() {
        return diskPath;
    }

    /** In memory, holding a live texture, not flushed and not being written: a candidate for offloading. */
    public boolean isInMemoryUnflushed() {
        return diskPath == null && liveTexture != null && !write.isRunning();
    }

    /** Background disk writes of this photo that failed; the gallery stops at {@link OffloadOrder#MAX_FAILURES}. */
    public int writeFailures() {
        return failedWrites;
    }

    /** A background disk write has been started and not yet collected by {@link #completeFlush()}. */
    public boolean isWriting() {
        return write.isRunning();
    }

    /**
     * JPEG-encode this photo for sending off the client (e.g. the Discord death report's ride-photo
     * image), bounded to {@code maxBytes} so it fits the destination packet's cap. Local storage
     * (disk/gallery) stays lossless PNG; this re-encodes to JPEG only for the network hop. The encoder
     * steps quality down and, for a hi-res (DH+shaders/Fabulous) shot, shrinks the frame if needed to
     * land under budget. Lazily reloads a released shot via {@link #texture()}. Returns {@code null}
     * when no pixels are available or encoding fails — callers fall back to no/other image. Runs on the
     * client thread, only on the rare "send this run's photo" event (once per death / echo encounter).
     */
    public byte[] photoBytes(int maxBytes) {
        try {
            NativeImage px;
            if (diskPath != null) {
                px = RideSnapshotDisk.read(diskPath);
                if (px == null) return null;
                try {
                    return SnapshotJpegEncoder.encode(px, maxBytes);
                } finally {
                    px.close();
                }
            }
            if (liveTexture == null) texture(); // lazy reload if the texture was released
            if (liveTexture == null) return null;
            px = liveTexture.getPixels();
            return px == null ? null : SnapshotJpegEncoder.encode(px, maxBytes);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot JPEG encode failed", e);
            return null;
        }
    }

    /**
     * {@link #photoBytes(int)} without blocking the client thread: the PNG decode and the JPEG encode
     * (a per-pixel copy plus a quality ladder — hundreds of ms for a full-size shot) run on
     * {@code worker}. An in-memory shot's pixels belong to its live texture, so they are copied here
     * first (a memcpy) and the worker encodes the copy it owns. Completes with {@code null} when there
     * are no pixels or the encode fails, exactly like the blocking form. Client thread only.
     */
    public CompletableFuture<byte[]> photoBytesAsync(int maxBytes, Executor worker) {
        Path path = diskPath;
        if (path != null) {
            return CompletableFuture.supplyAsync(() -> encodeOwned(RideSnapshotDisk.read(path), maxBytes), worker);
        }
        NativeImage px = liveTexture != null ? liveTexture.getPixels() : null;
        if (px == null) return CompletableFuture.completedFuture(null);
        NativeImage copy;
        try {
            copy = new NativeImage(px.format(), px.getWidth(), px.getHeight(), false);
            copy.copyFrom(px);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot pixel copy failed", e);
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> encodeOwned(copy, maxBytes), worker);
    }

    /** JPEG-encode an image this call owns, closing it afterwards; {@code null} in → {@code null} out. */
    private static byte[] encodeOwned(NativeImage img, int maxBytes) {
        if (img == null) return null;
        try {
            return SnapshotJpegEncoder.encode(img, maxBytes);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot JPEG encode failed", e);
            return null;
        } finally {
            img.close();
        }
    }

    /**
     * Start decoding a disk-backed shot's PNG on {@code worker} so the {@link #texture()} call that
     * follows only has the GPU upload left to do. No-op when the texture is already live, the shot
     * was never flushed, a reload already failed, or a preload is in flight. Client thread only.
     */
    public void preloadAsync(Executor worker) {
        if (textureId != null || diskPath == null || loadFailed || preload != null) return;
        Path path = diskPath;
        preload = CompletableFuture.supplyAsync(() -> RideSnapshotDisk.read(path), worker);
    }

    /** True when the texture is uploaded and {@link #texture()} just returns its id. */
    public boolean isTextureLive() {
        return textureId != null;
    }

    /** True when {@link #texture()} would not have to wait on (or start) a disk decode. */
    public boolean isTextureReady() {
        return textureId != null || diskPath == null || loadFailed || (preload != null && preload.isDone());
    }

    /**
     * The texture to blit. Returns the live id when in memory; when flushed, lazily reloads the PNG
     * into a fresh {@link DynamicTexture} (caching success <em>and</em> failure so it never retries
     * every frame). Returns {@code null} when there is nothing to draw (load failed, or it never had
     * a texture) — the death screen paints its solid overlay for that page.
     */
    public ResourceLocation texture() {
        if (textureId != null) return textureId;
        if (diskPath == null || loadFailed) return null;
        NativeImage img = takePreload();
        if (img == null) img = RideSnapshotDisk.read(diskPath);
        return upload(img);
    }

    /**
     * {@link #texture()} for a draw call: never reads the disk and never waits. A flushed shot whose
     * PNG is not decoded yet starts (or keeps waiting on) a decode on {@code worker} and answers
     * {@code null}; the caller draws its placeholder and asks again next frame. Once the decode has
     * landed only the GPU upload is left, which has to happen here on the render thread. A decode
     * that failed is remembered, so it is not retried every frame. Client thread only.
     */
    public ResourceLocation textureIfReady(Executor worker) {
        if (textureId != null) return textureId;
        if (diskPath == null || loadFailed) return null;
        if (preload == null) {
            preloadAsync(worker);
            return null;
        }
        if (!preload.isDone()) return null;
        return upload(takePreload());
    }

    /** True when a flushed shot is still being decoded, so a draw has nothing to show for it yet. */
    public boolean isTexturePending() {
        return textureId == null && diskPath != null && !loadFailed;
    }

    /** Upload decoded pixels as this shot's texture; a {@code null} image marks the reload failed. */
    private ResourceLocation upload(NativeImage img) {
        if (img == null) {
            loadFailed = true;
            return null;
        }
        try {
            DynamicTexture tex = new DynamicTexture(img);
            ResourceLocation id = Minecraft.getInstance().getTextureManager().register("dungeontrain_ride_disk", tex);
            this.liveTexture = tex;
            this.textureId = id;
            return id;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot reload failed for {}", diskPath, e);
            img.close();
            loadFailed = true;
            return null;
        }
    }

    /**
     * Start offloading this photo without blocking the client thread: its pixels are copied (a memcpy;
     * the texture's own image is closed when the texture is released, so the worker must own a copy)
     * and PNG-encoded to disk on {@code worker}. The texture stays live, so the photo keeps drawing,
     * until {@link #completeFlush()} sees the file safely on disk. Returns {@code true} if a write was
     * started. Client thread only.
     */
    public boolean startFlush(Executor worker) {
        if (!isInMemoryUnflushed()) return false;
        NativeImage px = liveTexture.getPixels();
        if (px == null) {
            releaseTexture(); // pixels already gone (double release): just drop the dead handle
            return false;
        }
        NativeImage copy;
        try {
            copy = new NativeImage(px.format(), px.getWidth(), px.getHeight(), false);
            copy.copyFrom(px);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot pixel copy for disk offload failed", e);
            return false;
        }
        try {
            return write.start(() -> {
                try {
                    return RideSnapshotDisk.write(copy);
                } finally {
                    copy.close();
                }
            }, worker);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride snapshot disk offload could not start", e);
            copy.close();
            return false;
        }
    }

    /**
     * Collect a finished background write: once the file is on disk, point at it and release the
     * texture. A failed write leaves the photo in memory to retry later; one still running is left
     * alone. Returns {@code true} when this call moved the photo to disk. Client thread only.
     */
    public boolean completeFlush() {
        OffloadWrite.Result<Path> r = write.poll();
        if (r.status() == OffloadWrite.Status.FAILED) failedWrites++;
        if (r.status() != OffloadWrite.Status.DONE) return false;
        this.diskPath = r.value();   // set before the release: the file now belongs to this photo
        releaseTexture();            // frees VRAM; texture() reloads from disk on demand
        return true;
    }

    /**
     * Offload this photo now, blocking: write its pixels to disk and release the in-memory texture.
     * Waits for a background write already running (and retries inline once if it failed). Used where
     * the file is needed immediately (the nap stash at world leave). Returns {@code true} once it is on
     * disk (already-flushed counts as success; a write failure leaves it in memory).
     */
    public boolean flush() {
        if (isFlushed()) return true;
        OffloadWrite.Result<Path> pending = write.await();
        if (pending.status() == OffloadWrite.Status.DONE) {
            this.diskPath = pending.value();
            releaseTexture();
            return true;
        }
        if (liveTexture == null) return false;
        NativeImage px = liveTexture.getPixels(); // live image owned by the texture (closed on release)
        if (px == null) {
            // Pixels already gone (double-release) — just drop the dead handle.
            releaseTexture();
            return false;
        }
        Path path = RideSnapshotDisk.write(px); // must run before releaseTexture() closes px
        if (path == null) return false;          // write failed — keep it in memory, retry next window
        this.diskPath = path;
        releaseTexture();                        // frees VRAM; texture() reloads from disk on demand
        return true;
    }

    /** The finished preload's image (waiting for it if still decoding), or {@code null} if none ran. */
    private NativeImage takePreload() {
        CompletableFuture<NativeImage> job = preload;
        preload = null;
        if (job == null) return null;
        try {
            return job.join();
        } catch (Exception e) {
            return null; // fall back to a synchronous read
        }
    }

    /** Drop an in-flight or unused preload, closing its image whenever the decode lands. */
    private void dropPreload() {
        CompletableFuture<NativeImage> job = preload;
        preload = null;
        if (job != null) job.thenAccept(img -> { if (img != null) img.close(); });
    }

    /**
     * Release the live GPU texture (memory only); keeps any disk file so {@link #texture()} can reload.
     * A background write still running is abandoned (its file is deleted when it lands): with the
     * texture gone this photo is being dropped, and nothing will ever point at that file.
     */
    public void releaseTexture() {
        dropPreload();
        write.abandon(RideSnapshotDisk::delete);
        if (textureId != null) {
            try {
                Minecraft.getInstance().getTextureManager().release(textureId);
            } catch (Exception e) {
                LOGGER.warn("[DungeonTrain] Failed releasing ride snapshot texture {}", textureId, e);
            }
        }
        liveTexture = null;
        textureId = null;
    }

    /** Fully discard (eviction beyond a cap): release the texture and delete any disk file. */
    public void discard() {
        releaseTexture();
        if (diskPath != null) {
            RideSnapshotDisk.delete(diskPath);
            diskPath = null;
        }
        loadFailed = false;
    }
}
