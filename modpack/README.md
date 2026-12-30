# Dungeon Train — modpacks (CurseForge + Modrinth)

This directory is the source for the **Dungeon Train** _modpack_, published to two platforms
from one config:

- **CurseForge** ([project 1556213](https://www.curseforge.com/minecraft/modpacks/dungeon-train))
- **Modrinth** ([project `bEFyz3ji`](https://modrinth.com/modpack/dungeon-train-pack-a-lore-rich-roguelite-adventure))

Both are distinct from the **mod** ([CurseForge 1527512](https://www.curseforge.com/minecraft/mc-mods/dungeon-train) /
[Modrinth `dungeon-train`](https://modrinth.com/mod/dungeon-train)).

The modpacks are published automatically — you don't run anything by hand. `modpack.config.json`
is the single source of truth for both; the only platform-specific part is how each pins a mod
file (CurseForge by `project_id` + `file_id`; Modrinth by `modrinth_project` + `modrinth_version`).

## What's in the pack

A CurseForge modpack is a `.zip` of a `manifest.json` (Minecraft version + modloader +
an explicit list of CurseForge mod files) plus an `overrides/` folder. Dungeon Train
bundles only **Discord Presence and joml-primitives inside its own jar** via NeoForge jarJar,
so those never appear as pack entries. The sibling mods **AIN, AIS, PlayerMob, Dungeon Perks and
EnderChestPersistence are un-bundled required downloads** — DT declares them as hard
dependencies so each mod's own project page gets credited for the install — which means the
pack must list them explicitly. Everything else is a manifest file with a `required` flag
(see "Enabled vs disabled by default" below):

| Mod | CF project | In pack | Notes |
|---|---|---|---|
| Dungeon Train | `1527512` | **required** | The file ID changes every release — injected at build time. |
| Sable | `1312371` | **required** | Un-bundled runtime dep (PolyForm Shield forbids redistribution). **Pinned** — see below. |
| Adventure Item Names | `1546573` | **enabled** | Sibling mod, un-bundled hard dep. **Pinned**; floor `adventureitemnames_min_version`. |
| Adventure Item Stats | `1554362` | **enabled** | Sibling mod, un-bundled hard dep. **Pinned**; floor `adventureitemstats_min_version`. |
| Interactive Player Mobs | `1559379` | **enabled** | Sibling mod, un-bundled hard dep. **Pinned**; floor `playermob_min_version`. |
| Ender Chest Persistence | `1579341` | **enabled** | Sibling mod, un-bundled hard dep. **Pinned**; floor `enderchestpersistence_min_version`. |
| Dungeon Perks | `1883911` | **enabled** | The perk system. Sibling mod, un-bundled hard dep. **Pinned**; floor `dungeonperks_min_version`. |
| Fast Paintings | `883287` | **enabled** | Third-party **hard dep** (MehVahdJukaar): turns paintings into blocks so they ride the train and stamp from templates. **Pinned**; floor `fastpaintings_min_version`. Requires **Moonlight**. |
| Moonlight Lib | `499980` (slug `selene`) | **enabled** (library) | Fast Paintings' required library. Inert on its own. **Pinned**; floor `moonlight_min_version`. |
| BetterNether: New Dawn | `1422293` (slug `betternether-neoforge`) | **enabled** | Third-party **hard dep** (Reijin2312, MIT — unofficial NeoForge continuation of BetterNether): its biomes fill every second Nether band's core. **Pinned**; floor `betternether_min_version`. Requires **BCLib**, **WorldWeaver**, **WunderLib**. |
| BetterEnd: New Dawn | `1422294` (slug `betterend-neoforge`) | **enabled** | Third-party **hard dep** (Reijin2312, MIT — unofficial NeoForge continuation of BetterEnd): every second End-islands band copies its End. **Pinned**; floor `betterend_min_version`. Shares BetterNether's three libraries. |
| BCLib: New Dawn | `1422283` (slug `bclib-neoforge`) | **enabled** (library) | BetterNether's + BetterEnd's required library. **Pinned**. |
| WorldWeaver: New Dawn | `1422284` (slug `worldweaver-neoforge`) | **enabled** (library) | BetterNether's + BetterEnd's required worldgen library. **Pinned**. |
| WunderLib: New Dawn | `1422273` (slug `wunderlib-neoforge`) | **enabled** (library) | BetterNether's + BetterEnd's required library. **Pinned**. |
| William Wythers' Overhauled Overworld | `921022` (slug `william-wythers-overhauled-overworld`) | **enabled** | Third-party **hard dep**: on odd laps the overworld gap before the Nether band uses WWOO's features (confined by `worldgen/WwooDecorationPass`; vanilla elsewhere). **Pinned**; floor `wwoo_min_version`. Requires **Cristel Lib**. |
| Cristel Lib | `856996` (slug `cristel-lib`) | **enabled** (library) | WWOO's required library. **Pinned**. |
| Biomes O' Plenty | `220318` (slug `biomes-o-plenty`) | **enabled** | Third-party **hard dep**: on odd laps the overworld gap after the Nether band uses BoP biomes (`worldgen/density/OverworldStretchBiomes`; vanilla elsewhere, and kept out of the Nether/End bands). **Pinned**; floor `biomesoplenty_min_version` (not strict semver, so `check-pins.py` skips it). Requires **TerraBlender** + **GlitchCore**. |
| TerraBlender (NeoForge) | `940057` (slug `terrablender-neoforge`) | **enabled** (library) | BoP's required library; DT also compiles against its Regions API. **Pinned**. |
| GlitchCore | `955399` (slug `glitchcore`) | **enabled** (library) | BoP's required library. **Pinned**. |
| Luminous Monsters | `1066090` (slug `luminous-monsters`) | **enabled** | Third-party **hard dep** (RipleysMods; All Rights Reserved in the jar, author permits modpack use): 16 zombie and skeleton variants that spawn naturally by biome. Needed on client AND server. DT overrides 10 of its biome modifiers (`data/luminous_monsters/neoforge/biome_modifier/`) because they list every biome, and hides its spawn eggs under the two creative settings. Audit: [`audits/luminous-monsters.md`](audits/luminous-monsters.md). **Pinned** (1.3.1); floor `luminous_monsters_min_version`. |
| Async Locator Refined | `1331921` (slug `async-locator-refined`) | **enabled** | Third-party **hard dep** (alvaro842, after bright_spark; MIT): runs the structure searches behind explorer-map trades, explorer-map loot, dolphin treasure, Eyes of Ender and `/locate` on a background thread. In DT's world one search can take 1-2 minutes, which froze the server on the server thread. Server logic, needed in singleplayer too. DT passes map offers through unchanged so the mod can fill them in place, and drops map trades if the mod is missing (`StructureMapListings`). Audit: [`audits/async-locator-refined.md`](audits/async-locator-refined.md). **Pinned** (1.6.0, file 1.21.1-1.6.0); floor `asynclocator_min_version`. |
| Creeper Overhaul | `561625` (slug `creeper-overhaul`) | **enabled** | Third-party **hard dep** (Joosh + ThatGravyBoat; All Rights Reserved): 16 biome creepers placed in carriage rooms. Needed on client AND server. Its natural spawns wait for the train's Diff-Level, and a biome keeps the vanilla creeper until one of its own creepers unlocks (`event/NaturalSpawnLevelGate`; DT empties its `remove_vanilla.json`). Spawn eggs hidden under the two creative settings. Audit: [`audits/creeper-overhaul.md`](audits/creeper-overhaul.md). **Pinned** (4.0.6); floor `creeperoverhaul_min_version`. |
| VanillaBackport | `417430` (slug `vanillabackport`) | **enabled** | Third-party **hard dep** (BlackGear, MIT): sulfur caves on the way out of every Nether pass, the backport biomes in the vanilla overworld stretches, creaking hearts on the train, and spears in loot and mob gear. Needed on client AND server. Audit: [`audits/vanillabackport.md`](audits/vanillabackport.md). **Pinned** (1.2.2); floor `vanillabackport_min_version`. |
| Platform | `997634` (slug `platform`) | **enabled** (library) | VanillaBackport's required library (BlackGear, LGPL-3.0). Client AND server. **Pinned** (1.4.2); floor `platform_min_version`. |
| GeckoLib | `388172` (slug `geckolib`) | **enabled** | Library (MIT) required by Creeper Overhaul's animated models. Client AND server. **Pinned** (4.9.3); floor `geckolib_min_version`. |
| Resourceful Lib | `570073` (slug `resourceful-lib`) | **enabled** | Library (MIT) required by Creeper Overhaul (networking). Client AND server. **Pinned** (3.0.12); floor `resourcefullib_min_version`. |
| Resourceful Config | `714059` (slug `resourceful-config`) | **enabled** | Library (MIT) required by Creeper Overhaul (its config). Client AND server. **Pinned** (3.0.11); floor `resourcefulconfig_min_version`. |
| AppleSkin | `248787` | **enabled** | Food saturation / hunger overlay. **Pinned** file ID. |
| FerriteCore | `429235` | **enabled** | Memory-usage reducer (data-structure dedup) — no render/physics/chunk hooks, safe with Sable. **Pinned**. |
| ModernFix | `790626` | **enabled** | Launch-time / world-load / memory optimiser. **Pinned**. |
| Sodium | `394468` | **enabled** | Rendering optimiser (FPS). Must be the modern **0.8.x** line — Sable's `neoforge.mods.toml` declares Sodium **incompatible below `0.8.12-alpha.2+mc1.21.1`**; it renders sub-levels through Sodium's modern pipeline. **Pinned** (`0.8.12` stable). |
| Iris Shaders | `455508` | **enabled** | Shader loader, shipped **on with NO shaderpack** — perf-neutral until a player drops a pack into `shaderpacks/`. **Beta build** (`1.8.14-beta.1`) — the only Iris compatible with Sodium 0.8.x on 1.21.1. Requires **Sodium** (shipped enabled, above). Shaders-on-train ride on Sable's `compatibility.iris.*` mixins. DT-the-mod never bundles/requires Iris — modpack-only, listed as a compatible dependency. **Pinned**; Iris↔Sodium version-locked. |
| AmbientSounds | `254284` | **enabled** | Immersive ambient / environmental sound engine. Client-side audio only — no render/physics/chunk hooks, safe with Sable. Requires **CreativeCore**. **Pinned**. |
| CreativeCore | `257814` | **enabled** (library) | AmbientSounds' required dependency. Inert library — enabled so AmbientSounds loads on a default install. **Pinned**. |
| Advancement Plaques | `499826` | **enabled** | Replaces vanilla advancement toasts with fancy plaques. Client-side toast render only — safe with Sable. Requires **Iceberg**. **Pinned**. |
| YDM's Weapon Master | `608235` | **enabled** | Shows the player's hotbar weapons, tools, shield and banner on their body. Cosmetic; approved for fair play. Its settings key (V) is held back in Creative, where V is the editor's block menu (`client/WeaponMasterCreativeKeyGate`). **Pinned**. |
| Iceberg | `520110` | **enabled** (library) | Advancement Plaques' required dependency (`[1.2.2,)`). Inert UI library — enabled so AP loads on a default install. **Pinned**. |
| Jade | `324717` | **enabled** | Block/item tooltip HUD. Formerly opt-in because tooltips didn't render for blocks **on the moving train** (Sable sub-level) — that limitation is now **resolved** by the bundled **Jade Sable Compat** (below), so Jade ships on by default. **Pinned** (15.10.5 — the build Sable's bundled Jade compat is verified against). |
| Jade Sable Compat | `1530988` | **enabled** | Client-only compat mod (`sablejade`, MIT). Gives Jade a Sable-aware retrace path so tooltips resolve the **correct** block on Sable sub-levels / moving trains. Requires **Jade** (shipped enabled, above). `server_side=unsupported` — auto-skipped on dedicated servers. **Pinned** (1.2.1). |
| Mouse Tweaks | `60089` | off (opt-in) | Inventory QoL (shift-drag / scroll-to-move). **Pinned**. |
| Nemo's Inventory Sorting | `1148320` | off (opt-in) | Client-side inventory sorting buttons (`server_side=unsupported`). No dependencies. **Pinned** (1.8.2.1). |
| Distant Horizons | `508933` | off (opt-in) | LOD render distance. **Use 2.x** — 3.0.x crashes the JVM on DT world entry. **Pinned** to a 2.x file. |
| Effortless Building | `302113` | off (opt-in) | Client-side building QoL (multi-block placement modes, mirror / array / radial). No dependencies. **Pinned** (4.2 — one multi-loader jar covers Fabric + NeoForge). |
| Punchy! | `1374153` | off (opt-in) | First-person animation overhaul (swing/movement animations, visible hands with held items). Client-only render (`server_side=unsupported`, auto-skipped on dedicated servers), no dependencies. ARR licence, but the author explicitly permits modpack inclusion. **Pinned** (2.7d). |
| WorldEdit | `225608` | off (opt-in) | In-game map editor (`//set`, `//copy`, brushes, schematics). Powerful and destructive, so opt-in — and its block writes know nothing about Sable sub-levels, so editing a **moving carriage** is unverified; use it on the static world. No dependencies (one multi-loader NeoForge/Fabric jar). **Pinned** (7.3.8 — the newest 1.21.1 build; 7.4.x is MC 26.x only). |
| Just Enough Items (JEI) | `238222` | off (opt-in) | Recipe / item lookup overlay. Opt-in because it restyles every inventory screen — a change players should choose. No dependencies. 1.21.1 builds are published on the **beta** channel only (JEI ships no release-channel build for this MC line), same as Iris here. **Pinned** (19.39.0.372) — ⚠️ NOT the newest: JEI raised its NeoForge floor to `[21.1.238,)` in 19.42.0.379 (2026-07-27) and the packs shipped NeoForge 21.1.230 then, so anything newer hard-failed at load with "Mod jei requires neoforge 21.1.238 or above". 19.39.0.372 is the last build declaring `[21.0.118-beta,)`. Re-check this pin whenever `modpack_neo_version` moves (it is 21.1.268 now, so newer builds are possible after an audit). |
| TrashSlot | `235577` | **enabled** | Inventory QoL — a draggable trash slot for binning unwanted items. Client + server. Shipped **on**, but with the slot itself **hidden and all of its keys unbound** — see "TrashSlot ships silent" below. Requires **Balm**. **Pinned** (21.1.11). |
| Balm | `531761` | **enabled** (library) | TrashSlot's required dependency — BlayTheNinth's multi-loader abstraction layer. Inert library with no gameplay of its own; also jarJars the **Kuma** keybind library TrashSlot binds through. **Pinned** (21.0.65). |
| Enchantment Descriptions | `250419` | **enabled** | Adds a plain-English description of what each enchantment does to item tooltips — DT hands out a lot of randomly-enchanted loot. Client-side tooltip text only, no render/physics/chunk hooks, safe with Sable. Requires **Bookshelf** and **Prickle** (both shipped enabled, below). **Pinned** (21.1.9) — ⚠️ NOT the newest: ED raised its NeoForge floor to `[21.1.233,)` in 21.1.11 (file 8693034) and the packs shipped an older NeoForge then, so that build hard-failed at load with "Mod enchdesc requires neoforge 21.1.233 or above" — same failure mode as the JEI floor above. 21.1.9 (file 7039849) is the newest 1.21.1 build still declaring `[21.1.61,)`. Re-check this pin whenever `modpack_neo_version` moves (it is 21.1.268 now, so newer builds are possible after an audit). |
| Bookshelf | `228525` | **enabled** (library) | Enchantment Descriptions' required dependency — Darkhax's shared utility library. Inert, no gameplay of its own; enabled so ED loads on a default install. **Pinned** (21.1.81) — satisfies ED 21.1.9's `bookshelf [21.1, 21.2)`. |
| Prickle | `1023259` | **enabled** (library) | Enchantment Descriptions' other required dependency — Darkhax's config library. Inert; enabled so ED loads on a default install. **Pinned** (21.1.11) — satisfies ED 21.1.9's `prickle [21.1, 21.2)`. |
| Durability Tooltip | `511040` | **enabled** | Client-side QoL — draws the remaining durability on an item's tooltip instead of making players read the damage bar. No render/physics/chunk hooks, safe with Sable. Requires **SuperMartijn642's Config Lib**. **Pinned** (1.1.6). |
| SuperMartijn642's Config Lib | `438332` | **enabled** (library) | Durability Tooltip's required dependency — not jarJar'd. Inert config library with no gameplay of its own; enabled so Durability Tooltip loads on a default install. **Pinned** (1.1.8). |
| PotionLevelFix | `1070801` | **enabled** | Shows potion effect levels above X as real numbers in tooltips, the effect list and Jade, and stops amplifiers above 127 wrapping on the way to the client. Must match on both sides (it patches the effect packet). No render/physics/chunk hooks, safe with Sable. **Pinned** (1.6). |
| Crash Assistant | `1154099` | **enabled** | Post-crash GUI: analyses the crash report / logs / `hs_err` against ~40 known causes and offers a one-click upload of all of them to mclo.gs plus a ready-to-paste report message. Client-only (`server_side=unsupported` — auto-skipped on dedicated servers), no dependencies. Shipped **on**: a crash reporter is useless unless it is already installed when the crash happens. Configured via `overrides/config/crash_assistant/config.toml` to point players at **#bugs-feedback** on the Dungeon Train Discord — left at its default the help button would send them to the *NeoForge* Discord. **Pinned** (1.11.12). |
| Cubes Without Borders | `975120` (slug `cubes-without-borders`) | **enabled, Modrinth pack only** | Borderless fullscreen (Kira-NT, MIT; modId `cwb`): swaps the Fullscreen on/off for Off / Exclusive / Borderless / Windowed, on Sodium's video page. Fullscreen stays off by default; turning it on goes borderless instead of exclusive. No gameplay content, no dependencies (its config button needs YACL or Cloth Config, so it shows on Modrinth only). Client-only. ⚠️ **It crashes a dedicated server** (`@Mod` has no `dist`): the Modrinth pack skips it on servers (`server_side=unsupported`), but its CurseForge file is tagged Client **and** Server. A server built from a copied client `mods/` is already broken by Sodium. **So it is `modrinth_only` until upstream fixes it** ([Kira-NT/cubes-without-borders#155](https://github.com/Kira-NT/cubes-without-borders/issues/155)); then drop `modrinth_only` and put `cubes-without-borders(optional)` back in `release.yml`. Audit: [`audits/cubes-without-borders.md`](audits/cubes-without-borders.md). **Pinned** (5.0.0). |
| Particle Effects | `1120746` | **enabled** | Replaces the flat coloured swirl of every vanilla status effect with a unique textured particle per effect (Speed, Poison, Regeneration, …), so a glance tells you what a mob or player is under. Client-only render (`side="CLIENT"`, auto-skipped on dedicated servers), no dependencies on NeoForge (its only optional dep is Fabric API; declares `inventory_particles` <2.0.1 incompatible — not in this pack). Two client mixins on the particle engine — verified on the moving train under Sodium + Iris. CC-BY-ND 4.0 (attribution via the platform listing; bundled by reference, unmodified). **Pinned** (1.5.0). |
| Advanced Shulkerboxes | `253861` | **enabled** | Open a Shulker Box straight from your hand (right-click it in the main hand) instead of placing it first. henkelmax; modId `shulkerbox`; no dependencies beyond NeoForge. Server-side logic (Modrinth lists client as unsupported/optional) with a few item-use mixins. All Rights Reserved — bundled by reference (CurseForge/Modrinth ID), unmodified. **Pinned** (1.21.1-2.0.5, the only NeoForge 1.21.1 build; beta channel). |
| What Are They Up To | `945479` (slug `what-are-they-up-to`) | **enabled** | Shows what other players are doing — typing, in a menu, idle — on their model. Corosus; modId `watut`. ⚠️ **Needed on client AND server**: its two payloads (`watut:nbt_server`, `watut:nbt_client`) are registered non-optional, so a client with it is refused by a server without it and vice versa (tested both ways — see `scripts/deptest/README.md` §"Client-join test"). A dedicated server for pack players must install it too. Only animates real players. Requires **CoroUtil**. All Rights Reserved — bundled by reference (CurseForge/Modrinth ID), unmodified. **Pinned** (1.21.0-1.2.7). |
| CoroUtil | `237749` | **enabled** (library) | What Are They Up To's required library (`[1.21.0-1.3.7,)`). Inert on its own; client + server. All Rights Reserved — bundled by reference. **Pinned** (1.21.0-1.3.8 — the newest build published on **both** platforms; CurseForge also has 1.3.9, Modrinth does not, and the two packs pin the same build). |

…plus NeoForge as the modloader (`neoforge-<modpack_neo_version>`) and the Minecraft version,
both read from `gradle.properties`.

**Two NeoForge versions, on purpose.** `modpack_neo_version` is what the packs install;
`neo_version` is what DT compiles against and the oldest NeoForge it accepts. Move the packs forward
without touching `neo_version`, or everyone who installs the mod by itself has to update NeoForge.
`check-pins.py` fails if the packs fall below the minimum.

Bumped to 21.1.268 in Dec 2026 while chasing a Yes Steve Model (a mod players add themselves) crash
at the loading screen. The bump did not fix it: the player also crashed on 21.1.268, and the game
loaded once `-Xcheck:jni` was removed from their Java arguments. For a silent crash while loading,
check "Minecraft JVM args" in `crash_assistant_app.log` for that option first.

## Enabled vs disabled by default

⚠️ **In the CurseForge app, a manifest file's `required` flag is the ONLY control over
default state, and there is no "optional but enabled-by-default" option:**

| `"required"` | At install | Result |
|---|---|---|
| `true`  | installed & **enabled** | On out of the box. The player can still disable it in the app afterward, but it is **not** shown as an opt-out checkbox at install. |
| `false` | listed **unchecked** in the optional-mods picker | **Ships OFF.** The player opts in. (CurseForge calls this an "Include".) |

This is the opposite of a common misconception that `required:false` ships on-by-default —
it does **not** (confirmed: [MultiMC #2000](https://github.com/MultiMC/Launcher/issues/2000)).
So a companion we want **on by default must be `required:true`**, and an opt-in companion is
`required:false`.

Each non-core mod is an entry in `modpack.config.json` → `optional_mods[]` carrying its own
`"required"` boolean. [`build-manifest.py`](../scripts/modpack/build-manifest.py) copies that
flag straight into the manifest:

- **Enabled by default, and mandatory (`required:true`)** — the six sibling mods **Adventure
  Item Names**, **Adventure Item Stats**, **Interactive Player Mobs**, **Ender Chest
  Persistence**, **Trade Everything** and **Dungeon Perks** — plus the third-party **Fast Paintings** and its **Moonlight** library,
  **BetterNether: New Dawn** and **BetterEnd: New Dawn** with their shared **BCLib**, **WorldWeaver** and **WunderLib** libraries, and the
  second-lap overworld mods **William Wythers' Overhauled Overworld** (+ **Cristel Lib**) and **Biomes O' Plenty** (+
  **TerraBlender**, **GlitchCore**). These are not companions: DT declares them as hard dependencies and will not
  load without them, so shipping any of them `required:false` (i.e. switched OFF) would break
  the pack outright. **Keep Trim**, **Dungeon Backup**, **Sable Fence & Trapdoor Fix**, **Stream Detect**, **DPI Bypass
  Detect**, **Pigman Villagers**, **Lost City Terrain Fit** and **MC Java Safety Check** ride the same row on
  CurseForge only (`curseforge_only: true`): they are also jarJar'd inside the DT jar, so the
  Modrinth pack leaves them out and Modrinth players get them built in, while the CurseForge pack
  ships them as Includes so the CF app installs them from their own pages (NeoForge drops the
  nested copy when a top-level one is present). **DT Mod Verify** (`dtmodverify`, the Free Play
  file-verification engine) is jarJar'd the same way but has no CurseForge listing or modpack entry yet.
- **Enabled by default (`required:true`)** — AppleSkin, FerriteCore, ModernFix, **Sodium**
  (rendering perf, works standalone), **Iris** (shader loader, shipped with no shaderpack so it's
  perf-neutral until a player adds one — Iris requires Sodium, which ships enabled above,
  CreativeCore-style; DT never bundles/requires it, modpack-only), AmbientSounds,
  Advancement Plaques (QoL / perf / cosmetic companions the pack turns on for everyone), **Jade**
  (block/item tooltip HUD) paired with **Jade Sable Compat** (the client-only mod that fixes Jade's
  tooltips on the moving train — the reason Jade is no longer opt-in), **Kinetic
  Hosting Integration** (partner banner on the multiplayer menu), plus their inert library deps
  **CreativeCore** (AmbientSounds), **Iceberg** (Advancement Plaques), **Balm** (TrashSlot) and
  **Bookshelf** + **Prickle** (Enchantment Descriptions) and **SuperMartijn642's Config Lib**
  (Durability Tooltip). **Enchantment Descriptions** and **Durability Tooltip** are on this
  list too — tooltip readability every player benefits from.
  **Particle Effects** is on too — a purely cosmetic status-effect readability upgrade with no
  server side and no screens to restyle.
  **Advanced Shulkerboxes** is on too — opening a Shulker Box from your hand is pure inventory QoL.
  **PotionLevelFix** is on too — high-tier loot potions read "Strength XV" instead of a raw
  translation key; it patches the effect packet, so like What Are They Up To a server carries it.
  **What Are They Up To** is on too, with its **CoroUtil** library — unlike the client-only
  companions above it must match on both sides, so it is the one companion a server has to carry.
  The libraries ship enabled so their dependent loads on a default install (CreativeCore —
  AmbientSounds is on; Iceberg — AP is on; Balm — TrashSlot is on; Bookshelf + Prickle — ED is
  on; Config Lib — Durability Tooltip is on). **TrashSlot** is on this list
  as an installed-and-loaded mod, but it ships deliberately inert — see "TrashSlot ships silent"
  below.
- **Bundled but off by default (`required:false`)** — Mouse Tweaks, Nemo's Inventory Sorting,
  Distant Horizons, Effortless Building, Punchy!, WorldEdit, Just Enough Items (JEI). Shipped in the pack so a player can flip them on with one click, but inert until they
  do. (DT itself + Sable are hardcoded `required:true` in the builder.)

## Distant Horizons ships in low-CPU mode

`overrides/config/DistantHorizons.toml` is a **partial** DH config (DH fills the rest with its
defaults) that exists because player lag reports showed DH's `DH-World Gen Thread[N]` workers
starving the server and Sable physics threads on small CPUs — a 4-core laptop sat at 91 ms ticks
with nothing nearby while DH generated LODs at 24 chunks/s. DH is off by default in the pack, so the
file is inert until a player enables it. What it sets, and why:

| Key | Value | Why |
|---|---|---|
| `common.multiThreading.numberOfThreads` | `1` | DH's default (BALANCED) is `ceil(cores/2)` threads. DH's relative "CPU load" preset is GUI-only — never written to the file — so the absolute values behind **MINIMAL_IMPACT** are set directly. 1 thread @ 50% equals MINIMAL_IMPACT on any CPU up to 10 threads. |
| `common.multiThreading.threadRunTimeRatio` | `"0.5"` | Same preset; a string because DH stores it that way. |
| `common.multiThreading.threadPriority` | `3` | Below-normal Java priority so the OS favours the server / physics / render threads under contention (effective on Windows; ignored where the JVM doesn't map priorities, harmless). |
| `client.advanced.graphics.quality.lodChunkRenderDistanceRadius` | `128` | Default 256. The generation radius follows it, so this quarters the LOD area to generate and hold; the world is a strip along the track, so far off-axis LODs are never looked at. |

Deliberately **not** set: `rendererMode` (the renderer switch — see the DH profiling notes in the
repo memory), `distantGeneratorMode` (dropping to SURFACE would strip trees from every LOD).

**Trade-offs to know before touching it:**
- One thread at half duty is conservative on purpose. On a 16-thread desktop LOD fill runs at
  roughly a quarter of DH's default speed; players can raise the thread count in DH's settings.
- **A pack update rewrites this file.** Launchers replace `config/` on update (see the next section),
  and DH re-saves its *whole* config on exit, so a player's other DH edits (render distance,
  quality) are reset to these values on every pack update too. Before this file existed DH users
  kept their settings across updates. If that becomes a complaint, the alternative is a client-side
  one-shot in the mod (DH API `IDhApiConfigValue#setValue` behind a marker file, like
  `TrashSlotKeybindDefault`) that respects later player edits.
- The mod half of the same fix lives in `worldgen/LodGeneration`: on a `DH-World Gen` thread the
  Nether-core decoration places only the silhouette-scale features (config
  `distantLodLiteDecoration`, common config). Neither half depends on the other.

## Recommended memory (6 GB)

Lag reports from players on the launcher-default 4 GB showed the heap nearly full (3.4–3.7 GB in
use) and the garbage collector eating tick time; players on 6 GB+ didn't show it. So the packs
recommend **6 GB**:

- **CurseForge** — `recommended_ram_mb` in `modpack.config.json` becomes the manifest's
  `minecraft.recommendedRam` (MB), which the CurseForge app pre-fills for the pack's profile.
- **Modrinth** — the `.mrpack` format has no memory field, so the same advice rides in `summary`
  (written to `modrinth.index.json`), which launchers show on import.
- **In game** — `client/LowMemoryNotice` prints one dismissable chat line per session when the heap
  is under 5 GB on a machine with 8 GB+ (toggle: `lowMemoryNoticeChat` in the client config).

`test_build_manifest.py` pins both values. The project-page descriptions on CurseForge and Modrinth
are not versioned in this repo — keep their memory advice in step by hand.

## ⚠️ A pack update replaces `config/` — keep player data out of it

Every publish of this pack ships `overrides/config/khi.toml` and
`overrides/config/smoothswapping.json` (and now `overrides/config/DistantHorizons.toml`), so **every** Dungeon Train pack update writes into the
player's `config/` folder. Launchers do not merge that folder — they replace it. ATLauncher wipes
`config/` between pack versions ([ATLauncher#704](https://github.com/ATLauncher/ATLauncher/issues/704))
and the Modrinth app has repeatedly deleted instance files on update
([modrinth/code#833](https://github.com/modrinth/code/issues/833),
[#2294](https://github.com/modrinth/code/issues/2294)).

Dungeon Train used to keep the player's Train Editor builds and their cross-world advancements and
stats under `config/`. A player who pressed "Update Pack" lost all of it in one click. As of the
player-data relocation, that data lives at the **instance root** instead —
`<instance>/dungeontrain/`, alongside `saves/` and `dtpacks/` — and `PlayerDataMigration` moves
existing installs across at server start. See
`src/main/java/games/brennan/dungeontrain/data/PlayerDataPaths.java`.

**The invariant this leaves behind:** nothing under `overrides/` may share a directory with player
data, and no player data may move back under `config/`. Only the integrity-governed engine configs
belong there — the mod holds those to their shipped defaults, so losing them on update is correct
(they regenerate) and moving them would break `AisDataIntegrity` / `DtConfigIntegrity`.
`scripts/modpack/check-overrides.py` enforces the allowlist half of this in CI.

## TrashSlot ships silent — and why two root overrides exist

TrashSlot is installed and enabled, but a fresh install shows **no trash slot anywhere** and the
`T` toggle does nothing. Two files in `overrides/` (both at the instance root, not `config/`)
produce that:

| File | Effect |
|---|---|
| `TrashSlotSaveState.default.json` | TrashSlot copies this to `TrashSlotSaveState.json` on first run. It seeds `InventoryScreen` + `CraftingScreen` — the only two screens the mod registers as `DEFAULT_ENABLED` — to `isEnabled: false`, and marks the `toggleOn` / `toggledOff` hints as already seen so the game never prompts players to press a key that isn't bound. `slotX: 60` / `slotY: 83` mirror the mod's own computed defaults for a 176×166 screen, so the slot sits in its normal place if it is ever enabled. |
| `TrashSlotKeybindDefault` (in the mod, **not** an override) | Clears **every** TrashSlot keybinding once (Show/Hide, Lock/Unlock, Delete Item, Delete All), at the first title screen, then writes a marker so a player who binds their own key is never overridden. Delete / Shift+Delete are cleared too — vanilla flags them as conflicting, and the pack ships TrashSlot with no key of its own. Balm's Kuma layer wraps a **real vanilla `KeyMapping`**, so the binding lives in vanilla `options.txt` — and shipping *that* is rejected here (see the companion resourcepack note below), because a launcher copies it wholesale and resets the player's other options. The one-shot touches exactly one mapping instead. Finds TrashSlot by keybind name, so DT has no dependency on it. |

**Two consequences to keep in mind before touching either file:**

1. **There is no in-game settings toggle for the slot.** `TrashSlotConfigData` exposes only
   `instantDeletion`, `enableDeleteKeysInCreative`, `enableHints`,
   `allowDeletionWhileTrashSlotIsInvisible` and `deletionDenyList` — visibility is per-screen
   save-state that *only* the keybind flips. With the key unbound, a player who wants the trash
   slot must first bind one in Options → Controls → TrashSlot.
2. **Don't be tempted to do the unbind with a shipped `options.txt`.** It looks like the obvious
   one-line fix and it is guarded against: `check-overrides.py` rejects the file and
   `test_options_txt_at_root_fails` pins that behaviour, because launchers copy `options.txt`
   wholesale and would reset every player's controls, video and audio on each pack update. The
   one-shot above exists precisely to avoid that.

**Sable: Ragdolls' "Ragdoll" key (H) ships unbound the same way:** `RagdollKeybindDefault` clears it once at the first title screen through the shared `OneShotKeybindUnbind` (marker `ragdoll_keybind_defaulted.marker`). A player who binds it in Controls can still ragdoll themself; DT's death bodies don't use the key.

**Iris' "Reload Shaders" key (R) is cleared once too:** `IrisReloadKeybindDefault`, at the first title screen through the shared `OneShotKeybindUnbind` (marker `iris_reload_keybind_defaulted.marker`). Once a player binds it again, updates never clear it. Iris' other keys keep their defaults.

## Declared dependencies (CurseForge "Relations")

Mods jarJar'd inside DT must **not** be separate `files` entries (that would double-load them
and break NeoForge). Discord Presence is the only remaining such mod, and it needs no relation
at all. The upload declares relations from `curseforge_relations` in `modpack.config.json`:

| Slug | Relation | Why |
|---|---|---|
| `sable` | `requiredDependency` | Un-bundled runtime dep (also a `files` entry). |

The sibling mods used to appear here as `embeddedLibrary`. They no longer do: now that they are
un-bundled, each is a manifest `files` entry, and CurseForge auto-creates the relation from the
manifest — so listing them here too would duplicate it (see the rule in the paragraph below).

Everything in `optional_mods[]` (AppleSkin, FerriteCore, ModernFix, Advancement Plaques, Iceberg,
Mouse Tweaks, Jade, Jade Sable Compat, Distant Horizons) is a manifest **file**, so
CurseForge auto-creates its relation from the manifest — these must therefore **not** be repeated
in `curseforge_relations`. (Iceberg is bundled as Advancement Plaques' library dependency.)

### Bundled mods must be mod dependencies

**Invariant:** every mod the pack bundles (`modpack.config.json` → `optional_mods`) must **also**
be declared as a dependency of the *mod* in `release.yml` → `curseforge-dependencies`. The pack
is "the mod plus its recommended companions", so anything it bundles is advertised on the mod's
own page too.

The declared type is **`optional` by default** — regardless of whether the pack ships the mod
enabled (`required:true`) or off (`required:false`), the mod's relationship to a companion is
"optional" either way, because DT runs fine without it.

The exception is the sibling mods, which DT genuinely cannot run without. They carry
`"dependency_type": "required"` in `modpack.config.json` and are declared `<slug>(required)` in
`release.yml`. That `required` declaration is what makes the CurseForge and Modrinth apps
auto-install them — the whole point of un-bundling.

Note the two flags mean different things and must not be conflated:

| Field | Question it answers |
|---|---|
| `required` | Does the **pack** ship this mod switched on? (AppleSkin: yes) |
| `dependency_type` | Does the **mod** refuse to load without it? (AppleSkin: no) |

[`check-relations.py`](../scripts/modpack/check-relations.py) enforces this per-entry.

This is enforced in CI by **`scripts/modpack/check-relations.py`** (the `modpack-checks` job in
[`build.yml`](../.github/workflows/build.yml), on every PR). It cross-references each
`optional_mods` entry's `slug` against the `curseforge-dependencies` block and fails the build if
a bundled mod is missing its `<slug>(optional)` relation — the gap that shipped AppleSkin
undeclared in PR #390. So each `optional_mods` entry **must carry a `slug`** (its CurseForge URL
slug). The library deps are bundled too, so they are likewise declared `iceberg(optional)` (for
Advancement Plaques).

## How it deploys (after every real mod release, once the DT file is approved)

```
release.yml (REAL release only — cascade ticks are skipped for CurseForge)
  └─ mc-publish uploads the DT jar to CurseForge  → file ID
  └─ dispatches release-modpack.yml with that file ID
        └─ scripts/modpack/wait-for-approval.py → polls until CurseForge APPROVES that file
        │     not approved within the timeout? → run DEFERS (green + warning), nothing uploaded
        │     modpack-reconcile.yml's catch-up (hourly) publishes it once approved ↓
        └─ scripts/modpack/build-manifest.py   → manifest.json
        └─ zip  manifest.json + overrides/      → dungeon-train-<version>.zip
        └─ scripts/modpack/publish-curseforge.sh → uploads to project 1556213
        └─ scripts/modpack/reconcile.py --verify → confirms it actually went PUBLIC
```

### The approval gate

A pack manifest that references an **unapproved** DT file is rejected outright:

> `Invalid manifest.json file: References file with invalid status: 8715518 (projectID 1527512).`

This step used to be a fixed `sleep 15m` — a guess at how long approval takes. When approval
took longer, or never came at all (every DT file after v0.625.0 in Aug 2026 was uploaded but
never approved), the pack was built around an unapproved file, uploaded, and rejected
afterwards — leaving the workflow green and the release silently missing from the pack.

`wait-for-approval.py` asks the real question instead. If the answer is still no when
`approval_timeout_minutes` (default `300` — the most the 360-min job limit allows after the upload + verify) runs out, the run **defers** (`--on-timeout defer`):
nothing is uploaded, every later step is skipped, and the run ends green with a warning and a
step-summary note. It reads `api.curseforge.com` when `CURSEFORGE_API_KEY` is set
(authoritative: `fileStatus == 4` and available), otherwise the caching cfwidget mirror — where the file
appearing proves approval but its absence may just be cache lag. Either way an unapproved file
never reaches a manifest.

### The catch-up (why a slow approval is a delay, not a loss)

Approval **routinely takes longer than an hour** — which is why the wait above is 300 min; the
deferral now only catches the rare approval slower than that.
Until Sept 2026 that step *failed* the run instead, and nothing ever retried — the pack sat 41
of the last 100 releases behind while every one of those DT files had, by then, been approved.

`modpack-reconcile.yml` (hourly; skipped while a `release-modpack.yml` run is active) now runs `scripts/modpack/catch-up.py`, which inverts the
question: instead of waiting for approval, it asks *which release is already approved?* A DT
file being publicly listed on the mod project **is** the approval. If the **newest** GitHub
release is missing from the pack and its file is listed, it dispatches `release-modpack.yml`
for that tag (notes from the GitHub Release body). It never polls, so the retry is free.

Scope is deliberately **newest release only** — bring the pack current, leave historical gaps
as gaps. Players install the latest; 41 obsolete versions landing at once would bury the file
list and multiply the odds of tripping CurseForge's flaky validation. If the newest release's
file isn't approved yet it waits for *that* one rather than publishing an older release, so
there is never a stale "latest" or two uploads for one catch-up.

```bash
python3 scripts/modpack/catch-up.py --dry-run          # read-only: what would it publish?
gh workflow run modpack-reconcile.yml -f dry_run=true   # same, from CI
```

**The CurseForge pack publishes only on real, operator-dispatched releases.** The
dispatch step in `release.yml` is gated on `inputs.auto == false`, so the ~22 quiet
auto-release cascade ticks no longer each push a pack version. The **Modrinth** pack is
not gated and still follows every release, so the two packs' version lists differ by
design — that is expected, not drift.

## ⚠️ Upload accepted ≠ pack published

A `200` from CurseForge's `/upload-file` only means the file was *accepted*. CurseForge
validates `manifest.json` asynchronously and can reject the file afterwards:

> Invalid manifest.json file: 500 - `{"errorCode":500,"errorMessage":"An unhandled exception occurred while processing the request."}`

When that happens the workflow stays **green**, nothing is logged, and the release is
simply missing from the pack. In Aug 2026 this silently cost 13 consecutive releases
(the pack sat on v0.592.0 while the mod shipped v0.613.0) and 86 versions that exist on
Modrinth have no CurseForge counterpart.

**What it actually was (2026-08-22).** Re-uploading the *identical* manifest for v0.613.0 a day
later was **accepted** — the pack went from 260 to 261 files. Every one of the 33
project/file ids in that manifest resolves to a real public file, and the only config change
across the accept→reject boundary was a pin bump plus the removal of two mods. So the rejections
were a **transient CurseForge-side fault**, not a bad manifest on our side. Missing versions can
therefore be recovered by simply re-uploading them.

Two guards now cover it:

| Guard | Where | What it catches |
|---|---|---|
| `reconcile.py --verify <tag>` | last step of `release-modpack.yml` | polls the public listing for up to 30 min and **fails that release's run** if the version never appears |
| `modpack-reconcile.yml` | scheduled hourly | **repairs** a deferred release (`catch-up.py` → dispatches the pack once the DT file is approved) and prints published-vs-released for both packs; fails after a 7-day CurseForge stall, which with catch-up in place means catch-up itself is broken |

Check drift yourself at any time:

```bash
python3 scripts/modpack/reconcile.py
```

### ⚠️ Set `CURSEFORGE_API_KEY` to make verification authoritative

`reconcile.py` reads CurseForge's own API when the `CURSEFORGE_API_KEY` secret is set, and
otherwise falls back to the keyless **cfwidget** mirror. (`CURSEFORGE_TOKEN` is an *upload*
credential and cannot read listings.)

**cfwidget caches and lags badly.** During the 2026-08-22 live test it still reported 260 files
/ v0.592.0 for a full 30 minutes after curseforge.com already listed 261 / v0.613.0. A cache
cannot prove absence, so without an API key `--verify` downgrades a negative result to
`INCONCLUSIVE`: it prints a warning with a link to check by hand and **does not fail the
release**. The public listing also hides files under review and rejected ones, so a quick green
`verify-curseforge-upload.yml` run without the key says nothing about an unlisted file.

**What a verify run means with the key.** `verify-curseforge-upload.yml` and
`reupload-curseforge.yml` pass `--file-id`, which polls that file's own status:

| API says | Run | Do |
|---|---|---|
| Approved | Green | Nothing |
| Rejected, ChangesRequired, MalwareDetected, Deleted, FailedPublishing | **Red at once** | See the reason in the author dashboard; `reupload-curseforge.yml` if it was a CurseForge fault |
| Still under review at the timeout | Green + warning | **Don't re-upload.** Re-dispatch to check again |
| File unreadable to the timeout (including 404) | Green + warning, "UNKNOWN" | Check the author dashboard |
| Key refused (401/403) | **Red** | Replace the key |

`release-modpack.yml`'s pack check has no file id, so it searches the listing: red if the version
is not listed within 30 min. That can't tell a rejected pack file from one that is still held.

**Known gap:** manual review holds last days and one run stops at 300 min, so a rejection after
that is not caught automatically.

**Setting it up.** Get a key from the [CurseForge console](https://console.curseforge.com/); the
[API docs](https://docs.curseforge.com/rest-api/) send non-game-developers to an application form.
Then paste it at this prompt, so it stays out of shell history:

```bash
gh secret set CURSEFORGE_API_KEY --repo bh679/dungeon-train-mc
```

To test it without a release, pick a tag whose file is under review:

```bash
gh workflow run verify-curseforge-upload.yml -f tag=<tag> -f file_id=<id> -f timeout_minutes=15
```

The log should show `UnderManualReview` readings every 5 min, ending in the "still under review"
warning. If it reports `lookup failed … 404` instead, CurseForge hides held files from the API
too, so holds will read as UNKNOWN.

The API allows at most 50 results per page with an undocumented sort order, so
`cf_api.list_approved_files` walks every page and keeps only approved files.

If verification fails, open the pack's file list in CurseForge Studio — a rejected file
shows the reason inline. A rejection with a `500` body is CurseForge-side; the manifest
we send is validated against the platform before upload and every referenced
project/file id resolves.

## Transient upload failures

Both publish scripts share [`../scripts/modpack/lib/upload-retry.sh`](../scripts/modpack/lib/upload-retry.sh):
3 attempts with 15s/45s backoff, retrying **only** 5xx and curl transport faults. `4xx`
is never retried — a client error means our payload is wrong, so re-sending it just
burns attempts (the historic `errorCode 1002 "Invalid JSON"` outage needed a code fix,
not a retry). Before this, a single blip lost that release's pack version permanently:
63 of 346 runs failed that way.

## ⚠️ Sable-pin coupling

`modpack.config.json` pins Sable to the **exact** version Dungeon Train is built and
tested against (`sable_version` in `gradle.properties`). On top of that, the mod itself
**hard-locks** Sable: DT's `neoforge.mods.toml` declares the Sable dependency as
`versionRange="[${sable_mod_version}]"` — an exact-match range — so NeoForge refuses to load
DT against any Sable but the tested one (a swapped or drifted Sable fails at load with a clear
"requires Sable" error instead of silently running against an untested physics engine).

When you bump `sable_version`, **update all four** version fields:

1. `gradle.properties` → `sable_mod_version`: the **bare modId version** Sable declares in its
   own `neoforge.mods.toml` (e.g. `2.0.2` — no `+mc…` suffix). This is what DT's exact lock
   renders to.
2. CurseForge: open <https://www.curseforge.com/minecraft/mc-mods/sable/files/all>, filter to the
   NeoForge build for the new `sable_version` (e.g. `sable-neoforge-1.21.1-2.0.2.jar`), copy the
   numeric file ID from its URL (`/files/<id>`), and set `sable.file_id`.
3. Modrinth: open <https://modrinth.com/mod/sable/versions>, filter to the matching NeoForge 1.21.1
   build, copy the version id from its URL (`/version/<id>`), and set `sable.modrinth_version`.
4. Set `sable.version` (in `modpack.config.json`) to the new `sable_version`.

If these drift, a pack ships an old Sable against a newer DT — or DT refuses to load. CI's
`scripts/modpack/check-pins.py` (in the `modpack-checks` job) enforces the version chain:
`sable_mod_version` must equal `sable_version`'s leading semver, and `modpack.config.json` →
`sable.version` must equal `sable_version`. (It can't derive the CurseForge `file_id` /
Modrinth `modrinth_version` from a version string, so those stay human-maintained.)

## Sibling-mod floors

The same script also guards the un-bundled siblings, but with a **minimum**, not equality:

    modpack.config.json optional_mods[].version  >=  gradle.properties <gradle_property>

Each sibling entry names the floor it answers to via `gradle_property` (e.g.
`playermob_min_version`). Equality would be wrong here — the auto-release cascade rewrites the
sibling `<mod>_version` values every tick, while the modpack pin and the floor move on a slower,
human cadence. What must hold is simply that the pack never ships a sibling *older* than the
version DT declares it needs, which would make the pack fail to load.

Raising a floor in `gradle.properties` therefore obliges you to refresh that mod's
`version` + `file_id` + `modrinth_version` here, or CI fails.

### Lag warning (advisory)

The same script also **warns** — without failing — when a modpack pin is behind the version DT
builds against:

| Condition | Meaning | Severity |
|---|---|---|
| pin < `<mod>_min_version` | the pack ships a build DT refuses to load | **error** |
| pin < `<mod>_version` | the pack ships older than DT builds against, so modpack players miss whatever changed | **warning** |

It exists because un-bundling changed what a sibling version bump means. While the siblings were
jarJar'd, bumping `<mod>_version` shipped that build to *everyone*. Now modpack players get exactly
the pinned build, so a bump can be announced as shipped while the pack still serves the old one —
which is what happened when AdventureItemStats went to 0.7.0 for an armor-cap fix.

It is a warning rather than an error on purpose: the auto-release cascade bumps `<mod>_version`
~22 times per release cycle, and a guard that failed on each of those would be noise everyone
learns to ignore. Act on it when the bump carried something players were told about.

## Companion-mod pins

Every `optional_mods` entry is pinned for both platforms (`file_id` for CurseForge,
`modrinth_version` for Modrinth). Apart from the siblings above, none have a DT-version coupling,
so a pin only needs a refresh when you want to ship a newer build:

1. CurseForge: open `https://www.curseforge.com/minecraft/mc-mods/<slug>/files/all`, filter to the
   **NeoForge 1.21.1** build, copy its numeric file ID from the URL, set the entry's `file_id`.
2. Modrinth: open `https://modrinth.com/mod/<modrinth_project>/versions`, filter to **NeoForge
   1.21.1**, copy the version id from the URL (`/version/<id>`), set the entry's `modrinth_version`.

Keep the two in sync so both packs ship the same build. A stale pin just ships an older companion
— harmless, but worth keeping current. Caveats:

- **Distant Horizons must stay on 2.x.** DH 3.0.x crashes the JVM on DT world entry (under both
  G1 and generational ZGC). Always pick a `DistantHorizons-2.x…-1.21.1-…` file.
- **AmbientSounds ↔ CreativeCore.** AmbientSounds requires CreativeCore (not jarJar'd inside it) —
  keep the bundled CreativeCore current when bumping AmbientSounds. Both ship `required:true` so
  AmbientSounds works on a default install. (AmbientSounds' jar is large — ~81 MB of bundled audio.)
- **Advancement Plaques ↔ Iceberg.** AP requires Iceberg `[1.2.2,)` (not jarJar'd inside AP) —
  keep the bundled Iceberg at or above that. Both ship `required:true` so AP works on a default install.

## `mod_ids` and the fair-play whitelist

Every mod the pack ships is **approved for fair play automatically**: the `generateApprovedMods`
Gradle task (`gradle/approved-mods.gradle`) builds the baked whitelist
(`assets/dungeontrain/cheat/approved_mods.json` in the jar) from each entry's `mod_ids`, plus DT's
jarJar'd siblings and the dependencies in `neoforge.mods.toml`. Hand-judged third-party approvals
stay in `src/main/whitelist/approved_mods.curated.json`.

- `mod_ids` are what `ModList` reports, **never store slugs** — `irisshaders` loads as `iris`,
  `selene` as `moonlight` + `codecui`, `advanced-shulkerboxes` as `shulkerbox`. Include jar-in-jar
  mods (Sable brings `veil` + `sablecompanion`). Don't type them: run
  `python3 scripts/modpack/check-mod-ids.py --fill`, which reads the pinned jar.
- After bumping a pin, run `check-mod-ids.py --verify` (CI does too) — a new version can add or
  rename a module.
- `--verify` opens the **Modrinth** jar, so it never sees the CurseForge `file_id`. A CurseForge
  release is often one file per Minecraft version and loader: pick the `1.21.1` + `NeoForge` one.
  `check-cf-game-versions.py` (CI and `release-modpack.yml`) fails on any other; PlayerMob's 26.2
  file shipped in the CurseForge packs v0.1835.0 to v0.1840.0 and none of them loaded.
- `sha1` is the pinned jar's file hash, also written by `--fill` and checked by `--verify`. The
  hash-verified whitelist bakes it into `approved_mods.json` `hashes`, so a stock install passes the
  FILE check offline (a mod id is a line in mods.toml anyone can edit; the hash is not). Every
  other approved mod's published files come from `python3 scripts/modpack/pull-approved-hashes.py`
  → `src/main/whitelist/approved_hashes.json`; the build fails on an approved id with no record.
- `"whitelist": false` opts an entry out (it then needs no `mod_ids`). That's Brennan's call, asked
  at Gate 3 (step 3b) whenever an entry is added — creative-focused mods are the usual candidates.

After a whitelist change ships, refresh the relay's copy (dp-relay
`web/js/approved-mods-catalog.json`) from `build/generated/sources/approvedMods/…/approved_mods.json`.

## Files

| File | Purpose |
|---|---|
| `modpack.config.json` | Editable config (drives **both** packs): pack name/author, DT project IDs, the pinned Sable project/file/version + `modrinth_project`/`modrinth_version`, `optional_mods` (every non-core bundled mod, each with a `slug` for the consistency guard, a `required` flag — `true` = enabled by default, `false` = shipped-but-off opt-in — and a `modrinth_project`/`modrinth_version` pin; the five sibling mods additionally carry `dependency_type: required` plus `version` + `gradle_property` for the floor guard), and `curseforge_relations` (sable only). |
| `overrides/` | Config files copied verbatim into the player's instance on install (shared by both packs). Currently ships `config/smoothswapping.json` (tuned Smooth Swapping) and `config/khi.toml` (the Kinetic Hosting affiliate URL + banner text, so every install gets the partner link pre-filled), `config/crash_assistant/config.toml` (Crash Assistant's help link + the #bugs-feedback wording), `config/DistantHorizons.toml` (DH low-CPU defaults — see "Distant Horizons ships in low-CPU mode"), plus the localization compat packs — see below. The tree is **allowlisted** — `check-overrides.py` fails CI on any file not named in its `ALLOWED` list, so a config the mod holds to its defaults can never be shipped here by accident. |
| `overrides/resourcepacks/DungeonTrain-zh_cn-compat.zip` | zh_cn translations for the bundled **companion** mods (Jade, Distant Horizons, Controlling, ModernFix, CreativeCore, Sable). The shipped zips also still carry legacy `tectonic` keys from when the pack bundled Tectonic — inert now that it is gone (a lang overlay for an absent mod does nothing), and left in place so the zips stay byte-identical. Dungeon Train's own namespaces (+ AIN/PlayerMob/DiscordPresence) ship their zh_cn `lang/` inside the mod jar, so they're not in here. **Auto-enabled by a client-side one-shot** in the mod (`CompanionResourcePackAutoEnabler`) — it selects this pack the first time it's found and writes a marker so it never fights a player who later disables it. This replaces a shipped `options.txt` (which a launcher would copy wholesale and reset the player's other options); the hook only ever touches the resource-pack selection. |
| `../scripts/modpack/build-manifest.py` | CurseForge: renders `manifest.json` from this config + `gradle.properties` + the release's DT file ID. |
| `../scripts/modpack/build-mrpack.py` | Modrinth: renders `modrinth.index.json` from this config + `gradle.properties` + the release's DT Modrinth version (resolving each pin's URL/hashes from the Modrinth API). `--check-config` validates pins with no network (CI). |
| `../scripts/modpack/check-relations.py` | CI guard: every `optional_mods` entry must also be an `<slug>(optional)` dependency of the mod in `release.yml`. Run by the `modpack-checks` job. |
| `../scripts/modpack/check-overrides.py` | CI guard: every file under `overrides/` must be allowlisted. The pack copies that tree verbatim into each player's instance, so shipping a config the mod holds to its defaults (e.g. `adventureitemstats.properties` — see `AisDataIntegrity`) would put **every pack user** into Free Play. Adding a new override means adding it to `ALLOWED` first. Run by the `modpack-checks` job and again before each pack publish. |
| `../scripts/modpack/publish-curseforge.sh` | Zips + uploads the CurseForge pack using `CURSEFORGE_TOKEN`. |
| `../scripts/modpack/publish-modrinth.sh` | Zips the `.mrpack` + uploads to Modrinth using `MODRINTH_TOKEN`. |
| `../scripts/modpack/lib/upload-retry.sh` | Shared curl-upload helper: retries 5xx + transport faults, never 4xx. Sourced by both publish scripts. |
| `../scripts/modpack/reconcile.py` | `--verify <tag>` confirms an uploaded version actually went public (run by `release-modpack.yml`); with no args, prints a published-vs-released drift report for both packs. |
| `../scripts/modpack/catch-up.py` | Picks the newest release missing from the CurseForge pack whose DT mod file is already approved, and hands its tag + file id to `modpack-reconcile.yml` to dispatch. `--dry-run` to preview. |
| `../scripts/modpack/wait-for-approval.py` | Polls until a DT mod file is approved. `--on-timeout defer` (used by `release-modpack.yml`) exits 0 with `approved=false` so the run skips the upload and leaves it to catch-up; the default `fail` exits 1. |

## Local test (no upload)

CurseForge:
```bash
python3 scripts/modpack/build-manifest.py --dt-file-id 9999999 --version 0.0.0 | python3 -m json.tool
DRY_RUN=1 CURSEFORGE_MODPACK_PROJECT_ID=1556213 \
  scripts/modpack/publish-curseforge.sh --manifest /tmp/manifest.json --tag v0.0.0
```

Modrinth (`--dt-version` is any real DT Modrinth version id; resolving the pins hits the Modrinth API):
```bash
python3 scripts/modpack/build-mrpack.py --dt-version <dt-modrinth-version-id> --version 0.0.0 \
  --output /tmp/modrinth.index.json
DRY_RUN=1 MODRINTH_MODPACK_PROJECT_ID=bEFyz3ji \
  scripts/modpack/publish-modrinth.sh --index /tmp/modrinth.index.json --tag v0.0.0
```

## Modrinth modpack (`.mrpack`)

Modrinth publishes from the **same `modpack.config.json`** but the format differs from CurseForge:
a `.mrpack` is a zip of `modrinth.index.json` + `overrides/`, and each mod is referenced by its
**download URL + sha1 + sha512 + fileSize** (not a `project_id`/`file_id`). Those fields are
resolved at build time from the Modrinth API, from each mod's pinned `modrinth_version`. Because
every bundled mod — including Sable — is on Modrinth, no *mod jars* are bundled into `overrides/`;
only config files and companion-localization resourcepacks are (see the `overrides/` rows above).

```
release.yml (real release OR auto-release cascade tick)
  └─ mc-publish uploads the DT jar to Modrinth  → modrinth-version id
  └─ dispatches release-modpack-modrinth.yml with that version id  (NO approval wait)
        └─ scripts/modpack/build-mrpack.py   → modrinth.index.json
        └─ zip  modrinth.index.json + overrides/  → dungeon-train-<version>.mrpack
        └─ scripts/modpack/publish-modrinth.sh → uploads to project bEFyz3ji
```

Unlike CurseForge there is **no 15-minute wait** — Modrinth versions are available the instant
they upload, so the `.mrpack` can reference the freshly uploaded DT version right away.

### Modrinth pins
Each `optional_mods` entry (and `sable`) carries `modrinth_project` (slug) + `modrinth_version`
(the version id), pinned to the **same build the CurseForge pack ships**. The DT mod is the only
un-pinned reference: its Modrinth version id is passed in per release. Refresh a pin the same way
as a CurseForge pin — open `https://modrinth.com/mod/<slug>/versions`, filter to **NeoForge
1.21.1**, and copy the version id from the version URL (`/version/<id>`). Three slugs differ from
their CurseForge slug: **FerriteCore** is `ferrite-core`, **Distant Horizons** is
`distanthorizons`, and **Punchy!** is `punchy-fpa` on Modrinth.

CI guards the pins: `build-mrpack.py --check-config` (in the `modpack-checks` job) fails the build
if any mod is missing its `modrinth_project`/`modrinth_version`, so a new companion can't silently
drop out of the Modrinth pack.

### The same pins apply to the DT mod on its own
A player who adds the Dungeon Train **mod** (not the pack) to an instance in the Modrinth app gets
whatever version of each dependency DT's Modrinth release names. mc-publish names none (project
only), so until Nov 2026 that meant the newest of everything: Sable 2.0.6 (DT exact-pins 2.0.5) and
Vista 5.6.12 (removed an API DT calls) broke mod-page installs. Now `release.yml` runs
`scripts/modpack/pin-modrinth-deps.py` right after the upload, which gives each required third-party
dependency of that version the `modrinth_version` from this file. The Modrinth app installs exactly
that version.

- **A pin bump here also changes what mod-page installs get**, from the next release on.
- **Optional here means optional there.** The same step turns a *required* dependency into an
  optional one when this file gives it `dependency_type: optional`. The app installs required deps
  of required deps, and Ragdoll Patch requires Ragdoll Corpse on Modrinth, so a required Patch gave
  every mob a corpse and players two bodies (#2988). Patch is optional; the pack still ships it.
- **Our own siblings are left unpinned** (`"modrinth_pin": false` on AIN/AIS/PMOB/ECP/TE): DT dev-runs
  against their newest release, usually well past the pack's pin. **Dungeon Perks is the exception**: it
  accepts exactly one Sable build, so the newest one could refuse to load next to DT's Sable. It is
  pinned, and `"ours": true` marks it as ours for the textures page instead.
- **A pin step that warns** leaves that release on "newest". Repair it with
  `gh workflow run pin-modrinth-deps.yml -f version_id=<DT Modrinth version id>` (add `-f dry_run=true`
  to preview, `-f unpin=true` to roll back). It only edits that version's dependency list.
- **CI guard:** `check-relations.py` fails if a required Modrinth dependency in `release.yml` has no
  config entry or no `modrinth_version` (unless it's `"modrinth_pin": false`).
- **Not covered:** "Update all" in the app still takes the newest, an instance that already has a newer
  copy keeps it, and CurseForge has no per-version dependency pin.

### `env` (client / server)
Modrinth files carry a per-file `env` (`client`/`server` ∈ `required|optional|unsupported`)
instead of CurseForge's single `required` flag. `build-mrpack.py` derives it
([`compute_env`](../scripts/modpack/build-mrpack.py)):

- **client** is always `required` (bundled-enabled) or `optional` (opt-in) — never `unsupported`.
  The pack mirrors CurseForge (every bundled mod is in the player's single-player-capable instance).
  We deliberately ignore a mod's own `client_side=unsupported`: a worldgen library can declare it
  yet still be needed by the integrated server in single-player, and dropping it would break
  whichever bundled mod depends on it.
- **server** respects `server_side=unsupported`, so genuinely client-only mods (AmbientSounds'
  ~84 MB of audio, the inventory/HUD QoL mods) are skipped on dedicated servers.

### First publish
The Modrinth project starts as a **draft** (it 404s on the public API until it has a published
version). The first release publishes its first version, which enters Modrinth's **modpack review
queue** — the pack won't be publicly listed until Modrinth staff approve it. Subsequent releases
publish without re-review.

## Server pack (dedicated servers)

Every release also attaches **`dungeontrain-server-pack.zip`** to its GitHub Release, built in
`release-modpack-modrinth.yml` from the same rendered index: every file whose `env.server` is
`required` ([`build-serverpack.py`](../scripts/modpack/build-serverpack.py)). So the server set is
this config, minus the client-only mods and the opt-in companions, at the same pins.

- It holds **no jars**: [`server/Install.java`](server/Install.java) (`java Install.java`) installs
  NeoForge and downloads each file by URL + sha512. Sable's licence and the All Rights Reserved mods
  rule out a zip of jars, and with it a CurseForge server pack.
- The asset name is fixed, so `releases/latest/download/dungeontrain-server-pack.zip` is always the
  newest release's pack.
- `build.yml`'s `server-boot` job installs it and boots a real server on every PR
  (`scripts/serverpack/boot-check.sh`). A mod whose Modrinth `server_side` is wrong shows up there.
- Owner's guide: [`docs/guides/server.md`](../docs/guides/server.md).
