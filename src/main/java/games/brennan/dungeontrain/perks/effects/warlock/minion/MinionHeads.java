package games.brennan.dungeontrain.perks.effects.warlock.minion;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.perks.util.HeadProfiles;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;

/** Which head summons what, and whose face a player head wears. */
final class MinionHeads {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SLIM_MODEL = "slim";

    /** Mob heads and their mobs. The dragon head is left out on purpose: it stays a block. */
    private static final Map<Item, EntityType<? extends Mob>> MOBS = Map.of(
        Items.ZOMBIE_HEAD, EntityType.ZOMBIE,
        Items.SKELETON_SKULL, EntityType.SKELETON,
        Items.WITHER_SKELETON_SKULL, EntityType.WITHER_SKELETON,
        Items.CREEPER_HEAD, EntityType.CREEPER,
        Items.PIGLIN_HEAD, EntityType.PIGLIN);

    private MinionHeads() {}

    static boolean summons(Item head) {
        return head == Items.PLAYER_HEAD || MOBS.containsKey(head);
    }

    /** The mob a mob head summons; empty for a player head and anything else. */
    static Optional<EntityType<? extends Mob>> mobOf(Item head) {
        return Optional.ofNullable(MOBS.get(head));
    }

    /** A wither skull going onto soul sand or soil is the start of a Wither, so it is placed as a block. */
    static boolean buildsWither(Item head, boolean ontoWitherBase) {
        return head == Items.WITHER_SKELETON_SKULL && ontoWitherBase;
    }

    /** The player name on a head, when it has a usable one. */
    static Optional<String> nameOf(ResolvableProfile profile) {
        return profile == null ? Optional.empty() : profile.name().filter(HeadProfiles::isPlayerName);
    }

    /** A skin: its Mojang texture address and arm model. */
    record Skin(String url, boolean slim) {}

    /** The skin a head's profile carries; empty when it has none or it isn't Mojang's. */
    static Optional<Skin> skinOf(MinecraftServer server, ResolvableProfile profile) {
        if (profile == null) return Optional.empty();
        try {
            GameProfile game = profile.gameProfile();
            MinecraftProfileTexture skin = server.getSessionService().getTextures(game).skin();
            if (skin == null || !HeadProfiles.isTextureUrl(skin.getUrl())) return Optional.empty();
            return Optional.of(new Skin(skin.getUrl(), SLIM_MODEL.equals(skin.getMetadata("model"))));
        } catch (RuntimeException e) {
            LOGGER.debug("[DT-Perks] summon-mob: could not read a head's skin: {}", e.toString());
            return Optional.empty();
        }
    }
}
