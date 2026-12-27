package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.DeathStatsCache;
import games.brennan.dungeontrain.echo.EchoSummary;
import games.brennan.dungeontrain.player.PlayerMobAppearance;
import games.brennan.dungeontrain.player.PlayerRunState;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server → client: snapshot of the player's {@code PlayerRunState} stats at
 * the moment of death plus visual context (most-used weapon, worn armor) so
 * the death screen can render an icon row with hover tooltips.
 *
 * <p>Sent from {@code RunStatsEvents.onPlayerDeath} (LOW priority) before
 * the respawn hook clears the attachment. Cached client-side by
 * {@link DeathStatsCache} until the next death.</p>
 *
 * <p>Armor stacks are sent in head → chest → legs → feet order, each via
 * {@link ItemStack#OPTIONAL_STREAM_CODEC} so empty slots round-trip
 * correctly.</p>
 *
 * <p>The {@code life*} fields are the player's cumulative cross-world totals
 * (from {@code GlobalPlayerStats}), {@link #narrative} carries the server-rolled
 * story lines, and {@link #deathCause} is the second-person death message
 * ("You fell from a high place") shown as the fall-page title — all feed the
 * paginated narrative death screen. {@code deathCause} is empty for the
 * alive-logout snapshot (no death). A change to this layout changes
 * {@code DungeonTrainNet.PROTOCOL_VERSION} by itself (the build computes it).</p>
 *
 * <p>{@link #side} + {@link #portrait} carry the DEEDS-page portrait subject:
 * {@code side} 0 = none, 1 = befriended (drawn left), 2 = killed (drawn right);
 * {@code portrait} is the chosen mob's {@link PlayerMobAppearance} (null when
 * {@code side == 0}). Written/read only when {@code side != 0}.</p>
 *
 * <p>{@link #echo} is the echo page's subject, behind a presence flag.</p>
 */
public record DeathStatsPacket(
        int mobKills,
        int cartsTravelled,
        double distanceBlocks,
        long trainTimeTicks,
        int containersOpened,
        int booksRead,
        int booksWritten,
        ItemStack mostUsedWeapon,
        ItemStack armorHead,
        ItemStack armorChest,
        ItemStack armorLegs,
        ItemStack armorFeet,
        int playersEncountered,
        int playersKilled,
        int playersBefriended,
        double damageDealt,
        double damageTaken,
        long lifeDeaths,
        long lifeCarriages,
        double lifeDistance,
        long lifeFriends,
        long lifeBooks,
        long lifeTrainTicks,
        // All-lives icon-row lifetime totals (see NarrativeDeathScreen.drawLives).
        long lifeBooksWritten,
        long lifeContainers,
        long lifeMobKills,
        long lifePlayersKilled,
        long lifePlayersEncountered,
        long lifeEchos,
        long lifeAdvancements,
        double lifeDamageDealt,
        double lifeDamageTaken,
        DeathNarrative narrative,
        String deathCause,
        byte side,
        PlayerMobAppearance portrait,
        List<ResourceLocation> earnedAdvancements,
        // Animals tamed this run: the exact total, plus the types (capped) the report names.
        int tamedCount,
        List<ResourceLocation> tamedAnimals,
        // Disposable-camera frames taken this run (capped by PlayerRunState) — the photo page.
        List<Frame> cameraFrames,
        // The photo page's stats this run: shots with any camera, others' photos and albums
        // looked at, Tributes paid, and the emeralds they cost.
        int photoShots,
        int photosViewed,
        int tributesMade,
        int tributeEmeralds,
        // This life's advancements that earn unlock points, and the unlock points they earned: the
        // death perks menu's opening line.
        int lifeUnlockAdvancements,
        int lifeUnlockPoints,
        // The same for every life before this one: told once, to a player whose advancements are older than perks.
        int pastUnlockAdvancements,
        int pastUnlockPoints,
        // The echo this death left behind (the echo page); null when none was captured, and
        // always null on the nap / logout summaries.
        EchoSummary echo
) implements CustomPacketPayload {

    public static final Type<DeathStatsPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "death_stats"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DeathStatsPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> packet.encode(buf),
            DeathStatsPacket::decode
        );

    public void encode(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(mobKills);
        buf.writeVarInt(cartsTravelled);
        buf.writeDouble(distanceBlocks);
        buf.writeVarLong(trainTimeTicks);
        buf.writeVarInt(containersOpened);
        buf.writeVarInt(booksRead);
        buf.writeVarInt(booksWritten);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, mostUsedWeapon);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, armorHead);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, armorChest);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, armorLegs);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, armorFeet);
        buf.writeVarInt(playersEncountered);
        buf.writeVarInt(playersKilled);
        buf.writeVarInt(playersBefriended);
        buf.writeDouble(damageDealt);
        buf.writeDouble(damageTaken);
        buf.writeVarLong(lifeDeaths);
        buf.writeVarLong(lifeCarriages);
        buf.writeDouble(lifeDistance);
        buf.writeVarLong(lifeFriends);
        buf.writeVarLong(lifeBooks);
        buf.writeVarLong(lifeTrainTicks);
        buf.writeVarLong(lifeBooksWritten);
        buf.writeVarLong(lifeContainers);
        buf.writeVarLong(lifeMobKills);
        buf.writeVarLong(lifePlayersKilled);
        buf.writeVarLong(lifePlayersEncountered);
        buf.writeVarLong(lifeEchos);
        buf.writeVarLong(lifeAdvancements);
        buf.writeDouble(lifeDamageDealt);
        buf.writeDouble(lifeDamageTaken);
        narrative.encode(buf);
        buf.writeUtf(deathCause);
        // Death-screen portrait subject (0 = none, 1 = befriended/left, 2 = killed/right).
        // Self-consistent on the wire: the appearance is written iff a non-zero byte was.
        boolean hasPortrait = side != 0 && portrait != null;
        buf.writeByte(hasPortrait ? side : 0);
        if (hasPortrait) {
            portrait.encode(buf);
        }
        // Death-screen accolades: Dungeon Train advancements earned this life.
        buf.writeVarInt(earnedAdvancements.size());
        for (ResourceLocation id : earnedAdvancements) {
            buf.writeResourceLocation(id);
        }
        // Animals tamed this run. The count is exact; the type list is capped by PlayerRunState.
        buf.writeVarInt(tamedCount);
        buf.writeVarInt(tamedAnimals.size());
        for (ResourceLocation id : tamedAnimals) {
            buf.writeResourceLocation(id);
        }
        int frames = Math.min(cameraFrames.size(), PlayerRunState.CAMERA_FRAMES_CAP);
        buf.writeVarInt(frames);
        for (int i = 0; i < frames; i++) {
            Frame.STREAM_CODEC.encode(buf, cameraFrames.get(i));
        }
        buf.writeVarInt(photoShots);
        buf.writeVarInt(photosViewed);
        buf.writeVarInt(tributesMade);
        buf.writeVarInt(tributeEmeralds);
        buf.writeVarInt(lifeUnlockAdvancements);
        buf.writeVarInt(lifeUnlockPoints);
        buf.writeVarInt(pastUnlockAdvancements);
        buf.writeVarInt(pastUnlockPoints);
        buf.writeBoolean(echo != null);
        if (echo != null) {
            echo.encode(buf);
        }
    }

    public static DeathStatsPacket decode(RegistryFriendlyByteBuf buf) {
        int mobKills = buf.readVarInt();
        int cartsTravelled = buf.readVarInt();
        double distanceBlocks = buf.readDouble();
        long trainTimeTicks = buf.readVarLong();
        int containersOpened = buf.readVarInt();
        int booksRead = buf.readVarInt();
        int booksWritten = buf.readVarInt();
        ItemStack weapon = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack head = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack chest = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack legs = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        ItemStack feet = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        int playersEncountered = buf.readVarInt();
        int playersKilled = buf.readVarInt();
        int playersBefriended = buf.readVarInt();
        double damageDealt = buf.readDouble();
        double damageTaken = buf.readDouble();
        long lifeDeaths = buf.readVarLong();
        long lifeCarriages = buf.readVarLong();
        double lifeDistance = buf.readDouble();
        long lifeFriends = buf.readVarLong();
        long lifeBooks = buf.readVarLong();
        long lifeTrainTicks = buf.readVarLong();
        long lifeBooksWritten = buf.readVarLong();
        long lifeContainers = buf.readVarLong();
        long lifeMobKills = buf.readVarLong();
        long lifePlayersKilled = buf.readVarLong();
        long lifePlayersEncountered = buf.readVarLong();
        long lifeEchos = buf.readVarLong();
        long lifeAdvancements = buf.readVarLong();
        double lifeDamageDealt = buf.readDouble();
        double lifeDamageTaken = buf.readDouble();
        DeathNarrative narrative = DeathNarrative.decode(buf);
        String deathCause = buf.readUtf();
        byte side = buf.readByte();
        PlayerMobAppearance portrait = null;
        if (side != 0) {
            portrait = PlayerMobAppearance.decode(buf);
        }
        int advCount = buf.readVarInt();
        List<ResourceLocation> earnedAdvancements = new ArrayList<>(advCount);
        for (int i = 0; i < advCount; i++) {
            earnedAdvancements.add(buf.readResourceLocation());
        }
        int tamedCount = buf.readVarInt();
        int tamedTypes = buf.readVarInt();
        List<ResourceLocation> tamedAnimals = new ArrayList<>(tamedTypes);
        for (int i = 0; i < tamedTypes; i++) {
            tamedAnimals.add(buf.readResourceLocation());
        }
        int frameCount = buf.readVarInt();
        if (frameCount < 0 || frameCount > PlayerRunState.CAMERA_FRAMES_CAP) {
            throw new IllegalArgumentException("DeathStatsPacket: bad camera frame count " + frameCount);
        }
        List<Frame> cameraFrames = new ArrayList<>(frameCount);
        for (int i = 0; i < frameCount; i++) {
            cameraFrames.add(Frame.STREAM_CODEC.decode(buf));
        }
        int photoShots = buf.readVarInt();
        int photosViewed = buf.readVarInt();
        int tributesMade = buf.readVarInt();
        int tributeEmeralds = buf.readVarInt();
        int lifeUnlockAdvancements = buf.readVarInt();
        int lifeUnlockPoints = buf.readVarInt();
        int pastUnlockAdvancements = buf.readVarInt();
        int pastUnlockPoints = buf.readVarInt();
        EchoSummary echo = buf.readBoolean() ? EchoSummary.decode(buf) : null;
        return new DeathStatsPacket(mobKills, cartsTravelled, distanceBlocks, trainTimeTicks,
                containersOpened, booksRead, booksWritten, weapon, head, chest, legs, feet,
                playersEncountered, playersKilled, playersBefriended, damageDealt, damageTaken,
                lifeDeaths, lifeCarriages, lifeDistance, lifeFriends, lifeBooks, lifeTrainTicks,
                lifeBooksWritten, lifeContainers, lifeMobKills, lifePlayersKilled,
                lifePlayersEncountered, lifeEchos, lifeAdvancements, lifeDamageDealt, lifeDamageTaken,
                narrative, deathCause, side, portrait, earnedAdvancements, tamedCount, tamedAnimals,
                cameraFrames, photoShots, photosViewed, tributesMade, tributeEmeralds,
                lifeUnlockAdvancements, lifeUnlockPoints, pastUnlockAdvancements, pastUnlockPoints, echo);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(DeathStatsPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> DeathStatsCache.set(packet));
    }
}
