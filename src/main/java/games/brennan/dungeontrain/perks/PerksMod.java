package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.perks.registry.PerkAttachments;
import games.brennan.dungeontrain.perks.registry.PerkComponents;
import games.brennan.dungeontrain.perks.registry.PerkItems;
import games.brennan.dungeontrain.perks.registry.PerkMenus;
import games.brennan.dungeontrain.perks.registry.PerkMobEffects;
import net.neoforged.bus.api.IEventBus;

/**
 * The perks side's own names and registration. Perk code never imports Dungeon Train's code; what it
 * needs from the train it asks {@link games.brennan.dungeontrain.perks.host.PerksHost}
 * ({@code PerksBoundaryTest} checks this).
 */
public final class PerksMod {

    /** The mod whose event bus perk listeners join. */
    public static final String MOD_ID = "dungeontrain";

    /**
     * The namespace of every perk id, text key and asset. Saves, recipes, packets and train code all
     * hold these ids, so it stays {@code dungeontrain} whichever mod the code lives in.
     */
    public static final String NAMESPACE = "dungeontrain";

    private PerksMod() {}

    /** Called once from the mod constructor, beside Dungeon Train's own registries. */
    public static void register(IEventBus modBus) {
        PerkItems.register(modBus);
        PerkMobEffects.register(modBus);
        PerkMenus.register(modBus);
        PerkAttachments.register(modBus);
        PerkComponents.register(modBus);
    }
}
