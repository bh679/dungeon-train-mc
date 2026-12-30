package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.DeathNoteReporter;
import games.brennan.dungeontrain.discord.DiscordPings;
import games.brennan.dungeontrain.discord.PassengerLogWebhooks;
import games.brennan.dungeontrain.discord.PingType;
import games.brennan.dungeontrain.event.DeathNoteGate;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.playermob.compat.ReincarnationRecord;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side journal of every player's encounter with a <em>remote</em> echo — a PlayerMob that
 * spawned embodying a player who died in another world. From the {@link
 * games.brennan.dungeontrain.compat.PlayerMobSpawnBridge spawn seam} through the proximity scan,
 * combat, gifts, on/off-train beats and the kill, it accumulates an {@link EchoEncounter} keyed by
 * the echo's entity UUID; when the encounter ends it posts a crafted story (and, in Stage C, a
 * screenshot of the echo) to Discord via {@link DiscordService}.
 *
 * <p>Remote-only by construction: {@link #onRemoteEchoSpawned} is the sole entry that opens a
 * journal, and the spawn bridge calls it only for {@code remote == true} echoes. Server-thread only;
 * all state is plain (no synchronisation needed).</p>
 */
public final class RemoteEchoEncounters {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Furthest a player can be from a spawning echo and still be its "primary" (story audience). */
    private static final double PRIMARY_PLAYER_RADIUS = 48.0;
    /** Centre-to-centre range that counts as "met". */
    private static final double MEET_RADIUS = 6.0;
    /** Range within which line of sight counts as eye contact. */
    private static final double EYE_CONTACT_RADIUS = 16.0;
    /** Range within which a crouch reads as directed at the other. */
    private static final double CROUCH_RADIUS = 5.0;
    /** Safety cap so a pathological run can't grow the map without bound. */
    private static final int MAX_ACTIVE = 64;
    /**
     * Re-ask for the echo screenshot at most this often while we still have none. Above the client's
     * ~1.3 s capture-retry window so only one capture is ever in flight, but frequent enough to land a
     * clean angle during a brief encounter.
     */
    private static final long PHOTO_REQUEST_COOLDOWN_TICKS = 30L; // ~1.5 s
    /**
     * How long a finished encounter's post is held waiting for an in-flight screenshot before it posts
     * text-only — long enough for the request → client capture (~1.3 s) → upload round-trip to land.
     */
    private static final long POST_GRACE_TICKS = 60L; // ~3 s
    /** Safety cap on deferred (awaiting-photo) posts. */
    private static final int MAX_PENDING_POST = 64;

    private static final String PHOTO_FILENAME = "echo.jpg";
    /** Embed bar colour for the encounter story — greyish-blue (Blue Grey), distinct from death-red. */
    private static final int EMBED_COLOR = 0x607D8B;

    /** How many of the echo's items the story names. */
    private static final int HIGHLIGHT_ITEM_COUNT = 2;
    /** Max characters of a quoted chat message in the story (privacy + embed length). */
    private static final int CHAT_CONTENTS_MAX = 120;

    /** Echo spawned but no player was within range at the time; promoted to ACTIVE on first close approach. */
    private record PendingEcho(ResourceKey<Level> dimension, ReincarnationRecord record,
                               EchoItemHighlights.Highlights highlights) {}
    private static final Map<UUID, PendingEcho> PENDING = new HashMap<>();

    private static final Map<UUID, EchoEncounter> ACTIVE = new HashMap<>();

    /**
     * A finished encounter whose Discord post is briefly held so an in-flight screenshot can still land
     * on its embed. Flushed the moment the photo arrives ({@link #onPhoto}) or when its deadline passes
     * (posted text-only by {@link #scan}).
     */
    private record PendingPost(ResourceKey<Level> dimension, EchoEncounter encounter, EndReason reason,
                               long deadlineTick) {}
    private static final Map<UUID, PendingPost> PENDING_POST = new HashMap<>();

    private RemoteEchoEncounters() {}

    // ---------------- spawn ----------------

    /**
     * Open a journal for a freshly-spawned remote echo. Called from the PlayerMob spawn seam (remote
     * echoes only). No-op when the feature is off, the spawn isn't on a server level, or no player is
     * near enough to be the story's audience.
     */
    public static void onRemoteEchoSpawned(PlayerMobEntity mob, ReincarnationRecord record) {
        if (games.brennan.dungeontrain.cheat.RunIntegrity.isOffRecordWorld()) return; // Test mode: nothing goes to Discord
        // The pool record was consumed the moment PlayerMob embodied it — report usage before any
        // journal gating so the relay's per-death echo count doesn't depend on the story feature.
        EchoUsageReporter.report(record, mob);
        if (!DungeonTrainConfig.isEchoEncounterToDiscord()) return;
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (ACTIVE.size() >= MAX_ACTIVE) return;
        // The mob is fully geared by now (PlayerMob applies the snapshot before this seam fires), and
        // it is often gone by post-time — so snapshot its best items here, once, for the story.
        EchoItemHighlights.Highlights highlights = EchoItemHighlights.snapshot(mob, HIGHLIGHT_ITEM_COUNT);
        Player nearest = level.getNearestPlayer(mob, PRIMARY_PLAYER_RADIUS);
        if (!(nearest instanceof ServerPlayer player)) {
            // No audience in range yet — park for retroactive promotion in scan().
            PENDING.put(mob.getUUID(), new PendingEcho(level.dimension(), record, highlights));
            return;
        }

        UUID echoId = mob.getUUID();
        EchoEncounter enc = new EchoEncounter(echoId, level.dimension(), record.playerId(),
                record.name(), player.getUUID(), record.carriage(), level.getGameTime(), highlights);
        enc.log(EchoEvent.SPAWNED);
        startOnDeck(enc, Trains.allCarriages(level), mob);
        ACTIVE.put(echoId, enc);
        LOGGER.info("[DungeonTrain] Remote echo of '{}' spawned (id={}) — encounter journal opened for {}.",
                record.name(), echoId, player.getGameProfile().getName());
    }

    /**
     * Open a journal for a freshly-spawned <b>signed-note</b> echo, of either {@link NoteKind}. Same
     * journal, same beats, same Discord story as any remote echo — but the audience is not "whoever
     * is nearest": it is the player the note named, and the encounter is stamped with the relay note
     * id so its ending can be told back to whoever signed it (their note's welcome book).
     *
     * <p>Unlike {@link #onRemoteEchoSpawned} this does NOT bail when the Discord feed is switched off
     * — the journal is also the raw material for the author's story, which is not a Discord feature.
     * {@link #post} still honours that config, so the feed stays off when it is off.</p>
     */
    public static void onDeathNoteEchoSpawned(PlayerMobEntity mob, UUID authorId, String authorName,
                                              int deathCarriage, ServerPlayer target, int noteId,
                                              NoteKind kind) {
        if (games.brennan.dungeontrain.cheat.RunIntegrity.isOffRecordWorld()) return; // Test mode: nothing goes to Discord
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (target == null) return;
        if (ACTIVE.size() >= MAX_ACTIVE) return;   // outcome still reported by DeathNoteEvents' fallback
        EchoItemHighlights.Highlights highlights = EchoItemHighlights.snapshot(mob, HIGHLIGHT_ITEM_COUNT);
        UUID echoId = mob.getUUID();
        EchoEncounter enc = new EchoEncounter(echoId, level.dimension(), authorId, authorName,
                target.getUUID(), deathCarriage, level.getGameTime(), highlights);
        enc.deathNoteId = noteId;
        enc.log(EchoEvent.SPAWNED);
        startOnDeck(enc, Trains.allCarriages(level), mob);
        ACTIVE.put(echoId, enc);
        // Name the kind: a Love Note journal logged as "Death Note echo" reads as a routing bug to
        // anyone reading the log, which is exactly the wrong signal when the routing is the new part.
        LOGGER.info("[DungeonTrain] {} echo of '{}' (note {}) spawned — encounter journal opened for {}.",
                (kind == null ? NoteKind.DEATH : kind).trophyTitle(), authorName, noteId,
                target.getGameProfile().getName());
    }

    // ---------------- interaction signals ----------------

    /** The primary player struck the echo. Stamps the shove window and logs the beat. */
    public static void onPlayerStruckEcho(ServerPlayer player, UUID echoId, long tick) {
        EchoEncounter enc = forPlayer(echoId, player);
        if (enc == null) return;
        enc.lastStruckByPlayerTick = tick;
        enc.log(EchoEvent.PLAYER_STRUCK_ECHO);
    }

    /**
     * The primary player hurt the echo by any means. Covers arrows and the like, which knock an echo off
     * the train without a swing; stamps the shove window only, as no steel was drawn.
     */
    public static void onPlayerDamagedEcho(ServerPlayer player, UUID echoId, long tick) {
        EchoEncounter enc = forPlayer(echoId, player);
        if (enc != null) enc.lastStruckByPlayerTick = tick;
    }

    /** The echo struck the primary player. */
    public static void onEchoStruckPlayer(ServerPlayer player, UUID echoId) {
        EchoEncounter enc = forPlayer(echoId, player);
        if (enc != null) enc.log(EchoEvent.ECHO_STRUCK_PLAYER);
    }

    /** The primary player gave the echo an item. */
    public static void onGaveGift(ServerPlayer player, UUID echoId) {
        EchoEncounter enc = forPlayer(echoId, player);
        if (enc != null) enc.log(EchoEvent.GAVE_GIFT);
    }

    /** The echo gave the primary player an item. */
    public static void onReceivedGift(ServerPlayer player, UUID echoId) {
        EchoEncounter enc = forPlayer(echoId, player);
        if (enc != null) enc.log(EchoEvent.RECEIVED_GIFT);
    }

    /**
     * The primary player used chat while one of their echoes was around. Logs the CHAT beat once per
     * encounter; whether the message contents are quoted is random per encounter, but forced to
     * note-only when there was recent dev contact (a {@code @dev} ping here, or a relayed message from
     * the dev within the window — see {@link DevContactTracker}). A {@code @dev} mention here also
     * counts as dev contact going forward.
     */
    public static void onPrimaryPlayerChat(ServerPlayer sender, String text, boolean mentionsDev) {
        if (ACTIVE.isEmpty()) return;
        long now = System.currentTimeMillis();
        boolean devRecent = mentionsDev
                || DevContactTracker.isRecent(now, DevContactTracker.DEV_COMM_WINDOW_MILLIS);
        if (mentionsDev) DevContactTracker.mark(now);

        UUID senderId = sender.getUUID();
        for (EchoEncounter enc : ACTIVE.values()) {
            if (!senderId.equals(enc.primaryPlayerId) || enc.has(EchoEvent.CHAT)) continue;
            enc.log(EchoEvent.CHAT);
            // Note-only when dev contact is recent; otherwise a coin-flip on whether to quote.
            if (!devRecent && sender.level().getRandom().nextBoolean()) {
                enc.chatLine = truncate(text, CHAT_CONTENTS_MAX);
            }
        }
    }

    /** A relayed Discord message authored by the dev arrived — stamp dev contact (called off-thread). */
    public static void markDevContact() {
        DevContactTracker.mark(System.currentTimeMillis());
    }

    /**
     * Stage C: the client delivered a screenshot of the echo. Buffer it on the open journal, or — when
     * the encounter has already ended and its post is being held for exactly this — attach it and post
     * now (so a late photo still rides its story instead of being dropped). Only a photo the server asked
     * {@code sender} for is taken ({@link #takesPhoto}).
     */
    public static void onPhoto(ServerPlayer sender, UUID echoId, byte[] png) {
        if (png == null || png.length == 0) return;
        EchoEncounter enc = ACTIVE.get(echoId);
        if (enc != null) {
            if (takesPhoto(enc, sender.getUUID())) enc.photo = png;
            return;
        }
        PendingPost pp = PENDING_POST.get(echoId);
        if (pp != null && takesPhoto(pp.encounter(), sender.getUUID())) {
            PENDING_POST.remove(echoId);
            pp.encounter().photo = png;
            ServerLevel level = sender.getServer().getLevel(pp.dimension());
            if (level != null) postSafely(level, pp.encounter(), pp.reason());
        }
    }

    /** Whether {@code sender} may give {@code enc} its photo: their own echo, a photo asked for, none there yet. */
    static boolean takesPhoto(EchoEncounter enc, UUID sender) {
        return enc.primaryPlayerId.equals(sender) && enc.lastPhotoRequestTick != Long.MIN_VALUE && enc.photo == null;
    }

    // ---------------- periodic scan (meeting / LOS / crouch / on-off train / left-behind) ----------------

    /**
     * Advance every journal in {@code level}: meeting, eye contact, crouches, and deck departures
     * (shove vs fall), and end any whose echo has left the world. Driven on a cadence by
     * {@link EchoEncounterEvents}.
     */
    public static void scan(ServerLevel level, long tick) {
        if (ACTIVE.isEmpty() && PENDING.isEmpty() && PENDING_POST.isEmpty()) return;
        List<Trains.Carriage> carriages = null; // computed lazily, once, only if a journal is in this level

        for (EchoEncounter enc : new ArrayList<>(ACTIVE.values())) {
            if (enc.dimension != level.dimension()) continue;
            Entity echo = level.getEntity(enc.echoId);
            if (echo == null || !echo.isAlive()) {
                // Gone from this level (unloaded as the train moved on, or removed).
                endEcho(level, enc.echoId, enc.deck.unloadedEnding());
                continue;
            }
            // Note any better gear the echo has picked up since spawn (independent of the audience).
            if (echo instanceof PlayerMobEntity pm) {
                EchoItemHighlights.collectUpgrades(pm, enc);
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(enc.primaryPlayerId);
            if (player == null) continue; // audience offline; keep journaling geometry-only beats next tick

            double dist = player.distanceTo(echo);
            if (dist <= MEET_RADIUS) {
                enc.log(EchoEvent.MET);
            }
            if (dist <= EYE_CONTACT_RADIUS && player.hasLineOfSight(echo)) {
                enc.log(EchoEvent.EYE_CONTACT); // story beat (first occurrence only)
                // Keep (re)asking for a screenshot until one lands: a single shot at first eye contact
                // routinely misses (echo in shade or boxed in by carriage walls). The cooldown sits above
                // the client's ~1.3 s capture window, so only one capture is ever in flight.
                if (enc.photo == null
                        && (enc.lastPhotoRequestTick == Long.MIN_VALUE
                            || tick - enc.lastPhotoRequestTick >= PHOTO_REQUEST_COOLDOWN_TICKS)) {
                    EchoSnapshotRequests.requestIfEnabled(player, echo);
                    enc.lastPhotoRequestTick = tick;
                }
            }
            if (dist <= CROUCH_RADIUS) {
                if (player.isShiftKeyDown()) enc.log(EchoEvent.PLAYER_CROUCHED);
                if (echo.isCrouching()) enc.log(EchoEvent.ECHO_CROUCHED);
            }

            if (carriages == null) carriages = Trains.allCarriages(level);
            DeckDeparture.Step step = enc.deck.scan(readDeck(level, enc, carriages, echo), tick,
                    enc.lastStruckByPlayerTick);
            enc.deck = step.next();
            if (step.beat() != null) enc.log(step.beat());
        }

        // Promote pending records whose echo now has a nearby player.
        if (!PENDING.isEmpty()) {
            for (Iterator<Map.Entry<UUID, PendingEcho>> it = PENDING.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<UUID, PendingEcho> entry = it.next();
                if (entry.getValue().dimension() != level.dimension()) continue;
                Entity echo = level.getEntity(entry.getKey());
                if (echo == null || !echo.isAlive()) { it.remove(); continue; }
                if (ACTIVE.size() >= MAX_ACTIVE) break;
                Player nearest = level.getNearestPlayer(echo, MEET_RADIUS);
                if (!(nearest instanceof ServerPlayer player)) continue;
                if (carriages == null) carriages = Trains.allCarriages(level);
                ReincarnationRecord rec = entry.getValue().record();
                EchoEncounter enc = new EchoEncounter(echo.getUUID(), level.dimension(),
                        rec.playerId(), rec.name(), player.getUUID(), rec.carriage(), tick,
                        entry.getValue().highlights());
                enc.log(EchoEvent.SPAWNED);
                enc.log(EchoEvent.MET);
                startOnDeck(enc, carriages, echo);
                ACTIVE.put(echo.getUUID(), enc);
                it.remove();
                LOGGER.info("[DungeonTrain] Remote echo of '{}' (id={}) — journal opened retroactively for {}.",
                        rec.name(), echo.getUUID(), player.getGameProfile().getName());
            }
        }

        // Flush held posts whose screenshot never arrived in time (deadline passed) — the photo-arrived
        // case is flushed immediately by onPhoto. Only this dimension's entries (their deadline is in this
        // level's gametime); each level's scan flushes its own.
        if (!PENDING_POST.isEmpty()) {
            for (Iterator<Map.Entry<UUID, PendingPost>> it = PENDING_POST.entrySet().iterator(); it.hasNext(); ) {
                PendingPost pp = it.next().getValue();
                if (pp.dimension() != level.dimension()) continue;
                if (pp.encounter().photo != null || tick >= pp.deadlineTick()) {
                    it.remove();
                    postSafely(level, pp.encounter(), pp.reason());
                }
            }
        }
    }

    // ---------------- terminal: kills & player death ----------------

    /**
     * An entity died. If it is a journaled echo, end that journal; if it is a primary player, end all
     * of their open journals (crediting an echo kill when the echo dealt the blow).
     *
     * @param weapon the item the killing blow came from ({@code DamageSource#getWeaponItem}: the main hand
     *               in melee, the bow behind an arrow), or {@code null}/empty for fists, void, lava and the like
     */
    public static void onEntityDeath(ServerLevel level, Entity victim, Entity killer, ItemStack weapon) {
        UUID victimId = victim.getUUID();
        EchoEncounter echoEnc = ACTIVE.get(victimId);
        if (echoEnc != null) {
            boolean byPrimary = killer instanceof ServerPlayer p && p.getUUID().equals(echoEnc.primaryPlayerId);
            if (byPrimary) echoEnc.killWeapon = weaponName(weapon);
            EchoEvent overTheSide = echoEnc.deck.beatAtDeath(
                    !CarriageDeck.isOnTrainFootprint(Trains.allCarriages(level), victim));
            if (overTheSide != null) echoEnc.log(overTheSide);
            endEcho(level, victimId, byPrimary ? EndReason.ECHO_SLAIN_BY_YOU : EndReason.ECHO_SLAIN);
        }
        // Echo died while still pending (kill happened before the scan could promote it).
        PendingEcho pending = PENDING.remove(victimId);
        if (pending != null && pending.dimension() == level.dimension()) {
            ServerPlayer player = null;
            if (killer instanceof ServerPlayer p) {
                player = p;
            } else {
                Player n = level.getNearestPlayer(victim, PRIMARY_PLAYER_RADIUS);
                if (n instanceof ServerPlayer sp) player = sp;
            }
            if (player != null) {
                EchoEncounter enc = new EchoEncounter(victimId, level.dimension(),
                        pending.record().playerId(), pending.record().name(),
                        player.getUUID(), pending.record().carriage(), level.getGameTime(),
                        pending.highlights());
                enc.log(EchoEvent.SPAWNED);
                boolean byPrimary = killer instanceof ServerPlayer p && p.getUUID().equals(player.getUUID());
                if (byPrimary) enc.killWeapon = weaponName(weapon);
                finishEncounter(level, enc, byPrimary ? EndReason.ECHO_SLAIN_BY_YOU : EndReason.ECHO_SLAIN);
            }
        }

        // The dead entity may instead be a primary player — close their encounters.
        for (EchoEncounter enc : new ArrayList<>(ACTIVE.values())) {
            if (!victimId.equals(enc.primaryPlayerId)) continue;
            boolean byThisEcho = killer != null && killer.getUUID().equals(enc.echoId);
            endEcho(level, enc.echoId, byThisEcho ? EndReason.YOU_SLAIN_BY_ECHO : EndReason.YOU_DIED);
        }
    }

    /** Drop every journal, pending record, and held post (world unload / server stop). */
    public static void clearAll() {
        ACTIVE.clear();
        PENDING.clear();
        PENDING_POST.clear();
    }

    /** Number of currently-open journals plus pending records (for the dev test command's feedback). */
    public static int activeCount() {
        return ACTIVE.size() + PENDING.size();
    }

    /**
     * Dev/test helper: end every open journal now, as if each echo had unloaded, posting each
     * story. Returns how many were ended. Used only by the dev-only encounter test command.
     */
    public static int devEndAll(MinecraftServer server) {
        int ended = 0;
        for (EchoEncounter enc : new ArrayList<>(ACTIVE.values())) {
            ServerLevel level = server.getLevel(enc.dimension);
            if (level != null) {
                endEcho(level, enc.echoId, enc.deck.unloadedEnding());
                ended++;
            }
        }
        return ended;
    }

    // ---------------- internals ----------------

    /** Seed a fresh journal's deck state from where the echo stands now. */
    private static void startOnDeck(EchoEncounter enc, List<Trains.Carriage> carriages, Entity echo) {
        Trains.Carriage under = CarriageDeck.carriageUnder(carriages, echo);
        enc.lastDeckShipId = under == null ? null : under.ship().id();
        enc.deck = DeckDeparture.start(under != null);
    }

    /**
     * Where the echo stands this scan. Any part of its feet on a carriage block is aboard: an echo standing
     * across a gap has nothing under its centre while riding along. A portal room counts too: a carriage
     * leads there.
     */
    private static DeckDeparture.Reading readDeck(ServerLevel level, EchoEncounter enc,
                                                  List<Trains.Carriage> carriages, Entity echo) {
        Trains.Carriage under = CarriageDeck.carriageUnder(carriages, echo);
        if (under != null) {
            enc.lastDeckShipId = under.ship().id();
            return DeckDeparture.Reading.ON_DECK;
        }
        if (CarriageDeck.isSupportedByTrain(carriages, echo)
                || PortalTwinSpace.isInside(level, Mth.floor(echo.getX()), echo.getY())) {
            return DeckDeparture.Reading.ON_DECK;
        }
        Long last = enc.lastDeckShipId;
        boolean carriageGone = last != null && carriages.stream().noneMatch(c -> c.ship().id() == last);
        return carriageGone ? DeckDeparture.Reading.UNKNOWN : DeckDeparture.Reading.OFF_DECK;
    }

    /** The killing weapon's display name (anvil names included), or {@code null} for a bare-handed blow. */
    private static String weaponName(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) return null;
        String name = weapon.getHoverName().getString().strip();
        return name.isEmpty() ? null : name;
    }

    /** Trim and cap a chat line for the story, appending an ellipsis when shortened. */
    private static String truncate(String text, int max) {
        String trimmed = text.strip();
        if (trimmed.length() <= max) return trimmed;
        return trimmed.substring(0, max - 1).stripTrailing() + "…";
    }

    /** The journal for {@code echoId} iff {@code player} is its primary; else {@code null}. */
    private static EchoEncounter forPlayer(UUID echoId, ServerPlayer player) {
        EchoEncounter enc = ACTIVE.get(echoId);
        return enc != null && player.getUUID().equals(enc.primaryPlayerId) ? enc : null;
    }

    /** Finalise a journal: remove it from ACTIVE, then post now or hold briefly for an in-flight photo. */
    private static void endEcho(ServerLevel level, UUID echoId, EndReason reason) {
        EchoEncounter enc = ACTIVE.remove(echoId);
        if (enc == null) return;
        finishEncounter(level, enc, reason);
    }

    /**
     * Post the finished encounter now, or — when a screenshot was requested but hasn't arrived yet —
     * hold it in {@link #PENDING_POST} so the in-flight photo can still land on its embed (flushed by
     * {@link #onPhoto} on arrival, or by {@link #scan} once {@link #POST_GRACE_TICKS} elapses). An
     * encounter that never requested a photo (never saw the echo) posts immediately, unchanged.
     */
    private static void finishEncounter(ServerLevel level, EchoEncounter enc, EndReason reason) {
        // Report the curse's story before any photo hold — the author's book is text, and holding it
        // for a screenshot that may never arrive would only delay the relay write.
        reportCurseEncounter(level, enc, reason);
        boolean awaitingPhoto = enc.photo == null && enc.lastPhotoRequestTick != Long.MIN_VALUE;
        if (awaitingPhoto && PENDING_POST.size() < MAX_PENDING_POST) {
            PENDING_POST.put(enc.echoId,
                    new PendingPost(level.dimension(), enc, reason, level.getGameTime() + POST_GRACE_TICKS));
            return;
        }
        postSafely(level, enc, reason);
    }

    /**
     * When {@code enc} is a Death Note echo's journal, ship it to the relay against that curse so the
     * AUTHOR can be told what their curse did. Sends the ending too when the encounter produced one —
     * an echo left behind, or a target who died to something else, ships the journal with no verdict
     * and their story book says as much.
     *
     * <p>Gated on the target's relay consent, exactly like every other Death Note call, and skipped
     * entirely for ordinary remote echoes. Best-effort and no-throw: a failed report costs the author
     * their story, not the encounter.</p>
     */
    private static void reportCurseEncounter(ServerLevel level, EchoEncounter enc, EndReason reason) {
        if (enc.deathNoteId <= 0) return;
        try {
            ServerPlayer target = level.getServer().getPlayerList().getPlayer(enc.primaryPlayerId);
            if (target == null || !DeathNoteGate.canSync(target)) return;
            long seconds = Math.max(0L, (level.getGameTime() - enc.spawnTick) / 20L);
            DeathNoteReporter.reportEncounter(enc.deathNoteId,
                    CursedEncounterPayload.outcomeFor(reason),
                    CursedEncounterPayload.build(beatNames(enc), enc.bestItems, enc.acquiredItems,
                            reason, seconds));
            LOGGER.info("[DungeonTrain] Death Note echo (note {}) encounter ended ({}) — story reported for the author.",
                    enc.deathNoteId, reason);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Death Note encounter report failed: {}", t.toString());
        }
    }

    /** The journal's beats as plain names, in the order they first happened. */
    private static List<String> beatNames(EchoEncounter enc) {
        List<String> names = new ArrayList<>(enc.beats().size());
        for (EchoEvent beat : enc.beats()) names.add(beat.name());
        return names;
    }

    /** Build the story and post it (best-effort) to Discord; never throws into the caller. */
    private static void postSafely(ServerLevel level, EchoEncounter enc, EndReason reason) {
        try {
            post(level, enc, reason);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] echo-encounter Discord post failed: {}", t.toString());
        }
    }

    private static void post(ServerLevel level, EchoEncounter enc, EndReason reason) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(enc.primaryPlayerId);
        if (player == null) return; // audience offline → nothing to address the story to
        String title = EchoEncounterFormat.title(player.getGameProfile().getName(), enc.sourceName);
        String story = EchoEncounterFormat.story(player.getGameProfile().getName(), enc, reason);
        // The player's own passenger log webhooks get the story whatever the server's public setting.
        PassengerLogWebhooks.post(player, title, story, List.of(), enc.photo, PHOTO_FILENAME, EMBED_COLOR);
        if (!DungeonTrainConfig.isEchoEncounterToDiscord()) return;
        LOGGER.info("[DungeonTrain] Remote-echo encounter ended ({}, {}) — posting story for {} vs echo of '{}'.",
                reason, enc.beats(), player.getGameProfile().getName(), enc.sourceName);
        // Route to the public death-report channel (same cap as the death manifest) on main builds,
        // keeping the encounter story's greyish-blue bar; null on dev → the build's default cap.
        DiscordService.get().postReportTopLevel(player, title, story, List.of(), enc.photo, PHOTO_FILENAME,
                EMBED_COLOR, webhookFor(enc));
    }

    /** The manifest hook, tagging the echo's own player (if linked) unless they met their own echo. */
    private static String webhookFor(EchoEncounter enc) {
        String override = DungeonTrain.manifestWebhookOverride();
        if (enc.sourcePlayerId == null || enc.sourcePlayerId.equals(enc.primaryPlayerId)) return override;
        return DiscordPings.forPlayer(override, enc.sourcePlayerId, PingType.ECHO);
    }
}
