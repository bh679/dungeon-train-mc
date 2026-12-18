package games.brennan.dungeontrain.perks.registry;

import games.brennan.dungeontrain.perks.PerkEffectIcons;
import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.registry.effect.ChestSenseEffect;
import games.brennan.dungeontrain.perks.registry.effect.PerkCooldownEffect;
import games.brennan.dungeontrain.perks.registry.effect.PerksEffect;
import games.brennan.dungeontrain.perks.registry.effect.SinglePerkEffect;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The effects perks show. */
public final class PerkMobEffects {

    private static final DeferredRegister<MobEffect> MOB_EFFECTS =
        DeferredRegister.create(Registries.MOB_EFFECT, PerksMod.NAMESPACE);

    /**
     * Perk cooldowns shown as effects, one per perk with a cooldown
     * ({@link games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects}). Tinted in the perk's class colour.
     */
    public static final DeferredHolder<MobEffect, PerkCooldownEffect> TOTEM_COOLDOWN =
        MOB_EFFECTS.register("totem_cooldown", () -> new PerkCooldownEffect(0xE8956A));

    public static final DeferredHolder<MobEffect, PerkCooldownEffect> SAVE_ALLY_COOLDOWN =
        MOB_EFFECTS.register("save_ally_cooldown", () -> new PerkCooldownEffect(0xF08AA8));

    public static final DeferredHolder<MobEffect, PerkCooldownEffect> CONVERT_COOLDOWN =
        MOB_EFFECTS.register("convert_cooldown", () -> new PerkCooldownEffect(0xA07CFF));

    public static final DeferredHolder<MobEffect, PerkCooldownEffect> CHEST_SENSE_COOLDOWN =
        MOB_EFFECTS.register("chest_sense_cooldown", () -> new PerkCooldownEffect(0xFFD140));

    /** "Chest Sense" — shown while the Chest Sense perk's outlines glow. */
    public static final DeferredHolder<MobEffect, ChestSenseEffect> CHEST_SENSE =
        MOB_EFFECTS.register("chest_sense", ChestSenseEffect::new);

    /** "Perks": shown while the player holds any perk; its tooltip lists them ({@link games.brennan.dungeontrain.perks.PerksStatusEffect}). */
    public static final DeferredHolder<MobEffect, PerksEffect> PERKS =
        MOB_EFFECTS.register("perks", PerksEffect::new);

    /**
     * One effect per perk ({@link PerkEffectIcons}), by perk id, shown
     * instead of {@link #PERKS} when the player picks one effect per perk.
     */
    public static final Map<String, DeferredHolder<MobEffect, SinglePerkEffect>> PERK_EFFECTS =
        registerPerkEffects();

    private static Map<String, DeferredHolder<MobEffect, SinglePerkEffect>> registerPerkEffects() {
        Map<String, DeferredHolder<MobEffect, SinglePerkEffect>> out =
            new TreeMap<>();
        for (String perkId : new TreeSet<>(PerkEffectIcons.all().keySet())) {
            out.put(perkId, MOB_EFFECTS.register(PerkEffectIcons.effectPath(perkId),
                () -> new SinglePerkEffect(perkId)));
        }
        return Collections.unmodifiableMap(out);
    }

    private PerkMobEffects() {}

    public static void register(IEventBus modBus) {
        MOB_EFFECTS.register(modBus);
    }
}
