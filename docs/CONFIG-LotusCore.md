# LotusCore configuration

Edit `plugins/LotusCore/config.yml`, `messages.yml` and
`custom-items.yml`, then `/lotus reload` (live; `storage.file`
needs a restart). Bad values log `WARN <key> ...` and fall back
safely. Colors: `&` codes and hex `&#RRGGBB` everywhere.

Shipped defaults: **174 config leaves**, **119 message
keys** (counted from the bundled files). Every leaf below is read
by CoreConfig/MenuLayout; the two fixed slots (profile header 4,
Level centrepiece 13) have no slot key. Legacy keys
`gui.menu.rows`, `gui.menu.buttons.*`, `gui.menu.close.*`,
`gui.menu.info.level.*` are ignored.

## Level / economy numbers (defaults, normal difficulty)

- Level cap 120. XP to reach L: `round(40 + 18*(L-2) + 1.2*(L-2)^2)`;
  L2 = 40, L60 = 5,121, L120 = 18,873; cumulative to 120 = 796,729.
- Prize at L (normal base): `round(100 + 15*(L-2) + (L-2)^2 +
  0.015*(L-2)^3)` + milestone bonus (10:1,000 25:5,000 50:15,000
  75:30,000 100:60,000 120:120,000 = 231,000). L2 = 100,
  L10 = 292+1,000, L60 = 7,261, L120 = 40,439+120,000.
  Lifetime (exact sum L2..120) = 1,642,293 Coins normal;
  super-easy coins x2 per level = 3,284,586. Grants and lore both
  scale per level by difficulty coins; claimed levels never re-pay
  (set-down/reset keep the claimed mark).
- Shop discount: level 1 = 0%, then `min(15, level*0.15)%`
  (15% cap from level 100), enforced by LotusShop reading Core.
- Telekinesis unlock level 6 (behaviour in LotusSkills).
- Balance cap `economy.max-balance` = 100,000,000,000,000 (100T);
  adds/transfers/admin set clamp, over-cap balances never wipe down.
  `0` = no cap. Starting balance 1,000 (lotus provider).

## Difficulty

Default `normal`. Unknown preset = WARN + `normal`; multipliers
clamp 0.1-10; scaled amounts round, positive never below 1.
Override one multiplier with
`difficulty.presets.<preset>.{skill-xp,level-xp,coins,shop-price,claim-cost}`
(commented example in config.yml), or `preset: custom` +
`difficulty.custom.*`. Menu Difficulty card is slot 42.

| preset | skill-xp | level-xp | coins | shop-price | claim-cost |
|---|---:|---:|---:|---:|---:|
| `super-easy` | 2.6667 | 2.0 | 2.0 | 0.75 | 0.5 |
| `easy` | 1.5 | 1.25 | 1.5 | 0.9 | 0.75 |
| `normal` | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 |
| `hard` | 0.6 | 0.75 | 0.75 | 1.25 | 1.5 |

## GUI slots (Paper = Fabric/NeoForge)

Menu 54: profile 4; Skills/Quests/Jobs/**Level 13**/Daily/Perks/
Enchants 10-16; Shop/Sell/Crate/Gamble/Backpack/Pets/Boss 19-25;
Claim/Home/RTP/Lobby/Rules 29-33; Purse 38, Commands 40,
Difficulty 42; purple corner 45 (root, no Back), Close 53.
Missing module = locked gray-dye teaser (MenuLayout standard).
Level roadmap: header 4, levels 10-16/19-25/28-34 (21/page),
legend 37/39/41/43, Back 45, Prev 47, Page 49, Next 51, Close 53.
Setup: header 4, profiles 20/22/24/30/32, Legend 49, Back 45,
Close 53 (mod adds Difficulty 38 / Features 40 / Admin Hub 42).

Menu lore placeholders: `{player} {balance} {currency}
{level} {max_level} {level_xp} {xp_into} {xp_needed}
{bar} {next_level} {next_prize} {discount} {difficulty}
{skill_xp_mult} {level_xp_mult} {coins_mult}
{shop_price_mult} {claim_cost_mult}`.

## Config keys (174 leaves)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

| Key | Default |
|---|---|
| `config-version` | `1` |
| `storage.file` | `lotus.db` |
| `features.menu` | `True` |
| `features.balance` | `True` |
| `features.pay` | `True` |
| `features.level` | `True` |
| `permissions.admin` | `lotus.admin` |
| `permissions.balance-others` | `lotus.balance.others` |
| `permissions.level-others` | `lotus.level.others` |
| `permissions.use` | `lotus.use` |
| `permissions.auto-setup` | `True` |
| `permissions.owner-wildcard` | `False` |
| `profile.current` | `custom` |
| `setup.completed` | `False` |
| `setup.prompt-admins` | `True` |
| `commands.short-aliases` | `True` |
| `integrations.placeholderapi` | `True` |
| `integrations.vault` | `True` |
| `economy.provider` | `lotus` |
| `economy.currency-name` | `Coins` |
| `economy.currency-name-singular` | `` |
| `economy.starting-balance` | `1000` |
| `economy.max-balance` | `100000000000000` |
| `economy.pay.tax-percent` | `0.0` |
| `economy.pay.min-amount` | `1` |
| `economy.pay.max-amount` | `0` |
| `economy.pay.cooldown-seconds` | `0` |
| `level.max-level` | `120` |
| `level.xp.base` | `40.0` |
| `level.xp.linear` | `18.0` |
| `level.xp.quad` | `1.2` |
| `level.prize.enabled` | `True` |
| `level.prize.base` | `100.0` |
| `level.prize.linear` | `15.0` |
| `level.prize.quad` | `1.0` |
| `level.prize.cubic` | `0.015` |
| `level.prize.milestone-bonus.10` | `1000` |
| `level.prize.milestone-bonus.25` | `5000` |
| `level.prize.milestone-bonus.50` | `15000` |
| `level.prize.milestone-bonus.75` | `30000` |
| `level.prize.milestone-bonus.100` | `60000` |
| `level.prize.milestone-bonus.120` | `120000` |
| `level.discount.enabled` | `True` |
| `level.discount.per-level` | `0.15` |
| `level.discount.cap` | `15.0` |
| `level.telekinesis-unlock-level` | `6` |
| `level.progress-bar-width` | `20` |
| `level.progress-bar-filled` | `|` |
| `level.progress-bar-empty` | `-` |
| `difficulty.preset` | `normal` |
| `difficulty.custom.skill-xp` | `1.0` |
| `difficulty.custom.level-xp` | `1.0` |
| `difficulty.custom.coins` | `1.0` |
| `difficulty.custom.shop-price` | `1.0` |
| `difficulty.custom.claim-cost` | `1.0` |
| `celebration.enabled` | `True` |
| `celebration.broadcast` | `True` |
| `celebration.milestone-broadcast` | `True` |
| `celebration.milestones` | `[10, 25, 50, 75, 100, 120]` |
| `celebration.title` | `True` |
| `celebration.actionbar` | `True` |
| `celebration.sound` | `ENTITY_PLAYER_LEVELUP` |
| `celebration.particles` | `True` |
| `celebration.particle` | `TOTEM` |
| `celebration.particle-count` | `40` |
| `gui.menu.title` | `&d&l✦ Lotus Menu ✦` |
| `gui.menu.filler-material` | `BLACK_STAINED_GLASS_PANE` |
| `gui.menu.checker-material` | `GRAY_STAINED_GLASS_PANE` |
| `gui.menu.corner-material` | `PURPLE_STAINED_GLASS_PANE` |
| `gui.menu.missing-material` | `GRAY_DYE` |
| `gui.menu.world-blacklist` | `[]` |
| `gui.menu.profile.material` | `PLAYER_HEAD` |
| `gui.menu.profile.name` | `&f&l{player}` |
| `gui.menu.profile.lore` | `5 lore/list line(s)` |
| `gui.menu.cards.skills.slot` | `10` |
| `gui.menu.cards.skills.material` | `DIAMOND_PICKAXE` |
| `gui.menu.cards.skills.name` | `&a&lSkills` |
| `gui.menu.cards.skills.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.quests.slot` | `11` |
| `gui.menu.cards.quests.material` | `WRITABLE_BOOK` |
| `gui.menu.cards.quests.name` | `&a&lQuests` |
| `gui.menu.cards.quests.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.jobs.slot` | `12` |
| `gui.menu.cards.jobs.material` | `ANVIL` |
| `gui.menu.cards.jobs.name` | `&a&lJobs` |
| `gui.menu.cards.jobs.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.level.material` | `NETHER_STAR` |
| `gui.menu.cards.level.name` | `&d&l✦ Level &b{level}` |
| `gui.menu.cards.level.lore` | `8 lore/list line(s)` |
| `gui.menu.cards.level.lore-max` | `5 lore/list line(s)` |
| `gui.menu.cards.daily.slot` | `14` |
| `gui.menu.cards.daily.material` | `CLOCK` |
| `gui.menu.cards.daily.name` | `&b&lDaily` |
| `gui.menu.cards.daily.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.perks.slot` | `15` |
| `gui.menu.cards.perks.material` | `BEACON` |
| `gui.menu.cards.perks.name` | `&e&lPerks` |
| `gui.menu.cards.perks.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.enchants.slot` | `16` |
| `gui.menu.cards.enchants.material` | `ENCHANTING_TABLE` |
| `gui.menu.cards.enchants.name` | `&c&lEnchants` |
| `gui.menu.cards.enchants.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.shop.slot` | `19` |
| `gui.menu.cards.shop.material` | `EMERALD` |
| `gui.menu.cards.shop.name` | `&e&lShop` |
| `gui.menu.cards.shop.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.sell.slot` | `20` |
| `gui.menu.cards.sell.material` | `HOPPER` |
| `gui.menu.cards.sell.name` | `&e&lSell` |
| `gui.menu.cards.sell.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.crate.slot` | `21` |
| `gui.menu.cards.crate.material` | `ENDER_CHEST` |
| `gui.menu.cards.crate.name` | `&6&lCrate` |
| `gui.menu.cards.crate.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.gamble.slot` | `22` |
| `gui.menu.cards.gamble.material` | `FIREWORK_ROCKET` |
| `gui.menu.cards.gamble.name` | `&6&lGamble` |
| `gui.menu.cards.gamble.lore` | `4 lore/list line(s)` |
| `gui.menu.cards.backpack.slot` | `23` |
| `gui.menu.cards.backpack.material` | `CHEST` |
| `gui.menu.cards.backpack.name` | `&e&lBackpack` |
| `gui.menu.cards.backpack.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.pets.slot` | `24` |
| `gui.menu.cards.pets.material` | `BONE` |
| `gui.menu.cards.pets.name` | `&d&lPets` |
| `gui.menu.cards.pets.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.boss.slot` | `25` |
| `gui.menu.cards.boss.material` | `WITHER_SKELETON_SKULL` |
| `gui.menu.cards.boss.name` | `&b&lBoss` |
| `gui.menu.cards.boss.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.claim.slot` | `29` |
| `gui.menu.cards.claim.material` | `GRASS_BLOCK` |
| `gui.menu.cards.claim.name` | `&b&lClaim` |
| `gui.menu.cards.claim.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.home.slot` | `30` |
| `gui.menu.cards.home.material` | `RED_BED` |
| `gui.menu.cards.home.name` | `&b&lHome` |
| `gui.menu.cards.home.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.rtp.slot` | `31` |
| `gui.menu.cards.rtp.material` | `COMPASS` |
| `gui.menu.cards.rtp.name` | `&b&lRTP` |
| `gui.menu.cards.rtp.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.lobby.slot` | `32` |
| `gui.menu.cards.lobby.material` | `OAK_DOOR` |
| `gui.menu.cards.lobby.name` | `&b&lLobby` |
| `gui.menu.cards.lobby.lore` | `3 lore/list line(s)` |
| `gui.menu.cards.rules.slot` | `33` |
| `gui.menu.cards.rules.material` | `BOOK` |
| `gui.menu.cards.rules.name` | `&b&lRules` |
| `gui.menu.cards.rules.lore` | `3 lore/list line(s)` |
| `gui.menu.info.purse.slot` | `38` |
| `gui.menu.info.purse.material` | `GOLD_BLOCK` |
| `gui.menu.info.purse.name` | `&6&lPurse` |
| `gui.menu.info.purse.lore` | `4 lore/list line(s)` |
| `gui.menu.info.commands.slot` | `40` |
| `gui.menu.info.commands.material` | `COMMAND_BLOCK` |
| `gui.menu.info.commands.name` | `&d&lCommands` |
| `gui.menu.info.commands.lore` | `3 lore/list line(s)` |
| `gui.menu.info.difficulty.slot` | `42` |
| `gui.menu.info.difficulty.material` | `IRON_SWORD` |
| `gui.menu.info.difficulty.name` | `&c&lDifficulty` |
| `gui.menu.info.difficulty.lore` | `6 lore/list line(s)` |
| `gui.level.title` | `&d&l✦ Level Roadmap &7(Page {page}/{pages})` |
| `gui.level.filler-material` | `BLACK_STAINED_GLASS_PANE` |
| `gui.level.checker-material` | `GRAY_STAINED_GLASS_PANE` |
| `gui.level.corner-material` | `PURPLE_STAINED_GLASS_PANE` |
| `gui.level.header-material` | `ENCHANTED_BOOK` |
| `gui.level.claimed-material` | `EMERALD` |
| `gui.level.next-material` | `GOLD_BLOCK` |
| `gui.level.locked-material` | `COAL` |
| `gui.level.milestone-material` | `NETHER_STAR` |
| `gui.level.milestone-claimed-material` | `EMERALD_BLOCK` |
| `sounds.menu-open` | `UI_BUTTON_CLICK` |
| `sounds.menu-click` | `UI_BUTTON_CLICK` |
| `sounds.menu-denied` | `ENTITY_VILLAGER_NO` |
| `sounds.pay-sent` | `ENTITY_EXPERIENCE_ORB_PICKUP` |
| `sounds.pay-received` | `ENTITY_EXPERIENCE_ORB_PICKUP` |
| `sounds.volume` | `0.7` |
| `sounds.pitch` | `1.2` |

`difficulty.presets.<preset>.*` overrides are optional and not
shipped as leaves. `custom-items.yml` ships one item
(`lotus-token`: material/name/lore/glow/unbreakable/
custom-model-data), given with `/lotus item give <id>`.

## Message keys (119)

- `prefix`
- `player-only`
- `no-permission`
- `feature-disabled`
- `unknown-player`
- `invalid-amount`
- `insufficient`
- `balance`
- `balance-other`
- `balance-console-usage`
- `pay-usage`
- `pay-self`
- `pay-failed`
- `pay-cancelled`
- `pay-too-small`
- `pay-too-large`
- `pay-cooldown`
- `pay-sent`
- `pay-tax`
- `pay-received`
- `eco-usage`
- `eco-failed`
- `eco-done`
- `eco-clamped`
- `reloaded`
- `reload-partial`
- `broadcast-usage`
- `difficulty-header`
- `difficulty-row`
- `difficulty-note`
- `difficulty-usage`
- `difficulty-set`
- `difficulty-invalid`
- `difficulty-failed`
- `difficulty-admin-hint`
- `menu-world-blocked`
- `menu-module-missing`
- `level-console-usage`
- `telekinesis-unlocked`
- `telekinesis-locked`
- `level-info`
- `level-max`
- `help-header`
- `help-player-header`
- `help-admin-header`
- `help-line`
- `help-line-plain`
- `unknown-subcommand`
- `unknown-subcommand-suggest`
- `unknown-subcommand-hint`
- `short-alias-disabled`
- `version-info`
- `player-usage`
- `player-info`
- `level-admin-usage`
- `admin-usage`
- `level-invalid`
- `level-set-done`
- `level-add-done`
- `level-add-max`
- `gui-level-header-name`
- `gui-level-header-lore`
- `gui-level-header-lore-max`
- `gui-level-name`
- `gui-level-lore`
- `gui-level-telekinesis-line`
- `gui-level-milestone-line`
- `gui-level-claimed`
- `gui-level-next`
- `gui-level-locked`
- `gui-level-legend-claimed-name`
- `gui-level-legend-next-name`
- `gui-level-legend-locked-name`
- `gui-level-legend-claimed-lore`
- `gui-level-legend-next-lore`
- `gui-level-legend-locked-lore`
- `gui-level-legend-milestone-name`
- `gui-level-legend-milestone-lore`
- `command-failed`
- `levelup-broadcast`
- `levelup-milestone`
- `levelup-title`
- `levelup-subtitle`
- `levelup-actionbar`
- `levelup-summary-header`
- `levelup-summary-total`
- `levelup-summary-capped`
- `levelup-summary-already-claimed`
- `levelup-summary-level`
- `levelup-summary-group`
- `levelup-summary-discount`
- `levelup-summary-telekinesis`
- `config-usage`
- `config-unknown-module`
- `config-get`
- `config-get-default`
- `config-set`
- `config-error`
- `setup-prompt`
- `preset-header`
- `preset-row`
- `preset-usage`
- `preset-invalid`
- `preset-applied`
- `preset-skipped`
- `preset-cancelled`
- `preset-failed`
- `preset-partial`
- `preset-vetoed`
- `features-header`
- `features-row`
- `features-usage`
- `features-set`
- `features-failed`
- `item-usage`
- `item-list`
- `item-unknown`
- `item-no-player`
- `item-given`

## Permissions (Core commands)

Player (default true, children of `lotus.player`/`lotus.use`):
`lotus.menu`, `lotus.balance`, `lotus.pay`, `lotus.level`;
`/lotus help` and `/lotus version` need no node; difficulty view
needs `lotus.use`, setting a preset is admin. Others' balance/
level: `lotus.balance.others` / `lotus.level.others` (default op,
config-renamable via `permissions.balance-others`/`level-others`).
Admin (default op, children of `lotus.admin`, config-renamable
parent via `permissions.admin`): `lotus.admin.eco`,
`lotus.admin.player`, `lotus.admin.difficulty`,
`lotus.admin.broadcast`, `lotus.admin.reload`,
`lotus.admin.config`, `lotus.admin.preset`, `lotus.admin.setup`,
`lotus.admin.features`, `lotus.admin.item`, `lotus.admin.level`.
Revoking one granular node blocks only that branch. Rank flags
`lotus.rank.{{guest,member,friend,vip,admin,owner}}` default false.
Full suite tree: `docs/PERMISSIONS.md`.

## Config command, defaults merge, corrupt YAML

- `/lotus config get|set <module> <path> [value]` (admin):
  modules `core|skills|shop|world|enchants|chance|pets`, scalar
  values only, type/range validated, comments preserved, module
  reloaded live. Unknown paths are refused.
- Defaults merge appends missing top-level sections; missing
  subkeys use the code default until set.
- Corrupt YAML is backed up (`config.yml.bak-<timestamp>`), left
  byte-identical, previous values stay live.
- `/lotus difficulty`, `/lotus preset`, `/lotus features` and
  `/lotus config set` line-edit config (comments survive), back up
  first, rename atomically. Partial applies name the failures.

## Economy provider: lotus or vault-external

`economy.provider` applies live on `/lotus reload`.
`lotus` (default): Coins in SQLite; with Vault +
`integrations.vault: true`, Core registers as the Vault provider.
`vault-external`: another plugin's Vault economy holds balances;
every Lotus payment uses it, Core does not register its own
provider, missing Vault/economy WARNs and Lotus balances are the
fallback until one appears. Whole coins only (100.9 shows 100,
fraction untouched except admin `eco set`/`reset`);
`starting-balance` does not apply there, `max-balance` still caps
Lotus adds. Switching never migrates balances.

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
