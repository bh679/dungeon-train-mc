package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.client.perks.host.PerksClientHost;
import games.brennan.dungeontrain.client.perks.host.SkyHost;
import games.brennan.dungeontrain.perks.host.CarriageHost;
import games.brennan.dungeontrain.perks.host.PerksHost;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Perk code must not import Dungeon Train's own code: it is on its way to its own mod, and asks the
 * train everything through {@code perks/host} and {@code client/perks/host}. The train may use perk
 * code freely. Perks that only make sense on the train live in {@code trainperks}.
 */
class PerksBoundaryTest {

    private static final Path ROOT = RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain");

    private static final List<String> PERK_PACKAGES =
        List.of("perks", "client.perks", "client.enginestar", "client.constellation");

    /**
     * Perk listeners still in the client packages. NeoForge runs same-priority listeners in class path order, so
     * moving one changes what it runs before and after; they stay put until that order is set explicitly.
     */
    private static final Set<String> PERK_LISTENERS = Set.of(
        "client.TradeValueTooltip", "client.ReenchantTooltip", "client.EnchantDamageTooltip",
        "client.CraftLevelStatsTooltip", "client.ChestSenseRenderer", "client.RestockVillagerButton",
        "client.AdvancementPerksButton", "client.ChestSenseGlow", "client.PerkClientEvents",
        "client.CraftLevelTierClient", "client.warlock.SummonLightningInput", "client.warlock.SacrificialBoltClient");

    /** Mixins that belong to perks; they stay in the mixin packages because one config lists them all. */
    private static final Set<String> PERK_MIXINS = Set.of(
        "mixin.AbstractFurnaceCookingTimeMixin", "mixin.AbstractHorsePerkTameMixin", "mixin.AnvilMenuCrafterMixin",
        "mixin.BaseContainerBlockEntityCookingOwnerMixin", "mixin.BlockDropsEnchantOwnerMixin",
        "mixin.BrewingStandBrewmasterMixin", "mixin.CampfireCookingTimeMixin", "mixin.CatTameRollMixin",
        "mixin.CraftingResultQuickMoveMixin", "mixin.EnchantmentHelperCrafterMixin", "mixin.EnchantmentMenuCrafterMixin",
        "mixin.EnderChestSlotCosmicAppleMixin", "mixin.ItemStackEnchantOwnerMixin", "mixin.ItemStackPotionStackingMixin",
        "mixin.LivingEntityEnchantOwnerMixin", "mixin.LivingEntityLootingPerkMixin", "mixin.MinionRestMixin",
        "mixin.MinionSunlightMixin", "mixin.OcelotTameRollMixin", "mixin.ParrotTameRollMixin",
        "mixin.PlayerMobFeelingMixin", "mixin.PlayerMobFeelingsAccessor", "mixin.PotionContentsMergeMixin",
        "mixin.ProjectileThrowRangeMixin", "mixin.VaultServerDataInvoker", "mixin.VillagerVillageHeroMixin",
        "mixin.WolfTameRollMixin", "mixin.client.AbstractContainerScreenThrowableOutlineMixin",
        "mixin.client.AnvilScreenCrafterCapMixin", "mixin.client.EffectCardOrderMixin",
        "mixin.client.EnchantmentScreenCrafterCostMixin", "mixin.client.GuiThrowableOutlineMixin",
        "mixin.client.LevelRendererConstellationCloudMixin", "mixin.client.LevelRendererEntityTargetAccessor",
        "mixin.client.MerchantScreenSelectionAccessor", "mixin.client.MerchantScreenTradesTitleMixin",
        "mixin.client.nemo.NemoButtonsClearBrewMixin");

    private static final Pattern REFERENCE = Pattern.compile("games\\.brennan\\.dungeontrain\\.([A-Za-z_][\\w.]*)");

    @Test
    void perkCodeNeverNamesTrainCode() throws IOException {
        Set<String> crossings = new TreeSet<>();
        for (Path file : perkFiles()) {
            for (String line : Files.readAllLines(file)) {
                Matcher m = REFERENCE.matcher(line);
                while (m.find()) if (!isPerks(m.group(1))) crossings.add(ROOT.relativize(file) + " -> " + m.group(1));
            }
        }
        assertEquals(Set.of(), crossings, "ask the train through perks/host instead");
    }

    @Test
    void everyPerkPackageAndMixinIsThere() throws IOException {
        List<Path> files = perkFiles();
        assertTrue(files.size() > 300, "found only " + files.size() + " perk files");
    }

    @Test
    void theTrainAnswersForEveryHost() {
        assertNotNull(PerksHost.get());
        assertNotNull(CarriageHost.get());
        assertNotNull(PerksClientHost.get());
        assertNotNull(SkyHost.get());
    }

    private static boolean isPerks(String name) {
        if (PERK_PACKAGES.stream().anyMatch(p -> name.equals(p) || name.startsWith(p + "."))) return true;
        if (PERK_LISTENERS.stream().anyMatch(c -> name.equals(c) || name.startsWith(c + "."))) return true;
        return PERK_MIXINS.stream().anyMatch(m -> name.equals(m) || name.startsWith(m + "."))
            || name.equals("client") || name.equals("client.warlock") || name.equals("mixin") || name.equals("mixin.client") || name.equals("mixin.client.nemo");
    }

    private static List<Path> perkFiles() throws IOException {
        List<Path> out = new ArrayList<>();
        for (String p : PERK_PACKAGES) {
            try (Stream<Path> walk = Files.walk(ROOT.resolve(p.replace('.', '/')))) {
                out.addAll(walk.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList()));
            }
        }
        for (String m : Stream.concat(PERK_MIXINS.stream(), PERK_LISTENERS.stream()).toList()) {
            Path file = ROOT.resolve(m.replace('.', '/') + ".java");
            assertTrue(Files.exists(file), file + " is gone: update the list it is on");
            out.add(file);
        }
        return out;
    }
}
