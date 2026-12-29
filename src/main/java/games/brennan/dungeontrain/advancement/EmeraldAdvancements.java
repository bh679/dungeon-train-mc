package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.requirement.AdvancementRequirements;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestEmeralds;
import games.brennan.dungeontrain.net.AdvancementCountPacket;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Filthy Rich (a million emeralds banked in one Dungeon Chest) and Money to Burn (a million burned in one
 * life). Every change to either count fires its trigger and tells the client, whose advancements screen
 * fills the title bar with it ({@code compat/AdvancementCountBar}).
 *
 * <p><b>Both can be earned while dead</b> ({@link DeadPlayerAdvancementGate#ALLOWED_WHILE_DEAD}): on the
 * death screen and in the tribute room. So the burn count outlasts the death itself and is only cleared as
 * the next life starts on the train ({@link #startLife}).</p>
 */
public final class EmeraldAdvancements {

    public static final ResourceLocation FILTHY_RICH = dt("dungeon_train/filthy_rich");
    public static final ResourceLocation MONEY_TO_BURN = dt("dungeon_train/money_to_burn");

    /** What the bars fill to if the datapack carries no requirement. */
    static final long DEFAULT_TARGET = 1_000_000L;

    private EmeraldAdvancements() {}

    /** Whether {@code source} is a fire: standing in one, or still burning from it. Not lava. */
    public static boolean isFire(DamageSource source) {
        return source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE);
    }

    /** {@code total} with {@code more} added, never overflowing. */
    static long added(long total, long more) {
        if (more <= 0) return total;
        return total > Long.MAX_VALUE - more ? Long.MAX_VALUE : total + more;
    }

    /** {@code stack}, thrown by {@code thrower}, was destroyed by {@code source}. */
    public static void onDestroyed(ServerPlayer thrower, ItemStack stack, DamageSource source) {
        if (!isFire(source)) return;
        int worth = DungeonChestEmeralds.worth(stack);
        if (worth <= 0) return;
        long total = added(burned(thrower), worth);
        thrower.setData(ModDataAttachments.EMERALDS_BURNED_THIS_LIFE.get(), total);
        ModAdvancementTriggers.EMERALDS_BURNED.get().trigger(thrower, total);
        send(thrower, List.of(entry(MONEY_TO_BURN, total)));
    }

    /** {@code player}'s Dungeon Chest was opened or changed, and now banks {@code emeralds}. */
    public static void onBanked(ServerPlayer player, long emeralds) {
        if (player.hasDisconnected()) return;
        ModAdvancementTriggers.EMERALDS_HELD.get().trigger(player, emeralds);
        send(player, List.of(entry(FILTHY_RICH, emeralds)));
    }

    /**
     * {@code player} is starting a life: forget what the last one burned. Not on the respawn into the tribute
     * room, which is still the time after death; leaving it starts the life ({@code TributeRoomVisitService#end}).
     */
    public static void startLife(ServerPlayer player) {
        if (!TributeRoomVisitSessions.isVisiting(player.getUUID())) {
            player.setData(ModDataAttachments.EMERALDS_BURNED_THIS_LIFE.get(), 0L);
        }
        sync(player);
    }

    /** At login: send both counts, and grant what is already reached. */
    public static void onLogin(ServerPlayer player) {
        ModAdvancementTriggers.EMERALDS_HELD.get().trigger(player, held(player));
        sync(player);
    }

    /** Send both counts to {@code player}'s client. */
    public static void sync(ServerPlayer player) {
        send(player, List.of(entry(FILTHY_RICH, held(player)), entry(MONEY_TO_BURN, burned(player))));
    }

    private static long burned(ServerPlayer player) {
        return player.getData(ModDataAttachments.EMERALDS_BURNED_THIS_LIFE.get());
    }

    /** What the Dungeon Chest {@code player} opens right now banks: 0 without perks, or if it can't be read. */
    private static long held(ServerPlayer player) {
        if (!PerksGate.isOn(player)) return 0;
        CompoundTag chest = DungeonChestStore.DEFAULT.tryTag(player.getUUID(), DungeonChestStore.profileKey(player));
        return chest == null ? 0 : Math.max(0, chest.getLong(DungeonChestStore.TAG_EMERALDS));
    }

    private static AdvancementCountPacket.Entry entry(ResourceLocation id, long count) {
        return new AdvancementCountPacket.Entry(id, count, AdvancementRequirements.value(id, DEFAULT_TARGET));
    }

    private static void send(ServerPlayer player, List<AdvancementCountPacket.Entry> entries) {
        if (player.connection == null) return;
        PacketDistributor.sendToPlayer(player, new AdvancementCountPacket(entries));
    }

    private static ResourceLocation dt(String path) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path);
    }
}
