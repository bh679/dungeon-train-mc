package games.brennan.dungeontrain.echo;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The running journal for one player's encounter with one remote echo — the ordered beats observed
 * plus the bookkeeping the periodic scan carries between samples. Created at spawn, finalised once
 * by {@link RemoteEchoEncounters} when the encounter ends, then turned into prose by
 * {@link EchoEncounterFormat}.
 *
 * <p>Mutable, single-thread (server) state; not shared. Beats are deduped to first-occurrence so the
 * story reads as distinct moments.</p>
 */
final class EchoEncounter {

    /** The echo entity's UUID — the journal key. */
    final UUID echoId;
    /** The dimension the echo spawned in (only that level's scan drives this journal). */
    final ResourceKey<Level> dimension;
    /** Who the echo embodies — the cross-world source player. */
    final UUID sourcePlayerId;
    final String sourceName;
    /** The player the story is about (nearest at spawn); the post is addressed to them. */
    final UUID primaryPlayerId;
    /** The carriage depth the echo is themed to (where the source player died); {@code <0} if unknown. */
    final int sourceCarriage;
    final long spawnTick;
    /** Up to two pre-rendered descriptors of the echo's most notable items at spawn, best-first; never null. */
    final List<String> bestItems;

    /** Score an in-encounter pickup must beat to be logged as an upgrade; raised as upgrades land. */
    double bestBarScore;
    /** Item display names already named in the story (spawn best + acquired) — dedups upgrades. */
    final Set<String> mentionedItemNames;
    /** Descriptors of items the echo acquired mid-encounter that bettered its gear, in order. */
    final List<String> acquiredItems = new ArrayList<>();
    /** Display name of what the primary player killed the echo with; {@code null} = bare hand / no kill. */
    String killWeapon = null;
    /** The primary player's first chat near the echo, when contents are shown; {@code null} = note-only. */
    String chatLine = null;

    /**
     * The relay Death Note id this echo was raised by, or {@code 0} for an ordinary remote echo. When
     * set, the finished journal is also reported to the relay so the curse's AUTHOR can be told the
     * story of what their curse did — see {@code CursedEncounterPayload}.
     */
    int deathNoteId = 0;

    private final List<EchoEvent> beats = new ArrayList<>();
    private final EnumSet<EchoEvent> seen = EnumSet.noneOf(EchoEvent.class);

    /** Most recent tick the primary player struck the echo (for shove-vs-fall classification). */
    long lastStruckByPlayerTick = DeckDeparture.NEVER_STRUCK;
    /** Whether the echo is aboard, going over the side, or gone. */
    DeckDeparture deck = DeckDeparture.start(false);
    /** Ship id of the carriage last seen under the echo; {@code null} = none yet. */
    Long lastDeckShipId = null;
    /** Stage C: the captured screenshot of the echo, or {@code null} for the text-only post. */
    byte[] photo = null;
    /**
     * Gametime of the most recent screenshot request (throttles re-requests while {@link #photo} is
     * still null). {@code Long.MIN_VALUE} = never requested — also the signal that there is no capture
     * in flight, so a finished encounter need not be held waiting for one.
     */
    long lastPhotoRequestTick = Long.MIN_VALUE;

    EchoEncounter(UUID echoId, ResourceKey<Level> dimension, UUID sourcePlayerId, String sourceName,
                  UUID primaryPlayerId, int sourceCarriage, long spawnTick,
                  EchoItemHighlights.Highlights highlights) {
        this.echoId = echoId;
        this.dimension = dimension;
        this.sourcePlayerId = sourcePlayerId;
        this.sourceName = sourceName;
        this.primaryPlayerId = primaryPlayerId;
        this.sourceCarriage = sourceCarriage;
        this.spawnTick = spawnTick;
        if (highlights == null) {
            this.bestItems = List.of();
            this.bestBarScore = Double.NEGATIVE_INFINITY;
            this.mentionedItemNames = new HashSet<>();
        } else {
            this.bestItems = List.copyOf(highlights.descriptors());
            this.bestBarScore = highlights.barScore();
            this.mentionedItemNames = new HashSet<>(highlights.names());
        }
    }

    /** Record a beat the first time it happens; later repeats are ignored. Returns true if newly logged. */
    boolean log(EchoEvent event) {
        if (!seen.add(event)) {
            return false;
        }
        beats.add(event);
        return true;
    }

    boolean has(EchoEvent event) {
        return seen.contains(event);
    }

    /** The beats in the order they first occurred (excludes the terminal {@link EndReason}). */
    List<EchoEvent> beats() {
        return beats;
    }
}
