# LotusSkills configuration

Edit `plugins/LotusSkills/config.yml` and `messages.yml`, then `/lotus reload` (live, no restart).
Bad values log a WARN and fall back safely - the plugin never crashes on config.
Colors: `&` codes and hex `&#RRGGBB` everywhere. Defaults below are the shipped
`config.yml` / `messages.yml` exactly (regenerated 2026-12-30 Tehran).
Defaults are clean/general; a server difficulty preset (e.g. super-easy) is a
LotusCore choice, never baked into these tables. Free farm: no XP/pay caps,
no anti-farm, placed blocks count.

## What Skills owns

7 skills (Mining, Farming, Combat, Foraging, Fishing, Enchanting, Building)
to level 60, daily/weekly delivery quests, 6 jobs (Building has no job),
login streak, Telekinesis, Magnet, and 2 buffs per skill (chance/drop/% only;
potion-effect perks belong to LotusShop). Telekinesis/Magnet have this single
source; other modules must not claim or re-implement them.

## Math (exact, from the shipped defaults)

- Curve: `cumXp(l) = round((20x + 6.75x^2) * 54442 / raw(59))`, x = l-1.
  cum Lv2 = 59, Lv10 = 1,603, Lv30 = 13,804, Lv60 = 54,442 XP per skill.
- Prizes: `prize(l) = round(73 * 1.088024^(l-2))` normalised so the lifetime
  sum is exact; Lv2 = 73 Coins, Lv60 = 9,735 Coins, lifetime = 119,504
  Coins/skill, 836,528 across all 7 skills (normal preset, before difficulty
  coins scaling; per-level scaling, then summed).
- Level XP: normalised quadratic, Lv2 = 28, Lv60 = 435, lifetime = 11,037
  Level XP/skill, 77,259 across all 7 (before difficulty levelXp scaling).
- Crate Keys per skill: 1+1+2+2+3+5 = 14 (levels 10/20/30/40/50/60), 98
  across all 7. Keys never difficulty-scale and can never be sold.
  Milestone items per skill: 2x Golden Apple (30), 1x Enchanted Golden
  Apple (45), 1x Totem of Undying (60).
- Jobs pay per base skill XP: Miner/Farmer/Lumberjack 3, Hunter/Fisher/
  Enchanter 4 Coins, scaled once by difficulty coins (super-easy x2 pay
  per action; GUI shows the exact per-granted-XP rate = pay x coins /
  skillXp, e.g. Hunter 1.5 super-easy). Daily bonus XP does not earn
  extra job pay (one lever per row, docs/DIFFICULTY-20261231.md).
  XP and job pay continue past Lv60 (MAX); only an overflow guard
  (1,000,000,000 Coins per award) bounds a single grant.
- Quests: daily Easy/Medium/Hard (7-entry pools, rotated by epoch day) +
  weekly (6-entry pool, ISO week). Rewards are in `quests.*` below: Easy
  300-600 Coins + 100 Level XP, Medium 850-2,550 + 250, Hard 2,400-9,000
  + 600 + 1 Crate Key, Weekly 4,350-20,250 + 1,500 + 2 Crate Keys (normal
  base; coins/levelXp difficulty-scaled on collect, keys never scaled).
  Shop-bought items (PDC `lotus:shop_bought`) never count and are never
  taken, so rewards cannot be bought and delivered. Storage slots only;
  worn armor/offhand never count.
- Streak: [200, 300, 450, 650, 900, 1,300, 2,000] Coins by day (last value
  repeats), 7-day cycle = 5,800 base Coins + 1 Crate Key every 7 days +
  3x Golden Apple every 30 days. Coins scale by difficulty; key/item do not.
  The three rewards are independent (zeroing one never swallows the others).
- Buffs at Lv60 (value = min(max, level x per-level), difficulty never
  scales buffs): Mining extra ore drop chance 15% + ore XP +30%; Farming
  extra crop drop chance 15% + saturation +0.6/harvest; Combat damage +12%
  + crit chance 9% (x1.5); Foraging extra log drop chance 15% + apple
  chance 15%; Fishing treasure chance 12% + bonus catch XP +30%;
  Enchanting XP gain +15% + lapis refund chance 15%; Building fall damage
  -30% (hard total fall-reduction cap 75% from all sources, floor enforced
  here) + speed holding a block +12%. One extra-drop proc and one crit proc
  per event (shared EffectClaim with Enchants). Creative/spectator and
  blacklisted worlds get no buffs.
- Magnet radius by total skill level: 25 -> 3, 75 -> 5, 150 -> 7, 300 -> 10
  blocks (sphere; respects item owner + pickup delay by default).
  Telekinesis unlocks at the LotusCore Level threshold and moves block +
  entity drops to the inventory (overflow drops at the player).

## Difficulty preset scaling

Every XP/coin value in this config is the **normal** preset base value. The
LotusCore difficulty preset scales grants at award time - never bake a
preset multiplier into these tables. Scaling points:

- **Skill XP**: scaled by `skillXp` after `xp.multiplier.*`; daily bonus
  percent then applies on the scaled amount. Actionbar shows the final
  amount. Example: super-easy `skillXp` x2.6667 turns a 3 XP log into 8 XP.
- **Skill prizes**: coins by `coins`, Level XP by `levelXp`, per level.
  Roadmap lore and level-up messages show the scaled grant. Keys never scale.
- **Quest rewards**: coins by `coins`, levelXp by `levelXp` on collect;
  GUI lore, complete message and `QuestCompleteEvent` carry scaled amounts.
- **Job pay**: per granted XP, then by `coins` (see Math).
- **Streak coins**: by `coins`; message and quests-GUI lore show scaled.

If LotusCore is absent or older without the difficulty API, multipliers
fall back to 1.0 (normal). Balance-cap shortfalls always warn with the exact
unpaid Coins; messages report coins that actually landed.

## Skill milestone effects (legacy opt-in)

`skills.effects-enabled` defaults to `false`. The old permanent milestone
potion effects (Mining Haste, Farming Regen, Combat Strength, Foraging
Speed, Fishing Water Breathing, Enchanting Night Vision, Building
Resistance at `skills.effect-levels`) duplicate LotusShop perks, and perks
own potion effects. Skill buffs are chance/drop/% only; there is no buff
Haste. Set `skills.effects-enabled: true` only to restore the legacy
effects; `skills.effects.*` / `skills.effect-max-amplifier.*` apply only then.

## GUI slots (54 slots, Paper = Fabric/NeoForge)

- Skills: header 4, skill cards 10/12/14/16 + 20/22/24, Back 45,
  Legend 49, Close 53.
- Roadmap: header skill card 4, levels 10-16/19-25/28-34 (21 per page,
  pages Lv2-22/23-43/44-60, icon count = level), legend samples
  37/39/41/43, Back 45, Previous 47, page 49, Next 51, Close 53.
- Quests: header 4, daily 11/13/15, weekly 31, streak 39, reset 41,
  Back 45, Legend 49, Close 53.
- Jobs: header 4, jobs 20/22/24 + 29/31/33 (custom 7th/8th at 38/42 on
  Paper), Back 45, Legend 49, Close 53.
- Lore standard: SkyBlock shape, every line at most 32 visible chars,
  stat lines with values, blank before the state/click line, click hint
  last (crate-key rarity footer after the blank is the one exception).
  Numbers are comma-grouped and read from live config/difficulty.

## Keys (192 leaf values)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

| Key | Default |
|---|---|
| `config-version` | `1` |
| `features.quests` | `true` |
| `features.jobs` | `true` |
| `features.telekinesis` | `true` |
| `features.magnet` | `true` |
| `features.streak` | `true` |
| `features.xpfb` | `true` |
| `features.gui` | `true` |
| `commands.short-aliases` | `true` |
| `skills.max-level` | `60` |
| `skills.creative-no-xp` | `true` |
| `skills.daily-bonus-enabled` | `true` |
| `skills.effects-enabled` | `false` |
| `skills.effect-ambient` | `true` |
| `skills.effect-particles` | `false` |
| `skills.effect-icon` | `true` |
| `skills.crate-key-material` | `TRIPWIRE_HOOK` |
| `skills.daily-bonus-percent` | `100` |
| `skills.key-counts.10` | `1` |
| `skills.key-counts.20` | `1` |
| `skills.key-counts.30` | `2` |
| `skills.key-counts.40` | `2` |
| `skills.key-counts.50` | `3` |
| `skills.key-counts.60` | `5` |
| `skills.milestone-items.30` | `GOLDEN_APPLE:2` |
| `skills.milestone-items.45` | `ENCHANTED_GOLDEN_APPLE:1` |
| `skills.milestone-items.60` | `TOTEM_OF_UNDYING:1` |
| `skills.effect-levels` | `[10, 30, 60]` |
| `skills.effects.mining` | `FAST_DIGGING` |
| `skills.effects.farming` | `REGENERATION` |
| `skills.effects.combat` | `INCREASE_DAMAGE` |
| `skills.effects.foraging` | `SPEED` |
| `skills.effects.fishing` | `WATER_BREATHING` |
| `skills.effects.enchanting` | `NIGHT_VISION` |
| `skills.effects.building` | `DAMAGE_RESISTANCE` |
| `skills.effect-max-amplifier.farming` | `1` |
| `skills.effect-max-amplifier.building` | `1` |
| `skills.emblems.master` | `30` |
| `skills.emblems.grandmaster` | `45` |
| `skills.emblems.eternal` | `60` |
| `skills.curve.cum-a` | `20` |
| `skills.curve.cum-b` | `6.75` |
| `skills.curve.target-cum-xp` | `54442` |
| `skills.curve.prize-base` | `73` |
| `skills.curve.prize-growth` | `1.088024` |
| `skills.curve.target-lifetime-prize` | `119504` |
| `skills.curve.level-xp-base` | `29` |
| `skills.curve.level-xp-linear` | `2.5` |
| `skills.curve.level-xp-quadratic` | `0.08` |
| `skills.curve.target-lifetime-level-xp` | `11037` |
| `xp.multiplier.global` | `1.0` |
| `xp.multiplier.mining` | `1.0` |
| `xp.multiplier.farming` | `1.0` |
| `xp.multiplier.combat` | `1.0` |
| `xp.multiplier.foraging` | `1.0` |
| `xp.multiplier.fishing` | `1.0` |
| `xp.multiplier.enchanting` | `1.0` |
| `xp.multiplier.building` | `1.0` |
| `xp.overrides` | `{}` |
| `xp.placing` | `{}` |
| `xp.building-per-block` | `1` |
| `xp.fishing-per-catch` | `12` |
| `xp.enchanting-per-level` | `4` |
| `xp.combat-default` | `6` |
| `xp.blocks.mining` | `[22 entries, see config.yml]` |
| `xp.blocks.foraging` | `[18 entries, see config.yml]` |
| `xp.blocks.farming` | `[18 entries, see config.yml]` |
| `xp.mobs` | `[10 entries, see config.yml]` |
| `quests.timezone` | `UTC` |
| `quests.daily.easy` | `[7 entries, see config.yml]` |
| `quests.daily.medium` | `[7 entries, see config.yml]` |
| `quests.daily.hard` | `[7 entries, see config.yml]` |
| `quests.weekly` | `[6 entries, see config.yml]` |
| `jobs.pay-per-xp.miner` | `3` |
| `jobs.pay-per-xp.farmer` | `3` |
| `jobs.pay-per-xp.hunter` | `4` |
| `jobs.pay-per-xp.lumberjack` | `3` |
| `jobs.pay-per-xp.fisher` | `4` |
| `jobs.pay-per-xp.enchanter` | `4` |
| `jobs.definitions` | `{}` |
| `jobs.disabled` | `[]` |
| `telekinesis.world-blacklist` | `[]` |
| `telekinesis.block-drops` | `true` |
| `telekinesis.entity-drops` | `true` |
| `magnet.thresholds` | `[25, 75, 150, 300]` |
| `magnet.radii` | `[3, 5, 7, 10]` |
| `magnet.interval-ticks` | `10` |
| `magnet.pull-items` | `true` |
| `magnet.pull-xp-orbs` | `true` |
| `magnet.respect-owner` | `true` |
| `magnet.respect-pickup-delay` | `true` |
| `magnet.skip-spectators` | `true` |
| `magnet.max-entities-per-player` | `64` |
| `magnet.world-blacklist` | `[]` |
| `xpfb.interval-ticks` | `20` |
| `buffs.enabled` | `true` |
| `buffs.interval-ticks` | `10` |
| `buffs.world-blacklist` | `[]` |
| `buffs.mining.enabled` | `true` |
| `buffs.mining.extra-drop.enabled` | `true` |
| `buffs.mining.extra-drop.per-level` | `0.25` |
| `buffs.mining.extra-drop.max` | `15` |
| `buffs.mining.ore-xp.enabled` | `true` |
| `buffs.mining.ore-xp.per-level` | `0.5` |
| `buffs.mining.ore-xp.max` | `30` |
| `buffs.farming.enabled` | `true` |
| `buffs.farming.extra-drop.enabled` | `true` |
| `buffs.farming.extra-drop.per-level` | `0.25` |
| `buffs.farming.extra-drop.max` | `15` |
| `buffs.farming.saturation.enabled` | `true` |
| `buffs.farming.saturation.per-level` | `0.01` |
| `buffs.farming.saturation.max` | `0.6` |
| `buffs.combat.enabled` | `true` |
| `buffs.combat.apply-to-players` | `true` |
| `buffs.combat.damage.enabled` | `true` |
| `buffs.combat.damage.per-level` | `0.2` |
| `buffs.combat.damage.max` | `12` |
| `buffs.combat.crit.enabled` | `true` |
| `buffs.combat.crit.per-level` | `0.15` |
| `buffs.combat.crit.max` | `9` |
| `buffs.combat.crit.damage-multiplier` | `1.5` |
| `buffs.foraging.enabled` | `true` |
| `buffs.foraging.extra-drop.enabled` | `true` |
| `buffs.foraging.extra-drop.per-level` | `0.25` |
| `buffs.foraging.extra-drop.max` | `15` |
| `buffs.foraging.apple.enabled` | `true` |
| `buffs.foraging.apple.per-level` | `0.25` |
| `buffs.foraging.apple.max` | `15` |
| `buffs.fishing.enabled` | `true` |
| `buffs.fishing.treasure.enabled` | `true` |
| `buffs.fishing.treasure.per-level` | `0.2` |
| `buffs.fishing.treasure.max` | `12` |
| `buffs.fishing.treasure.items` | `[7 entries, see config.yml]` |
| `buffs.fishing.catch-xp.enabled` | `true` |
| `buffs.fishing.catch-xp.per-level` | `0.5` |
| `buffs.fishing.catch-xp.max` | `30` |
| `buffs.enchanting.enabled` | `true` |
| `buffs.enchanting.xp-gain.enabled` | `true` |
| `buffs.enchanting.xp-gain.per-level` | `0.25` |
| `buffs.enchanting.xp-gain.max` | `15` |
| `buffs.enchanting.lapis-refund.enabled` | `true` |
| `buffs.enchanting.lapis-refund.per-level` | `0.25` |
| `buffs.enchanting.lapis-refund.max` | `15` |
| `buffs.building.enabled` | `true` |
| `buffs.building.fall-damage.enabled` | `true` |
| `buffs.building.fall-damage.per-level` | `0.5` |
| `buffs.building.fall-damage.max` | `30` |
| `buffs.building.block-speed.enabled` | `true` |
| `buffs.building.block-speed.per-level` | `0.2` |
| `buffs.building.block-speed.max` | `12` |
| `gui.titles.skills` | `&d&l✦ SKILLS ✦` |
| `gui.titles.roadmap` | `{color}&l✦ {skill} &7Page {page}/{pages}` |
| `gui.titles.quests` | `&6&l✦ QUESTS ✦` |
| `gui.titles.jobs` | `&a&l✦ JOBS ✦` |
| `gui.materials.filler` | `BLACK_STAINED_GLASS_PANE` |
| `gui.materials.checker` | `GRAY_STAINED_GLASS_PANE` |
| `gui.materials.corner` | `PURPLE_STAINED_GLASS_PANE` |
| `gui.materials.header` | `ENCHANTED_BOOK` |
| `gui.materials.legend` | `BOOK` |
| `gui.materials.streak` | `GOLDEN_APPLE` |
| `gui.materials.reset` | `CLOCK` |
| `gui.materials.quest-easy` | `LIME_CONCRETE` |
| `gui.materials.quest-medium` | `YELLOW_CONCRETE` |
| `gui.materials.quest-hard` | `RED_CONCRETE` |
| `gui.materials.quest-ready` | `ORANGE_CONCRETE` |
| `gui.materials.quest-claimed` | `LIME_CONCRETE` |
| `gui.materials.quest-weekly` | `PURPLE_CONCRETE` |
| `gui.materials.roadmap-claimed` | `EMERALD` |
| `gui.materials.roadmap-next` | `GOLD_BLOCK` |
| `gui.materials.roadmap-locked` | `COAL` |
| `gui.materials.roadmap-milestone` | `NETHER_STAR` |
| `gui.materials.roadmap-milestone-claimed` | `EMERALD_BLOCK` |
| `gui.skill-icons.mining` | `DIAMOND_PICKAXE` |
| `gui.skill-icons.farming` | `WHEAT` |
| `gui.skill-icons.combat` | `DIAMOND_SWORD` |
| `gui.skill-icons.foraging` | `OAK_LOG` |
| `gui.skill-icons.fishing` | `FISHING_ROD` |
| `gui.skill-icons.enchanting` | `ENCHANTING_TABLE` |
| `gui.skill-icons.building` | `BRICKS` |
| `gui.sounds.open.sound` | `UI_BUTTON_CLICK` |
| `gui.sounds.open.volume` | `0.6` |
| `gui.sounds.open.pitch` | `1.2` |
| `gui.sounds.click.sound` | `UI_BUTTON_CLICK` |
| `gui.sounds.click.volume` | `0.6` |
| `gui.sounds.click.pitch` | `1.2` |
| `gui.sounds.level-up.sound` | `ENTITY_PLAYER_LEVELUP` |
| `gui.sounds.level-up.volume` | `0.8` |
| `gui.sounds.level-up.pitch` | `1.2` |
| `gui.sounds.quest-complete.sound` | `ENTITY_PLAYER_LEVELUP` |
| `gui.sounds.quest-complete.volume` | `0.7` |
| `gui.sounds.quest-complete.pitch` | `1.4` |
| `gui.sounds.job.sound` | `UI_BUTTON_CLICK` |
| `gui.sounds.job.volume` | `0.6` |
| `gui.sounds.job.pitch` | `1.0` |
| `streak.rewards` | `[7 entries, see config.yml]` |
| `streak.key-every-days` | `7` |
| `streak.item-every-days` | `30` |
| `streak.item` | `GOLDEN_APPLE` |
| `streak.item-amount` | `3` |

Legacy keys still read when present: `skills.key-levels` (only when
`skills.key-counts` is absent; the old default list upgrades to the
escalating table) and `skills.crate-key-name` (overrides messages.yml
`crate-key-name`). Nav materials/text (Back/Previous ARROW, page BOOK,
Next SPECTRAL_ARROW, Close BARRIER) are standard in code and have no
config/message keys. Empty `magnet.world-blacklist` /
`buffs.world-blacklist` mean "same as `telekinesis.world-blacklist`".
`xp.overrides.<skill>.<MATERIAL>` wins over every `xp.blocks.*` list.

## Message keys (131)

- `player-only`
- `no-permission`
- `feature-disabled`
- `toggle-usage`
- `toggle-state`
- `toggle-on`
- `toggle-off`
- `telekinesis-locked-extra`
- `level-up`
- `level-up-key`
- `level-up-item`
- `emblem-master`
- `emblem-grandmaster`
- `emblem-eternal`
- `daily-bonus-actionbar`
- `xpfb-entry`
- `xpfb-separator`
- `xpfb-max`
- `streak-reward`
- `streak-reward-key`
- `streak-reward-item`
- `quest-already-claimed`
- `quest-not-enough`
- `quest-save-failed`
- `purse-clamped`
- `quest-complete`
- `quest-complete-keys`
- `job-joined`
- `job-left`
- `crate-key-name`
- `crate-key-lore`
- `gui-filler-name`
- `gui-skill-name`
- `gui-skill-lore`
- `gui-skill-click`
- `gui-total-lore`
- `gui-header-name`
- `gui-header-lore`
- `gui-skills-legend-lore`
- `gui-how-lore`
- `gui-telekinesis-state-on`
- `gui-telekinesis-state-off`
- `gui-telekinesis-state-locked`
- `gui-quests-header-name`
- `gui-quests-header-lore`
- `gui-jobs-header-name`
- `gui-jobs-header-lore`
- `gui-roadmap-name`
- `gui-roadmap-lore`
- `gui-roadmap-key-line`
- `gui-roadmap-item-line`
- `gui-quest-key-line`
- `gui-roadmap-emblem-line`
- `gui-roadmap-claimed`
- `gui-roadmap-next`
- `gui-roadmap-locked`
- `gui-roadmap-legend-claimed-lore`
- `gui-roadmap-legend-next-lore`
- `gui-roadmap-legend-locked-lore`
- `gui-roadmap-legend-milestone-name`
- `gui-roadmap-legend-milestone-lore`
- `gui-roadmap-needs`
- `gui-quest-easy-name`
- `gui-quest-medium-name`
- `gui-quest-hard-name`
- `gui-quest-weekly-name`
- `gui-quest-lore`
- `gui-quest-state-claimed`
- `gui-quest-state-ready`
- `gui-quest-state-locked`
- `gui-streak-name`
- `gui-streak-lore`
- `gui-streak-key-line`
- `gui-streak-item-line`
- `gui-quests-legend-lore`
- `gui-jobs-legend-lore`
- `gui-reset-name`
- `gui-reset-lore`
- `gui-job-name`
- `gui-job-lore`
- `gui-job-join`
- `gui-job-leave`
- `alias-disabled`
- `skills-info`
- `streak-info`
- `admin-help`
- `admin-set-usage`
- `admin-unknown-player`
- `admin-unknown-skill`
- `admin-bad-amount`
- `admin-set-done-noprizes`
- `admin-set-done-prizes`
- `admin-prizes-online-only`
- `prize-summary-header`
- `admin-summary-player`
- `prize-summary-skill`
- `prize-summary-coins`
- `prize-summary-level-xp`
- `prize-summary-items`
- `prize-summary-item-key`
- `prize-summary-milestone-items`
- `prize-summary-emblem`
- `prize-summary-effect`
- `buffs-usage`
- `buffs-header`
- `buffs-line`
- `buffs-set-global`
- `buffs-set-skill`
- `gui-buff-lore`
- `gui-buff-next`
- `gui-buff-max`
- `gui-buffs-disabled`
- `gui-buff-off`
- `gui-buff-mining-1`
- `gui-buff-mining-2`
- `gui-buff-farming-1`
- `gui-buff-farming-2`
- `gui-buff-combat-1`
- `gui-buff-combat-2`
- `gui-buff-foraging-1`
- `gui-buff-foraging-2`
- `gui-buff-fishing-1`
- `gui-buff-fishing-2`
- `gui-buff-enchanting-1`
- `gui-buff-enchanting-2`
- `gui-buff-building-1`
- `gui-buff-building-2`
- `admin-reset-done`
- `admin-key-done`
- `admin-key-received`
- `admin-reloaded`

## Commands and permissions

Primary form `/lotus <sub>` via the LotusCore router: `skills`, `quests`,
`jobs`, `streak`, `telekinesis`, `magnet`, `xpfb`. Short aliases
(`/skills`, ...) run the same executor; `commands.short-aliases: false`
disables only the short forms. With an older LotusCore without the router,
short forms stay on regardless. `/lotus skills info` prints the total level.

Player commands need `lotus.skills.use` (default `true`) plus the granular
node `lotus.skills.<sub>` (default `true`): skills/quests/jobs/streak/xpfb/
telekinesis/magnet. GUI clicks re-check `lotus.skills.use`.

Admin needs `lotus.skills.admin` (default `op`, grants use + every granular
admin node) plus `lotus.skills.admin.<action>` (default `op`):
set/add/reset/key/reload/buffs. Works from console:

- `/lotus skills admin set <player> <skill> <level> [noprizes]` - set level,
  grants all crossed prizes by default (coins/Level XP/keys/items,
  difficulty-scaled per level); `noprizes` skips granting, claimed still moves
- `/lotus skills admin add <player> <skill> <xp> [noprizes]` - add raw XP,
  grants crossed prizes by default
- `/lotus skills admin reset <player> [skill]` - XP back to Level 1; the
  claimed high-water mark is kept, so re-earning never pays prizes twice
- `/lotus skills admin key give <player> [amount]` - Crate Keys 1-64, online only
- `/lotus skills admin reload`
- `/lotus skills buffs [on|off|<skill> on|off]` - buff toggles, saved to
  config and reloaded live (Paper; mod parity pending, see below)

Targets may be offline when LotusCore knows the name, except key give and a
prize grant crossing a Crate Key/milestone-item level (refused, nothing
changed). Placeholders for Core's PlaceholderAPI expansion:
`skill_<skill>` (level), `skill_<skill>_xp` / `_xp_into` / `_xp_needed` /
`_progress` (raw) and `_xp_formatted` / `_xp_into_formatted` /
`_xp_needed_formatted` (comma-grouped), `total_skill`, `streak`, `job`,
`magnet_radius`, `telekinesis`, `magnet`, `xpfb`, `skill_max`.

## Known mod drift (Fabric/NeoForge, honest)

The mod reads the one-file suite config (see Fabric/NeoForge surface
below): XP tables/multipliers, quest pools and `quests.timezone`, job
pay/disabled, buff toggles/values, magnet/telekinesis/xpfb settings and
world blacklists are live on the mod. Custom jobs remain Paper-only.
Mod Level XP grants/lore show base values; whether the mod Core scales
Level XP inside its add call still needs coordinator verification - if it
does not, mod prize/quest Level XP is unscaled vs Paper. Mod ore/catch XP
buffs apply inside a short XP scope window instead of Paper's exact event,
so unrelated XP inside that window can also be boosted. No in-game
screenshot proof yet for either side.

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
