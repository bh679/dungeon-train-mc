package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.EditorPrefsAckPacket;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server side of the editor Settings that follow a player ({@link EditorPrefs}): applies the choices
 * their client sent at login, through the same setters the Settings rows use, then answers so the
 * client knows the values it now mirrors are the settled ones.
 *
 * <p>Editor Menus and the Welcome Panel are per player and apply anywhere. The shared rows are the
 * world's, so only its host (singleplayer or LAN owner) brings theirs; on anyone else's server the
 * world keeps what it has.</p>
 */
public final class EditorPrefsService {

    private EditorPrefsService() {}

    public static void apply(ServerPlayer player, EditorPrefs sent) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        boolean host = server.isSingleplayerOwner(player.getGameProfile());
        EditorPrefs prefs = host ? sent : sent.personalOnly();

        prefs.menus().ifPresent(mode -> {
            if (PartPositionMenuController.mode(player) != mode) PartPositionMenuController.setMode(player, mode);
        });
        DungeonTrainWorldData data = DungeonTrainWorldData.get(server.overworld());
        prefs.flag(EditorPrefs.WELCOME).ifPresent(shown ->
            data.setHelpPanelDismissed(player.getUUID(), !shown));

        if (host) applyShared(server, data, prefs);
        DungeonTrainNet.sendTo(player, new EditorPrefsAckPacket());
    }

    private static void applyShared(MinecraftServer server, DungeonTrainWorldData data, EditorPrefs prefs) {
        prefs.flag(EditorPrefs.MIRROR).ifPresent(on -> {
            if (data.isEditorMirrorOn() != on) EditorQuickToggles.setMirror(server, on);
        });
        prefs.flag(EditorPrefs.FRAME).ifPresent(on -> {
            if (data.isEditorFrameOn() != on) EditorQuickToggles.setFrame(server, on);
        });
        prefs.flag(EditorPrefs.WEIGHTED_PLACE).ifPresent(on -> {
            if (data.isEditorWeightedPlace() != on) EditorQuickToggles.setWeightedPlace(server, on);
        });
        EditorModeSettings current = data.editorModeSettings();
        EditorModeSettings wanted = prefs.applyTo(current);
        for (EditorModeSetting s : EditorModeSetting.values()) {
            for (EditorSettingMode mode : EditorSettingMode.values()) {
                boolean value = wanted.get(mode, s);
                if (current.get(mode, s) != value) EditorModeSettingsService.set(server, mode, s, value);
            }
        }
    }
}
