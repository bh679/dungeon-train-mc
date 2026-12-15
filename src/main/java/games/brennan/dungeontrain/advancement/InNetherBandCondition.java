package games.brennan.dungeontrain.advancement;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.worldgen.NetherBand;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Set;
import java.util.function.Supplier;

/**
 * {@code dungeontrain:in_nether_band}: the {@code this} entity stands in the overworld's Nether band,
 * netherrack crossfades included ({@link NetherBand#isInNetherBand}).
 *
 * <p>Uneasy Alliance asks this instead of relying on the biome: the band's Nether biomes are only painted
 * on full-core columns at or above sea level, so a ghast that drifts into a crossfade, or sinks low in
 * the core, stands in an overworld biome while still in the band.</p>
 */
public final class InNetherBandCondition implements LootItemCondition {

    public static final String ID = "in_nether_band";

    private static final InNetherBandCondition INSTANCE = new InNetherBandCondition();
    private static final MapCodec<InNetherBandCondition> CODEC = MapCodec.unit(INSTANCE);

    private static final DeferredRegister<LootItemConditionType> TYPES =
        DeferredRegister.create(Registries.LOOT_CONDITION_TYPE, DungeonTrain.MOD_ID);
    private static final Supplier<LootItemConditionType> TYPE =
        TYPES.register(ID, () -> new LootItemConditionType(CODEC));

    private InNetherBandCondition() {}

    /** Call from the mod constructor to attach the {@link DeferredRegister} to the mod-event bus. */
    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }

    @Override
    public LootItemConditionType getType() {
        return TYPE.get();
    }

    @Override
    public Set<LootContextParam<?>> getReferencedContextParams() {
        return Set.of(LootContextParams.THIS_ENTITY);
    }

    @Override
    public boolean test(LootContext context) {
        Entity entity = context.getParamOrNull(LootContextParams.THIS_ENTITY);
        return entity != null
            && context.getLevel().dimension() == Level.OVERWORLD
            && NetherBand.isInNetherBand(context.getLevel(), entity.getBlockX(), entity.getBlockZ());
    }
}
