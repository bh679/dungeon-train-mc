package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.BlockVariantMenuController;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: mutate the carriage variant's block-variant cell at
 * {@code localPos} (or, for {@link Op#COPY}, request a clipboard item).
 *
 * <ul>
 *   <li>{@link Op#ADD} — append a new candidate. {@code stateString} is
 *       the BlockState string (e.g. {@code "minecraft:cobblestone"}) the
 *       player picked from the search screen; weight defaults to 1,
 *       locked false. A candidate the cell already lists is refused unless
 *       {@code delta} is {@link #ADD_ALLOW_REPEAT} (shift-click on Add).</li>
 *   <li>{@link Op#REMOVE} — drop entry by {@code entryIndex}. If the
 *       remaining list shrinks below
 *       {@link games.brennan.dungeontrain.editor.CarriageVariantBlocks#MIN_STATES_PER_ENTRY}
 *       the cell is removed from the sidecar entirely.</li>
 *   <li>{@link Op#CLEAR} — drop the whole cell (sidecar entry).</li>
 *   <li>{@link Op#BUMP_WEIGHT} — adjust entry's weight by {@code delta}
 *       (signed; clamped ≥ 1 server-side).</li>
 *   <li>{@link Op#SET_WEIGHT} — set entry's weight to {@code delta} outright
 *       (clamped ≥ 1 server-side). Sent when the author cmd-clicks the weight
 *       cell and types a value instead of stepping it.</li>
 *   <li>{@link Op#CYCLE_LOCK_ID} — advance the cell's lock-id. From 0
 *       (unlocked), goes to {@code nextFreeLockId()} — the smallest
 *       positive integer not currently used by any cell in this template.
 *       From a non-zero id, goes back to 0. The only way two cells share
 *       a lock-id is via Copy / Paste of a clipboard item.</li>
 *   <li>{@link Op#COPY} — server gives the player a {@link
 *       games.brennan.dungeontrain.item.VariantClipboardItem} stack with
 *       the cell's current entries (and its lock-id) encoded in NBT. No
 *       sidecar mutation.</li>
 *   <li>{@link Op#PREVIEW_ENTRY} — replace the world block at the cell
 *       (and any lock-group siblings) with the entry at {@code entryIndex}.
 *       Transient world-only effect — the variant list, weights, and
 *       lock-id are all unchanged. Used by clicking an entry's name cell
 *       to visualise that variant in-place.</li>
 *   <li>{@link Op#SET_ROTATION_MODE} — set entry's rotation mode.
 *       {@code entryIndex} = row, {@code delta} = next mode ordinal
 *       (matches {@link games.brennan.dungeontrain.editor.VariantRotation.Mode#ordinal()}).
 *       Server re-clamps via {@code VariantRotation}'s canonical
 *       constructor (e.g. RANDOM forces mask to 0).</li>
 *   <li>{@link Op#SET_ROTATION_DIRS} — set entry's rotation direction
 *       mask. {@code entryIndex} = row, {@code delta} = new dirMask
 *       (6-bit). Mode is preserved (LOCK collapses multi-bit to lowest;
 *       OPTIONS with mask 0 falls back to RANDOM).</li>
 *   <li>{@link Op#SET_HALF_MODE} — set entry's half-mode for slabs / stairs
 *       / trapdoors. {@code entryIndex} = row, {@code delta} = next mode
 *       ordinal (matches
 *       {@link games.brennan.dungeontrain.editor.VariantHalf.Mode#ordinal()}).</li>
 *   <li>{@link Op#OPEN_LINKED_CONTAINER} — click on a linked variant's
 *       row name. {@code entryIndex} = row. Server previews the variant
 *       at the cell, sets the cell-level container link to the variant's
 *       linked loot-prefab id, closes the block-variant menu, and opens
 *       the container-contents menu anchored on the same face. Edits in
 *       that menu route to {@code LootPrefabStore.save} as usual for a
 *       linked cell, propagating to every linked container.</li>
 *   <li>{@link Op#CYCLE_COPY_ROLL} — cycle how the cell rolls across a
 *       repeating room's copies ({@code VariantCopyRoll}: default → exact →
 *       vary → default). Only a dimensional carriage room repeats, so the
 *       server rejects this anywhere else
 *       ({@code BlockVariantPlot.supportsCopySettings}) and the menu does not
 *       draw the button there. A cell in a lock group takes the whole group
 *       with it: the group shares one roll, and a member rolling differently
 *       from its siblings is the thing a lock exists to prevent.</li>
 *   <li>{@link Op#CYCLE_COPY_SCOPE} — cycle which tiles of a repeating room
 *       the cell applies in ({@code VariantCopyScope}: both → copies → not
 *       copies → both). Refused, like {@link Op#CYCLE_COPY_ROLL}, where the
 *       template does not repeat. Unlike it, a lock group is NOT dragged along:
 *       a group shares a roll, not a footprint, and two cells of one group
 *       living in different tiles is a legitimate build.</li>
 *   <li>{@link Op#BUMP_DIFF_MIN} / {@link Op#BUMP_DIFF_MAX} — adjust a mob
 *       entry's difficulty band ({@code entryIndex} = row, {@code delta}
 *       signed). The server cycles the value the same way the
 *       container-contents {@code fillMin} / {@code fillMax} cells do:
 *       {@code max} runs {@code all → 0 → … → cap → all}; {@code min} wraps
 *       {@code [0, ceiling]}. No-op on non-mob rows.</li>
 *   <li>{@link Op#REPLACE_WITH_HELD} — shift-click on a row name.
 *       {@code entryIndex} = row. The server swaps that row's block for the
 *       sender's main-hand block (empty hand = the empty placeholder, filled
 *       bucket = the fluid source), keeping the row's weight, rotation lock,
 *       half mode and difficulty band. A variant clipboard in hand turns the
 *       row into a reference to the clipboard's lock group instead (or
 *       retargets a reference row), under the Add button's clipboard rules.
 *       Mob rows are refused, as is anything else that is not a block or
 *       bucket.</li>
 * </ul>
 *
 * <p>The server validates that the player is OP and is standing inside
 * the carriage variant's editor plot before mutating — matches the
 * existing slash-command authorisation model.</p>
 */
public record BlockVariantEditPacket(Op op, String variantId, BlockPos localPos,
                                     int entryIndex, String stateString, int delta) implements CustomPacketPayload {

    /**
     * The wire format is the ordinal, so a new op goes on the <b>end</b>:
     * inserting one would renumber every op after it, and an old client's
     * clicks would land on a different edit entirely.
     */
    public enum Op { ADD, REMOVE, CLEAR, BUMP_WEIGHT, CYCLE_LOCK_ID, COPY,
                     PREVIEW_ENTRY, SET_ROTATION_MODE, SET_ROTATION_DIRS,
                     OPEN_LINKED_CONTAINER, SET_HALF_MODE, BUMP_DIFF_MIN, BUMP_DIFF_MAX,
                     SET_WEIGHT, CYCLE_COPY_ROLL, CYCLE_COPY_SCOPE,
                     REPLACE_WITH_HELD, SET_ACTIVE_MODE, SET_SPAN_MODE, SET_CONNECT_MODE, SET_CONNECT_ARMS,
                     SET_GROWTH,
                     // Painting row: stateString = VariantPainting token ("2x1 random"); "" turns it off.
                     SET_PAINTING,
                     // Typed mob difficulty band from the cmd-click number pad: delta is the value
                     // outright; SET_DIFF_MAX takes -1 for "all". Same clamps as the BUMP twins.
                     SET_DIFF_MIN, SET_DIFF_MAX,
                     // Middle-click a group-reference row: entryIndex's group goes to the hotbar as a clipboard.
                     COPY_GROUP_ENTRY,
                     // Placement condition: stateString = target token (a direction name, or
                     // "group+" / "group-" to step through the plot's lock groups).
                     SET_COND_TARGET,
                     // Adds the held block (empty hand = air) to the condition's values.
                     ADD_COND_VALUE,
                     // delta = index of the value to drop.
                     REMOVE_COND_VALUE,
                     CLEAR_COND,
                     // Group mode: stateString = block id to switch on / off in the condition.
                     TOGGLE_COND_VALUE,
                     // Candle row: stateString = VariantCandles token ("random", "3"); "" = as placed.
                     SET_CANDLES,
                     // Flower pot row: stateString = "" (off, as placed) or "random" (on, any plant,
                     // dropping a chosen list).
                     SET_POT,
                     // Flower pot row: stateString = plant block id to add; "" adds the held plant.
                     ADD_POT_PLANT,
                     // Flower pot row: stateString = plant block id to drop.
                     REMOVE_POT_PLANT,
                     // Respawn anchor row: delta = VariantCharges.toInt() (ranged bit, min, max).
                     SET_CHARGES,
                     // White bed row: delta = VariantBedColours mask (DyeColor id bits).
                     SET_BED_COLOURS,
                     // Plain chest row: step the trapped-chest chance by delta, wrapping 0..100.
                     BUMP_TRAPPED,
                     // Plain chest row: set the trapped-chest chance to delta (cmd-click number pad).
                     SET_TRAPPED,
                     // Slime / magma cube / End slime row: delta = VariantSlime mask (sizes, End slime types).
                     SET_SLIME,
                     // Toolbar Rot pill: free / lock the rotation of the cell's whole lock group.
                     TOGGLE_ROTATION_FREE,
                     // If cell opened on a row with no condition: copy in the condition last changed
                     // in this cell (or its lock group), else the nearest row's. No-op on a set row.
                     PREFILL_COND,
                     // Right-click a "+ Group N" row (entryIndex): open group N's menu stacked above
                     // this one, or swap the stacked panel to it.
                     OPEN_GROUP_MENU,
                     // Close the stacked group panel, leaving the main one open.
                     CLOSE_GROUP_MENU,
                     // Sign row: delta = SignVariants.Mount ordinal (0-3), or AUTO_WIRE (4) for Auto.
                     SET_SIGN_MOUNT,
                     // Sign row: delta 1 = the cell's sign rows share one text, 0 = each its own.
                     SET_SIGN_SHARED,
                     // Sign row: delta 1 = waxed (passengers can't edit it), 0 = not.
                     SET_SIGN_WAXED,
                     // Sign row: stateString = SignVariants.toWire token (both sides + wax).
                     SET_SIGN_TEXT,
                     // Sign row: delta 1 = lock every sign row of the cell to this one, 0 = unlock.
                     SET_SIGN_LOCKED,
                     // Right-click a row name holding a water bucket: the row's block holds water, or stops.
                     TOGGLE_WATERLOGGED,
                     // Villager row: delta = VariantVillager.Mode ordinal (Job / Random / Nitwit).
                     SET_VILLAGER_MODE,
                     // Player mob row (entryIndex): open the PlayerMob mod's screen on a stand-in of
                     // the row's mob. Not an edit; the save follows when the screen closes.
                     OPEN_PLAYER_MOB,
                     // Player mob row (entryIndex): store what the just-closed screen left. The data
                     // stays on the server (PlayerMobRowEditSession); a client sending this is a no-op.
                     SAVE_PLAYER_MOB }

    /** {@link Op#ADD} {@code delta}: add the held item even when the cell already has a row for it. */
    public static final int ADD_ALLOW_REPEAT = 1;

    /** Cap on {@link #stateString} over the wire — a {@code SET_SIGN_TEXT} token is the longest. */
    public static final int STRING_MAX = games.brennan.dungeontrain.editor.SignVariants.WIRE_MAX;

    public static final Type<BlockVariantEditPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "block_variant_edit"));

    public static final StreamCodec<FriendlyByteBuf, BlockVariantEditPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> packet.encode(buf),
            BlockVariantEditPacket::decode
        );

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(op.ordinal());
        buf.writeUtf(variantId, 64);
        buf.writeVarInt(localPos.getX());
        buf.writeVarInt(localPos.getY());
        buf.writeVarInt(localPos.getZ());
        buf.writeVarInt(entryIndex);
        buf.writeUtf(stateString == null ? "" : stateString, STRING_MAX);
        buf.writeVarInt(delta);
    }

    public static BlockVariantEditPacket decode(FriendlyByteBuf buf) {
        byte opOrd = buf.readByte();
        Op op = Op.values()[opOrd];
        String id = buf.readUtf(64);
        BlockPos local = new BlockPos(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        int idx = buf.readVarInt();
        String stateStr = buf.readUtf(STRING_MAX);
        int delta = buf.readVarInt();
        return new BlockVariantEditPacket(op, id, local, idx, stateStr, delta);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BlockVariantEditPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Player p = ctx.player();
            if (p instanceof ServerPlayer sender) {
                BlockVariantMenuController.applyEdit(sender, packet);
            }
        });
    }
}
