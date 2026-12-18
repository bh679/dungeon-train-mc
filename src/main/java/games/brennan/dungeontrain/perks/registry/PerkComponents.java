package games.brennan.dungeontrain.perks.registry;

import com.mojang.serialization.Codec;
import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** What perks save on an item. */
public final class PerkComponents {

    private static final DeferredRegister.DataComponents COMPONENTS =
        DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PerksMod.NAMESPACE);

    /**
     * Re-enchant (Crafter): how many times this item has been re-enchanted on a table, checked against
     * the holder's {@code 1 + rank / 5} and shown in its tooltip. Persistent, synced so the client's
     * table and tooltip agree with the server. See {@code perks/effects/crafter/Reenchant}.
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> REENCHANTS =
        COMPONENTS.registerComponentType("reenchants",
            b -> b.persistent(Codec.intRange(0, Integer.MAX_VALUE)).networkSynchronized(ByteBufCodecs.VAR_INT));

    private PerkComponents() {}

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
    }
}
