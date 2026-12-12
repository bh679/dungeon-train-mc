package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.effect.DriftingEffect;
import games.brennan.dungeontrain.registry.effect.FreePlayEffect;
import games.brennan.dungeontrain.registry.effect.LiveEffect;
import games.brennan.dungeontrain.registry.effect.PerkCooldownEffect;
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

    /** "Free Play" — run-scoped marker shown while the run is unranked. */
    public static final DeferredHolder<MobEffect, FreePlayEffect> FREE_PLAY =
        MOB_EFFECTS.register("free_play", FreePlayEffect::new);

    /** "Test" — marker shown in a perks test world (Test mode: live play + perks, off the record). */
    public static final DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.TestModeEffect> TEST_MODE =
        MOB_EFFECTS.register("test_mode", games.brennan.dungeontrain.registry.effect.TestModeEffect::new);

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
     * Perk cooldowns shown as effects, one per perk with a cooldown
     * ({@link games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects}). Tinted in the perk's class colour.
     */
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> TOTEM_COOLDOWN =
        MOB_EFFECTS.register("totem_cooldown", () -> new PerkCooldownEffect(0xE8956A));
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> SAVE_ALLY_COOLDOWN =
        MOB_EFFECTS.register("save_ally_cooldown", () -> new PerkCooldownEffect(0xF08AA8));
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> TELEPORT_COOLDOWN =
        MOB_EFFECTS.register("teleport_cooldown", () -> new PerkCooldownEffect(0xA07CFF));
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> CONVERT_COOLDOWN =
        MOB_EFFECTS.register("convert_cooldown", () -> new PerkCooldownEffect(0xA07CFF));
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> CHEST_SENSE_COOLDOWN =
        MOB_EFFECTS.register("chest_sense_cooldown", () -> new PerkCooldownEffect(0xFFD140));

    /** "Chest Sense" — shown while the Chest Sense perk's outlines glow. */
    public static final DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.ChestSenseEffect> CHEST_SENSE =
        MOB_EFFECTS.register("chest_sense", games.brennan.dungeontrain.registry.effect.ChestSenseEffect::new);

    /** "Perks": shown while the player holds any perk; its tooltip lists them ({@link games.brennan.dungeontrain.perks.PerksStatusEffect}). */
    public static final DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.PerksEffect> PERKS =
        MOB_EFFECTS.register("perks", games.brennan.dungeontrain.registry.effect.PerksEffect::new);

    /**
     * One effect per perk ({@link games.brennan.dungeontrain.perks.PerkEffectIcons}), by perk id, shown
     * instead of {@link #PERKS} when the player picks one effect per perk.
     */
    public static final java.util.Map<String, DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.SinglePerkEffect>> PERK_EFFECTS =
        registerPerkEffects();

    private static java.util.Map<String, DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.SinglePerkEffect>> registerPerkEffects() {
        java.util.Map<String, DeferredHolder<MobEffect, games.brennan.dungeontrain.registry.effect.SinglePerkEffect>> out =
            new java.util.TreeMap<>();
        for (String perkId : new java.util.TreeSet<>(games.brennan.dungeontrain.perks.PerkEffectIcons.all().keySet())) {
            out.put(perkId, MOB_EFFECTS.register(games.brennan.dungeontrain.perks.PerkEffectIcons.effectPath(perkId),
                () -> new games.brennan.dungeontrain.registry.effect.SinglePerkEffect(perkId)));
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    private ModMobEffects() {}

    /** Call from the mod constructor to attach the {@link DeferredRegister} to the mod-event bus. */
    public static void register(IEventBus modBus) {
        MOB_EFFECTS.register(modBus);
    }
}
