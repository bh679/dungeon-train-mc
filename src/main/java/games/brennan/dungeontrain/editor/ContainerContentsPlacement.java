package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.block.flag.FlagPlaceholders;
import games.brennan.dungeontrain.worldgen.SilentBlockOps;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Thin decorator over {@link SilentBlockOps#setBlockSilent} for the
 * variant-spawn placement path. When the placed block is a Container BE
 * AND a {@link ContainerContentsPool} has been authored at
 * {@code (plotKey, localPos)}, rolls the pool to synthesise the
 * {@code Items} list and merges it into the BE NBT before placement.
 *
 * <p>When no pool exists (or block has no inventory), this is exactly
 * equivalent to {@code SilentBlockOps.setBlockSilent(level, world, state, beNbt)}.
 *
 * <p>Determinism: the roll is keyed on
 * {@code (worldSeed, carriageIndex, localPos, slot)} via
 * {@link ContainerContentsRoller}, so the same chest at the same world
 * seed always rolls the same contents.</p>
 */
public final class ContainerContentsPlacement {

    private ContainerContentsPlacement() {}

    /**
     * Backward-compat overload — no per-variant link, defers to the
     * cell-level link in {@link ContainerContentsStore}.
     */
    public static void place(ServerLevel level, BlockPos worldPos, BlockState state,
                             @Nullable CompoundTag baseBeNbt, String plotKey,
                             BlockPos localPos, long worldSeed, int carriageIndex) {
        place(level, worldPos, state, baseBeNbt, plotKey, localPos, worldSeed, carriageIndex, null);
    }

    /**
     * Place {@code state} at {@code worldPos}. If a container-contents pool
     * is configured for this position and {@code state} is a Container BE,
     * items are rolled and merged into {@code baseBeNbt}; the resulting NBT
     * is passed to {@link SilentBlockOps#setBlockSilent}.
     *
     * <p>Pool resolution precedence:
     * <ol>
     *   <li>If {@code variantLinkedLootPrefabId} is non-null, fetch the pool
     *       directly from {@link LootPrefabStore}. The per-variant link wins
     *       over the cell-level link so two block-variants at the same cell
     *       can roll from different templates.</li>
     *   <li>Otherwise fall back to
     *       {@link ContainerContentsStore#poolAt(BlockPos)} which reads
     *       through the cell-level link if one exists.</li>
     *   <li>If neither yields a pool, fall back to
     *       {@link BlockLootDefaults#resolveDefaultPool} — a block-type-wide
     *       default (e.g. bookshelves), applied only to cells with no curated
     *       loot of their own.</li>
     * </ol>
     */
    public static void place(ServerLevel level, BlockPos worldPos, BlockState state,
                             @Nullable CompoundTag baseBeNbt, String plotKey,
                             BlockPos localPos, long worldSeed, int carriageIndex,
                             @Nullable String variantLinkedLootPrefabId) {
        place(level, worldPos, state, baseBeNbt, plotKey, localPos, worldSeed,
            carriageIndex, carriageIndex, variantLinkedLootPrefabId);
    }

    /**
     * {@link #place(ServerLevel, BlockPos, BlockState, CompoundTag, String, BlockPos, long, int, String)}
     * with the loot <em>difficulty</em> frame split out from the RNG <em>seed</em> frame.
     *
     * <p>{@code carriageIndex} keys the deterministic roll; {@code diffIndex} is the
     * carriage-equivalent position index driving stat scaling. Callers keyed on a raw
     * world-X (tunnels) must pass {@code floorDiv(worldX, carriageLength)} as
     * {@code diffIndex} — passing the world-X would inflate the tier by ~carriageLength.</p>
     */
    public static void place(ServerLevel level, BlockPos worldPos, BlockState state,
                             @Nullable CompoundTag baseBeNbt, String plotKey,
                             BlockPos localPos, long worldSeed, int carriageIndex, int diffIndex,
                             @Nullable String variantLinkedLootPrefabId) {
        if (games.brennan.dungeontrain.block.ForcedAir.writesAir(state)) {
            // Forced Air in a live stamp is plain air, over whatever was there. No cascade, so the
            // water around a carved pocket is not told to flow into it.
            SilentBlockOps.setBlockSilentNoCascade(level, worldPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), null);
            return;
        }
        FlagPlaceholders.Resolved flag = FlagPlaceholders.resolveInScope(state, level.registryAccess(), level.getSeed());
        if (flag != null) {
            state = flag.state();
            baseBeNbt = flag.nbt();
        }
        state = TrappedChestRoll.matchPartner(level, worldPos, state);
        CompoundTag finalNbt = rollForPlacement(level, state, baseBeNbt, plotKey,
            localPos, worldSeed, carriageIndex, diffIndex, variantLinkedLootPrefabId, level);
        SilentBlockOps.setBlockSilent(level, worldPos, VaultLoot.stateForNbt(state, finalNbt),
            TrappedChestRoll.nbtFor(state, finalNbt));
        TrappedChestRoll.swapPartner(level, worldPos, state);
    }

    /**
     * Worldgen-time twin of {@link #place}. Rolls loot with the same
     * precedence, then writes {@code state} through {@link WorldGenLevel}
     * with {@link Block#UPDATE_CLIENTS} (neighbour-update cascades are unsafe
     * inside the chunkgen decoration window) and stamps the resulting NBT
     * onto the freshly-placed block entity.
     *
     * <p>BE stamping applies to <em>every</em> block entity, not just
     * containers (signs, banners, …), so worldgen placement matches the
     * runtime path. The BE-load-after-setBlock pattern mirrors vanilla
     * {@code StructureTemplate.placeInWorld} and
     * {@link SilentBlockOps#setBlockSilent(ServerLevel, BlockPos, BlockState, CompoundTag)}.</p>
     */
    public static void placeWorldgen(WorldGenLevel level, BlockPos worldPos, BlockState state,
                                     @Nullable CompoundTag baseBeNbt, String plotKey,
                                     BlockPos localPos, long worldSeed, int carriageIndex,
                                     @Nullable String variantLinkedLootPrefabId) {
        placeWorldgen(level, worldPos, state, baseBeNbt, plotKey, localPos, worldSeed,
            carriageIndex, carriageIndex, variantLinkedLootPrefabId);
    }

    /**
     * {@link #placeWorldgen(WorldGenLevel, BlockPos, BlockState, CompoundTag, String, BlockPos, long, int, String)}
     * with the difficulty frame split out from the seed frame — see the {@code diffIndex}
     * overload of {@link #place}.
     */
    public static void placeWorldgen(WorldGenLevel level, BlockPos worldPos, BlockState state,
                                     @Nullable CompoundTag baseBeNbt, String plotKey,
                                     BlockPos localPos, long worldSeed, int carriageIndex, int diffIndex,
                                     @Nullable String variantLinkedLootPrefabId) {
        // Worldgen is always a live placement: Forced Air is air here, scope or not.
        if (games.brennan.dungeontrain.block.ForcedAir.forStamp(state, true) != state) {
            level.setBlock(worldPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            return;
        }
        // WorldGenLevel is not a Level, so pass null for the optional roll
        // context (used only by the furnace-slot path for recipe lookups).
        FlagPlaceholders.Resolved flag = FlagPlaceholders.resolveInScope(state, level.registryAccess(), level.getSeed());
        if (flag != null) {
            state = flag.state();
            baseBeNbt = flag.nbt();
        }
        state = TrappedChestRoll.matchPartner(level, worldPos, state);
        CompoundTag finalNbt = TrappedChestRoll.nbtFor(state, rollForPlacement(level, state, baseBeNbt, plotKey,
            localPos, worldSeed, carriageIndex, diffIndex, variantLinkedLootPrefabId, null));
        level.setBlock(worldPos, VaultLoot.stateForNbt(state, finalNbt), Block.UPDATE_CLIENTS);
        TrappedChestRoll.swapPartner(level, worldPos, state);
        if (finalNbt == null || !state.hasBlockEntity()) return;
        BlockEntity be = level.getBlockEntity(worldPos);
        if (be == null) return;
        // Stamp the BE's coordinate fields so load() doesn't overwrite the
        // freshly-placed position (vanilla BlockEntity.load reads x/y/z).
        CompoundTag positioned = finalNbt.copy();
        positioned.putInt("x", worldPos.getX());
        positioned.putInt("y", worldPos.getY());
        positioned.putInt("z", worldPos.getZ());
        be.loadWithComponents(positioned, level.registryAccess());
        be.setChanged();
    }

    /**
     * Resolve the container-contents pool for {@code (plotKey, localPos)} (or
     * the per-variant loot link) and roll it into {@code baseBeNbt}, returning
     * the merged NBT. Returns {@code baseBeNbt} unchanged when {@code state}
     * is not a container BE or no pool resolves. Performs no world writes.
     *
     * @param registryLevel level supplying {@code registryAccess()} for item
     *                       (de)serialisation — {@link ServerLevel} at runtime,
     *                       {@link WorldGenLevel} at chunkgen.
     * @param rollLevel      optional {@link Level} passed through to
     *                       {@link ContainerContentsRoller#roll} for the
     *                       furnace-slot path; {@code null} at worldgen.
     */
    @Nullable
    public static CompoundTag rollForPlacement(LevelReader registryLevel, BlockState state,
                                               @Nullable CompoundTag baseBeNbt, String plotKey,
                                               BlockPos localPos, long worldSeed, int carriageIndex,
                                               @Nullable String variantLinkedLootPrefabId,
                                               @Nullable Level rollLevel) {
        return rollForPlacement(registryLevel, state, baseBeNbt, plotKey, localPos, worldSeed,
            carriageIndex, carriageIndex, variantLinkedLootPrefabId, rollLevel);
    }

    /**
     * {@link #rollForPlacement(LevelReader, BlockState, CompoundTag, String, BlockPos, long, int, String, Level)}
     * with the difficulty frame split out from the seed frame.
     */
    @Nullable
    public static CompoundTag rollForPlacement(LevelReader registryLevel, BlockState state,
                                               @Nullable CompoundTag baseBeNbt, String plotKey,
                                               BlockPos localPos, long worldSeed, int carriageIndex,
                                               int diffIndex,
                                               @Nullable String variantLinkedLootPrefabId,
                                               @Nullable Level rollLevel) {
        if (!(state.hasBlockEntity() && ContainerContentsRoller.isLootAuthorable(state))) {
            return baseBeNbt;
        }
        boolean brushable = ContainerContentsRoller.isBrushable(state);
        ContainerContentsPool pool;
        if (variantLinkedLootPrefabId != null) {
            pool = LootPrefabStore.load(variantLinkedLootPrefabId)
                .map(LootPrefabStore.Data::pool)
                .orElse(ContainerContentsPool.empty());
        } else {
            pool = ContainerContentsStore.loadFor(plotKey).poolAt(localPos);
        }
        // Brushable blocks (suspicious sand/gravel) with no authored pool keep a vanilla
        // archaeology loot table, so brushing yields loot like world gen.
        if (brushable && pool.isEmpty()) {
            return ContainerContentsRoller.stampArchaeologyLoot(state, baseBeNbt, localPos, worldSeed, carriageIndex);
        }
        pool = poolToPlace(pool, state, diffIndex);
        if (pool.isEmpty()) {
            pool = BlockLootDefaults.resolveDefaultPool(state, localPos, worldSeed, carriageIndex)
                .orElse(ContainerContentsPool.empty());
        }
        if (pool.isEmpty()) return baseBeNbt;
        return ContainerContentsRoller.roll(pool, state, localPos, worldSeed, carriageIndex,
            diffIndex, baseBeNbt, registryLevel.registryAccess(), rollLevel);
    }

    /**
     * The pool a container {@code diffIndex} carriages from spawn is really stamped with: {@code pool}, unless
     * {@code state} is a vault with no loot of its own (it would just refuse the key) or a tribute vault that
     * {@link #tributeAllowed} turns down. Both take vanilla's trial reward. Every pass that rolls an authored
     * pool into a placed block asks this, the ones for blocks built into a template included.
     */
    public static ContainerContentsPool poolToPlace(ContainerContentsPool pool, BlockState state, int diffIndex) {
        if (!VaultLoot.isVault(state) || !pool.isEmpty() && tributeAllowed(pool, diffIndex)) return pool;
        return VaultLoot.defaultPool(ContainerContentsPool.DEFAULT_VAULT_KEY);
    }

    /**
     * Whether {@code pool} may be placed {@code diffIndex} carriages from spawn: always true unless it is a
     * tribute vault's, then {@link #placesTribute}. A tribute vault that may not be placed stamps as a plain
     * trial vault.
     */
    private static boolean tributeAllowed(ContainerContentsPool pool, int diffIndex) {
        if (!VaultLoot.isTributeKey(pool.vaultKey())) return true;
        return placesTribute(games.brennan.dungeonperks.perks.PerksGate.isOn(),
            diffIndex == games.brennan.dungeontrain.train.CarriageContentsPlacer.EDITOR_SENTINEL_PIDX,
            () -> canPayAnyone(diffIndex));
    }

    /**
     * Whether a tribute vault is placed: only where it has something to give, in a room built around one too
     * (Brennan, 2026-12-26). Never while perks are off. An editor preview keeps it whatever is stored: what
     * stands there is saved with the template.
     */
    static boolean placesTribute(boolean perksOn, boolean editorPreview,
                                 java.util.function.BooleanSupplier canPayAnyone) {
        return perksOn && (editorPreview || canPayAnyone.getAsBoolean());
    }

    /**
     * {@link games.brennan.dungeontrain.tribute.TributeChests#canPayAnyone} for a vault at {@code diffIndex},
     * which counts carriages both ways from spawn. False off the server thread, where chests can't be read.
     */
    private static boolean canPayAnyone(int diffIndex) {
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread()) return false;
        return games.brennan.dungeontrain.tribute.TributeChests.canPayAnyone(server, Math.abs(diffIndex));
    }
}
