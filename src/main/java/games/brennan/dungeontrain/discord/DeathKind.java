package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.compat.EchoIdentity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;
import java.util.Optional;

/**
 * How a player died, as one of the few words a gravestone has room for. The ids travel to the relay
 * ({@link DeathReporter}) and back ({@code net/relay/RecentDeathsClient}); dp-relay's
 * {@code death-kinds.js} holds the same list, and sorts older reports into it by their sentence.
 */
public enum DeathKind {
    KILLED, MURDERED, SHOT, BLOWN_UP, FELL, VOID, FIRE, LAVA, WITHERED, DROWNED, STARVED, FROZE,
    SUFFOCATED, MAGIC, LIGHTNING, PRICKED, HIT_WALL,
    /** Walked off or quit rather than died: reported, but nobody gets a grave for it. */
    LEFT;

    private static final String LANG_PREFIX = "gui.dungeontrain.grave.kind.";

    /** The token on the wire. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The gravestone line's lang key. */
    public String langKey() {
        return LANG_PREFIX + id();
    }

    /** True for the lang key of any gravestone line. */
    public static boolean isLangKey(String key) {
        return key != null && key.startsWith(LANG_PREFIX);
    }

    /** The kind called {@code id} on the wire; empty for one this build does not know. */
    public static Optional<DeathKind> byId(String id) {
        for (DeathKind kind : values()) {
            if (kind.id().equals(id)) return Optional.of(kind);
        }
        return Optional.empty();
    }

    /** What killed {@code victim}. A player's or an Echo's kill is murder, by hand or by arrow. */
    public static DeathKind of(Entity victim, DamageSource source) {
        // A death owed for a body killed while away reads as whatever killed the body.
        DeathKind kind = ofMessageId(games.brennan.dungeontrain.player.leave.OwedDeath
            .realCause(victim.getUUID(), source.type().msgId()));
        Entity killer = source.getEntity();
        boolean someone = killer != null && killer != victim
            && (killer instanceof Player || EchoIdentity.sourcePlayer(killer).isPresent());
        return someone && (kind == KILLED || kind == SHOT) ? MURDERED : kind;
    }

    /** The kind of a damage type, by the message id its death message is looked up with. */
    static DeathKind ofMessageId(String msgId) {
        return switch (msgId) {
            case "arrow", "trident", "thrown", "fireball", "witherSkull" -> SHOT;
            case "explosion", "explosion.player", "badRespawnPoint", "fireworks" -> BLOWN_UP;
            case "fall" -> FELL;
            case "outOfWorld" -> VOID;
            case "inFire", "onFire", "campfire" -> FIRE;
            case "lava", "hotFloor" -> LAVA;
            case "wither" -> WITHERED;
            case "drown" -> DROWNED;
            case "starve" -> STARVED;
            case "freeze" -> FROZE;
            case "inWall", "cramming" -> SUFFOCATED;
            case "magic", "indirectMagic", "dragonBreath" -> MAGIC;
            case "lightningBolt" -> LIGHTNING;
            case "cactus", "sweetBerryBush", "stalagmite", "fallingStalactite" -> PRICKED;
            case "flyIntoWall" -> HIT_WALL;
            case "dungeontrain.abandoned", "dungeontrain.left_the_line", "dungeontrain.stepped_off",
                 "dungeontrain.walked_away" -> LEFT;
            default -> KILLED;
        };
    }
}
