package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.engine.EngineBlockEntity;
import games.brennan.dungeontrain.block.entity.EngineStarBlockEntity;
import games.brennan.dungeontrain.block.entity.PhotographFrameBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Dungeon Train's own block entity types. */
public final class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, DungeonTrain.MOD_ID);

    /** The master cell of a block photo frame — see {@link PhotographFrameBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PhotographFrameBlockEntity>> PHOTOGRAPH_FRAME =
        BLOCK_ENTITY_TYPES.register("photograph_frame", () -> BlockEntityType.Builder
            .of(PhotographFrameBlockEntity::new, ModBlocks.PHOTOGRAPH_FRAME.get())
            .build(null));

    /** The Drifting Engine Block's coal — see {@link EngineBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EngineBlockEntity>> ENGINE_BLOCK =
        BLOCK_ENTITY_TYPES.register("drifting_engine_block", () -> BlockEntityType.Builder
            .of(EngineBlockEntity::new, ModBlocks.ENGINE_BLOCK.get())
            .build(null));

    /** The Dungeon Chest's lid (its items live outside the world) — see {@link games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlockEntity>> DUNGEON_CHEST =
        BLOCK_ENTITY_TYPES.register("dungeon_chest", () -> BlockEntityType.Builder
            .of(games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlockEntity::new, ModBlocks.DUNGEON_CHEST.get())
            .build(null));

    /** The Engine Star's marker — see {@link EngineStarBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EngineStarBlockEntity>> ENGINE_STAR =
        BLOCK_ENTITY_TYPES.register("engine_star", () -> BlockEntityType.Builder
            .of(EngineStarBlockEntity::new, ModBlocks.ENGINE_STAR.get())
            .build(null));

    /** The mailbox's owner and button state (no letters) — see {@link games.brennan.dungeontrain.block.mail.MailboxBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<games.brennan.dungeontrain.block.mail.MailboxBlockEntity>> MAILBOX =
        BLOCK_ENTITY_TYPES.register("mailbox", () -> BlockEntityType.Builder
            .of(games.brennan.dungeontrain.block.mail.MailboxBlockEntity::new, ModBlocks.MAILBOX.get())
            .build(null));

    /** The Stage Pedestal placeholder's one held item — see {@link games.brennan.dungeontrain.block.stage.StagePedestalBlockEntity}. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<games.brennan.dungeontrain.block.stage.StagePedestalBlockEntity>> STAGE_PEDESTAL =
        BLOCK_ENTITY_TYPES.register("stage_pedestal", () -> BlockEntityType.Builder
            .of(games.brennan.dungeontrain.block.stage.StagePedestalBlockEntity::new,
                games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.pedestalBlock())
            .build(null));

    /** The Stage Sign placeholder (floor and wall): a vanilla sign with its own renderer. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<games.brennan.dungeontrain.block.stage.StageSignBlockEntity>> STAGE_SIGN =
        BLOCK_ENTITY_TYPES.register("stage_sign", () -> BlockEntityType.Builder
            .of(games.brennan.dungeontrain.block.stage.StageSignBlockEntity::new,
                games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.SET.signBlocks(
                    games.brennan.dungeontrain.block.stage.StageSigns.SIGN))
            .build(null));

    /** The Stage Hanging Sign placeholder (ceiling and wall). */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<games.brennan.dungeontrain.block.stage.StageHangingSignBlockEntity>> STAGE_HANGING_SIGN =
        BLOCK_ENTITY_TYPES.register("stage_hanging_sign", () -> BlockEntityType.Builder
            .of(games.brennan.dungeontrain.block.stage.StageHangingSignBlockEntity::new,
                games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks.SET.signBlocks(
                    games.brennan.dungeontrain.block.stage.StageSigns.HANGING_SIGN))
            .build(null));

    private ModBlockEntities() {}

    /** Call from the mod constructor to attach the register to the mod-event bus. */
    public static void register(IEventBus modBus) {
        BLOCK_ENTITY_TYPES.register(modBus);
    }
}
