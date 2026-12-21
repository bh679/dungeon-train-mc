package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.DeathNarrative;
import games.brennan.dungeontrain.net.DeathStatsPacket;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A last death in a form another player's game can read: {@code {stats:{<name>: number}, gear:{weapon, head, chest,
 * legs, feet}}}.
 *
 * <p>The report saved beside a room ({@link LastDeathReports}) is the stats packet's wire bytes, whose items are numbers
 * that mean something only with this install's exact mods, and whose chest slot can hold a full backpack. So strangers get
 * this instead: the run's numbers and what the gear looked like. The relay copies it item by item from a list
 * ({@code tribute-room-clean.js}). No photos, no story lines, no portrait and no echo.</p>
 */
public final class TributeRecap {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String STATS = "stats";
    static final String GEAR = "gear";
    static final String MESSAGE = "message";
    /** Each piece of gear's name here, and the packet field it is. */
    private static final Map<String, String> SLOTS = Map.of("weapon", "mostUsedWeapon", "head", "armorHead",
        "chest", "armorChest", "legs", "armorLegs", "feet", "armorFeet");

    private TributeRecap() {}

    /** The report {@code bytes} as a compressed recap, or null when they don't read here. Any thread. */
    @Nullable
    public static byte[] fromReport(@Nullable byte[] bytes, RegistryAccess registries) {
        DeathStatsPacket packet = LastDeathReports.decode(bytes, registries);
        if (packet == null) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(encode(packet, registries), out);
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute room: last death not readable for others: {}", e.toString());
            return null;
        }
    }

    static CompoundTag encode(DeathStatsPacket packet, HolderLookup.Provider registries) {
        CompoundTag stats = new CompoundTag();
        CompoundTag gear = new CompoundTag();
        for (RecordComponent part : DeathStatsPacket.class.getRecordComponents()) {
            Object value = read(part, packet);
            if (part.getType() == int.class) stats.putInt(part.getName(), (Integer) value);
            else if (part.getType() == long.class) stats.putLong(part.getName(), (Long) value);
            else if (part.getType() == double.class) stats.putDouble(part.getName(), (Double) value);
        }
        SLOTS.forEach((slot, field) -> {
            for (RecordComponent part : DeathStatsPacket.class.getRecordComponents()) {
                if (part.getName().equals(field) && read(part, packet) instanceof ItemStack stack && !stack.isEmpty()) {
                    gear.put(slot, stack.save(registries));
                }
            }
        });
        CompoundTag tag = new CompoundTag();
        tag.put(STATS, stats);
        tag.put(GEAR, FoundRoomLock.lockGear(gear)); // what a backpack holds never leaves this computer this way
        return tag;
    }

    /** {@code recap} as the packet the TV's pages run on: what it doesn't say is zero, empty or left out. */
    static DeathStatsPacket decode(CompoundTag recap, HolderLookup.Provider registries) {
        CompoundTag stats = recap.getCompound(STATS);
        CompoundTag gear = recap.getCompound(GEAR);
        RecordComponent[] parts = DeathStatsPacket.class.getRecordComponents();
        List<Object> args = new ArrayList<>(parts.length);
        Class<?>[] types = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) {
            types[i] = parts[i].getType();
            args.add(argument(parts[i], stats, gear, registries));
        }
        try {
            return DeathStatsPacket.class.getDeclaredConstructor(types).newInstance(args.toArray());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("DeathStatsPacket's canonical constructor", e);
        }
    }

    private static Object argument(RecordComponent part, CompoundTag stats, CompoundTag gear, HolderLookup.Provider registries) {
        Class<?> type = part.getType();
        // A stranger's numbers: never below zero, never NaN, whatever they were sent as.
        if (type == int.class) return Math.max(0, stats.getInt(part.getName()));
        if (type == long.class) return Math.max(0L, stats.getLong(part.getName()));
        if (type == double.class) return finite(stats.getDouble(part.getName()));
        if (type == byte.class) return (byte) 0;
        if (type == String.class) return "";
        if (type == List.class) return List.of();
        if (type == DeathNarrative.class) return DeathNarrative.EMPTY;
        if (type != ItemStack.class) return null;
        return SLOTS.entrySet().stream().filter(e -> e.getValue().equals(part.getName())).findFirst()
            .map(e -> ItemStack.parseOptional(registries, gear.getCompound(e.getKey()))).orElse(ItemStack.EMPTY);
    }

    private static double finite(double v) {
        return Double.isFinite(v) ? Math.max(0.0, v) : 0.0;
    }

    private static Object read(RecordComponent part, DeathStatsPacket packet) {
        try {
            return part.getAccessor().invoke(packet);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(part.getName(), e);
        }
    }
}
