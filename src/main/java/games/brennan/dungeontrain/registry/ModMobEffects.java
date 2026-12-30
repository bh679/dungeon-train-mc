package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.effect.DegenerationEffect;
import games.brennan.dungeontrain.registry.effect.DriftingEffect;
import games.brennan.dungeontrain.registry.effect.ForceEffect;
import games.brennan.dungeontrain.registry.effect.FreePlayEffect;
import games.brennan.dungeontrain.registry.effect.LiveEffect;
import games.brennan.dungeontrain.registry.effect.PhantomSkiesEffect;
import games.brennan.dungeontrain.registry.effect.TributeRoomEffect;
import games.brennan.dungeontrain.registry.effect.WarmthOfTheFireEffect;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Mod-side {@link MobEffect} registry. Mirrors {@link ModSounds}'s
 * {@link DeferredRegister} pattern.
 */
public final class ModMobEffects {

    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
        DeferredRegister.create(Registries.MOB_EFFECT, DungeonTrain.MOD_ID);

    public static final DeferredHolder<MobEffect, WarmthOfTheFireEffect> WARMTH_OF_THE_FIRE =
        MOB_EFFECTS.register("warmth_of_the_fire", WarmthOfTheFireEffect::new);

    /** "Degeneration": the undead's Regeneration. Heals them, hurts the living. */
    public static final DeferredHolder<MobEffect, DegenerationEffect> DEGENERATION =
        MOB_EFFECTS.register("degeneration", DegenerationEffect::new);

    /** "Free Play" — run-scoped marker shown while the run is unranked. */
    public static final DeferredHolder<MobEffect, FreePlayEffect> FREE_PLAY =
        MOB_EFFECTS.register("free_play", FreePlayEffect::new);

    /** "Test" — marker shown in a perks test world (Test mode: live play + perks, off the record). */
    public static final DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.TestModeEffect> TEST_MODE =
        MOB_EFFECTS.register("test_mode", games.brennan.dungeontrain.registry.effect.TestModeEffect::new);

    /** "Server Test": marker shown in a Server Test world (every dedicated-server world while servers are tested). */
    public static final DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.ServerTestEffect> SERVER_TEST =
        MOB_EFFECTS.register("server_test", games.brennan.dungeontrain.registry.effect.ServerTestEffect::new);

    /** "Drifting" — marker shown while inside a drifting carriage or drifting room. */
    public static final DeferredHolder<MobEffect, DriftingEffect> DRIFTING =
        MOB_EFFECTS.register("drifting", DriftingEffect::new);

    /**
     * The Live Eye's three markers, one at a time ({@link games.brennan.dungeontrain.event.LiveEffectEvents}):
     * "Live" while a takeover needs a vote the streamer takes part in, "Live: Vote" while it needs the
     * audience's vote alone, "Live: Open" once anyone can take over.
     */
    public static final DeferredHolder<MobEffect, LiveEffect> LIVE =
        MOB_EFFECTS.register("live", LiveEffect::new);
    public static final DeferredHolder<MobEffect, LiveEffect> LIVE_VOTE =
        MOB_EFFECTS.register("live_vote", LiveEffect::new);
    public static final DeferredHolder<MobEffect, LiveEffect> LIVE_OPEN =
        MOB_EFFECTS.register("live_open", LiveEffect::new);

    /**
     * "Windswept" while the wind can move the player and "Gravity Well" while a sphere pulls them: markers the
     * player's own client adds and removes ({@link games.brennan.dungeontrain.client.ForceEffectClient}).
     */
    public static final DeferredHolder<MobEffect, ForceEffect> WINDSWEPT =
        MOB_EFFECTS.register("windswept", () -> new ForceEffect(0xBDC9F2));
    public static final DeferredHolder<MobEffect, ForceEffect> GRAVITY_WELL =
        MOB_EFFECTS.register("gravity_well", () -> new ForceEffect(0x1F7FA8));

    /** "Phantom Skies": marker shown while the late-run phantoms can spawn on the player. */
    public static final DeferredHolder<MobEffect, PhantomSkiesEffect> PHANTOM_SKIES =
        MOB_EFFECTS.register("phantom_skies", PhantomSkiesEffect::new);

    /** "Tribute Room": marker shown while a player visits their own Tribute Room. */
    public static final DeferredHolder<MobEffect, TributeRoomEffect> TRIBUTE_ROOM =
        MOB_EFFECTS.register("tribute_room", TributeRoomEffect::new);

    private ModMobEffects() {}

    /** Call from the mod constructor to attach the {@link DeferredRegister} to the mod-event bus. */
    public static void register(IEventBus modBus) {
        MOB_EFFECTS.register(modBus);
    }
}
