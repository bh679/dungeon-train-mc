package games.brennan.dungeontrain.perks.effects.warlock;

import net.neoforged.neoforge.network.PacketDistributor;
import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.perks.net.ThrowsSeenSyncPacket;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.UUID;

/** Keeps {@link GlobalThrowsSeen}: notes each throw made with the Throwables perk, and tells that player's client. */
@EventBusSubscriber(modid = PerksMod.MOD_ID)
public final class ThrowsSeenEvents {

    private ThrowsSeenEvents() {}

    /** A throw leaving the hand: the one moment every kind shares. */
    @SubscribeEvent
    public static void onThrown(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) return;
        if (!(event.getEntity() instanceof Projectile projectile)) return;
        PerkThrow thrown = projectile instanceof ThrownEnderpearl
            ? PerkThrow.ENDER_PEARL : PerkThrow.of(ThrowablesEvents.kindOf(projectile));
        if (thrown == null || !(projectile.getOwner() instanceof ServerPlayer player)) return;
        if (Perks.rank(player, WarlockPerks.THROWABLES) <= 0) return;
        if (GlobalThrowsSeen.add(player.getUUID(), thrown)) sync(player);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        GlobalThrowsSeen.load(uuid, () -> server.execute(() -> {
            ServerPlayer now = server.getPlayerList().getPlayer(uuid);
            if (now != null) sync(now);
            else GlobalThrowsSeen.evict(uuid);
        }));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        GlobalThrowsSeen.evict(event.getEntity().getUUID());
    }

    private static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ThrowsSeenSyncPacket(GlobalThrowsSeen.get(player.getUUID())));
    }
}
