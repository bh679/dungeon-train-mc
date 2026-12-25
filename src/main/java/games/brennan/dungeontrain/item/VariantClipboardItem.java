package games.brennan.dungeontrain.item;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.BlockVariantPlot;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.ContainerContentsBooks;
import games.brennan.dungeontrain.editor.BookEnchantsCodec;
import games.brennan.dungeontrain.editor.ContainerContentsEntry;
import games.brennan.dungeontrain.editor.StoredBook;
import games.brennan.dungeontrain.editor.PotionForm;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.EditorVariantMirror;
import games.brennan.dungeontrain.editor.VariantCopyRoll;
import games.brennan.dungeontrain.editor.VariantCopyScope;
import games.brennan.dungeontrain.editor.VariantOverlayRenderer;
import games.brennan.dungeontrain.editor.VariantRotation;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Custom mod item produced by the block-variant menu's Copy button.
 * Visually mimics the variant placeholder ghost cube (model JSON parents
 * {@code dungeontrain:block/variant_placeholder}). Carries a snapshot of a variant
 * cell's candidate list, its cell-level lock-id, and — for a dimensional
 * carriage room — the two settings for how the cell behaves across the room's
 * copies, in ItemStack NBT under {@link #NBT_ROOT_KEY} / {@link #NBT_LOCK_ID} /
 * {@link #NBT_COPY_ROLL} / {@link #NBT_COPY_SCOPE}.
 *
 * <p>On {@link #useOn} the item:
 * <ol>
 *   <li>Resolves the editor plot the player is standing in via
 *       {@link BlockVariantPlot#resolveAt} (works for any of the four
 *       editor plot types).</li>
 *   <li>Decodes its NBT snapshot to a {@code List<VariantState>} plus
 *       lock-id.</li>
 *   <li>Writes the list to the plot's sidecar at the targeted cell,
 *       persists, and places {@link CarriageVariantBlocks#emptyPlaceholder()} as the
 *       editor's empty-placeholder sentinel.</li>
 *   <li>Restores the lock-id on the new cell so it joins the original's
 *       lock group — the only way for two cells to end up with the same
 *       lock-id.</li>
 *   <li>Consumes one item.</li>
 * </ol>
 * Steps 2–4 are {@link #pasteAt}, which is also what Effortless Building's shape modes call once
 * per cell ({@code compat.EffortlessBuildingVariants}) to paste a whole floor / wall / box.</p>
 */
public final class VariantClipboardItem extends Item {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Top-level ItemStack NBT key carrying the variant list. */
    public static final String NBT_ROOT_KEY = "dt_variants";

    /** Top-level NBT key carrying the cell-level lock-id (≥1) — absent / 0 means unlocked. */
    public static final String NBT_LOCK_ID = "dt_lockId";

    /**
     * Top-level NBT key carrying the source cell's {@link VariantCopyRoll} id. Absent → {@code
     * default} (follow the room), which is what every clipboard minted before the setting existed
     * says, and what it always meant.
     */
    public static final String NBT_COPY_ROLL = "dt_copyRoll";

    /**
     * The boolean this setting first shipped as on the branch, before it grew a third state. Read
     * as {@link VariantCopyRoll#VARY}, never written — a clipboard already sitting in a dev
     * world's hotbar keeps meaning what it meant.
     */
    public static final String NBT_LEGACY_REROLL = "dt_reroll";

    /**
     * Top-level NBT key carrying the source cell's {@link VariantCopyScope} id. Absent → {@code
     * both}. Written as the id rather than the ordinal so a reordered enum cannot silently
     * repurpose an old clipboard.
     */
    public static final String NBT_COPY_SCOPE = "dt_copyScope";
    /** The cell's multi-space {@code VariantSpan} token. Absent when AUTO. */
    public static final String NBT_SPAN = "dt_span";
    /** True when the source cell's lock group rolls rotation per cell (Rot Free). Absent when locked. */
    public static final String NBT_ROTATION_FREE = "dt_rotFree";
    /** Facing a group reference made from this clipboard pins (mode / mask). Absent = none. */
    private static final String NBT_REF_ROT_MODE = "dt_refRotMode";
    private static final String NBT_REF_ROT_DIRS = "dt_refRotDirs";

    /**
     * Top-level NBT key carrying the source cell's container contents pool
     * (chest / barrel / dispenser loot, fillMin/fillMax). Absent → cell had no
     * authored pool → paste skips the pool write (back-compat with clipboards
     * created before this key existed).
     */
    public static final String NBT_POOL = "dt_pool";

    /** Per-entry sub-keys, kept short for compact NBT. */
    private static final String NBT_STATE = "s";
    private static final String NBT_BENBT = "n";
    private static final String NBT_WEIGHT = "w";
    private static final String NBT_ROT_MODE = "rm";
    private static final String NBT_ROT_DIRS = "rd";
    /** Set when a button, lever or grindstone's directions name surfaces ({@code AttachFacing}). */
    private static final String NBT_ROT_SURFACES = "rs";
    /** Per-entry loot-prefab link id (v6 schema). Absent when the entry has no link. */
    private static final String NBT_LOOT_PREFAB = "lp";
    /** Per-entry entity id (v7 schema, mob entries). Absent for block entries. */
    private static final String NBT_ENTITY_ID = "eid";
    /** Per-entry half-mode ordinal (slabs / stairs / trapdoors). Absent when default RANDOM. */
    private static final String NBT_HALF_MODE = "hm";
    /** Per-entry difficulty band (v8 schema, mob entries). Absent when the default 0/all band. */
    private static final String NBT_DIFF_MIN = "dmin";
    private static final String NBT_DIFF_MAX = "dmax";
    /** v9 per-entry lock-group reference — see {@link VariantState#groupRef}. */
    private static final String NBT_GROUP_REF = "gref";
    /** A reference row's copy of its group's options, encoded as a nested clipboard tag. */
    private static final String NBT_GROUP_STATES = "gstates";
    /** Per-entry redstone-toggle mode ordinal ({@code VariantActive}). Absent when default INACTIVE. */
    private static final String NBT_ACTIVE_MODE = "am";
    /** Per-entry fence / wall connect-mode ordinal ({@code VariantConnect.Mode}). Absent when Default. */
    private static final String NBT_CONNECT_MODE = "cn";
    /** Per-entry column growth, packed ({@code VariantGrowth#toInt}). Absent when off. */
    private static final String NBT_GROWTH = "gr";
    private static final String NBT_PAINTING = "pt";
    private static final String NBT_HUNG = "hg";
    /** Per-entry placement condition token ({@code VariantCondition#id}). Absent when none. */
    private static final String NBT_CONDITION = "if";
    /** Per-entry candle count token ({@code VariantCandles#id}). Absent when as placed. */
    private static final String NBT_CANDLES = "cd";
    /** Per-entry flower pot plant token ({@code VariantPot#id}). Absent when off. */
    private static final String NBT_POT = "po";
    /** Per-entry respawn anchor charge range, packed ({@code VariantCharges#toInt}). Absent when as placed. */
    private static final String NBT_CHARGES = "ch";
    /** Per-entry white bed colour mask ({@code VariantBedColours#mask}). Absent when white only. */
    private static final String NBT_BED_COLOURS = "bc";
    /** Per-entry slime size / End slime type mask ({@code VariantSlime#mask}). Absent when any. */
    private static final String NBT_SLIME = "sl";
    /** Per-entry villager job mode ordinal ({@code VariantVillager.Mode}). Absent when Job. */
    private static final String NBT_VILLAGER = "vj";
    /** Per-entry sign options token ({@code VariantSign#id}). Absent when none. */
    private static final String NBT_SIGN = "sg";
    /** Per-entry trapped-chest chance, 1..100. Absent when 0. */
    private static final String NBT_TRAPPED = "tr";

    /** Pool sub-keys, kept short for compact NBT. */
    private static final String NBT_POOL_FILL_MIN = "fmin";
    private static final String NBT_POOL_FILL_MAX = "fmax";
    /** A vault's unlock key; absent means the default trial key. */
    private static final String NBT_POOL_VAULT_KEY = "vkey";
    private static final String NBT_POOL_ENTRIES = "e";
    /** A vault pool's Best tier, encoded like the pool itself ({@link ContainerContentsPool#best()}). */
    private static final String NBT_POOL_BEST = "best";
    private static final String NBT_POOL_ENTRY_ID = "id";
    private static final String NBT_POOL_ENTRY_COUNT = "c";
    private static final String NBT_POOL_ENTRY_WEIGHT = "w";
    /** Stored vanilla potion id of a potion entry; absent when the entry has none. */
    private static final String NBT_POOL_ENTRY_POTION = "p";
    private static final String NBT_POOL_ENTRY_BOOK = "b";
    /** A book entry's enchantments ({@code BookEnchants}); absent when the entry has none. */
    private static final String NBT_POOL_ENTRY_ENCHANTS = "e";
    /** Random-potion scale-with-distance toggle; absent means the default (on). */
    private static final String NBT_POOL_ENTRY_SCALE = "s";
    /** Random-potion Luck toggle; absent means the default (off). */
    private static final String NBT_POOL_ENTRY_LUCK = "lk";
    /** Random-potion bottle form id; absent means Any. */
    private static final String NBT_POOL_ENTRY_FORM = "f";
    /** Loot prefab a shulker box entry is filled from; absent for an empty box. */
    private static final String NBT_POOL_ENTRY_CONTENTS = "c";

    public VariantClipboardItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel)) return InteractionResult.PASS;
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!player.hasPermissions(2)) {
            sendActionBar(player, Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_requires_op"), ChatFormatting.RED);
            return InteractionResult.FAIL;
        }

        BlockPos placePos = ctx.getClickedPos().relative(ctx.getClickedFace());
        BlockState replaceable = serverLevel.getBlockState(placePos);
        if (!replaceable.canBeReplaced()) {
            placePos = ctx.getClickedPos();
        }

        CarriageDims dims = DungeonTrainWorldData.get(serverLevel).dims();
        BlockVariantPlot plot = BlockVariantPlot.resolveAt(player, dims);
        if (plot == null) {
            sendActionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.stand_in_variant_plot_to_paste"), ChatFormatting.YELLOW);
            return InteractionResult.FAIL;
        }
        BlockPos localPos = placePos.subtract(plot.origin());

        ItemStack stack = ctx.getItemInHand();
        PasteOutcome outcome = pasteAt(serverLevel, player, plot, placePos, stack);
        if (outcome.error() != null) {
            sendActionBar(player, outcome.error(), outcome.errorColour());
            return InteractionResult.FAIL;
        }
        try {
            plot.save();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] VariantClipboard save failed for {}: {}", plot.key(), e.toString());
            sendActionBar(player, Component.translatable("chat.dungeontrain.editor_bar.common.save_failed", e.getClass().getSimpleName()), ChatFormatting.RED);
            return InteractionResult.FAIL;
        }
        boolean poolPasted = savePool(player, plot, outcome);

        sendActionBar(player, Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_pasted_at",
                outcome.stateCount(), localPos.getX(), localPos.getY(), localPos.getZ(),
                lockSuffix(outcome.lockId()), poolSuffix(poolPasted ? outcome.pool() : null)),
            ChatFormatting.GREEN);
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    /**
     * What one {@link #pasteAt} did — or, when {@code error} is set, why it did nothing. The pool
     * is handed back rather than written because its store is saved separately from the plot
     * ({@link #savePool}): a bulk paste writes many cells and saves each store once.
     */
    public record PasteOutcome(int stateCount, int lockId, @Nullable ContainerContentsPool pool,
                               @Nullable Component error, @Nullable ChatFormatting errorColour) {
        static PasteOutcome fail(Component error, ChatFormatting colour) {
            return new PasteOutcome(0, 0, null, error, colour);
        }
    }

    /**
     * Paste this clipboard's cell onto {@code placePos} of {@code plot} — the placeholder block
     * (plus block-entity NBT), the variant pool, the two repeating-room settings, the lock-id
     * (and its group's roll), the live mirror, and the pool write into the plot's contents store.
     * Does <b>not</b> save the plot or the contents store, so a caller pasting many cells
     * ({@link games.brennan.dungeontrain.compat.EffortlessBuildingVariants}) can save once.
     */
    public static PasteOutcome pasteAt(ServerLevel serverLevel, ServerPlayer player, BlockVariantPlot plot,
                                       BlockPos placePos, ItemStack stack) {
        BlockPos localPos = placePos.subtract(plot.origin());
        if (!plot.inBounds(localPos)) {
            return PasteOutcome.fail(Component.translatable("chat.dungeontrain.editor_bar.common.outside_footprint"), ChatFormatting.YELLOW);
        }
        CompoundTag tag = readClipboardTag(stack);
        List<VariantState> states = decodeStates(tag);
        int lockId = decodeLockId(tag);
        ContainerContentsPool pool = decodePool(tag);
        VariantCopyRoll copyRoll = decodeCopyRoll(tag);
        VariantCopyScope copyScope = decodeCopyScope(tag);
        games.brennan.dungeontrain.editor.VariantSpan span = decodeSpan(tag);
        boolean rotationFree = decodeRotationFree(tag);
        if (states.size() < CarriageVariantBlocks.MIN_STATES_PER_ENTRY) {
            return PasteOutcome.fail(Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_needs_min_variants",
                CarriageVariantBlocks.MIN_STATES_PER_ENTRY), ChatFormatting.YELLOW);
        }

        // Match the source cell's appearance: place the first variant's
        // BlockState (with NBT if present) so the pasted placeholder reads
        // the same as the original. The empty-placeholder sentinel is kept
        // as the ghost-cube placeholder block so the "leave empty at spawn"
        // cell type stays visible. Mirrors the Add-on-empty-cell path that
        // captures the player's placed base block as the first variant
        // without replacing the world block.
        VariantState first = states.get(0);
        if (CarriageVariantBlocks.isEmptyPlaceholder(first.state())) {
            serverLevel.setBlock(placePos, CarriageVariantBlocks.emptyPlaceholder(), 3);
        } else {
            placeEntryBlock(serverLevel, placePos, first);
        }

        // Write to the sidecar (states first, then lockId so setLockId's
        // "cell must exist" precondition is satisfied).
        plot.put(localPos, states);
        // The two repeating-room settings the copy captured. Both are no-ops on a plot that cannot
        // repeat, so a room cell pasted into a carriage simply arrives without them — which is what
        // they mean there.
        plot.setCopyRoll(localPos, copyRoll);
        plot.setCopyScope(localPos, copyScope);
        plot.setSpan(localPos, span);
        if (lockId > 0) {
            // Rot Lock / Rot Free belongs to the group, and a group that already exists keeps its
            // own: extending a group with a clipboard copied before its Rot toggle was flipped must
            // not quietly flip it back. Only a paste that starts the group brings the copied value.
            boolean joinsExistingGroup = false;
            boolean existingFree = false;
            for (net.minecraft.core.BlockPos member : plot.positionsWithLockId(lockId)) {
                if (member.equals(localPos)) continue;
                joinsExistingGroup = true;
                existingFree |= plot.rotationFreeAt(member);
            }
            boolean groupRotationFree = joinsExistingGroup ? existingFree : rotationFree;
            plot.setLockId(localPos, lockId);
            // Every cell in a lock group draws one index, so they must agree about how they roll:
            // a member that repeated while the rest varied would show a different block from its
            // siblings in every copy but the first. The pasted value wins and the group follows
            // it — the same thing the menu's own button does. Scope (room / copies / both) is a
            // group setting too, so it follows the same way.
            for (net.minecraft.core.BlockPos sibling : plot.positionsWithLockId(lockId)) {
                if (sibling.equals(localPos)) continue;
                plot.setCopyRoll(sibling, copyRoll);
                plot.setCopyScope(sibling, copyScope);
            }
            // Every member agrees, as the menu's Rot button sets the whole group at once.
            for (net.minecraft.core.BlockPos member : plot.positionsWithLockId(lockId)) {
                plot.setRotationFree(member, groupRotationFree);
            }
        }

        // A pasted cell keeps the condition targets it was copied with: a group prefab means what
        // it said where it was made, so nothing here retargets it (or its neighbours).

        // Mirror the pasted variant pool (+ reflected base block) to the
        // symmetric cells when the plot's "V" toggle is on — parity with the
        // shift-click add and break paths, which otherwise leaves a paste
        // looking like a plain mirrored block on the far side.
        EditorVariantMirror.mirrorEditLive(serverLevel, plot, localPos, states, false);

        // Refresh the all-faces lock-id overlay so the new badge shows
        // immediately without waiting for the next overlay tick.
        if (lockId > 0) {
            VariantOverlayRenderer.pushLockIdSnapshot(player);
        }

        if (pool != null) {
            ContainerContentsStore.loadFor(plot.key()).putPool(localPos, pool);
        }
        return new PasteOutcome(states.size(), lockId, pool, null, null);
    }

    /**
     * Place one variant entry's own block at {@code placePos}: its state, its block-entity NBT, and —
     * for a door / bed / tall plant — the partner half (only into an empty space; never over a
     * build). Used for the clipboard's placeholder and for Place by Weight's plain blocks.
     */
    public static void placeEntryBlock(ServerLevel serverLevel, BlockPos placePos, VariantState entry) {
        serverLevel.setBlock(placePos, entry.state(), 3);
        if (entry.hasBlockEntityData()) {
            BlockEntity be = serverLevel.getBlockEntity(placePos);
            if (be != null) {
                CompoundTag merged = entry.blockEntityNbt().copy();
                merged.putInt("x", placePos.getX());
                merged.putInt("y", placePos.getY());
                merged.putInt("z", placePos.getZ());
                be.loadWithComponents(merged, serverLevel.registryAccess());
                be.setChanged();
            }
        }
        if (games.brennan.dungeontrain.editor.MultiBlockFootprint.isMultiSpace(entry.state())) {
            BlockPos partnerPos = placePos.offset(
                games.brennan.dungeontrain.editor.MultiBlockFootprint.partnerOffset(entry.state()));
            if (serverLevel.getBlockState(partnerPos).canBeReplaced()) {
                games.brennan.dungeontrain.worldgen.SilentBlockOps.setBlockSilent(serverLevel, partnerPos,
                    games.brennan.dungeontrain.editor.MultiBlockFootprint.partnerState(entry.state()));
            }
        }
    }

    /**
     * Save the plot's contents store after a paste that carried a pool. Runs after the plot save
     * so a pool-save IOException doesn't roll back the (already-persisted) variant write — failure
     * is degraded: variants pasted, pool didn't. Returns whether a pool was persisted.
     */
    public static boolean savePool(ServerPlayer player, BlockVariantPlot plot, PasteOutcome outcome) {
        if (outcome.pool() == null) return false;
        try {
            ContainerContentsStore.loadFor(plot.key()).save();
            return true;
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] VariantClipboard pool save failed for {}: {}",
                plot.key(), e.toString());
            sendActionBar(player, Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_pool_save_failed",
                e.getClass().getSimpleName()), ChatFormatting.YELLOW);
            return false;
        }
    }

    /**
     * Encode a variant list + cell lock-id into a fresh {@link CompoundTag}
     * ready for {@link ItemStack#setTag}. No pool captured.
     */
    public static CompoundTag encodeStates(List<VariantState> states, int lockId) {
        return encodeStates(states, lockId, null);
    }

    /**
     * Encode a variant list + lock-id + pool <b>and the cell's two repeating-room settings</b>.
     *
     * <p>Copy is a snapshot of a cell, and these are authored on the cell exactly as the lock-id
     * is — a paste that dropped them handed back something that looked identical in the menu and
     * stamped differently down the hall. Both are written only when they are not their default, so
     * a clipboard from an ordinary cell is byte-identical to what this produced before.</p>
     */
    public static CompoundTag encodeStates(List<VariantState> states, int lockId,
                                           @Nullable ContainerContentsPool pool,
                                           VariantCopyRoll roll, VariantCopyScope scope) {
        CompoundTag root = encodeStates(states, lockId, pool);
        if (roll != null && !roll.isDefault()) {
            root.putString(NBT_COPY_ROLL, roll.id());
        }
        if (scope != null && !scope.isDefault()) {
            root.putString(NBT_COPY_SCOPE, scope.id());
        }
        return root;
    }

    /** The captured copy roll; {@link VariantCopyRoll#DEFAULT} for a clipboard that carries none. */
    public static VariantCopyRoll decodeCopyRoll(@Nullable CompoundTag tag) {
        if (tag == null) return VariantCopyRoll.DEFAULT;
        if (tag.contains(NBT_COPY_ROLL)) return VariantCopyRoll.parse(tag.getString(NBT_COPY_ROLL));
        // The superseded boolean, still honoured so an older clipboard pastes what it captured.
        return tag.getBoolean(NBT_LEGACY_REROLL) ? VariantCopyRoll.VARY : VariantCopyRoll.DEFAULT;
    }

    /** Add the cell's multi-space span to an encoded clipboard tag (omitted when AUTO). */
    public static CompoundTag withSpan(CompoundTag root, games.brennan.dungeontrain.editor.VariantSpan span) {
        if (span != null && !span.isDefault()) {
            root.putString(NBT_SPAN, span.toToken());
        }
        return root;
    }

    /** Add the lock group's Rot Free setting to an encoded clipboard tag (omitted when locked). */
    public static CompoundTag withRotationFree(CompoundTag root, boolean free) {
        if (free) root.putBoolean(NBT_ROTATION_FREE, true);
        return root;
    }

    /**
     * Add the facing a reference made from this clipboard pins ({@code GroupRefFacing}): the copied
     * block's facing when its group is Rot Free. Omitted for a default rotation, so every clipboard
     * made before it, and every copy of a locked group, reads as a plain reference.
     */
    public static CompoundTag withRefRotation(CompoundTag root, @Nullable VariantRotation rotation) {
        if (rotation != null && !rotation.isDefault()) {
            root.putByte(NBT_REF_ROT_MODE, (byte) rotation.mode().ordinal());
            root.putByte(NBT_REF_ROT_DIRS, (byte) rotation.dirMask());
        }
        return root;
    }

    /** The facing a reference made from this clipboard pins; {@link VariantRotation#NONE} when none. */
    public static VariantRotation decodeRefRotation(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_REF_ROT_MODE, Tag.TAG_BYTE)) return VariantRotation.NONE;
        int ord = tag.getByte(NBT_REF_ROT_MODE) & 0xFF;
        VariantRotation.Mode[] modes = VariantRotation.Mode.values();
        if (ord >= modes.length) return VariantRotation.NONE;
        return new VariantRotation(modes[ord], tag.getByte(NBT_REF_ROT_DIRS) & 0xFF);
    }

    /** The captured Rot Free setting; false (locked) for a clipboard that carries none. */
    public static boolean decodeRotationFree(@Nullable CompoundTag tag) {
        return tag != null && tag.getBoolean(NBT_ROTATION_FREE);
    }

    /** The captured multi-space span; AUTO for a clipboard that carries none. */
    public static games.brennan.dungeontrain.editor.VariantSpan decodeSpan(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_SPAN)) return games.brennan.dungeontrain.editor.VariantSpan.NONE;
        return games.brennan.dungeontrain.editor.VariantSpan.fromToken(tag.getString(NBT_SPAN));
    }

    /** The captured copy scope; {@link VariantCopyScope#BOTH} for a clipboard that carries none. */
    public static VariantCopyScope decodeCopyScope(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_COPY_SCOPE)) return VariantCopyScope.BOTH;
        return VariantCopyScope.parse(tag.getString(NBT_COPY_SCOPE));
    }

    /**
     * Encode a variant list + cell lock-id + container contents pool into a
     * fresh {@link CompoundTag}. The pool is written under {@link #NBT_POOL}
     * only when non-trivial (entries present or fillRange non-default), so
     * cells that were never authored stay clipboard-compatible with the
     * pre-pool format.
     */
    public static CompoundTag encodeStates(List<VariantState> states, int lockId,
                                           @Nullable ContainerContentsPool pool) {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (VariantState s : states) {
            CompoundTag entry = new CompoundTag();
            if (s.isMob()) {
                // Mob entry: state field is the empty-placeholder sentinel and
                // adds no information — omit on the wire and let the decoder
                // route via the eid key.
                entry.putString(NBT_ENTITY_ID, s.entityId().toString());
            } else {
                entry.putString(NBT_STATE, BlockStateParser.serialize(s.state()));
            }
            if (s.hasBlockEntityData()) {
                entry.put(NBT_BENBT, s.blockEntityNbt());
            }
            if (s.weight() != 1) {
                entry.putInt(NBT_WEIGHT, s.weight());
            }
            VariantRotation rot = s.rotation();
            if (!rot.isDefault()) {
                entry.putByte(NBT_ROT_MODE, (byte) rot.mode().ordinal());
                entry.putByte(NBT_ROT_DIRS, (byte) rot.dirMask());
                if (games.brennan.dungeontrain.editor.AttachFacing.isAttach(s.state())) {
                    entry.putBoolean(NBT_ROT_SURFACES, true);
                }
            }
            if (s.linkedLootPrefabId() != null) {
                entry.putString(NBT_LOOT_PREFAB, s.linkedLootPrefabId());
            }
            if (!s.half().isDefault()) {
                entry.putByte(NBT_HALF_MODE, (byte) s.half().mode().ordinal());
            }
            if (!s.difficulty().isDefault()) {
                entry.putInt(NBT_DIFF_MIN, s.difficulty().min());
                entry.putInt(NBT_DIFF_MAX, s.difficulty().max());
            }
            if (s.isGroupRef()) {
                entry.putInt(NBT_GROUP_REF, s.groupRef());
                if (!s.groupStates().isEmpty()) {
                    entry.put(NBT_GROUP_STATES, encodeStates(s.groupStates(), 0));
                }
            }
            if (!s.active().isDefault()) {
                entry.putByte(NBT_ACTIVE_MODE, (byte) s.active().mode().ordinal());
            }
            if (s.isConditional()) {
                entry.putString(NBT_CONDITION, s.condition().id());
            }
            if (!s.connect().isDefault()) {
                entry.putByte(NBT_CONNECT_MODE, (byte) s.connect().ordinal());
            }
            if (!s.growth().isDefault()) {
                entry.putInt(NBT_GROWTH, s.growth().toInt());
            }
            if (!s.painting().isDefault()) {
                entry.putString(NBT_PAINTING, s.painting().id());
            }
            if (!s.hung().isDefault()) {
                entry.putString(NBT_HUNG, s.hung().id());
            }
            if (!s.candles().isDefault()) {
                entry.putString(NBT_CANDLES, s.candles().id());
            }
            if (!s.pot().isDefault()) {
                entry.putString(NBT_POT, s.pot().id());
            }
            if (s.trapped() > 0) {
                entry.putInt(NBT_TRAPPED, s.trapped());
            }
            if (!s.charges().isDefault()) {
                entry.putInt(NBT_CHARGES, s.charges().toInt());
            }
            if (!s.bedColours().isDefault()) {
                entry.putInt(NBT_BED_COLOURS, s.bedColours().mask());
            }
            if (!s.slime().isDefault()) {
                entry.putInt(NBT_SLIME, s.slime().mask());
            }
            if (!s.villager().isDefault()) {
                entry.putByte(NBT_VILLAGER, (byte) s.villager().ordinal());
            }
            if (!s.sign().isDefault()) {
                entry.putString(NBT_SIGN, s.sign().id());
            }
            list.add(entry);
        }
        root.put(NBT_ROOT_KEY, list);
        if (lockId > 0) {
            root.putInt(NBT_LOCK_ID, lockId);
        }
        if (pool != null && (!pool.isEmpty() || !pool.isDefaultRange())) {
            root.put(NBT_POOL, encodePool(pool));
        }
        return root;
    }

    /**
     * Encode a {@link ContainerContentsPool} into a sub-compound. Default-range
     * fields are omitted from the NBT to keep clipboard-item NBT compact.
     */
    public static CompoundTag encodePool(ContainerContentsPool pool) {
        CompoundTag tag = new CompoundTag();
        if (pool.fillMin() != 0) {
            tag.putInt(NBT_POOL_FILL_MIN, pool.fillMin());
        }
        if (pool.fillMax() != ContainerContentsPool.FILL_ALL) {
            tag.putInt(NBT_POOL_FILL_MAX, pool.fillMax());
        }
        if (!pool.isDefaultVaultKey()) {
            tag.putString(NBT_POOL_VAULT_KEY, pool.vaultKey());
        }
        ListTag entries = new ListTag();
        if (pool.best() != null) tag.put(NBT_POOL_BEST, encodePool(pool.best()));
        for (ContainerContentsEntry e : pool.entries()) {
            CompoundTag et = new CompoundTag();
            et.putString(NBT_POOL_ENTRY_ID, e.itemId().toString());
            et.putInt(NBT_POOL_ENTRY_COUNT, e.count());
            et.putInt(NBT_POOL_ENTRY_WEIGHT, e.weight());
            if (e.potionId() != null) et.putString(NBT_POOL_ENTRY_POTION, e.potionId().toString());
            if (!e.scaleWithDistance()) et.putBoolean(NBT_POOL_ENTRY_SCALE, false);
            if (e.includeLuck()) et.putBoolean(NBT_POOL_ENTRY_LUCK, true);
            if (e.potionForm() != PotionForm.ANY) et.putString(NBT_POOL_ENTRY_FORM, e.potionForm().id());
            if (e.book() != null) et.put(NBT_POOL_ENTRY_BOOK, ContainerContentsBooks.toNbt(e.book()));
            if (e.enchants() != null) et.put(NBT_POOL_ENTRY_ENCHANTS, BookEnchantsCodec.toNbt(e.enchants()));
            if (e.hasContents()) et.putString(NBT_POOL_ENTRY_CONTENTS, e.contents());
            entries.add(et);
        }
        tag.put(NBT_POOL_ENTRIES, entries);
        return tag;
    }

    /**
     * Decode the container contents pool from a clipboard tag. Returns
     * {@code null} when the source clipboard never carried a pool — paste
     * preserves the destination's existing pool in that case (back-compat
     * with clipboards created before the pool field existed).
     */
    public static @Nullable ContainerContentsPool decodePool(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_POOL, Tag.TAG_COMPOUND)) return null;
        CompoundTag pt = tag.getCompound(NBT_POOL);
        int fillMin = pt.contains(NBT_POOL_FILL_MIN, Tag.TAG_INT)
            ? pt.getInt(NBT_POOL_FILL_MIN) : 0;
        int fillMax = pt.contains(NBT_POOL_FILL_MAX, Tag.TAG_INT)
            ? pt.getInt(NBT_POOL_FILL_MAX) : ContainerContentsPool.FILL_ALL;
        String vaultKey = pt.contains(NBT_POOL_VAULT_KEY, Tag.TAG_STRING)
            ? pt.getString(NBT_POOL_VAULT_KEY) : ContainerContentsPool.DEFAULT_VAULT_KEY;
        List<ContainerContentsEntry> entries = new ArrayList<>();
        if (pt.contains(NBT_POOL_ENTRIES, Tag.TAG_LIST)) {
            ListTag list = pt.getList(NBT_POOL_ENTRIES, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag et = list.getCompound(i);
                String idStr = et.getString(NBT_POOL_ENTRY_ID);
                if (idStr == null || idStr.isEmpty()) continue;
                ResourceLocation id = ResourceLocation.tryParse(idStr);
                if (id == null) continue;
                int count = et.contains(NBT_POOL_ENTRY_COUNT, Tag.TAG_INT)
                    ? et.getInt(NBT_POOL_ENTRY_COUNT) : 1;
                int weight = et.contains(NBT_POOL_ENTRY_WEIGHT, Tag.TAG_INT)
                    ? et.getInt(NBT_POOL_ENTRY_WEIGHT) : 1;
                ResourceLocation potionId = et.contains(NBT_POOL_ENTRY_POTION, Tag.TAG_STRING)
                    ? ResourceLocation.tryParse(et.getString(NBT_POOL_ENTRY_POTION)) : null;
                boolean scale = !et.contains(NBT_POOL_ENTRY_SCALE, Tag.TAG_BYTE)
                    || et.getBoolean(NBT_POOL_ENTRY_SCALE);
                PotionForm form = et.contains(NBT_POOL_ENTRY_FORM, Tag.TAG_STRING)
                    ? PotionForm.parse(et.getString(NBT_POOL_ENTRY_FORM)) : PotionForm.ANY;
                StoredBook book = et.contains(NBT_POOL_ENTRY_BOOK, Tag.TAG_COMPOUND)
                    ? ContainerContentsBooks.fromNbt(et.getCompound(NBT_POOL_ENTRY_BOOK)) : null;
                entries.add(new ContainerContentsEntry(id, count, weight)
                    .withPotion(potionId).withScaleWithDistance(scale).withPotionForm(form)
                    .withIncludeLuck(et.getBoolean(NBT_POOL_ENTRY_LUCK))
                    .withBook(book)
                    .withEnchants(et.contains(NBT_POOL_ENTRY_ENCHANTS, Tag.TAG_COMPOUND)
                        ? BookEnchantsCodec.fromNbt(et.getCompound(NBT_POOL_ENTRY_ENCHANTS)) : null)
                    .withContents(et.contains(NBT_POOL_ENTRY_CONTENTS, Tag.TAG_STRING)
                        ? et.getString(NBT_POOL_ENTRY_CONTENTS) : null));
            }
        }
        ContainerContentsPool best = null;
        if (pt.contains(NBT_POOL_BEST, Tag.TAG_COMPOUND)) {
            CompoundTag wrap = new CompoundTag();
            wrap.put(NBT_POOL, pt.getCompound(NBT_POOL_BEST));
            best = decodePool(wrap);
        }
        return new ContainerContentsPool(entries, fillMin, fillMax, vaultKey, best);
    }

    /** Decode the variant list from an ItemStack's NBT. Empty list when malformed. */
    public static List<VariantState> decodeStates(@Nullable CompoundTag tag) {
        List<VariantState> out = new ArrayList<>();
        if (tag == null || !tag.contains(NBT_ROOT_KEY, Tag.TAG_LIST)) return out;
        ListTag list = tag.getList(NBT_ROOT_KEY, Tag.TAG_COMPOUND);
        HolderLookup.RegistryLookup<net.minecraft.world.level.block.Block> blocks =
            BuiltInRegistries.BLOCK.asLookup();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int weight = entry.contains(NBT_WEIGHT, Tag.TAG_INT) ? entry.getInt(NBT_WEIGHT) : 1;
            VariantRotation rotation = VariantRotation.NONE;
            if (entry.contains(NBT_ROT_MODE, Tag.TAG_BYTE)) {
                int ord = entry.getByte(NBT_ROT_MODE) & 0xFF;
                int mask = entry.contains(NBT_ROT_DIRS, Tag.TAG_BYTE)
                    ? entry.getByte(NBT_ROT_DIRS) & 0xFF
                    : 0;
                VariantRotation.Mode[] modes = VariantRotation.Mode.values();
                if (ord >= 0 && ord < modes.length) {
                    rotation = new VariantRotation(modes[ord], mask);
                }
            }
            CompoundTag beNbt = entry.contains(NBT_BENBT, Tag.TAG_COMPOUND)
                ? entry.getCompound(NBT_BENBT) : null;
            games.brennan.dungeontrain.editor.VariantHalf half = games.brennan.dungeontrain.editor.VariantHalf.NONE;
            if (entry.contains(NBT_HALF_MODE, Tag.TAG_BYTE)) {
                int ord = entry.getByte(NBT_HALF_MODE) & 0xFF;
                games.brennan.dungeontrain.editor.VariantHalf.Mode[] modes =
                    games.brennan.dungeontrain.editor.VariantHalf.Mode.values();
                if (ord >= 0 && ord < modes.length) {
                    half = new games.brennan.dungeontrain.editor.VariantHalf(modes[ord]);
                }
            }
            games.brennan.dungeontrain.editor.VariantActive active =
                games.brennan.dungeontrain.editor.VariantActive.NONE;
            if (entry.contains(NBT_ACTIVE_MODE, Tag.TAG_BYTE)) {
                int ord = entry.getByte(NBT_ACTIVE_MODE) & 0xFF;
                games.brennan.dungeontrain.editor.VariantActive.Mode[] modes =
                    games.brennan.dungeontrain.editor.VariantActive.Mode.values();
                if (ord >= 0 && ord < modes.length) {
                    active = new games.brennan.dungeontrain.editor.VariantActive(modes[ord]);
                }
            }
            games.brennan.dungeontrain.editor.VariantDifficulty difficulty =
                games.brennan.dungeontrain.editor.VariantDifficulty.NONE;
            if (entry.contains(NBT_DIFF_MIN, Tag.TAG_INT) || entry.contains(NBT_DIFF_MAX, Tag.TAG_INT)) {
                int dmin = entry.contains(NBT_DIFF_MIN, Tag.TAG_INT) ? entry.getInt(NBT_DIFF_MIN) : 0;
                int dmax = entry.contains(NBT_DIFF_MAX, Tag.TAG_INT)
                    ? entry.getInt(NBT_DIFF_MAX)
                    : games.brennan.dungeontrain.editor.VariantDifficulty.ALL;
                difficulty = new games.brennan.dungeontrain.editor.VariantDifficulty(dmin, dmax);
            }
            games.brennan.dungeontrain.editor.VariantCondition condition =
                games.brennan.dungeontrain.editor.VariantCondition.parse(
                    entry.contains(NBT_CONDITION, Tag.TAG_STRING) ? entry.getString(NBT_CONDITION) : null);
            // v7 mob entry: presence of NBT_ENTITY_ID drives the mob branch.
            if (entry.contains(NBT_ENTITY_ID, Tag.TAG_STRING)) {
                String eidStr = entry.getString(NBT_ENTITY_ID);
                ResourceLocation eid = ResourceLocation.tryParse(eidStr);
                if (eid == null) {
                    LOGGER.warn("[DungeonTrain] VariantClipboard: skipping bad entity id '{}'", eidStr);
                    continue;
                }
                out.add(VariantState.ofMob(eid, beNbt, weight, rotation).withHalf(half).withDifficulty(difficulty)
                    .withCondition(condition)
                    .withSlime(entry.contains(NBT_SLIME, Tag.TAG_INT)
                        ? new games.brennan.dungeontrain.editor.VariantSlime(entry.getInt(NBT_SLIME))
                        : games.brennan.dungeontrain.editor.VariantSlime.NONE)
                    .withVillager(games.brennan.dungeontrain.editor.VariantVillager.Mode.fromOrdinal(
                        entry.contains(NBT_VILLAGER, Tag.TAG_BYTE) ? entry.getByte(NBT_VILLAGER) : 0))
                    .withBedColours(entry.contains(NBT_BED_COLOURS, Tag.TAG_INT)
                        ? new games.brennan.dungeontrain.editor.VariantBedColours(entry.getInt(NBT_BED_COLOURS))
                        : games.brennan.dungeontrain.editor.VariantBedColours.WHITE_ONLY));
                continue;
            }
            String stateStr = entry.getString(NBT_STATE);
            if (stateStr == null || stateStr.isEmpty()) continue;
            BlockState state;
            try {
                state = BlockStateParser.parseForBlock(blocks, stateStr, false).blockState();
            } catch (Exception e) {
                LOGGER.warn("[DungeonTrain] VariantClipboard: skipping bad state '{}' ({})",
                    stateStr, e.getMessage());
                continue;
            }
            // A clipboard made before surfaces were offered: its directions only turned the block.
            if (!entry.getBoolean(NBT_ROT_SURFACES) && !entry.contains(NBT_GROUP_REF, Tag.TAG_INT)) {
                BlockState captured = state;
                state = games.brennan.dungeontrain.editor.AttachFacing.legacyState(captured, rotation);
                rotation = games.brennan.dungeontrain.editor.AttachFacing.legacyRotation(captured, rotation);
            }
            String lootPrefab = null;
            if (entry.contains(NBT_LOOT_PREFAB, Tag.TAG_STRING)) {
                String raw = entry.getString(NBT_LOOT_PREFAB);
                if (!raw.isEmpty()) lootPrefab = raw;
            }
            int groupRef = entry.contains(NBT_GROUP_REF, Tag.TAG_INT) ? entry.getInt(NBT_GROUP_REF) : 0;
            games.brennan.dungeontrain.editor.VariantConnect.Mode connect =
                games.brennan.dungeontrain.editor.VariantConnect.Mode.fromOrdinal(
                    entry.contains(NBT_CONNECT_MODE, Tag.TAG_BYTE) ? entry.getByte(NBT_CONNECT_MODE) & 0xFF : 0);
            games.brennan.dungeontrain.editor.VariantGrowth growth = entry.contains(NBT_GROWTH, Tag.TAG_INT)
                ? games.brennan.dungeontrain.editor.VariantGrowth.fromInt(entry.getInt(NBT_GROWTH))
                : games.brennan.dungeontrain.editor.VariantGrowth.NONE;
            games.brennan.dungeontrain.editor.VariantPainting painting = entry.contains(NBT_PAINTING, Tag.TAG_STRING)
                ? games.brennan.dungeontrain.editor.VariantPainting.parse(entry.getString(NBT_PAINTING))
                : null;
            out.add(new VariantState(state, beNbt, weight, rotation, lootPrefab, null, half,
                difficulty, groupRef, active, connect, growth,
                painting == null ? games.brennan.dungeontrain.editor.VariantPainting.NONE : painting,
                games.brennan.dungeontrain.editor.HungPainting.parse(
                    entry.contains(NBT_HUNG, Tag.TAG_STRING) ? entry.getString(NBT_HUNG) : null),
                groupRef > 0 && entry.contains(NBT_GROUP_STATES, Tag.TAG_COMPOUND)
                    ? decodeStates(entry.getCompound(NBT_GROUP_STATES)) : List.of(),
                condition,
                games.brennan.dungeontrain.editor.VariantCandles.parse(
                    entry.contains(NBT_CANDLES, Tag.TAG_STRING) ? entry.getString(NBT_CANDLES) : null),
                games.brennan.dungeontrain.editor.VariantPot.parse(
                    entry.contains(NBT_POT, Tag.TAG_STRING) ? entry.getString(NBT_POT) : null),
                entry.contains(NBT_TRAPPED, Tag.TAG_INT) ? entry.getInt(NBT_TRAPPED) : 0,
                entry.contains(NBT_CHARGES, Tag.TAG_INT)
                    ? games.brennan.dungeontrain.editor.VariantCharges.fromInt(entry.getInt(NBT_CHARGES))
                    : games.brennan.dungeontrain.editor.VariantCharges.AS_PLACED,
                entry.contains(NBT_BED_COLOURS, Tag.TAG_INT)
                    ? new games.brennan.dungeontrain.editor.VariantBedColours(entry.getInt(NBT_BED_COLOURS))
                    : games.brennan.dungeontrain.editor.VariantBedColours.WHITE_ONLY)
                .withSign(games.brennan.dungeontrain.editor.VariantSign.parse(
                    entry.contains(NBT_SIGN, Tag.TAG_STRING) ? entry.getString(NBT_SIGN) : null)));
        }
        return out;
    }

    /**
     * Read the clipboard tag from {@link DataComponents#CUSTOM_DATA}. Returns
     * {@code null} for stacks without our component (fresh creative-tab pulls)
     * so the existing decode helpers preserve their "absent → empty list"
     * contract.
     */
    public static @Nullable CompoundTag readClipboardTag(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return (data == null || data.isEmpty()) ? null : data.copyTag();
    }

    /** Write the clipboard tag into {@link DataComponents#CUSTOM_DATA}. */
    public static void writeClipboardTag(ItemStack stack, CompoundTag tag) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /** Decode the cell lock-id from an ItemStack's NBT. Returns 0 when absent. */
    public static int decodeLockId(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_LOCK_ID, Tag.TAG_INT)) return 0;
        int v = tag.getInt(NBT_LOCK_ID);
        return v < 0 ? 0 : v;
    }

    /**
     * The " (lock-id N)" tail of a paste summary, or empty when the clipboard carried no lock-id.
     * Shared with {@link games.brennan.dungeontrain.compat.EffortlessBuildingVariants}'s bulk line.
     */
    public static Component lockSuffix(int lockId) {
        return lockId > 0
            ? Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_lock_suffix", lockId)
            : Component.empty();
    }

    /** The " +pool(N)" tail of a paste summary, or empty when no pool was persisted. */
    public static Component poolSuffix(@Nullable ContainerContentsPool pool) {
        return pool != null
            ? Component.translatable("chat.dungeontrain.editor_bar.clipboard.paste_pool_suffix", pool.size())
            : Component.empty();
    }

    private static void sendActionBar(ServerPlayer player, Component text, ChatFormatting colour) {
        player.displayClientMessage(text.copy().withStyle(colour), true);
    }

    @Override
    public Component getName(ItemStack stack) {
        CompoundTag tag = readClipboardTag(stack);
        List<VariantState> states = decodeStates(tag);
        int lockId = decodeLockId(tag);
        ContainerContentsPool pool = decodePool(tag);
        if (states.isEmpty()) return super.getName(stack);
        StringBuilder suffix = new StringBuilder(" (").append(states.size());
        if (lockId > 0) suffix.append(", lock ").append(lockId);
        if (pool != null && !pool.isEmpty()) suffix.append(", pool ").append(pool.size());
        VariantCopyRoll roll = decodeCopyRoll(tag);
        if (!roll.isDefault()) suffix.append(", ").append(roll.displayName().toLowerCase(java.util.Locale.ROOT));
        VariantCopyScope scope = decodeCopyScope(tag);
        if (!scope.isDefault()) suffix.append(", ").append(scope.displayName().toLowerCase(java.util.Locale.ROOT));
        suffix.append(")");
        return Component.literal(super.getName(stack).getString() + suffix);
    }
}
