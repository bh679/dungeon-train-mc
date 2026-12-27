package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.template.Stage;
import games.brennan.dungeontrain.template.StagePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

/**
 * Cushion rows in block variants. A cushion (VanillaBackport's {@code minecraft:cushion}) is an
 * entity, so its row is an entity row like a spawn egg's; its one field is {@code color}.
 *
 * <ul>
 *   <li>A <b>white</b> cushion row (no {@code color} in its NBT) carries {@link VariantBedColours}:
 *       at spawn it becomes one of the enabled colours, a stage colour included.</li>
 *   <li>A cushion row of any other colour keeps that colour and has no Colours option.</li>
 * </ul>
 *
 * <p>No VanillaBackport class is touched here: the colour is written as the entity's own NBT and
 * read back by its {@code readAdditionalSaveData}.</p>
 */
public final class VariantCushions {

    /** The cushion's entity type id. */
    public static final ResourceLocation ID = ResourceLocation.withDefaultNamespace("cushion");

    /** The cushion's NBT colour key: a {@link DyeColor#getName} string. */
    public static final String NBT_COLOUR = "color";

    /** Item id suffix of VanillaBackport's sixteen cushion items ({@code minecraft:red_cushion}). */
    private static final String ITEM_SUFFIX = "_cushion";

    /** Salt distinct from the bed colour roll's. */
    private static final long CUSHION_SEED_SALT = 0x3D9A61F2C8B7E405L;

    private VariantCushions() {}

    public static boolean isCushion(@Nullable ResourceLocation entityId) {
        return ID.equals(entityId);
    }

    public static boolean isCushion(@Nullable String entityId) {
        return ID.toString().equals(entityId);
    }

    /** The colour a cushion row's NBT fixes; white when it names none. */
    public static DyeColor colourOf(@Nullable CompoundTag nbt) {
        if (nbt == null || !nbt.contains(NBT_COLOUR, Tag.TAG_STRING)) return DyeColor.WHITE;
        return DyeColor.byName(nbt.getString(NBT_COLOUR), DyeColor.WHITE);
    }

    /** True for a white cushion row: the gate for the Colours pill and the spawn roll. */
    public static boolean isWhiteCushion(@Nullable ResourceLocation entityId, @Nullable CompoundTag nbt) {
        return isCushion(entityId) && colourOf(nbt) == DyeColor.WHITE;
    }

    /** True when {@code row} is a white cushion row. */
    public static boolean isWhiteCushion(VariantState row) {
        return row.isMob() && !row.isGroupRef() && isWhiteCushion(row.entityId(), row.blockEntityNbt());
    }

    /**
     * The colour of the cushion item {@code itemId} ({@code minecraft:red_cushion}), or null when it
     * is not one.
     */
    @Nullable
    public static DyeColor itemColour(@Nullable ResourceLocation itemId) {
        if (itemId == null || !ID.getNamespace().equals(itemId.getNamespace())) return null;
        String path = itemId.getPath();
        if (!path.endsWith(ITEM_SUFFIX) || path.length() == ITEM_SUFFIX.length()) return null;
        return DyeColor.byName(path.substring(0, path.length() - ITEM_SUFFIX.length()), null);
    }

    /** The item id of the {@code colour} cushion. */
    public static ResourceLocation itemId(DyeColor colour) {
        return ResourceLocation.withDefaultNamespace(colour.getName() + ITEM_SUFFIX);
    }

    /** A new row for a cushion of {@code colour}: white carries no NBT, so it takes the Colours option. */
    public static VariantState row(DyeColor colour) {
        return VariantState.ofMob(ID, colour == DyeColor.WHITE ? null : nbtFor(colour), 1, VariantRotation.NONE);
    }

    /** A new white cushion row that takes stage colour {@code index} (0 accent, 1 second accent). */
    public static VariantState stageRow(int index) {
        return row(DyeColor.WHITE).withBedColours(new VariantBedColours(VariantBedColours.stageBit(index)));
    }

    /** Entity NBT for a cushion of {@code colour}. */
    public static CompoundTag nbtFor(DyeColor colour) {
        CompoundTag tag = new CompoundTag();
        tag.putString(NBT_COLOUR, colour.getName());
        return tag;
    }

    /**
     * The colour one spawn of a white cushion row takes: one of {@code colours}' enabled options,
     * picked from the seed; a stage option resolves through {@code stageAccent} (index 0 accent,
     * 1 second accent).
     */
    public static DyeColor pick(VariantBedColours colours, long cellKey, long worldSeed, int carriageIndex,
                                IntFunction<DyeColor> stageAccent) {
        List<DyeColor> dyes = colours.colours();
        int stages = (colours.hasStage(0) ? 1 : 0) + (colours.hasStage(1) ? 1 : 0);
        int size = dyes.size() + stages;
        if (size == 0) return DyeColor.WHITE;
        int roll = VariantBedColours.roll(cellKey ^ CUSHION_SEED_SALT, worldSeed, carriageIndex, size);
        if (roll < dyes.size()) return dyes.get(roll);
        int stage = roll - dyes.size();
        int index = colours.hasStage(0) ? stage : 1;
        DyeColor out = stageAccent.apply(index);
        return out == null ? DyeColor.WHITE : out;
    }

    /** Accent colour {@code index} of stage {@code stageId}; the default palette's when null / unknown. */
    public static DyeColor stageAccent(@Nullable String stageId, int index) {
        StagePalette palette = stageId == null ? null
            : StageStore.get(stageId.toLowerCase(Locale.ROOT)).map(Stage::palette).orElse(null);
        if (palette == null) palette = StagePalette.DEFAULT;
        return DyeColor.byName(palette.accentDye(index), DyeColor.WHITE);
    }

    /**
     * The NBT to create {@code picked}'s cushion from: the row's own for a coloured cushion, and the
     * rolled colour for a white one. {@code picked} must be a cushion row.
     */
    public static CompoundTag spawnNbt(VariantState picked, long cellKey, long worldSeed, int carriageIndex,
                                       @Nullable String stageId) {
        CompoundTag own = picked.blockEntityNbt();
        if (!isWhiteCushion(picked)) return own == null ? new CompoundTag() : own.copy();
        DyeColor colour = pick(picked.bedColours(), cellKey, worldSeed, carriageIndex,
            index -> stageAccent(stageId, index));
        CompoundTag out = own == null ? new CompoundTag() : own.copy();
        out.putString(NBT_COLOUR, colour.getName());
        return out;
    }
}
