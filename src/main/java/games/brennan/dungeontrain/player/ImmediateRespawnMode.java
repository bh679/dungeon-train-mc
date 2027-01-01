package games.brennan.dungeontrain.player;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.jetbrains.annotations.Nullable;

/**
 * What the Immediate Respawn setting does with a death: nothing ({@link #OFF}, the death screens come), the
 * player's tribute room ({@link #TRIBUTE_ROOM}), or the next run with no room first ({@link #NEW_WORLD}).
 *
 * <p>Vanilla's rule can only be on or off, so a second rule of ours tells the last two apart. Both are saved
 * with the world. A world with only vanilla's rule on, which is every one from before there was a choice, is
 * {@link #TRIBUTE_ROOM}. Players set both through one button ({@code client.respawn.ImmediateRespawnEntry}).</p>
 *
 * <p>Clients learn it from the packet vanilla already sends for its rule, whose value is 0 for off and
 * anything else for on ({@link #eventValue}). A build that knows nothing of the third choice reads it as on.
 * Vanilla itself sends 1 whenever its own rule is set, without knowing which choice that is, so neither of
 * ours is 1 and a client takes no choice from it ({@link #newWorldAfter}).</p>
 */
public enum ImmediateRespawnMode {
    OFF(0F),
    TRIBUTE_ROOM(3F),
    NEW_WORLD(2F);

    /** Ours: with vanilla's rule on, skip the tribute room. Alone it does nothing. */
    public static final GameRules.Key<GameRules.BooleanValue> NEW_WORLD_RULE = GameRules.register(
        "dungeontrainRespawnNewWorld", GameRules.Category.PLAYER, GameRules.BooleanValue.create(false));

    private final float eventValue;

    ImmediateRespawnMode(float eventValue) {
        this.eventValue = eventValue;
    }

    /** Loads this class, and so registers the rule. Call before any world's rules are made. */
    public static void register() {}

    /** The value of the {@code IMMEDIATE_RESPAWN} game event that says this to a client. */
    public float eventValue() {
        return eventValue;
    }

    /** Whether the choice is {@link #NEW_WORLD} once a client that believed {@code before} hears {@code eventValue}. */
    public static boolean newWorldAfter(boolean before, float eventValue) {
        if (eventValue == NEW_WORLD.eventValue) return true;
        if (eventValue == TRIBUTE_ROOM.eventValue) return false;
        return before;
    }

    public static ImmediateRespawnMode of(GameRules rules) {
        return of(rules.getBoolean(GameRules.RULE_DO_IMMEDIATE_RESPAWN), rules.getBoolean(NEW_WORLD_RULE));
    }

    static ImmediateRespawnMode of(boolean immediateRespawn, boolean newWorld) {
        if (!immediateRespawn) return OFF;
        return newWorld ? NEW_WORLD : TRIBUTE_ROOM;
    }

    /** Set both rules to say this. {@code server} is null for a world that is not running yet. */
    public void applyTo(GameRules rules, @Nullable MinecraftServer server) {
        rules.getRule(NEW_WORLD_RULE).set(this == NEW_WORLD, server);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(this != OFF, server);
    }
}
