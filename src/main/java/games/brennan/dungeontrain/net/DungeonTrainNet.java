package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Central network registrar for Dungeon Train's client/server payloads.
 *
 * <p>Versioning: two versions, two jobs. {@link #PROTOCOL_VERSION} is the real one: nobody writes
 * it, the build works it out from the packet code ({@code scripts/net/protocol-version.py}, Gradle
 * task {@code generateProtocolVersion}), a hash of this file and every main Java file that mentions
 * a stream codec, comments and whitespace removed. Change a packet and the version changes with it,
 * so an older client is turned away at login where it would otherwise be kicked mid-session when a
 * widened payload is decoded past its end (PR #1449 shipped that way, on a hand-bumped number).</p>
 *
 * <p>{@link #WIRE_VERSION} is the string NeoForge's payload handshake compares, and it is fixed.
 * NeoForge can only refuse with a table of channel ids, so it is always let through and
 * {@link games.brennan.dungeontrain.net.handshake.VersionHandshake} compares
 * {@code PROTOCOL_VERSION} instead, where the refusal can name both mod versions and say who
 * should update. Never register a payload on {@code PROTOCOL_VERSION}; CI checks it, and that
 * only the two hello packets are required ones.</p>
 *
 * <p>The hash cannot see a layout that lives in a file with no stream codec, or in another mod. When
 * one of those changes what a packet writes, change that packet's file too.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DungeonTrainNet {

    public static final String PROTOCOL_VERSION = GeneratedProtocolVersion.VALUE;

    /** NeoForge's channel version: fixed for good, see the class comment. Pinned in protocol-version.py too. */
    public static final String WIRE_VERSION = "dt-handshake-1";

    private DungeonTrainNet() {}

    /**
     * Register all payload types. Triggered by NeoForge's mod-bus
     * {@link RegisterPayloadHandlersEvent}. IDs are stable across versions —
     * don't rename payload types, only append new ones.
     */
    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar handshake = event.registrar(DungeonTrain.MOD_ID).versioned(WIRE_VERSION);

        // The version handshake (login phase): the host says what it runs, the joiner answers, and
        // only an equal PROTOCOL_VERSION gets in. Both layouts are frozen. See handshake/VersionHandshake.
        handshake.configurationToClient(games.brennan.dungeontrain.net.handshake.HelloPacket.TYPE,
            games.brennan.dungeontrain.net.handshake.HelloPacket.STREAM_CODEC,
            games.brennan.dungeontrain.net.handshake.HelloPacket::handle);
        handshake.configurationToServer(games.brennan.dungeontrain.net.handshake.HelloReplyPacket.TYPE,
            games.brennan.dungeontrain.net.handshake.HelloReplyPacket.STREAM_CODEC,
            games.brennan.dungeontrain.net.handshake.HelloReplyPacket::handle);

        // Everything else is optional to NeoForge. A required type that only one side has makes NeoForge
        // refuse the join itself, with no version named, before the handshake runs. It is not optional
        // to play: VersionHandshake lets in only an equal PROTOCOL_VERSION, so both sides have them all.
        PayloadRegistrar registrar = handshake.optional();

        // The join handshake, before the world: what this server is, and the client's answer (net/join).
        registrar.configurationToClient(games.brennan.dungeontrain.net.join.ServerProfilePacket.TYPE,
                games.brennan.dungeontrain.net.join.ServerProfilePacket.STREAM_CODEC,
                games.brennan.dungeontrain.net.join.ServerProfilePacket::handle);
        registrar.configurationToServer(games.brennan.dungeontrain.net.join.JoinAnswerPacket.TYPE,
                games.brennan.dungeontrain.net.join.JoinAnswerPacket.STREAM_CODEC,
                games.brennan.dungeontrain.net.join.JoinAnswerPacket::handle);

        // LAN worlds: a guest's saved run, handed over as they log in (net/party).
        registrar.configurationToClient(games.brennan.dungeontrain.net.party.RunAskPacket.TYPE, games.brennan.dungeontrain.net.party.RunAskPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunAskPacket::handle);
        registrar.configurationToServer(games.brennan.dungeontrain.net.party.RunOfferPacket.TYPE, games.brennan.dungeontrain.net.party.RunOfferPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunOfferPacket::handle);

        // A player's server voucher for the relay, handed to a server that is not their own world.
        registrar.playToServer(ServerVoucherPacket.TYPE, ServerVoucherPacket.STREAM_CODEC, ServerVoucherPacket::handle);

        // The broker's consignment window (trader/consign): market state down, presses up.
        registrar.playToClient(ConsignmentStatePacket.TYPE, ConsignmentStatePacket.STREAM_CODEC, ConsignmentStatePacket::handle);
        registrar.playToServer(ConsignmentActionPacket.TYPE, ConsignmentActionPacket.STREAM_CODEC, ConsignmentActionPacket::handle);
        registrar.playToClient(VariantHoverPacket.TYPE, VariantHoverPacket.STREAM_CODEC, VariantHoverPacket::handle);
        registrar.playToClient(CarriageIndexPacket.TYPE, CarriageIndexPacket.STREAM_CODEC, CarriageIndexPacket::handle);
        registrar.playToClient(TributeChestAvailabilityPacket.TYPE, TributeChestAvailabilityPacket.STREAM_CODEC, TributeChestAvailabilityPacket::handle);
        registrar.playToClient(OpenArchivePacket.TYPE, OpenArchivePacket.STREAM_CODEC, OpenArchivePacket::handle);
        registrar.playToClient(CloseArchivePacket.TYPE, CloseArchivePacket.STREAM_CODEC, CloseArchivePacket::handle);
        registrar.playToServer(ArchiveClosedPacket.TYPE, ArchiveClosedPacket.STREAM_CODEC, ArchiveClosedPacket::handle);
        registrar.playToServer(ArchiveStateRequestPacket.TYPE, ArchiveStateRequestPacket.STREAM_CODEC, ArchiveStateRequestPacket::handle);
        registrar.playToServer(ClientModReportPacket.TYPE, ClientModReportPacket.STREAM_CODEC, ClientModReportPacket::handle);
        registrar.playToServer(ArchiveSortPacket.TYPE, ArchiveSortPacket.STREAM_CODEC, ArchiveSortPacket::handle);
        registrar.playToServer(ArchivePrintPacket.TYPE, ArchivePrintPacket.STREAM_CODEC, ArchivePrintPacket::handle);
        registrar.playToServer(ArchiveReversePacket.TYPE, ArchiveReversePacket.STREAM_CODEC, ArchiveReversePacket::handle);
        registrar.playToServer(ArchiveResetPacket.TYPE, ArchiveResetPacket.STREAM_CODEC, ArchiveResetPacket::handle);
        registrar.playToServer(ArchiveBoardRequestPacket.TYPE, ArchiveBoardRequestPacket.STREAM_CODEC, ArchiveBoardRequestPacket::handle);
        registrar.playToClient(ArchiveBoardPacket.TYPE, ArchiveBoardPacket.STREAM_CODEC, ArchiveBoardPacket::handle);
        registrar.playToClient(ArchiveStatePacket.TYPE, ArchiveStatePacket.STREAM_CODEC, ArchiveStatePacket::handle);
        registrar.playToClient(DeathScenePacket.TYPE, DeathScenePacket.STREAM_CODEC, DeathScenePacket::handle);

        // Dev-HUD read-out: is time on the train banking, and if not, which idle rule stopped it.
        registrar.playToClient(ActivityStatePacket.TYPE, ActivityStatePacket.STREAM_CODEC, ActivityStatePacket::handle);
        registrar.playToClient(LiveStreamPacket.TYPE, LiveStreamPacket.STREAM_CODEC, LiveStreamPacket::handle);
        registrar.playToClient(LiveMomentPacket.TYPE, LiveMomentPacket.STREAM_CODEC, LiveMomentPacket::handle);
        registrar.playToClient(LiveCloseCallPacket.TYPE, LiveCloseCallPacket.STREAM_CODEC, LiveCloseCallPacket::handle);
        registrar.playToClient(FlowerPlantedPacket.TYPE, FlowerPlantedPacket.STREAM_CODEC, FlowerPlantedPacket::handle);
        registrar.playToClient(LiveLifePacket.TYPE, LiveLifePacket.STREAM_CODEC, LiveLifePacket::handle);
        registrar.playToServer(LiveWatchedPacket.TYPE, LiveWatchedPacket.STREAM_CODEC, LiveWatchedPacket::handle);
        registrar.playToServer(LiveStreamEndedPacket.TYPE, LiveStreamEndedPacket.STREAM_CODEC, LiveStreamEndedPacket::handle);
        registrar.playToServer(LiveTakeoverPacket.TYPE, LiveTakeoverPacket.STREAM_CODEC, LiveTakeoverPacket::handle);
        registrar.playToServer(LiveClaimResultPacket.TYPE, LiveClaimResultPacket.STREAM_CODEC, LiveClaimResultPacket::handle);
        registrar.playToServer(LiveModerationStrikePacket.TYPE, LiveModerationStrikePacket.STREAM_CODEC, LiveModerationStrikePacket::handle);
        registrar.playToClient(EditorStatusPacket.TYPE, EditorStatusPacket.STREAM_CODEC, EditorStatusPacket::handle);
        registrar.playToClient(EditorMirrorPlotPacket.TYPE, EditorMirrorPlotPacket.STREAM_CODEC, EditorMirrorPlotPacket::handle);
        registrar.playToClient(BookSuspensionSyncPacket.TYPE, BookSuspensionSyncPacket.STREAM_CODEC, BookSuspensionSyncPacket::handle);
        registrar.playToClient(ReplyUnlockSyncPacket.TYPE, ReplyUnlockSyncPacket.STREAM_CODEC, ReplyUnlockSyncPacket::handle);
        registrar.playToServer(VariantHotkeyPacket.TYPE, VariantHotkeyPacket.STREAM_CODEC, VariantHotkeyPacket::handle);
        registrar.playToClient(PartAssignmentSyncPacket.TYPE, PartAssignmentSyncPacket.STREAM_CODEC, PartAssignmentSyncPacket::handle);
        registrar.playToServer(PartAssignmentEditPacket.TYPE, PartAssignmentEditPacket.STREAM_CODEC, PartAssignmentEditPacket::handle);
        registrar.playToServer(PartMenuTogglePacket.TYPE, PartMenuTogglePacket.STREAM_CODEC, PartMenuTogglePacket::handle);
        registrar.playToClient(BlockVariantSyncPacket.TYPE, BlockVariantSyncPacket.STREAM_CODEC, BlockVariantSyncPacket::handle);
        registrar.playToServer(BlockVariantEditPacket.TYPE, BlockVariantEditPacket.STREAM_CODEC, BlockVariantEditPacket::handle);
        registrar.playToServer(BlockVariantMenuTogglePacket.TYPE, BlockVariantMenuTogglePacket.STREAM_CODEC, BlockVariantMenuTogglePacket::handle);
        registrar.playToServer(TemplateBlocksMenuTogglePacket.TYPE, TemplateBlocksMenuTogglePacket.STREAM_CODEC, TemplateBlocksMenuTogglePacket::handle);
        registrar.playToClient(TemplateBlocksSyncPacket.TYPE, TemplateBlocksSyncPacket.STREAM_CODEC, TemplateBlocksSyncPacket::handle);
        registrar.playToServer(TemplateBlocksEditPacket.TYPE, TemplateBlocksEditPacket.STREAM_CODEC, TemplateBlocksEditPacket::handle);
        registrar.playToServer(TemplateBlockGroupsEditPacket.TYPE, TemplateBlockGroupsEditPacket.STREAM_CODEC, TemplateBlockGroupsEditPacket::handle);
        registrar.playToClient(TemplateBlockGroupsSyncPacket.TYPE, TemplateBlockGroupsSyncPacket.STREAM_CODEC, TemplateBlockGroupsSyncPacket::handle);
        registrar.playToClient(BlockVariantLockIdsPacket.TYPE, BlockVariantLockIdsPacket.STREAM_CODEC, BlockVariantLockIdsPacket::handle);
        registrar.playToClient(BlockVariantOutlinePacket.TYPE, BlockVariantOutlinePacket.STREAM_CODEC, BlockVariantOutlinePacket::handle);
        registrar.playToClient(EditorStrayBlocksPacket.TYPE, EditorStrayBlocksPacket.STREAM_CODEC, EditorStrayBlocksPacket::handle);
        registrar.playToClient(EditorDoorGhostsPacket.TYPE, EditorDoorGhostsPacket.STREAM_CODEC, EditorDoorGhostsPacket::handle);
        registrar.playToClient(EditorTunnelEnvelopePacket.TYPE, EditorTunnelEnvelopePacket.STREAM_CODEC, EditorTunnelEnvelopePacket::handle);
        registrar.playToClient(WorkbenchShellFadePacket.TYPE, WorkbenchShellFadePacket.STREAM_CODEC, WorkbenchShellFadePacket::handle);
        registrar.playToClient(EditorPlotLabelsPacket.TYPE, EditorPlotLabelsPacket.STREAM_CODEC, EditorPlotLabelsPacket::handle);
        registrar.playToServer(EditorPlotActionPacket.TYPE, EditorPlotActionPacket.STREAM_CODEC, EditorPlotActionPacket::handle);
        registrar.playToClient(EditorTypeMenusPacket.TYPE, EditorTypeMenusPacket.STREAM_CODEC, EditorTypeMenusPacket::handle);
        registrar.playToClient(EditorMenusModePacket.TYPE, EditorMenusModePacket.STREAM_CODEC, EditorMenusModePacket::handle);
        registrar.playToClient(EditorResidentCategoryPacket.TYPE, EditorResidentCategoryPacket.STREAM_CODEC,
            EditorResidentCategoryPacket::handle);
        registrar.playToClient(EditorModeSettingsPacket.TYPE, EditorModeSettingsPacket.STREAM_CODEC, EditorModeSettingsPacket::handle);
        registrar.playToClient(EditorQuickTogglesPacket.TYPE, EditorQuickTogglesPacket.STREAM_CODEC, EditorQuickTogglesPacket::handle);
        // Editor Settings that follow the player: their saved choices at login, and the server's answer.
        registrar.playToServer(EditorPrefsPacket.TYPE, EditorPrefsPacket.STREAM_CODEC, EditorPrefsPacket::handle);
        registrar.playToClient(EditorPrefsAckPacket.TYPE, EditorPrefsAckPacket.STREAM_CODEC, EditorPrefsAckPacket::handle);
        registrar.playToClient(EditorMobGhostsPacket.TYPE, EditorMobGhostsPacket.STREAM_CODEC, EditorMobGhostsPacket::handle);
        registrar.playToClient(CarriageGroupGapPacket.TYPE, CarriageGroupGapPacket.STREAM_CODEC, CarriageGroupGapPacket::handle);
        registrar.playToClient(PortalTwinBoxesPacket.TYPE, PortalTwinBoxesPacket.STREAM_CODEC, PortalTwinBoxesPacket::handle);
        // The rooms standing across the sunk band's edge, which no seal plane can hide. See ClientPortalRoomHide.
        registrar.playToClient(PortalEdgeRoomsPacket.TYPE, PortalEdgeRoomsPacket.STREAM_CODEC, PortalEdgeRoomsPacket::handle);
        registrar.playToClient(CarriageNextSpawnPacket.TYPE, CarriageNextSpawnPacket.STREAM_CODEC, CarriageNextSpawnPacket::handle);
        registrar.playToClient(CarriageSpawnCollisionPacket.TYPE, CarriageSpawnCollisionPacket.STREAM_CODEC, CarriageSpawnCollisionPacket::handle);
        registrar.playToServer(ManualSpawnRequestPacket.TYPE, ManualSpawnRequestPacket.STREAM_CODEC, ManualSpawnRequestPacket::handle);
        // Replay Mod: the client says whether ReForgedPlay is recording, so Sable snapshots take the ordered connection.
        registrar.playToServer(ReplayRecordingStatePacket.TYPE, ReplayRecordingStatePacket.STREAM_CODEC, ReplayRecordingStatePacket::handle);
        registrar.playToClient(DebugFlagsPacket.TYPE, DebugFlagsPacket.STREAM_CODEC, DebugFlagsPacket::handle);
        registrar.playToClient(BoardingProgressPacket.TYPE, BoardingProgressPacket.STREAM_CODEC, BoardingProgressPacket::handle);
        // Craft Level Stats: the level tier a craft would be stamped at, for the result-slot range tooltip.
        // Dev-HUD read-out: is this player's movement being booked as travel on the train, and if
        // not, what is withholding it (an elytra glide outside the train, or simply being off it).
        registrar.playToClient(TravelCreditPacket.TYPE, TravelCreditPacket.STREAM_CODEC, TravelCreditPacket::handle);
        // Carried static contents entities (End Crystals / paintings / item frames): server → client
        // hands the entity its constant plot coordinate so the client positions it from the carriage's
        // own synced sub-level pose (phase-locked, no shimmer). See TrainStaticContentsCarrier.
        registrar.playToClient(CarriedStaticEntityPacket.TYPE, CarriedStaticEntityPacket.STREAM_CODEC, CarriedStaticEntityPacket::handle);

        // Hallway portal puppets: stand-ins for the entities in the other half of a portal pair, so
        // two players either side of the midpoint can still see each other. Pushed every tick while a
        // corridor is occupied, and once empty when it clears. See portal/PortalPuppets.
        registrar.playToClient(PortalPuppetsPacket.TYPE, PortalPuppetsPacket.STREAM_CODEC, PortalPuppetsPacket::handle);
        registrar.playToClient(PortalRoomFogPacket.TYPE, PortalRoomFogPacket.STREAM_CODEC, PortalRoomFogPacket::handle);
        // A World Border room's walls, as a box: the client draws the border on them and decides
        // red or blue from the player each frame. See client/PortalRoomBorderRenderer.
        registrar.playToClient(PortalRoomBorderPacket.TYPE, PortalRoomBorderPacket.STREAM_CODEC, PortalRoomBorderPacket::handle);
        registrar.playToClient(PortalRoomBorderAlertPacket.TYPE, PortalRoomBorderAlertPacket.STREAM_CODEC, PortalRoomBorderAlertPacket::handle);
        // …and the same region trick again for the lightmap: a room whose template asked to be lit as
        // though it stood outdoors is named to the client as a box, and the client lifts its own
        // lightmap inside it. See client/ClientPortalRoomSky.
        registrar.playToClient(PortalRoomSkyPacket.TYPE, PortalRoomSkyPacket.STREAM_CODEC, PortalRoomSkyPacket::handle);
        // …and the lightmap again for a portal CORRIDOR, which is the one portal region that cannot be
        // sent as a box: it rides a Sable sub-level, so the box the client would test moves with the
        // train every tick. The ramp itself is sent instead. See client/ClientPortalCrossing.
        registrar.playToClient(PortalCrossingPacket.TYPE, PortalCrossingPacket.STREAM_CODEC, PortalCrossingPacket::handle);
        // …and the swap itself, which the client cannot infer from the position packet that carries it:
        // the renderer has to be told to finish its occlusion rebuild before drawing, or the first
        // frames in the twin draw nothing at all. See client/portal/ClientPortalSwap.
        registrar.playToClient(PortalSwapPacket.TYPE, PortalSwapPacket.STREAM_CODEC, PortalSwapPacket::handle);
        // …and the same thing said early enough to act on: where the swap WOULD put this player, sent
        // while they are still walking down the corridor. Repairing the arrival frame cannot build
        // meshes that take longer than a frame to build, so the destination is built during the walk
        // instead. See client/portal/ClientPortalPrewarm.
        registrar.playToClient(PortalPrewarmPacket.TYPE, PortalPrewarmPacket.STREAM_CODEC, PortalPrewarmPacket::handle);
        // …and the same region trick for the engine sound: a twin corridor is not a sub-level, so the
        // client cannot work out from the train's geometry that it should still sound like one.
        registrar.playToClient(PortalTrainAudioPacket.TYPE, PortalTrainAudioPacket.STREAM_CODEC, PortalTrainAudioPacket::handle);
        // …and the same region trick once more for the debug screen: a twin corridor stands in the
        // carriage's own chunk columns, so F3 already agrees about X and Z and then prints the Y of
        // the sealed lane it was stamped into. The box and the shift go over; the client rewrites its
        // own readout. See client/ClientPortalRoomDepth.
        registrar.playToClient(PortalRoomDepthPacket.TYPE, PortalRoomDepthPacket.STREAM_CODEC, PortalRoomDepthPacket::handle);
        // …and the swing back the other way: a puppet is not an entity, so a hit on one needs its own
        // round trip. The id is re-validated against the live pairing before anything is damaged.
        registrar.playToServer(PortalPuppetAttackPacket.TYPE, PortalPuppetAttackPacket.STREAM_CODEC, PortalPuppetAttackPacket::handle);

        registrar.playToServer(ContainerHotkeyPacket.TYPE, ContainerHotkeyPacket.STREAM_CODEC, ContainerHotkeyPacket::handle);
        registrar.playToServer(ContainerContentsMenuTogglePacket.TYPE, ContainerContentsMenuTogglePacket.STREAM_CODEC, ContainerContentsMenuTogglePacket::handle);
        registrar.playToClient(ContainerContentsSyncPacket.TYPE, ContainerContentsSyncPacket.STREAM_CODEC, ContainerContentsSyncPacket::handle);
        registrar.playToServer(ContainerContentsEditPacket.TYPE, ContainerContentsEditPacket.STREAM_CODEC, ContainerContentsEditPacket::handle);
        registrar.playToClient(PrefabRegistrySyncPacket.TYPE, PrefabRegistrySyncPacket.STREAM_CODEC, PrefabRegistrySyncPacket::handle);
        registrar.playToServer(SaveBlockVariantPrefabPacket.TYPE, SaveBlockVariantPrefabPacket.STREAM_CODEC, SaveBlockVariantPrefabPacket::handle);
        registrar.playToServer(SaveLootPrefabPacket.TYPE, SaveLootPrefabPacket.STREAM_CODEC, SaveLootPrefabPacket::handle);
        registrar.playToServer(DeletePrefabPacket.TYPE, DeletePrefabPacket.STREAM_CODEC, DeletePrefabPacket::handle);
        registrar.playToServer(EditorUnsavedRequestPacket.TYPE, EditorUnsavedRequestPacket.STREAM_CODEC, EditorUnsavedRequestPacket::handle);
        registrar.playToServer(EditorRosterRequestPacket.TYPE, EditorRosterRequestPacket.STREAM_CODEC, EditorRosterRequestPacket::handle);
        registrar.playToClient(EditorRosterPacket.TYPE, EditorRosterPacket.STREAM_CODEC, EditorRosterPacket::handle);
        registrar.playToClient(EditorHistoryPacket.TYPE, EditorHistoryPacket.STREAM_CODEC, EditorHistoryPacket::handle);
        registrar.playToClient(EditorUnsavedListPacket.TYPE, EditorUnsavedListPacket.STREAM_CODEC, EditorUnsavedListPacket::handle);
        registrar.playToServer(EditorChangesRequestPacket.TYPE, EditorChangesRequestPacket.STREAM_CODEC, EditorChangesRequestPacket::handle);
        registrar.playToClient(EditorChangesListPacket.TYPE, EditorChangesListPacket.STREAM_CODEC, EditorChangesListPacket::handle);

        // Package menu V2 — client requests a snapshot, server pushes back with
        // package list + flags + per-package content basenames.
        registrar.playToServer(PackageListRequestPacket.TYPE, PackageListRequestPacket.STREAM_CODEC, PackageListRequestPacket::handle);
        registrar.playToServer(ChunkFrameRoomsRequestPacket.TYPE, ChunkFrameRoomsRequestPacket.STREAM_CODEC, ChunkFrameRoomsRequestPacket::handle);
        registrar.playToClient(ChunkFrameRoomsSyncPacket.TYPE, ChunkFrameRoomsSyncPacket.STREAM_CODEC, ChunkFrameRoomsSyncPacket::handle);
        registrar.playToServer(ContentsAllowRequestPacket.TYPE, ContentsAllowRequestPacket.STREAM_CODEC, ContentsAllowRequestPacket::handle);
        registrar.playToClient(ContentsAllowSyncPacket.TYPE, ContentsAllowSyncPacket.STREAM_CODEC, ContentsAllowSyncPacket::handle);
        registrar.playToClient(PackageListSyncPacket.TYPE, PackageListSyncPacket.STREAM_CODEC, PackageListSyncPacket::handle);

        // Starting-book close-detection: client ScreenEvent.Closing → server burn flow.
        registrar.playToServer(StartingBookClosedPacket.TYPE, StartingBookClosedPacket.STREAM_CODEC, StartingBookClosedPacket::handle);

        // Disposable-camera photographs: client ScreenEvent.Closing on Exposure's photograph view → server burn.
        registrar.playToServer(PhotographViewClosedPacket.TYPE, PhotographViewClosedPacket.STREAM_CODEC, PhotographViewClosedPacket::handle);
        // Found albums: client ScreenEvent.Closing on Exposure's album view → server burn.
        registrar.playToServer(AlbumViewClosedPacket.TYPE, AlbumViewClosedPacket.STREAM_CODEC, AlbumViewClosedPacket::handle);
        // Found albums: the vote page's Yes/No, sent just before that close.
        registrar.playToServer(AlbumVotePacket.TYPE, AlbumVotePacket.STREAM_CODEC, AlbumVotePacket::handle);
        registrar.playToServer(PhotoTributePacket.TYPE, PhotoTributePacket.STREAM_CODEC, PhotoTributePacket::handle);
        registrar.playToServer(OwnPhotoTributePacket.TYPE, OwnPhotoTributePacket.STREAM_CODEC, OwnPhotoTributePacket::handle);
        registrar.playToServer(OwnPhotoTrashPacket.TYPE, OwnPhotoTrashPacket.STREAM_CODEC, OwnPhotoTrashPacket::handle);
        registrar.playToServer(PhotoReportPacket.TYPE, PhotoReportPacket.STREAM_CODEC, PhotoReportPacket::handle);
        registrar.playToClient(OwnPhotoTributeCostPacket.TYPE, OwnPhotoTributeCostPacket.STREAM_CODEC, OwnPhotoTributeCostPacket::handle);

        // Book-read telemetry: client measures a book read (open→close, per-page timing) and sends it on
        // close; server consent-gates + enriches narrative fields + reports to the relay's Books explorer.
        registrar.playToServer(BookReadClosedPacket.TYPE, BookReadClosedPacket.STREAM_CODEC, BookReadClosedPacket::handle);

        // Client-only actions the server can't see (currently: the train engine volume setting
        // changing). Allowlisted server-side — see ClientActionPacket.
        registrar.playToServer(ClientActionPacket.TYPE, ClientActionPacket.STREAM_CODEC, ClientActionPacket::handle);

        // Pause-screen open/close. The server can't see a client's screen, and on a dedicated
        // server the world keeps ticking behind the menu — see PlayerActivityTracker.
        registrar.playToServer(PlayerPausedPacket.TYPE, PlayerPausedPacket.STREAM_CODEC, PlayerPausedPacket::handle);
        // An AFK pause rolls the train back first, then the client pauses on the answer. See train/AfkRewind.
        registrar.playToServer(AfkRewindPacket.TYPE, AfkRewindPacket.STREAM_CODEC, AfkRewindPacket::handle);
        registrar.playToClient(AfkRewindAckPacket.TYPE, AfkRewindAckPacket.STREAM_CODEC, AfkRewindAckPacket::handle);
        // The host alone on a shared world, idle too long: leave to the title screen. See event/MultiplayerAfk.
        registrar.playToClient(AfkLeavePacket.TYPE, AfkLeavePacket.STREAM_CODEC, AfkLeavePacket::handle);
        registrar.playToClient(WorldPausedPacket.TYPE, WorldPausedPacket.STREAM_CODEC, WorldPausedPacket::handle);
        registrar.playToServer(WorldPauseBackPacket.TYPE, WorldPauseBackPacket.STREAM_CODEC, WorldPauseBackPacket::handle);

        // Time spent on a pausing screen other than the pause menu (books, photos), measured on the
        // client and credited to the Everything Burrito's play clock on close — see BurritoClock.
        registrar.playToServer(BurritoScreenTimePacket.TYPE, BurritoScreenTimePacket.STREAM_CODEC, BurritoScreenTimePacket::handle);

        // Whether this player lets spawned TVs come on — a client-only Performance setting the
        // carriage stamp reads (TvSpawnPower).
        registrar.playToServer(TvSpawnPrefPacket.TYPE, TvSpawnPrefPacket.STREAM_CODEC, TvSpawnPrefPacket::handle);

        // The X menu opening and closing: time in it counts as building — see BuildingTimeEvents.
        registrar.playToServer(EditorMenuOpenPacket.TYPE, EditorMenuOpenPacket.STREAM_CODEC, EditorMenuOpenPacket::handle);

        // Mouse movement / clicks inside an open screen, which freeze the camera and so are
        // invisible to the server's own look sampling — see PlayerActivityTracker.
        registrar.playToServer(ClientInputPacket.TYPE, ClientInputPacket.STREAM_CODEC, ClientInputPacket::handle);

        // Book vote: client casts 👍/👎 from the virtual vote page (buttons or Y/N hotkeys); server
        // re-validates the held stack's identity, stamps dt_book_vote (offline burn color), and
        // consent-gates the relay POST.
        registrar.playToClient(games.brennan.dungeontrain.trainperks.follow.FollowsSyncPacket.TYPE,
            games.brennan.dungeontrain.trainperks.follow.FollowsSyncPacket.STREAM_CODEC,
            games.brennan.dungeontrain.trainperks.follow.FollowsSyncPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.TYPE,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket.STREAM_CODEC,
            games.brennan.dungeontrain.trainperks.follow.FollowRequestPacket::handle);

        registrar.playToServer(BookVotePacket.TYPE, BookVotePacket.STREAM_CODEC, BookVotePacket::handle);

        // Book report: client asks for a community book to be pulled from the shared pool (the ⚠
        // control on the same vote page); server re-validates the held stack, stamps
        // dt_book_reported, and consent-gates the relay POST. Shared books only.
        registrar.playToServer(BookReportPacket.TYPE, BookReportPacket.STREAM_CODEC, BookReportPacket::handle);
        // ⚠ on a lectern's player-written letter: reports its whole series. Server reads the series
        // off the lectern at the sent position after a reach check — the client names no identity.
        registrar.playToServer(LecternReportPacket.TYPE, LecternReportPacket.STREAM_CODEC, LecternReportPacket::handle);
        // The author-only siblings of Report — see BookVoteClientEvents for which book gets which.
        registrar.playToServer(BookProtestPacket.TYPE, BookProtestPacket.STREAM_CODEC, BookProtestPacket::handle);
        registrar.playToServer(BookPrivatePacket.TYPE, BookPrivatePacket.STREAM_CODEC, BookPrivatePacket::handle);
        // Priority Books (the thank-you a donation carries): spend one on your own approved book from
        // the vote page, or tick it on the sign page just ahead of vanilla's sign packet.
        registrar.playToServer(BookPriorityPacket.TYPE, BookPriorityPacket.STREAM_CODEC, BookPriorityPacket::handle);
        registrar.playToServer(PriorityBookIntentPacket.TYPE, PriorityBookIntentPacket.STREAM_CODEC, PriorityBookIntentPacket::handle);
        // ...or boost somebody else's book with one, from its vote page. Boosts stack across readers.
        registrar.playToServer(BookBoostPacket.TYPE, BookBoostPacket.STREAM_CODEC, BookBoostPacket::handle);

        // Lectern letters: server → client to open the book sign screen when a book & quill is
        // right-clicked onto a lectern and the feature is active; client → server when that screen is
        // closed WITHOUT signing, so the server leaves the unsigned book on the lectern as a draft.
        registrar.playToClient(OpenLetterEditorPacket.TYPE, OpenLetterEditorPacket.STREAM_CODEC, OpenLetterEditorPacket::handle);
        registrar.playToServer(LetterDraftToLecternPacket.TYPE, LetterDraftToLecternPacket.STREAM_CODEC, LetterDraftToLecternPacket::handle);

        // Editor prop books: client → server with the custom author name typed on the sign screen
        // inside an editor plot, sent just ahead of vanilla's edit-book packet (see
        // EditorBookAuthorPending + ServerGamePacketListenerImplSignBookMixin).
        registrar.playToServer(EditorBookAuthorPacket.TYPE, EditorBookAuthorPacket.STREAM_CODEC, EditorBookAuthorPacket::handle);

        // Mod recommendation: the death screen's Mod Recommendations page sends one mod + comment per
        // submit (or a typed name, for a mod the player doesn't have); server consent-gates, posts it
        // to the Discord survey channel and queues a text-free telemetry event.
        registrar.playToServer(ModRecommendPacket.TYPE, ModRecommendPacket.STREAM_CODEC, ModRecommendPacket::handle);

        // Death-screen run-stats snapshot, server → dying player on LivingDeathEvent.
        registrar.playToClient(DeathStatsPacket.TYPE, DeathStatsPacket.STREAM_CODEC, DeathStatsPacket::handle);
        // Scenic ride photo for the top-level death report, client → server when the death screen opens.
        registrar.playToServer(DeathPhotoPacket.TYPE, DeathPhotoPacket.STREAM_CODEC, DeathPhotoPacket::handle);
        // Full tagged ride-photo gallery, client → server when the death screen opens; the server
        // archives every photo (+ its facets) to the relay's Photos page via ShotUploadClient.
        registrar.playToServer(RideGalleryPacket.TYPE, RideGalleryPacket.STREAM_CODEC, RideGalleryPacket::handle);
        // Ride-photo cue, server → client: a moment only the server can see (a drifting carriage
        // being changed, arriving in a Train Dimension) that the client should try to photograph.
        registrar.playToClient(SnapshotCuePacket.TYPE, SnapshotCuePacket.STREAM_CODEC, SnapshotCuePacket::handle);
        // Bug-report logs: client → server when the player reports a bug on the death-screen survey;
        // archived under logs/<version>/<user>/ and posted as Discord attachments to the feedback feed.
        registrar.playToServer(BugReportLogsPacket.TYPE, BugReportLogsPacket.STREAM_CODEC, BugReportLogsPacket::handle);
        // Developer log request (/bug from the dev's Discord thread or the livestream chat): server →
        // client prompt, client → server answer, and client → server "the live chat asked for my logs".
        registrar.playToClient(LogRequestPromptPacket.TYPE, LogRequestPromptPacket.STREAM_CODEC, LogRequestPromptPacket::handle);
        registrar.playToServer(LogRequestAnswerPacket.TYPE, LogRequestAnswerPacket.STREAM_CODEC, LogRequestAnswerPacket::handle);
        registrar.playToServer(LogRequestFromLivePacket.TYPE, LogRequestFromLivePacket.STREAM_CODEC, LogRequestFromLivePacket::handle);
        registrar.playToServer(LiveGiftAcceptPacket.TYPE, LiveGiftAcceptPacket.STREAM_CODEC, LiveGiftAcceptPacket::handle);
        registrar.playToClient(LiveChatPlantsPacket.TYPE, LiveChatPlantsPacket.STREAM_CODEC, LiveChatPlantsPacket::handle);
        registrar.playToServer(LiveChatSpawnPacket.TYPE, LiveChatSpawnPacket.STREAM_CODEC, LiveChatSpawnPacket::handle);

        // Spawn intro cinematic: server → joining player to start it; client → server when it ends.
        registrar.playToClient(CinematicIntroPacket.TYPE, CinematicIntroPacket.STREAM_CODEC, CinematicIntroPacket::handle);
        registrar.playToClient(CinematicPreloadBeginPacket.TYPE, CinematicPreloadBeginPacket.STREAM_CODEC, CinematicPreloadBeginPacket::handle);
        registrar.playToServer(CinematicDonePacket.TYPE, CinematicDonePacket.STREAM_CODEC, CinematicDonePacket::handle);
        registrar.playToServer(LoadingMenuClosedPacket.TYPE, LoadingMenuClosedPacket.STREAM_CODEC, LoadingMenuClosedPacket::handle);
        // /dt cinematic loop | <shot> | stop: the death camera's shots on the living player.
        registrar.playToClient(DeathShotsShowPacket.TYPE, DeathShotsShowPacket.STREAM_CODEC, DeathShotsShowPacket::handle);

        // On-train spawn deck-hold: server → joining/respawning player to keep
        // the client from free-falling off the deck during the spawn-storm stall.
        registrar.playToClient(SpawnDeckHoldPacket.TYPE, SpawnDeckHoldPacket.STREAM_CODEC, SpawnDeckHoldPacket::handle);
        registrar.playToClient(PortalLoadScreenPacket.TYPE, PortalLoadScreenPacket.STREAM_CODEC, PortalLoadScreenPacket::handle);
        registrar.playToClient(PortalTestSessionPacket.TYPE, PortalTestSessionPacket.STREAM_CODEC, PortalTestSessionPacket::handle);
        registrar.playToServer(TributeRoomVisitPacket.TYPE, TributeRoomVisitPacket.STREAM_CODEC, TributeRoomVisitPacket::handle);
        registrar.playToServer(TributeRoomVisitEndPacket.TYPE, TributeRoomVisitEndPacket.STREAM_CODEC, TributeRoomVisitEndPacket::handle);
        registrar.playToClient(TributeRoomVisitStatePacket.TYPE, TributeRoomVisitStatePacket.STREAM_CODEC, TributeRoomVisitStatePacket::handle);
        registrar.playToClient(TributeRoomSavedPacket.TYPE, TributeRoomSavedPacket.STREAM_CODEC, TributeRoomSavedPacket::handle);
        registrar.playToClient(TributeRoomReportPacket.TYPE, TributeRoomReportPacket.STREAM_CODEC, TributeRoomReportPacket::handle);
        registrar.playToServer(TributeRoomSeenPacket.TYPE, TributeRoomSeenPacket.STREAM_CODEC, TributeRoomSeenPacket::handle);
        registrar.playToServer(LossPreviewRequestPacket.TYPE, LossPreviewRequestPacket.STREAM_CODEC, LossPreviewRequestPacket::handle);
        registrar.playToClient(LossPreviewPacket.TYPE, LossPreviewPacket.STREAM_CODEC, LossPreviewPacket::handle);

        registrar.playToClient(LifeDisqualifiedPacket.TYPE, LifeDisqualifiedPacket.STREAM_CODEC, LifeDisqualifiedPacket::handle);
        registrar.playToClient(AdvancementCountPacket.TYPE, AdvancementCountPacket.STREAM_CODEC, AdvancementCountPacket::handle);
        registrar.playToClient(ChallengesLockedPacket.TYPE, ChallengesLockedPacket.STREAM_CODEC, ChallengesLockedPacket::handle);
        registrar.playToClient(EnderChestTributeHintPacket.TYPE, EnderChestTributeHintPacket.STREAM_CODEC, EnderChestTributeHintPacket::handle);
        registrar.playToClient(OtherDifficultyChestHintPacket.TYPE, OtherDifficultyChestHintPacket.STREAM_CODEC, OtherDifficultyChestHintPacket::handle);
        registrar.playToClient(EarnedPhotoPacket.TYPE, EarnedPhotoPacket.STREAM_CODEC, EarnedPhotoPacket::handle);
        registrar.playToClient(PhotoSetResetPacket.TYPE, PhotoSetResetPacket.STREAM_CODEC, PhotoSetResetPacket::handle);
        registrar.playToClient(PhotoBiomesPacket.TYPE, PhotoBiomesPacket.STREAM_CODEC, PhotoBiomesPacket::handle);
        registrar.playToClient(RiddenBiomesPacket.TYPE, RiddenBiomesPacket.STREAM_CODEC, RiddenBiomesPacket::handle);

        // Free Play confirmation: server holds a tainting action (creative/spectator
        // switch or cheat command) and asks before it commits; client replies
        // confirmed/canceled (the "don't show again" pref lives client-side).
        registrar.playToClient(ShowFreePlayConfirmPacket.TYPE, ShowFreePlayConfirmPacket.STREAM_CODEC, ShowFreePlayConfirmPacket::handle);
        registrar.playToServer(FreePlayConfirmResponsePacket.TYPE, FreePlayConfirmResponsePacket.STREAM_CODEC, FreePlayConfirmResponsePacket::handle);
        registrar.playToServer(JourneyMapRadarConsentPacket.TYPE, JourneyMapRadarConsentPacket.STREAM_CODEC, JourneyMapRadarConsentPacket::handle);
        registrar.playToClient(JourneyMapRadarStatePacket.TYPE, JourneyMapRadarStatePacket.STREAM_CODEC, JourneyMapRadarStatePacket::handle);
        registrar.playToClient(ShowCustomContentPromptPacket.TYPE, ShowCustomContentPromptPacket.STREAM_CODEC, ShowCustomContentPromptPacket::handle);
        registrar.playToServer(CustomContentChoicePacket.TYPE, CustomContentChoicePacket.STREAM_CODEC, CustomContentChoicePacket::handle);
        registrar.playToClient(ShowDifficultyConfirmPacket.TYPE, ShowDifficultyConfirmPacket.STREAM_CODEC, ShowDifficultyConfirmPacket::handle);
        registrar.playToServer(DifficultyConfirmResponsePacket.TYPE, DifficultyConfirmResponsePacket.STREAM_CODEC, DifficultyConfirmResponsePacket::handle);

        // Nap beds: a natural bed asks to save and quit (nap/NapService); the client answers.
        registrar.playToClient(ShowNapPromptPacket.TYPE, ShowNapPromptPacket.STREAM_CODEC, ShowNapPromptPacket::handle);
        registrar.playToServer(NapResponsePacket.TYPE, NapResponsePacket.STREAM_CODEC, NapResponsePacket::handle);
        registrar.playToServer(NapTryBackupPacket.TYPE, NapTryBackupPacket.STREAM_CODEC, NapTryBackupPacket::handle);
        registrar.playToClient(NapSavedPacket.TYPE, NapSavedPacket.STREAM_CODEC, NapSavedPacket::handle);
        registrar.playToClient(NapBackupResultPacket.TYPE, NapBackupResultPacket.STREAM_CODEC, NapBackupResultPacket::handle);
        registrar.playToClient(NapWokePacket.TYPE, NapWokePacket.STREAM_CODEC, NapWokePacket::handle);

        // Bed saves with friends on: the host's list and buttons, what guests are asked, and each guest's run.
        registrar.playToClient(games.brennan.dungeontrain.net.party.PartyPromptPacket.TYPE, games.brennan.dungeontrain.net.party.PartyPromptPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.PartyPromptPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.net.party.PartyActionPacket.TYPE, games.brennan.dungeontrain.net.party.PartyActionPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.PartyActionPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.PartyRequestPacket.TYPE, games.brennan.dungeontrain.net.party.PartyRequestPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.PartyRequestPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.net.party.PartyAnswerPacket.TYPE, games.brennan.dungeontrain.net.party.PartyAnswerPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.PartyAnswerPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.LeftBehindPacket.TYPE, games.brennan.dungeontrain.net.party.LeftBehindPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.LeftBehindPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.RunPartPacket.TYPE, games.brennan.dungeontrain.net.party.RunPartPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunPartPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.net.party.RunStoredPacket.TYPE, games.brennan.dungeontrain.net.party.RunStoredPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunStoredPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.RunConfirmedPacket.TYPE, games.brennan.dungeontrain.net.party.RunConfirmedPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunConfirmedPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.RestartPromptPacket.TYPE, games.brennan.dungeontrain.net.party.RestartPromptPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RestartPromptPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.RestartAskPacket.TYPE, games.brennan.dungeontrain.net.party.RestartAskPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RestartAskPacket::handle);
        registrar.playToServer(games.brennan.dungeontrain.net.party.RestartActionPacket.TYPE, games.brennan.dungeontrain.net.party.RestartActionPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RestartActionPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.NextTrainPacket.TYPE, games.brennan.dungeontrain.net.party.NextTrainPacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.NextTrainPacket::handle);
        registrar.playToClient(games.brennan.dungeontrain.net.party.RunWokePacket.TYPE, games.brennan.dungeontrain.net.party.RunWokePacket.STREAM_CODEC, games.brennan.dungeontrain.net.party.RunWokePacket::handle);

        // Pause-menu "Abandon This Run": client → server kill request, ending the run via the death screen.
        registrar.playToServer(AbandonRunPacket.TYPE, AbandonRunPacket.STREAM_CODEC, AbandonRunPacket::handle);
        registrar.playToServer(BuilderSetupPacket.TYPE, BuilderSetupPacket.STREAM_CODEC, BuilderSetupPacket::handle);
        registrar.playToClient(BuilderBoundsPacket.TYPE, BuilderBoundsPacket.STREAM_CODEC, BuilderBoundsPacket::handle);
        registrar.playToServer(BuilderSwitchPacket.TYPE, BuilderSwitchPacket.STREAM_CODEC, BuilderSwitchPacket::handle);
        registrar.playToServer(BuilderDirtyRequestPacket.TYPE, BuilderDirtyRequestPacket.STREAM_CODEC, BuilderDirtyRequestPacket::handle);
        registrar.playToServer(BuilderRoomSizePacket.TYPE, BuilderRoomSizePacket.STREAM_CODEC, BuilderRoomSizePacket::handle);
        registrar.playToServer(BuilderStructureModePacket.TYPE, BuilderStructureModePacket.STREAM_CODEC, BuilderStructureModePacket::handle);
        registrar.playToServer(BuilderStructureRefreshPacket.TYPE, BuilderStructureRefreshPacket.STREAM_CODEC, BuilderStructureRefreshPacket::handle);
        registrar.playToClient(BuilderDirtyPacket.TYPE, BuilderDirtyPacket.STREAM_CODEC, BuilderDirtyPacket::handle);
        registrar.playToServer(BuilderSavePacket.TYPE, BuilderSavePacket.STREAM_CODEC, BuilderSavePacket::handle);
        registrar.playToServer(BuilderNewPacket.TYPE, BuilderNewPacket.STREAM_CODEC, BuilderNewPacket::handle);
        registrar.playToServer(BuilderOpenPacket.TYPE, BuilderOpenPacket.STREAM_CODEC, BuilderOpenPacket::handle);
        registrar.playToServer(BuilderRenamePacket.TYPE, BuilderRenamePacket.STREAM_CODEC, BuilderRenamePacket::handle);
        registrar.playToClient(BuilderPhotoPacket.TYPE, BuilderPhotoPacket.STREAM_CODEC, BuilderPhotoPacket::handle);
        registrar.playToClient(BuilderCinematicPacket.TYPE, BuilderCinematicPacket.STREAM_CODEC, BuilderCinematicPacket::handle);

        // Train Builder profile ("My Builds"): the client asks, the server fetches from the relay and
        // pushes the list back; the action packet publishes one build to the train or withdraws it.
        // The relay client is server-side, so the screen can only ever ask through here.
        registrar.playToServer(BuilderProfileRequestPacket.TYPE, BuilderProfileRequestPacket.STREAM_CODEC, BuilderProfileRequestPacket::handle);
        registrar.playToClient(BuilderProfilePacket.TYPE, BuilderProfilePacket.STREAM_CODEC, BuilderProfilePacket::handle);
        registrar.playToServer(BuilderProfileActionPacket.TYPE, BuilderProfileActionPacket.STREAM_CODEC, BuilderProfileActionPacket::handle);
        registrar.playToServer(BuilderSuggestionPacket.TYPE, BuilderSuggestionPacket.STREAM_CODEC, BuilderSuggestionPacket::handle);
        registrar.playToServer(BuilderProfileDeletePacket.TYPE, BuilderProfileDeletePacket.STREAM_CODEC, BuilderProfileDeletePacket::handle);
        registrar.playToClient(BuilderProfileDeleteResultPacket.TYPE, BuilderProfileDeleteResultPacket.STREAM_CODEC, BuilderProfileDeleteResultPacket::handle);
        registrar.playToServer(BuilderProfileDownloadPacket.TYPE, BuilderProfileDownloadPacket.STREAM_CODEC, BuilderProfileDownloadPacket::handle);
        registrar.playToClient(BuilderProfileDownloadResultPacket.TYPE, BuilderProfileDownloadResultPacket.STREAM_CODEC, BuilderProfileDownloadResultPacket::handle);
        // The editor's Workbench: stage a relay build without installing it (the commit that follows is a
        // command — /dungeontrain editor workbench commit). Answers through the download result packet above.
        registrar.playToServer(WorkbenchStagePacket.TYPE, WorkbenchStagePacket.STREAM_CODEC, WorkbenchStagePacket::handle);
        registrar.playToServer(WorkbenchAutoloadPacket.TYPE, WorkbenchAutoloadPacket.STREAM_CODEC, WorkbenchAutoloadPacket::handle);
        // Blocks for a tile-sized picture of somebody's relay build — a read, where the download
        // above is a write. See RelayBuildPreviewRequestPacket.
        registrar.playToServer(RelayBuildPreviewRequestPacket.TYPE, RelayBuildPreviewRequestPacket.STREAM_CODEC, RelayBuildPreviewRequestPacket::handle);
        registrar.playToClient(RelayBuildPreviewPacket.TYPE, RelayBuildPreviewPacket.STREAM_CODEC, RelayBuildPreviewPacket::handle);
        // Which extra questions a Submit for Review note asks (redstone, loot) — read from the build's
        // blocks on the server before the note screen opens. See BuilderSubmitHintsRequestPacket.
        registrar.playToServer(BuilderSubmitHintsRequestPacket.TYPE, BuilderSubmitHintsRequestPacket.STREAM_CODEC, BuilderSubmitHintsRequestPacket::handle);
        registrar.playToClient(BuilderSubmitHintsPacket.TYPE, BuilderSubmitHintsPacket.STREAM_CODEC, BuilderSubmitHintsPacket::handle);
        // Editing a build's Submit for Review answers after the fact — owner or developer.
        registrar.playToServer(BuilderNoteEditPacket.TYPE, BuilderNoteEditPacket.STREAM_CODEC, BuilderNoteEditPacket::handle);
        // The developer's verdict on somebody's build from the editor — Accept / Feedback / Decline + comment.
        registrar.playToServer(BuilderReviewPacket.TYPE, BuilderReviewPacket.STREAM_CODEC, BuilderReviewPacket::handle);
        // The Stages tab's model: a carriage stamped with a stage's parts and rolled variants,
        // composed on the server and drawn on the client. See StagePreviewRequestPacket.
        registrar.playToServer(StagePreviewRequestPacket.TYPE, StagePreviewRequestPacket.STREAM_CODEC, StagePreviewRequestPacket::handle);
        registrar.playToClient(StagePreviewPacket.TYPE, StagePreviewPacket.STREAM_CODEC, StagePreviewPacket::handle);
        // The editor screen's model after an offset, undo or redo: the plot's blocks as they stand,
        // not the saved file. See EditorPlotPreviewRequestPacket.
        registrar.playToServer(EditorPlotPreviewRequestPacket.TYPE, EditorPlotPreviewRequestPacket.STREAM_CODEC, EditorPlotPreviewRequestPacket::handle);
        registrar.playToClient(EditorPlotPreviewPacket.TYPE, EditorPlotPreviewPacket.STREAM_CODEC, EditorPlotPreviewPacket::handle);
        // Builds the relay has lost, asked for from in-world (/dtrebuild). The title-screen card
        // does the same work client-side, where there is no server to ask.
        registrar.playToServer(BuilderReconcileStartPacket.TYPE, BuilderReconcileStartPacket.STREAM_CODEC, BuilderReconcileStartPacket::handle);
        // Dev builds only: find another player by name, so their profile can be listed and one of
        // their builds pulled into this install. Refused server-side on a release build, and refused
        // again by the relay, which answers this search on the dev cap alone.
        registrar.playToServer(BuilderCreatorSearchPacket.TYPE, BuilderCreatorSearchPacket.STREAM_CODEC, BuilderCreatorSearchPacket::handle);
        registrar.playToClient(BuilderCreatorResultsPacket.TYPE, BuilderCreatorResultsPacket.STREAM_CODEC, BuilderCreatorResultsPacket::handle);
        // Favourites: a private per-player list of builds and builders worth coming back to. The star
        // is fire-and-forget — the screen flips it and this follows — and the request/reply pair is
        // what re-reads the truth. Nothing here is counted or shown to anyone else.
        registrar.playToServer(BuilderFavouritePacket.TYPE, BuilderFavouritePacket.STREAM_CODEC, BuilderFavouritePacket::handle);
        registrar.playToServer(BuilderFavouritesRequestPacket.TYPE, BuilderFavouritesRequestPacket.STREAM_CODEC, BuilderFavouritesRequestPacket::handle);
        registrar.playToClient(BuilderFavouritesPacket.TYPE, BuilderFavouritesPacket.STREAM_CODEC, BuilderFavouritesPacket::handle);

        // Remote-echo encounter screenshot: server → player at first eye-contact to frame + capture the
        // echo; client → server with the resulting PNG, buffered on the encounter journal for its story embed.
        registrar.playToClient(CaptureEchoPacket.TYPE, CaptureEchoPacket.STREAM_CODEC, CaptureEchoPacket::handle);
        registrar.playToServer(EchoPhotoPacket.TYPE, EchoPhotoPacket.STREAM_CODEC, EchoPhotoPacket::handle);
        // Milestone advancement screenshot: server → earning player to grab their screen while the toast
        // is up (chat hidden); client → server with the JPEG, buffered for the passenger-log announcement.
        registrar.playToClient(CaptureAdvancementPacket.TYPE, CaptureAdvancementPacket.STREAM_CODEC, CaptureAdvancementPacket::handle);
        registrar.playToServer(AdvancementPhotoPacket.TYPE, AdvancementPhotoPacket.STREAM_CODEC, AdvancementPhotoPacket::handle);

        // Developer-message consent: client → server login sync of persisted consent state;
        // server → client push when consent is granted in-game so the client persists it.
        registrar.playToServer(ConsentSyncPacket.TYPE, ConsentSyncPacket.STREAM_CODEC, ConsentSyncPacket::handle);
        registrar.playToClient(ConsentUpdatePacket.TYPE, ConsentUpdatePacket.STREAM_CODEC, ConsentUpdatePacket::handle);

        // Discord reactions + emoji in chat: a posted chat line's Discord id (to every client), a
        // Discord-sourced line printed client-side so it can be found again, and reaction snapshots.
        registrar.playToClient(DiscordLineBindPacket.TYPE, DiscordLineBindPacket.STREAM_CODEC, DiscordLineBindPacket::handle);
        registrar.playToClient(DiscordChatLinePacket.TYPE, DiscordChatLinePacket.STREAM_CODEC, DiscordChatLinePacket::handle);
        registrar.playToClient(DiscordReactionsPacket.TYPE, DiscordReactionsPacket.STREAM_CODEC, DiscordReactionsPacket::handle);

        // Network-access consent (community shared books): client → server login sync of the player's
        // Discord Presence "use the internet?" consent, so the server can gate book uploads.
        registrar.playToServer(NetworkConsentSyncPacket.TYPE, NetworkConsentSyncPacket.STREAM_CODEC, NetworkConsentSyncPacket::handle);
        // The Riding Trader: the player's own unproven-account secret, fetched by their client (market/MarketKeys).
        registrar.playToServer(MarketKeyPacket.TYPE, MarketKeyPacket.STREAM_CODEC, MarketKeyPacket::handle);
        registrar.playToServer(ContentModeSyncPacket.TYPE, ContentModeSyncPacket.STREAM_CODEC, ContentModeSyncPacket::handle);
        registrar.playToServer(TributeWebhookSyncPacket.TYPE, TributeWebhookSyncPacket.STREAM_CODEC, TributeWebhookSyncPacket::handle);

        // Political Filter (community content): client → server login sync (+ on change) of the
        // player's preference, so per-player book selection can withhold politically-tagged content.
        registrar.playToServer(PoliticalFilterSyncPacket.TYPE, PoliticalFilterSyncPacket.STREAM_CODEC, PoliticalFilterSyncPacket::handle);
        // Reading languages for community books + the language picked when signing one
        // (ReadingLanguagesMirror; consumed by NarrativeBookEvents and the sign-book mixin).
        registrar.playToServer(ReadingLanguagesSyncPacket.TYPE, ReadingLanguagesSyncPacket.STREAM_CODEC, ReadingLanguagesSyncPacket::handle);
        registrar.playToServer(BookLanguagePacket.TYPE, BookLanguagePacket.STREAM_CODEC, BookLanguagePacket::handle);
        registrar.playToServer(BookAuthorChatSyncPacket.TYPE, BookAuthorChatSyncPacket.STREAM_CODEC, BookAuthorChatSyncPacket::handle);
        // Whether the player's own pets are safe from them (PetProtectionMirror; OwnPetProtectionEvents).
        registrar.playToServer(PetProtectionSyncPacket.TYPE, PetProtectionSyncPacket.STREAM_CODEC, PetProtectionSyncPacket::handle);
        // Whether low train blocks may drop the player into a crawl (TrainCrawlMirror; SubLevelPoseFit).
        registrar.playBidirectional(PerkViewPacket.TYPE, PerkViewPacket.STREAM_CODEC, PerkViewPacket::handle);
        registrar.playToServer(TrainCrawlSyncPacket.TYPE, TrainCrawlSyncPacket.STREAM_CODEC, TrainCrawlSyncPacket::handle);
        // The client's crawl entry under a low train block turned on or off (TrainCrawlEntryClient).
        registrar.playToServer(TrainCrawlEntryPacket.TYPE, TrainCrawlEntryPacket.STREAM_CODEC, TrainCrawlEntryPacket::handle);

        // Community shared-book read history: client → server login sync (+ per-read top-ups) of the
        // player's GLOBAL client-side read set, the fallback source for the loot selector's unread-first
        // when the relay can't personalise the pool. NOT consent-gated — carries only public pool ids.
        registrar.playToServer(SharedBookReadSyncPacket.TYPE, SharedBookReadSyncPacket.STREAM_CODEC, SharedBookReadSyncPacket::handle);
        // Book replies: Reply button → Book and Quill handed over → editor opens; mail held state.
        registrar.playToServer(BookReplyStartPacket.TYPE, BookReplyStartPacket.STREAM_CODEC, BookReplyStartPacket::handle);
        registrar.playToClient(OpenReplyEditorPacket.TYPE, OpenReplyEditorPacket.STREAM_CODEC, OpenReplyEditorPacket::handle);
        registrar.playToServer(MailHeldSyncPacket.TYPE, MailHeldSyncPacket.STREAM_CODEC, MailHeldSyncPacket::handle);
        registrar.playToClient(MailHeldNotifyPacket.TYPE, MailHeldNotifyPacket.STREAM_CODEC, MailHeldNotifyPacket::handle);

        // World disintegration band: server → joining player with the per-world
        // carriage length + train flag, so the client can fade the sky/fog toward
        // the End look across the band.
        registrar.playToClient(VoidBandSyncPacket.TYPE, VoidBandSyncPacket.STREAM_CODEC, VoidBandSyncPacket::handle);
        registrar.playToClient(ReverseSlideSyncPacket.TYPE, ReverseSlideSyncPacket.STREAM_CODEC, ReverseSlideSyncPacket::handle);

        // Stage Blocks panel: per-stage row icon strips for the Stages panel (S2C, own channel —
        // pushed only when StageBlockIndex.generation() moves), the panel detail sync (S2C), and
        // the panel ops (C2S: open/close/replace/hide-unused).
        registrar.playToClient(StageBlockStripsPacket.TYPE, StageBlockStripsPacket.STREAM_CODEC, StageBlockStripsPacket::handle);
        registrar.playToClient(StageBlocksSyncPacket.TYPE, StageBlocksSyncPacket.STREAM_CODEC, StageBlocksSyncPacket::handle);
        registrar.playToServer(StagePanelEditPacket.TYPE, StagePanelEditPacket.STREAM_CODEC, StagePanelEditPacket::handle);
        registrar.playToClient(StagePaletteSyncPacket.TYPE, StagePaletteSyncPacket.STREAM_CODEC, StagePaletteSyncPacket::handle);
        registrar.playToClient(StageIconPalettePacket.TYPE, StageIconPalettePacket.STREAM_CODEC, StageIconPalettePacket::handle);
        registrar.playToServer(StagePaletteEditPacket.TYPE, StagePaletteEditPacket.STREAM_CODEC, StagePaletteEditPacket::handle);

        // Per-part editor-grid visibility (hidden set) — S2C mirror for the part-list ☑/☐ glyphs.
        registrar.playToClient(PartVisibilityPacket.TYPE, PartVisibilityPacket.STREAM_CODEC, PartVisibilityPacket::handle);

        // Editor middle-click: copy the looked-at cell's variants into the hotbar (C2S).
        registrar.playToServer(BlockVariantCopyPickPacket.TYPE, BlockVariantCopyPickPacket.STREAM_CODEC, BlockVariantCopyPickPacket::handle);

        // Why this run is in Free Play, server → client, pushed whenever the badge goes on or off.
        // Feeds the effect's hover tooltip — see FreePlayCausePacket.
        registrar.playToClient(FreePlayCausePacket.TYPE, FreePlayCausePacket.STREAM_CODEC, FreePlayCausePacket::handle);
        registrar.playToClient(TrainDebugSyncPacket.TYPE, TrainDebugSyncPacket.STREAM_CODEC, TrainDebugSyncPacket::handle);
        registrar.playToClient(TrainDebugCarriagePacket.TYPE, TrainDebugCarriagePacket.STREAM_CODEC, TrainDebugCarriagePacket::handle);
        registrar.playToClient(TrainDebugBandPacket.TYPE, TrainDebugBandPacket.STREAM_CODEC, TrainDebugBandPacket::handle);
        // The band as the debug screen names it, for every player. See event/BandDimensionEvents.
        registrar.playToClient(BandDimensionPacket.TYPE, BandDimensionPacket.STREAM_CODEC, BandDimensionPacket::handle);
        // How far the train's plot sat from its real X/Z at spawn, for targeted-block readouts. See event/PlotReadoutOffsetEvents.
        registrar.playToClient(PlotReadoutOffsetPacket.TYPE, PlotReadoutOffsetPacket.STREAM_CODEC, PlotReadoutOffsetPacket::handle);
        // Where a save's relay upload has got to — drives the editor screen's "Uploading…" note and
        // its refresh once the build lands. See BuilderUploadStatusPacket.
        registrar.playToClient(BuilderUploadStatusPacket.TYPE, BuilderUploadStatusPacket.STREAM_CODEC, BuilderUploadStatusPacket::handle);
        registrar.playToClient(EditorSaveAsPromptPacket.TYPE, EditorSaveAsPromptPacket.STREAM_CODEC, EditorSaveAsPromptPacket::handle);
        registrar.playToServer(EditorSaveAsPacket.TYPE, EditorSaveAsPacket.STREAM_CODEC, EditorSaveAsPacket::handle);
        // Hand-held Vista TV: right-click switches the set on or off (compat/vista/TvItems).
        registrar.playToServer(TvHeldTogglePacket.TYPE, TvHeldTogglePacket.STREAM_CODEC, TvHeldTogglePacket::handle);
        registrar.playToServer(TvStreamChoicePacket.TYPE, TvStreamChoicePacket.STREAM_CODEC, TvStreamChoicePacket::handle);
        // Perk packets: registered by Dungeon Perks under its own registrar (dungeonperks).
        // /dt flyspeed: the local player's creative sprint-fly multiplier. See player/SprintFlyBoost.
        registrar.playToClient(SprintFlyBoostPacket.TYPE, SprintFlyBoostPacket.STREAM_CODEC, SprintFlyBoostPacket::handle);
        // How many hidden advancements sit between two linked ones, for the "…" on the advancements
        // screen. Sent just before the vanilla advancements packet it describes. See advancement/HiddenGap.
        registrar.playToClient(AdvancementGapsPacket.TYPE, AdvancementGapsPacket.STREAM_CODEC, AdvancementGapsPacket::handle);
        // Train wind: profile + seed + start X, so the client computes the wind itself. See wind/WindServer.
        registrar.playToClient(WindProfilePacket.TYPE, WindProfilePacket.STREAM_CODEC, WindProfilePacket::handle);
        // Spheres-band comets: launch + end only, the client flies and draws them. See event/SpheresComet.
        registrar.playToClient(CometPacket.TYPE, CometPacket.STREAM_CODEC, CometPacket::handle);
        // A shower of far-off comets around one about to strike the train (lap 0). See client/DistantComets.
        registrar.playToClient(CometShowerPacket.TYPE, CometShowerPacket.STREAM_CODEC, CometShowerPacket::handle);
        // Login: which mobs the client holds photos of, for the shared mob collections. See compat/photo/SharedPhotoCriteria.
        registrar.playToServer(PhotoAlbumReportPacket.TYPE, PhotoAlbumReportPacket.STREAM_CODEC, PhotoAlbumReportPacket::handle);
        registrar.playToServer(EarlierPhotosPacket.TYPE, EarlierPhotosPacket.STREAM_CODEC, EarlierPhotosPacket::handle);
        // Effects stuck at 00:00 on the client: the server re-sends or removes each. See client/StuckEffectWatcher.
        registrar.playToServer(EffectStatusQueryPacket.TYPE, EffectStatusQueryPacket.STREAM_CODEC, EffectStatusQueryPacket::handle);
        registrar.playToClient(HackPromptPacket.TYPE, HackPromptPacket.STREAM_CODEC, HackPromptPacket::handle);
        registrar.playToClient(HackReportOpenPacket.TYPE, HackReportOpenPacket.STREAM_CODEC, HackReportOpenPacket::handle);
        registrar.playToServer(HackReportPacket.TYPE, HackReportPacket.STREAM_CODEC, HackReportPacket::handle);
        // The items picked for a /bug report, sent just ahead of its answer. See discord/BugReportItems.
        registrar.playToServer(BugReportItemsPacket.TYPE, BugReportItemsPacket.STREAM_CODEC, BugReportItemsPacket::handle);
        // Performance advice shown, what the player changed after it, and how the game runs since. See discord/PerformanceHelpReport.
        registrar.playToServer(PerformanceHelpPacket.TYPE, PerformanceHelpPacket.STREAM_CODEC, PerformanceHelpPacket::handle);
    }

    /** Convenience: send a payload to the server (client → server). */
    public static void sendToServer(CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    /** Convenience: send a payload to a single player. */
    public static void sendTo(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }
}
