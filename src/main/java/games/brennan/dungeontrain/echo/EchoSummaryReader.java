package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.player.PlayerMobAppearance;
import games.brennan.playermob.PlayerMobRegistry;
import games.brennan.playermob.compat.ReincarnationCaptureGate;
import games.brennan.playermob.entity.DispositionTraits;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the echo a death just left behind out of PlayerMob's {@link GlobalLifeStore} and condenses
 * it into an {@link EchoSummary} for the death screen.
 *
 * <p><b>Timing.</b> PlayerMob builds the echo from a mixin at the HEAD of {@code ServerPlayer.die},
 * before NeoForge fires {@code LivingDeathEvent}, so by the time {@code RunStatsEvents.onPlayerDeath}
 * runs, this death's record is the player's newest. When PlayerMob's capture gate vetoes a death no
 * record is written and the newest one belongs to an earlier life, so this returns {@code null}
 * whenever the gate says no — the page is skipped rather than showing the wrong echo.</p>
 *
 * <p>The snapshot is loaded into a throwaway {@link PlayerMobEntity} that is never added to the
 * world, so the look, gear and backpack come out exactly as PlayerMob will spawn them.</p>
 */
public final class EchoSummaryReader {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final EquipmentSlot[] ARMOUR_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private EchoSummaryReader() {
    }

    /** This death's echo, or {@code null} when none was captured or it can't be read. */
    public static EchoSummary read(ServerPlayer player) {
        try {
            if (PlayerMobRegistry.PLAYER_MOB == null) {
                return null;
            }
            return latestSnapshot(player).map(snapshot -> fromSnapshot(player, snapshot)).orElse(null);
        } catch (RuntimeException | LinkageError e) {
            // LinkageError: a PlayerMob older than the floor lacks a type or method used here.
            // Drop the echo card rather than the death (and the server) with it.
            LOGGER.warn("[DungeonTrain] Couldn't read the echo for {}'s death page", player.getName().getString(), e);
            return null;
        }
    }

    /** What this death's echo was recorded as, gear and all; empty when none was captured. Not to be changed. */
    public static Optional<CompoundTag> latestSnapshot(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !ReincarnationCaptureGate.shouldCapture(player)) {
            return Optional.empty();
        }
        List<GlobalLifeStore.DeathRecord> records = GlobalLifeStore.get(server).recordsForPlayer(player.getUUID());
        return records.isEmpty() ? Optional.empty() : Optional.ofNullable(records.get(records.size() - 1).snapshot());
    }

    private static EchoSummary fromSnapshot(ServerPlayer player, CompoundTag snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return null;
        }
        PlayerMobEntity ghost = new PlayerMobEntity(PlayerMobRegistry.PLAYER_MOB, player.serverLevel());
        ghost.applyCustomData(snapshot.copy());
        PlayerMobAppearance appearance = PlayerMobAppearance.capture(ghost);
        DispositionTraits traits = new DispositionTraits();
        traits.load(snapshot);
        List<Integer> skills = new ArrayList<>();
        for (ReactionChannel channel : skillChannels()) {
            skills.add(traits.reactionSpeed(channel));
        }
        return new EchoSummary(appearance, traits.fightFlight(), traits.friendliness(),
                traits.reactionSpeed(), skills, carried(ghost), armour(ghost),
                readingCorner(snapshot.getInt(TAG_READING), snapshot.getInt(TAG_READING_FOCUS),
                        snapshot.getInt(TAG_WRITING)),
                snapshot.getInt(TAG_SHOPPING));
    }

    /*
     * PlayerMob's hobby keys on the echo snapshot (0–10 each, since 0.127.0 / 0.129.0). Read as plain
     * NBT rather than through PlayerMob's accessors so an older PlayerMob still loads: a missing key
     * reads 0.
     */
    static final String TAG_READING = "Reading";
    static final String TAG_READING_FOCUS = "ReadingFocus";
    static final String TAG_WRITING = "Writing";
    static final String TAG_SHOPPING = "Shopping";

    /**
     * The graph's Reading corner: how often and how long the player read count equally, and writing
     * books adds up to 5 more, capped at 10.
     */
    static int readingCorner(int reading, int focus, int writing) {
        int read = Math.round((EchoPersonality.clamp(reading) + EchoPersonality.clamp(focus)) / 2.0F);
        return EchoPersonality.clamp(read + Math.round(EchoPersonality.clamp(writing) / 2.0F));
    }

    /**
     * PlayerMob's channel for each {@link EchoPersonality.Skill}, in the same order. Built on each
     * call, never held in a static field: a static would load {@code ReactionChannel} (PlayerMob
     * 0.125.0+) while this class initialises, outside {@link #read}'s guard, and an older PlayerMob
     * then crashed the server on every death.
     */
    private static ReactionChannel[] skillChannels() {
        return new ReactionChannel[] {
            ReactionChannel.MELEE, ReactionChannel.RANGED, ReactionChannel.DEFENCE,
            ReactionChannel.BUILDING, ReactionChannel.MOVEMENT, ReactionChannel.ITEMS
        };
    }

    /** The backpack's non-empty stacks, in slot order (food first, as PlayerMob packs it). */
    private static List<ItemStack> carried(PlayerMobEntity ghost) {
        SimpleContainer bag = ghost.getInventory();
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < bag.getContainerSize() && out.size() < EchoSummary.MAX_CARRIED; i++) {
            ItemStack stack = bag.getItem(i);
            if (!stack.isEmpty()) {
                out.add(stack.copy());
            }
        }
        return out;
    }

    /**
     * Armour points from the worn gear's flat {@code ARMOR} modifiers (item defaults, the
     * attribute-modifier component — where Adventure Item Stats bonuses live — and enchantments).
     * Rounded down, as the HUD's armour bar draws it.
     */
    private static int armour(PlayerMobEntity ghost) {
        double[] total = {0.0};
        for (EquipmentSlot slot : ARMOUR_SLOTS) {
            ghost.getItemBySlot(slot).forEachModifier(slot, (attribute, modifier) -> {
                if (attribute.is(Attributes.ARMOR) && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) {
                    total[0] += modifier.amount();
                }
            });
        }
        return (int) Math.floor(total[0]);
    }
}
