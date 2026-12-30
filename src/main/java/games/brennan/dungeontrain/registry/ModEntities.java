package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.chatplant.PlantTagEntity;
import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Dungeon Train's own entity types. */
public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
        DeferredRegister.create(Registries.ENTITY_TYPE, DungeonTrain.MOD_ID);

    /** The Riding Trader, the consignment broker: see {@link BrokerEntity}. Sized and tracked like a wandering trader. */
    public static final DeferredHolder<EntityType<?>, EntityType<BrokerEntity>> BROKER =
        ENTITY_TYPES.register("riding_trader", () -> EntityType.Builder
            .<BrokerEntity>of(BrokerEntity::new, MobCategory.CREATURE)
            .sized(0.6f, 1.95f)
            .eyeHeight(1.62f)
            .clientTrackingRange(10)
            .build(DungeonTrain.MOD_ID + ":riding_trader"));

    /** The Archive Bot: see {@link ArchiveBotEntity}. Copper-golem sized; placed by editors, never spawned naturally. */
    public static final DeferredHolder<EntityType<?>, EntityType<ArchiveBotEntity>> ARCHIVE_BOT =
        ENTITY_TYPES.register("archive_bot", () -> EntityType.Builder
            .<ArchiveBotEntity>of(ArchiveBotEntity::new, MobCategory.CREATURE)
            .sized(0.6f, 1.0f)
            .eyeHeight(0.85f)
            .clientTrackingRange(10)
            .build(DungeonTrain.MOD_ID + ":archive_bot"));

    private ModEntities() {}

    /** Call from the mod constructor to attach the register and attributes to the mod-event bus. */
    /** The name over a plant sent by the Live chat or left in a memorial: see {@link PlantTagEntity}. */
    public static final DeferredHolder<EntityType<?>, EntityType<PlantTagEntity>> PLANT_TAG =
        ENTITY_TYPES.register("plant_tag", () -> EntityType.Builder
            .<PlantTagEntity>of(PlantTagEntity::new, MobCategory.MISC)
            .sized(0.1f, 0.1f)
            .fireImmune()
            .noSummon()
            .clientTrackingRange(4)
            .build(DungeonTrain.MOD_ID + ":plant_tag"));

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
        modBus.addListener(ModEntities::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(BROKER.get(), Mob.createMobAttributes().build());
        event.put(ARCHIVE_BOT.get(), ArchiveBotEntity.createAttributes().build());
    }
}
