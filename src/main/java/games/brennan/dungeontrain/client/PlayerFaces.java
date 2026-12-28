package games.brennan.dungeontrain.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skin faces for the player names screens show (the market's sellers and buyers, the Logbook's visitors). A player on this server uses
 * their skin from the tab list straight away; anyone else is looked up by name the way vanilla resolves
 * a player head ({@link SkullBlockEntity#fetchGameProfile(String)}), showing the default skin for that
 * name until the real one arrives. Each name is looked up once per game session.
 */
public final class PlayerFaces {

    private static final Map<String, PlayerSkin> RESOLVED = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();

    private PlayerFaces() {}

    public static PlayerSkin skin(String name) {
        if (name == null || name.isBlank()) return DefaultPlayerSkin.get(UUIDUtil.createOfflinePlayerUUID("Steve"));
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            PlayerInfo online = mc.getConnection().getPlayerInfo(name);
            if (online != null) return online.getSkin();
        }
        PlayerSkin known = RESOLVED.get(name);
        if (known != null) return known;
        if (ASKED.putIfAbsent(name, Boolean.TRUE) == null && isValidName(name)) {
            SkullBlockEntity.fetchGameProfile(name).thenAccept(profile -> profile.ifPresent(p ->
                mc.getSkinManager().getOrLoad(p).thenAccept(skin -> RESOLVED.put(name, skin))));
        }
        return DefaultPlayerSkin.get(UUIDUtil.createOfflinePlayerUUID(name));
    }

    /** Only real Minecraft names are looked up (3 to 16 of letters, digits and underscores). */
    static boolean isValidName(String name) {
        if (name.length() < 3 || name.length() > 16) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) return false;
        }
        return true;
    }
}
