# LotusWorld configuration

Edit `plugins/LotusWorld/config.yml` and `messages.yml`, then `/lotus reload` (live, no restart).
Bad values log `WARN <key> ... using default` and fall back safely - the plugin never crashes on config.
Colors: `&` codes and hex `&#RRGGBB` everywhere. Placeholders: `{player} {name} {level} {rank} {rank_name} {coins} {purse} {balance} {online} {players} {ping} {world}` (`{message}` chat only, `{detail}` death only), plus per-message keys.

## Difficulty multipliers

Claim cost, daily rewards and the boss pool in this config are **normal-preset base values**. The LotusCore difficulty preset scales them at use time; changing the preset needs no edit here. If Core has no difficulty API (older Core) or returns none, every multiplier falls back to **1.0**.

- **Daily reward** x `coins` (super-easy x2: day 1 pays `200 -> 400`). The claimed message shows the scaled amount paid. There is no daily GUI in LotusWorld; the DAILY NPC runs `lotus daily` (`npc.commands.daily`). Daily is LotusWorld's own streak (days 1-7 `200/300/450/650/900/1300/2000`, table day 14 `3000`, 21 `4500`, 30 `7500`; exact 30-day base total `86,800`).
- **Boss pool** x `coins`, split by damage exact between qualified fighters, then LotusShop Coin Boost per fighter when LotusShop is installed (optional read, 0 without it).
- **Claim cost**: `claim.cost-per-block` is the normal base; the difficulty `claimCost` multiplier scales the **total** (`area x cost-per-block`), not the per-block price, so scaling is never rounded away (16x16 costs `128` super-easy x0.5, `256` normal, `384` hard x1.5). The scaled amount is charged, shown in the bought/cant-afford messages, and stored on the claim; `/claim info` and `/claim list` show that stored paid cost.
- **Claim refund** is `claim.refund-percent` of the **stored paid cost**, exactly as before difficulty existed: bought scaled at 320, removing refunds 160 at 50%, whatever the current preset is. The preset is never re-applied to an existing claim.
- A positive base amount never scales to 0 (floor 1); `cost-per-block: 0` stays a free claim.

## Keys (242 leaf values)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

Counted from shipped `config.yml`: one leaf per scalar, list (as a whole),
empty map and null; palette roles, `daily.rewards-table` days and title
title/subtitle pairs expanded. `config-version: 1` is excluded (245 with it).
Optional `boss.cooldown-minutes` is read if set but not shipped, so not counted.

| Key | Default |
|---|---|
| `commands.short-aliases` | `true` |
| `features.lobby` | `true` |
| `features.npc` | `true` |
| `features.claim` | `true` |
| `features.rtp` | `true` |
| `features.homes` | `true` |
| `features.back` | `true` |
| `features.tpa` | `true` |
| `features.chat` | `true` |
| `features.tab` | `true` |
| `features.sidebar` | `true` |
| `features.nametag` | `true` |
| `features.daily` | `true` |
| `features.boss` | `true` |
| `features.rules` | `true` |
| `features.commands` | `true` |
| `features.starter-kit` | `true` |
| `features.welcome` | `true` |
| `features.death-messages` | `true` |
| `intervals.sidebar-ticks` | `40` |
| `intervals.npc-look-ticks` | `40` |
| `intervals.void-rescue-ticks` | `40` |
| `intervals.cleanup-ticks` | `200` |
| `lobby.join-to-lobby` | `true` |
| `lobby.protection-radius` | `32` |
| `lobby.op-bypass` | `false` |
| `lobby.block-mob-spawn` | `true` |
| `lobby.void-rescue` | `true` |
| `lobby.void-rescue-y` | `0` |
| `lobby.welcome-title` | `""` |
| `lobby.welcome-subtitle` | `"&fRight-click &a&lSURVIVAL &fto play"` |
| `lobby.welcome-subtitle-no-lobby` | `"&e/lotus menu &7· &e/lotus rtp &fto play"` |
| `lobby.welcome-title-fade-in` | `10` |
| `lobby.welcome-title-stay` | `60` |
| `lobby.welcome-title-fade-out` | `10` |
| `lobby.starter-kit` | `[STONE_SWORD:1, STONE_PICKAXE:1, STONE_AXE:1, BREAD:16, TORCH:32, PURPLE_BED:1, OAK_BOAT:1]` |
| `lobby.protection.break` | `true` |
| `lobby.protection.place` | `true` |
| `lobby.protection.interact` | `true` |
| `lobby.protection.bucket` | `true` |
| `lobby.protection.pvp` | `true` |
| `lobby.protection.mob-damage` | `true` |
| `lobby.protection.explosions` | `true` |
| `lobby.protection.pistons` | `true` |
| `lobby.protection.fluid` | `true` |
| `lobby.protection.fire` | `true` |
| `lobby.protection.mob-spawn` | `true` |
| `lobby.protection.hunger` | `false` |
| `lobby.protection.fall-damage` | `false` |
| `lobby.protection.environment-damage` | `false` |
| `lobby.protection.item-drop` | `false` |
| `lobby.protection.item-pickup` | `false` |
| `lobby.spawn` | `""` (wizard/setlobby writes `world|x|y|z|yaw|pitch`; blank = DB point) |
| `lobby.npc-positions` | `{}` (type -> position string, wizard/setnpc/npcring writes) |
| `lobby.npc-ring-radius` | `6.0` |
| `lobby.template.type` | `"void-island"` |
| `lobby.template.size` | `16` (radius in blocks) |
| `lobby.template.depth` | `6` (layers incl. floor top) |
| `lobby.template.min-size` | `4` |
| `lobby.template.max-size` | `48` |
| `lobby.template.max-depth` | `32` |
| `lobby.template.max-blocks` | `120000` (generation safety cap) |
| `lobby.template.palette` | `"lotus"` |
| `lobby.template.palettes.lotus.surface` | `"GRASS_BLOCK"` |
| `lobby.template.palettes.lotus.subsurface` | `"DIRT"` |
| `lobby.template.palettes.lotus.core` | `"STONE"` |
| `lobby.template.palettes.lotus.trim` | `"PURPLE_CONCRETE"` |
| `lobby.template.palettes.lotus.accent` | `"GLOWSTONE"` |
| `lobby.template.palettes.lotus.path` | `"GRAVEL"` |
| `lobby.template.palettes.classic.surface` | `"GRASS_BLOCK"` |
| `lobby.template.palettes.classic.subsurface` | `"DIRT"` |
| `lobby.template.palettes.classic.core` | `"COBBLESTONE"` |
| `lobby.template.palettes.classic.trim` | `"OAK_PLANKS"` |
| `lobby.template.palettes.classic.accent` | `"GLOWSTONE"` |
| `lobby.template.palettes.classic.path` | `"GRAVEL"` |
| `lobby.template.palettes.desert.surface` | `"SAND"` |
| `lobby.template.palettes.desert.subsurface` | `"SANDSTONE"` |
| `lobby.template.palettes.desert.core` | `"CUT_SANDSTONE"` |
| `lobby.template.palettes.desert.trim` | `"RED_SANDSTONE"` |
| `lobby.template.palettes.desert.accent` | `"SEA_LANTERN"` |
| `lobby.template.palettes.desert.path` | `"SMOOTH_SANDSTONE"` |
| `lobby.template.palettes.nether.surface` | `"CRIMSON_NYLIUM"` |
| `lobby.template.palettes.nether.subsurface` | `"NETHERRACK"` |
| `lobby.template.palettes.nether.core` | `"BASALT"` |
| `lobby.template.palettes.nether.trim` | `"NETHER_BRICKS"` |
| `lobby.template.palettes.nether.accent` | `"GLOWSTONE"` |
| `lobby.template.palettes.nether.path` | `"SOUL_SOIL"` |
| `lobby.template.palettes.end.surface` | `"END_STONE"` |
| `lobby.template.palettes.end.subsurface` | `"END_STONE"` |
| `lobby.template.palettes.end.core` | `"END_STONE_BRICKS"` |
| `lobby.template.palettes.end.trim` | `"PURPUR_BLOCK"` |
| `lobby.template.palettes.end.accent` | `"SEA_LANTERN"` |
| `lobby.template.palettes.end.path` | `"OBSIDIAN"` |
| `lobby.template.palettes.custom.surface` | `"GRASS_BLOCK"` |
| `lobby.template.palettes.custom.subsurface` | `"DIRT"` |
| `lobby.template.palettes.custom.core` | `"STONE"` |
| `lobby.template.palettes.custom.trim` | `"PURPLE_CONCRETE"` |
| `lobby.template.palettes.custom.accent` | `"GLOWSTONE"` |
| `lobby.template.palettes.custom.path` | `"GRAVEL"` |
| `lobby.template.gui-materials` | `[GRASS_BLOCK, DIRT, STONE, COBBLESTONE, STONE_BRICKS, OAK_PLANKS, QUARTZ_BLOCK, PURPLE_CONCRETE, WHITE_CONCRETE, BLACK_CONCRETE, GLOWSTONE, SEA_LANTERN, SANDSTONE, NETHER_BRICKS, END_STONE, END_STONE_BRICKS, PURPUR_BLOCK, OBSIDIAN, GRAVEL, GLASS, PRISMARINE]` (21 blocks, wizard material picker page) |
| `lobby.hologram.enabled` | `true` |
| `lobby.hologram.offset-y` | `3.4` |
| `lobby.hologram.line-spacing` | `0.28` |
| `lobby.hologram.max-lines` | `8` |
| `lobby.hologram.lines` | `[&d&l✦ LOTUS ✦, &fRight-click &a&lSURVIVAL &fto play, &e/lotus menu]` (3 lines) |
| `lobby.particles.enabled` | `true` |
| `lobby.particles.type` | `"END_ROD"` |
| `lobby.particles.interval-ticks` | `20` |
| `lobby.particles.count` | `16` |
| `lobby.particles.radius` | `5.0` |
| `lobby.particles.speed` | `0.01` |
| `lobby.backup.max-backups` | `10` |
| `lobby.schematic.max-blocks` | `200000` |
| `npc.look-at-player` | `true` |
| `npc.look-radius` | `8` |
| `npc.click-cooldown-ms` | `500` |
| `npc.survival-teleport` | `false` |
| `npc.names.shop` | `"&6&lSHOP"` |
| `npc.names.quests` | `"&b&lQUESTS"` |
| `npc.names.level` | `"&d&lLEVEL"` |
| `npc.names.daily` | `"&e&lDAILY"` |
| `npc.names.survival` | `"&a&lSURVIVAL"` |
| `npc.names.menu` | `"&f&lMENU"` |
| `npc.helmets.shop` | `"GOLDEN_HELMET"` |
| `npc.helmets.quests` | `"CHAINMAIL_HELMET"` |
| `npc.helmets.level` | `"DIAMOND_HELMET"` |
| `npc.helmets.daily` | `"IRON_HELMET"` |
| `npc.helmets.survival` | `"NETHERITE_HELMET"` |
| `npc.helmets.menu` | `""` |
| `npc.commands.shop` | `"lotus shop"` |
| `npc.commands.quests` | `"lotus quests"` |
| `npc.commands.level` | `"lotus level"` |
| `npc.commands.daily` | `"lotus daily"` |
| `npc.commands.menu` | `"lotus menu"` |
| `claim.cost-per-block` | `1` |
| `claim.min-side` | `8` |
| `claim.max-side` | `64` |
| `claim.max-area` | `4096` |
| `claim.max-per-player` | `3` |
| `claim.refund-percent` | `50` |
| `claim.piston-buffer` | `16` |
| `claim.separation-buffer` | `0` |
| `claim.trust-limit` | `20` |
| `claim.admin-bypass` | `true` |
| `claim.explosion-protection` | `true` |
| `claim.piston-protection` | `true` |
| `claim.fluid-protection` | `true` |
| `claim.fire-protection` | `true` |
| `claim.automation-protection` | `true` |
| `claim.pvp-allowed` | `true` |
| `claim.block-mob-spawn` | `false` |
| `claim.world-blacklist` | `[]` |
| `rtp.world` | `"world"` |
| `rtp.radius` | `12000` |
| `rtp.min-radius` | `1000` |
| `rtp.cooldown-seconds` | `60` |
| `rtp.max-attempts` | `12` |
| `rtp.warmup-seconds` | `3` |
| `rtp.avoid-players-radius` | `32` |
| `rtp.max-slope` | `3` |
| `rtp.center-on-spawn` | `true` |
| `rtp.generate-chunks` | `true` |
| `rtp.avoid-claims` | `true` |
| `rtp.avoid-lobby` | `true` |
| `rtp.biome-blacklist` | `[OCEAN, DEEP_OCEAN, RIVER, FROZEN_OCEAN, DEEP_DARK, LUSH_CAVES, DRIPSTONE_CAVES]` |
| `rtp.biome-whitelist` | `[]` |
| `rtp.ground-blacklist` | `[LAVA, MAGMA_BLOCK, CACTUS, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE, SWEET_BERRY_BUSH, POWDER_SNOW, POINTED_DRIPSTONE, WITHER_ROSE, WATER]` |
| `rtp.world-blacklist` | `[]` |
| `homes.default-limit` | `1` |
| `homes.limits.guest` | `1` |
| `homes.limits.friend` | `2` |
| `homes.limits.vip` | `5` |
| `homes.limits.admin` | `5` |
| `homes.world-blacklist` | `[]` |
| `homes.allow-in-lobby` | `false` |
| `homes.name-max-length` | `16` |
| `homes.teleport-cooldown-seconds` | `0` |
| `back.cooldown-seconds` | `60` |
| `back.expire-seconds` | `0` |
| `tpa.timeout-seconds` | `60` |
| `tpa.cooldown-seconds` | `0` |
| `daily.timezone` | `"UTC"` |
| `daily.rewards` | `[200, 300, 450, 650, 900, 1300, 2000]` |
| `daily.rewards-table.14` | `3000` (day 14-20 reward; table overrides `daily.rewards`) |
| `daily.rewards-table.21` | `4500` (day 21-29 reward) |
| `daily.rewards-table.30` | `7500` (day 30+ reward) |
| `ranks` | 6 ranks (owner 100, admin 80, vip 60, friend 50, member 40, guest 10; see config.yml) |
| `rank-assignments` | `` (empty; example commented in config.yml) |
| `presentation.enabled` | `true` |
| `presentation.refresh-ticks` | `40` |
| `presentation.chat` | `true` |
| `presentation.join-leave-messages` | `true` |
| `presentation.join-format` | `"&a+ &b[{level}] {rank} &f{name}"` |
| `presentation.leave-format` | `"&c- &b[{level}] {rank} &f{name}"` |
| `presentation.chat-format` | `"&b[{level}] {rank} &f{name}&7: &f{message}"` |
| `presentation.tab-format` | `"&b[{level}] {rank} &f{name}"` |
| `presentation.nametag` | `true` |
| `presentation.nametag-format` | `"&b[{level}] {rank} &f{name}"` |
| `presentation.tab-header` | `[&d&l✦ LOTUS ✦]` |
| `presentation.tab-footer` | `[&7Online: &a{online}]` |
| `presentation.sidebar` | `true` |
| `presentation.sidebar-title` | `"&d&l✦ LOTUS ✦"` |
| `presentation.sidebar-hide-numbers` | `true` |
| `presentation.sidebar-max-lines` | `15` |
| `presentation.sidebar-lines` | `[&7{date}, &f⏣ &a{world}, &8━━━━━━━━━━━━━━, &7Purse: &6&l{coins_sidebar} &6Coins, &7Level: &8[&6&l{level}&8], &7Rank: {rank}, &7Players: &a{online}, &7Ping: {ping_colored} &7ms, &8━━━━━━━━━━━━━━, &6&l✦ Objective, &f✦ Daily: {daily}, &8━━━━━━━━━━━━━━, &e/lotus menu]` |
| `presentation.death-messages` | `true` |
| `presentation.death-format` | `"&c☠ &b[{level}] {rank} &f{name} &7· &f{detail}"` |
| `sounds.enabled` | `true` |
| `sounds.volume` | `1.0` |
| `sounds.pitch` | `1.0` |
| `sounds.join` | `"ENTITY_PLAYER_LEVELUP"` |
| `sounds.lobby` | `"ENTITY_ENDERMAN_TELEPORT"` |
| `sounds.rtp` | `"ENTITY_ENDERMAN_TELEPORT"` |
| `sounds.daily` | `"ENTITY_PLAYER_LEVELUP"` |
| `sounds.click` | `"UI_BUTTON_CLICK"` |
| `sounds.error` | `"ENTITY_VILLAGER_NO"` |
| `sounds.claim` | `"BLOCK_NOTE_BLOCK_PLING"` |
| `sounds.npc-click` | `"UI_BUTTON_CLICK"` |
| `sounds.lobby-setup` | `"UI_BUTTON_CLICK"` |
| `sounds.home` | `"ENTITY_ENDERMAN_TELEPORT"` |
| `sounds.back` | `"ENTITY_ENDERMAN_TELEPORT"` |
| `sounds.tpa` | `"ENTITY_EXPERIENCE_ORB_PICKUP"` |
| `titles.enabled` | `true` |
| `titles.lobby.title` | `""` |
| `titles.lobby.subtitle` | `""` |
| `titles.rtp.title` | `""` |
| `titles.rtp.subtitle` | `""` |
| `titles.daily.title` | `""` |
| `titles.daily.subtitle` | `""` |
| `rules` | `[&d&l✦ LOTUS RULES ✦, &e1. &fNo griefing or stealing., &e2. &fNo hacks, dupes or exploits., &e3. &fBe kind. Small server, friends first., &e4. &fClaim: &e/lotus claim pos1&f, &epos2&f, &ebuy]` |
| `gui.titles.boss` | `"&c&l✦ LOTUS BOSS ✦"` |
| `gui.click-cooldown-ms` | `300` |
| `world-blacklists.boss` | `[]` |
| `boss.name` | `"&d&lLotus Warden"` |
| `boss.entity-preference` | `[WARDEN, WITHER, ELDER_GUARDIAN]` |
| `boss.hp-base` | `300` |
| `boss.hp-per-extra-player` | `0` |
| `boss.radius` | `32` |
| `boss.cooldown-hours` | `20` (`boss.cooldown-minutes`, not shipped, wins if set) |
| `boss.reward-radius` | `0` (0 = every qualified fighter paid, online or not) |
| `boss.reward-pool` | `12000` |
| `boss.level-xp` | `0` |
| `boss.crate-key-each` | `false` |
| `boss.min-damage-percent` | `1` (of max(boss max HP, credited damage)) |

## Boss

Moved from LotusShop. On first enable, boss config values, messages
and cooldown rows migrate once from the old LotusShop files (only
where this install does not already define them; LotusShop files and
`shop.db` are left untouched, and a failure retries next enable).
`/lotus boss` (short alias `/boss`, permission `lotus.world.boss`,
child of `lotus.world.use`) opens the Boss GUI: header 4, Summon
Warden 21 / Summon Wither 23, status/cooldown clock 31, Legend 49,
Back 45 to the menu, Close 53. One tracked boss at a time
server-wide; it fades after 30 minutes (36000 ticks, no reward).
Defaults from `config.yml`: `features.boss: true`,
`world-blacklists.boss: []`, `gui.titles.boss: "&c&l✦ LOTUS BOSS ✦"`,
`gui.click-cooldown-ms: 300`, `boss.name: "&d&lLotus Warden"`,
`boss.entity-preference: [WARDEN, WITHER, ELDER_GUARDIAN]`,
`boss.hp-base: 300`, `boss.hp-per-extra-player: 0` (extra HP per
extra player within `boss.radius: 32` at summon),
`boss.cooldown-hours: 20` (1200 minutes; optional
`boss.cooldown-minutes` wins if set), `boss.reward-radius: 0`,
`boss.reward-pool: 12000` (normal-preset base, scaled by the
difficulty `coins` multiplier), `boss.level-xp: 0` (scaled by
`levelXp`), `boss.crate-key-each: false`,
`boss.min-damage-percent: 1`.

- **Split exact**: credited damage is final damage capped at the
  boss's remaining health (overkill does not inflate share;
  creative/spectator hits never credit). The scaled pool splits by
  credited damage with largest-remainder shares summing to the pool
  exactly before Coin Boost (297+3 damage on pool 12000 pays
  11880+120). LotusShop Coin Boost then adds per fighter when
  LotusShop is installed (optional read, floor bonus capped +75%,
  0 without it). Purse-cap clamp pays partial and says so.
- **Qualifier**: at least `boss.min-damage-percent` of
  max(boss max HP, all credited player damage) - default 1% of
  300 HP = 3 damage, so environmental damage or healing cannot
  mint qualifiers. `boss.reward-radius` above 0 then filters to
  fighters inside it at the kill before the split. The broadcast
  damage percent is each paid fighter's share of qualified damage.
- **Key top**: with LotusChance installed, one Common Crate Key
  goes to the top damage dealer (damage desc, UUID tiebreak) by
  default; `boss.crate-key-each: true` = each key-eligible
  fighter. The key is a physical item: the fighter must be online
  and key-eligible (see cooldown), otherwise no key is paid at
  all in top-only mode. Without LotusChance, Coins only, and the
  GUI header says so.
- **Cooldown**: summoning sets the summoner's cooldown (op
  bypasses the summon check). Taking a reward sets a
  non-summoner's cooldown if it was not already running, whoever
  summoned; an already-running cooldown is not extended and Coins
  still pay. A key is paid only once per cooldown per player (the
  summoner of this boss always may take theirs), so rotating alt
  summoners cannot farm keys for the same accounts.
- **Fabric/NeoForge**: the mod reads the same `boss.*` keys
  (name, entity-preference fallback, radius for extra-player HP,
  reward-radius, world blacklist, cooldown-minutes, GUI title and
  click guard) and the same qualifier denominator
  max(boss max HP, credited damage), exact largest-remainder
  split, floor Coin Boost and no-extend reward cooldown as Paper.
  Summoning is blocked inside the lobby and inside someone
  else's claim on every platform (owner/trusted/bypass may
  summon in their own claim; lobby bypass follows
  `lobby.op-bypass`). Offline fighters are paid Coins with
  their Coin Boost applied (UUID read), and an earned key is
  never lost: Paper queues it pending (`pending_boss_keys`,
  delivered on join, claim-once decrement-before-give, no
  expiry; also queued while LotusChance is absent), the mod
  stores the same queue as its virtual key count.
- **Boundaries**: the boss fight ignores lobby mob-damage and
  claim build protection both ways, so a boss that wanders
  into the lobby or a claim stays killable; vanilla drops/XP are cleared
  (pool + key are the reward). Disabling the plugin removes a
  tracked boss; an untracked leftover boss (restart/crash) pays
  no pool or key. Admin: `/lotus world boss reset <player>`
  clears a boss cooldown (`lotus.world.admin.boss`, child of
  `lotus.world.admin`).

## Lobby setup wizard, templates, backup/undo, schematics

Admin only (`lotus.world.admin`). `/lotus lobby setup` opens the wizard
GUI; every page has a command twin under `/lotus lobby <sub>` (also
`/lotus world lobby <sub>`). Wizard/command edits write `config.yml`
targeted line edits - comments and ordering are preserved, unlike a
Bukkit `saveConfig()` rewrite - then live-reload. Nothing generates on
enable/reload; blocks only change on an explicit generate/import/undo.

- **Templates**: `void-island` (disc + tapered cone), `flat` (square
  slab, side `2*size+1`), `platform` (round disc slab), `none` (spawn/
  protection/hologram only, no blocks). `size` is the radius, `depth`
  the layer count incl. the floor top (feet at spawn, floor one block
  below). Surface roles: edge ring = `trim`, centre cross = `path`,
  centre = `accent`, rest = `surface`; below: `subsurface`, then
  `core` (void-island cone shrinks 1/layer, tip = `accent`).
  `/lotus lobby generate [template] [size] [depth] [palette]` builds at
  your feet, moves the spawn to the centre and persists any arguments
  given to config. Exact counts: flat r2/d3 = 75, platform r2/d2 = 26,
  void-island r3/d4 = 48 (unit-tested). Generation refuses above
  `lobby.template.max-blocks` or outside the world height. Region
  ops run on the main thread and load the chunks they touch - a
  max-size generate is a deliberate, one-off admin action, not a
  per-tick cost. Keep `lobby.protection-radius` at least the template
  size or the edge sits outside protection (generate warns).
- **Palettes/materials**: preset palettes plus `custom`; roles
  surface/subsurface/core/trim/accent/path. Wizard material page or
  `/lotus lobby material <role> <MATERIAL>` copies the current palette
  into `custom`, changes the role and selects `custom`. Unknown or
  non-block materials WARN and fall back per role. Add a whole new
  palette under `lobby.template.palettes.<name>` and it joins the
  cycle/tab-complete.
- **Protection/join toggles**: wizard protection page or
  `/lotus lobby protection <key> [on|off]` (no value = toggle).
  `damage` is a group over `mob-damage` + `fall-damage` +
  `environment-damage`. `/lotus lobby joinspawn [on|off]` is
  `lobby.join-to-lobby`; `/lotus lobby particles [on|off]` the ring.
- **Spawn/NPC positions**: `lobby.spawn` and `lobby.npc-positions.<type>`
  in config are authoritative - on enable/reload they sync into
  `world.db` (the point/NPC rows teleport and armor stands read).
  Set them with the wizard positions page, `/lotus lobby setspawn`,
  `/lotus lobby setnpc <type>` (`npcpos <type> clear` removes that type's first NPC and its
  config position), `/lotus lobby npcring` (one NPC per type
  around the spawn at `lobby.npc-ring-radius`, facing centre), or the
  old `/lotus world setlobby` (now writes config too). Deleting an NPC
  by id whose type still has a config position recreates it on
  reload - clear the position first (`npcpos <type> clear`, which
  also removes the NPC) if that is not wanted.
- **Hologram**: invisible armor stands above the spawn, one per
  `lobby.hologram.lines` entry (blank lines keep spacing). Wizard
  hologram page edits lines via chat (click line, type, `cancel`
  aborts, 60s timeout); commands: `/lotus lobby hologram
  [on|off|refresh|line <n> <text>|add <text>|remove <n>]`.
- **Particles**: ring of `lobby.particles.type` around the spawn every
  `interval-ticks`, only while a player is in the lobby world nearby.
- **Backup/undo**: before generate/import/undo the exact destination
  box (air included, full BlockData) is snapshotted to
  `plugins/LotusWorld/lobby-backups/backup-<timestamp>.json`.
  `/lotus lobby undo [name]` restores the newest (or named) backup at
  its recorded position and snapshots the replaced region first, so
  undoing again redoes. `/lotus lobby backup [name]` snapshots the
  current template region on demand. Auto backups prune to
  `lobby.backup.max-backups`.
- **Schematics**: `/lotus lobby export <name> [size]` writes
  `plugins/LotusWorld/schematics/<name>.json` (square region around
  the spawn, air skipped, spawn offset recorded);
  `/lotus lobby import <name> [here]` places it aligned to the lobby
  spawn (or your feet with `here`), backup first. Format
  `lotus-lobby-schematic` v1: size/origin/min/includeAir/blocks with
  material + BlockData string. Import validates the whole file
  (format, bounds, materials, `lobby.schematic.max-blocks`) before
  placing anything; non-air schematics leave other blocks untouched.
  Names: `a-z 0-9 _ -`, max 48. The same JSON v1 shape is
  canonical on Fabric/NeoForge (`lotus/schematics/<name>.json`,
  backup `lotus/lobby-backup.json`); legacy mod `.txt` exports/
  backups still import/restore everywhere (read-only migration,
  new writes are always JSON), and export never overwrites.
  Config/data file shapes stay deliberately platform-native
  (Paper per-module `config.yml` + SQLite, mod single
  `lotus/config.yml` + per-player properties): key names and
  defaults are unified, file layout is not - converting either
  would break live installs for no owner gain.
- **Unset lobby**: `/lotus lobby` with no spawn set answers with a
  setup hint - admins are pointed at `/lotus lobby setup`, players at
  `/lotus menu` + `/lotus rtp`. `/lotus lobby info` prints template/
  size/depth/palette/block count/spawn/toggles/last backup.

## Message keys (158 leaves, list-as-whole formula above)

- `no-permission`, `player-only`, `alias-disabled`, `feature-disabled`
- `admin`, `lobby`, `npc`, `claim`, `rtp`, `home`, `back`, `tpa`
- `daily`, `boss`, `help`

## Commands and permissions

Primary form `/lotus <sub>` via the LotusCore router: `lobby`, `spawn`, `claim`, `rtp`, `rtpback`, `sethome`, `home`, `delhome`, `back`, `tpa`, `tpaccept`, `tpdeny`, `daily`, `boss`, `rules`, `commands`; admin is `/lotus world ...`. Short aliases (`/claim`, `/lotusworld`, ...) run the same executor; `commands.short-aliases: false` disables only the short forms. With an older LotusCore without the router, short forms stay on regardless (NPC click commands fall back to the short form too).

Welcome text is dynamic: with a lobby set, join shows
`lobby.welcome-subtitle` + messages `lobby.welcome` (SURVIVAL NPC);
with no lobby set (or `features.lobby: false`) it shows
`lobby.welcome-subtitle-no-lobby` + `lobby.welcome-no-lobby`
(`/lotus menu` + `/lotus rtp`, no NPC claim). `/lotus commands`
appends the messages `help.commands-admin` section only for
`lotus.admin` / `lotus.world.admin` / op senders.

Player commands need `lotus.world.use` (default `true`). Admin needs `lotus.world.admin` (default `op`; also grants the use node, `lotus.claim.bypass` and `lotus.homes.admin`) and works from console where no player location is needed:

- `/lotus lobby setup` wizard GUI; `/lotus lobby generate|undo|backup|export|import|info|setspawn|setnpc|npcring|template|size|depth|palette|material|protection|joinspawn|particles|hologram ...` (same tree: `/lotus world lobby ...`)
- `/lotus world setlobby|setsurvival|npc create|remove|list|reload`
- `/lotus world claim remove <id> [refund]` - remove anyone's claim; `refund` pays the owner
- `/lotus world claim list <player>`
- `/lotus world home <player> [name]` - teleport to another player's home
- `/lotus world homes <player>` / `/lotus world delhome <player> [name]`
- `/lotus world cooldowns reset <player>`
- `/lotus boss` - Boss GUI (player command, `lotus.world.boss`)
- `/lotus world boss reset <player>` - clear boss cooldown (`lotus.world.admin.boss`)

Full table: `docs/PERMISSIONS.md`.

Boundaries: LotusWorld has no warps and no kit command - the only
kit is the first-join starter kit (`features.starter-kit`,
`lobby.starter-kit`, given once, overflow drops at the player).
Claims are full-height XZ boxes; `/lotus claim trust <name>` run
inside your own claim toggles trust. Homes are per-player named
points (`homes.limits.*` by `lotus.homes.<key>` permission, highest
wins, else `homes.default-limit`); there is no public/home warp.
`/lotus rtpback` and `/lotus back` share the back point and the
`features.back` toggle/cooldown (RTP success and death/logout
outside the lobby set it). RTP/home/back/tpa cooldowns survive
relog. Lobby void rescue only fires below `lobby.void-rescue-y`
within the lobby XZ protection radius. Daily, boss, claims, homes,
RTP and lobby are all in this module; shop/quests/skills/perks/
pets/crates are not (NPC commands and the boss key/boost only call
into those modules when installed).

Sidebar/tab/chat `{coins}`/`{purse}`/`{balance}` render compact at/above 1M (1.5M, 4.99T); `{coins_exact}` is the grouped exact value, `{coins_compact}` forces compact. The sidebar default uses `{coins_sidebar}` instead: the exact comma Purse under 100M (99,999,999), compact at/above it (100M, 4.99T), floored so it never overstates. Admin edits: `/lotus config get|set world <path> [value]`.

The default sidebar is the Fabric-style panel from the pre-Lotus AETHER SMP StyledSidebars design: gray date, `⏣` world, dark separators, Purse/Level/Rank/Players/Ping with coloured values, a live Objective block (`✦ Daily:` Ready, or Claimed + streak), and a `/lotus menu` footer. It refreshes every 40 ticks by default (`intervals.sidebar-ticks`) and updates each line in place on a fixed entry key (text on a team prefix), so changing values never flicker the panel. Placeholders: `{date} {time} {world} {coins} {coins_exact} {coins_sidebar} {level} {rank} {online} {ping} {ping_colored} {daily} {difficulty} {name}`.

One identity everywhere: `&b[level] {rank} &fName` in chat, tab, the above-head nametag, join/leave and death messages; the sidebar carries the same `Level: [level]` and `Rank: {rank}` lines. The nametag is a scoreboard team per rank+level on each viewer's board: `presentation.nametag-format` splits at `{name}` into team prefix/suffix (text after `{name}` renders after the name), capped at the classic 64-char team-text limit on both tiers. The same teams sort the tab list: owner first, then rank weight, then higher level, then name. Ranks come from the `lotus.rank.<name>` permission or `rank-assignments` (player name or UUID -> rank name, case-insensitive); the highest weight held either way wins, so an assignment never demotes an owner/admin. Shipped example (commented out): `# ExampleName: "friend"`; uncomment and change the key to that player's name, or grant `lotus.rank.vip` instead. Existing servers: new keys merge in on enable, but an existing `sidebar-lines` list is kept as-is - replace it with the shipped default above by hand to get the date/`⏣` world/Objective/`/lotus menu` panel.

## Fabric/NeoForge surface (one-file mod config)

The mod suite ships ONE `lotus/config.yml` + `lotus/messages.yml` for all
modules (719 config leaves / 977
scalar values, 25 messages; same count formula).
Key names and defaults match Paper wherever the mod reads the key; the
shipped file itself is the exact list, and every shipped key is read
(audited 2026-12-30 Tehran: 0 dead keys). Paper per-module `gui.*` is
merged suite-wide on the mod: one `gui.filler.*`, one `gui.sounds.*` set,
one `gui.back.*`/`gui.purse.*`, distinct `gui.titles.*` per screen.
Not shipped on the mod (would be fake): GUI slot-layout keys (layout is
locked canonical), storage/integration keys, and Paper-only keys the mod
does not read. World blacklist entries accept Paper names (`world`,
`world_nether`, `world_the_end`), dimension paths (`overworld`,
`the_nether`, `the_end`) and full ids (`minecraft:overworld`),
case-insensitive. Legacy aliases read only when the canonical key is
absent: `boss.hp`, `shop.boss-pool`, `shop.boss-cooldown-hours`,
`world.lobby-radius`, `enchants.anvil-xp-levels-per-enchant`,
`limits.max-enchants-per-item`.
