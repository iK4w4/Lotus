# LotusEnchants config

Files: `plugins/LotusEnchants/config.yml` and `messages.yml`.
Reload live with `/lotus enchants admin reload` (or `/lotus reload`).
Bad values never crash the plugin: the console WARN names the key and
the default that was used. Text supports `&` colours and `&#RRGGBB` hex.

## How buying works

Hold gear, run `/lotus enchants`. One card per enchant that applies to
the item. Left-click buys the next tier (sequential: I, then II, ...),
right-click removes the whole enchant for a partial refund.

Price of tier `t`: `coins = rarity coins × t(t+1)/2 × cost-multiplier`,
then scaled by the LotusCore difficulty `shopPrice` multiplier;
`xp-levels = rarity xp-levels × t` (vanilla levels, never scaled).
Tier multipliers: I ×1, II ×3, III ×6, IV ×10, V ×15.

| Rarity | Coins (base) | XP levels (base) | Tier V purchase |
|---|---|---|---|
| Common | 100 | 1 | 1,500 Coins + 5 levels |
| Uncommon | 250 | 2 | 3,750 Coins + 10 levels |
| Rare | 600 | 3 | 9,000 Coins + 15 levels |
| Epic | 1,500 | 5 | 22,500 Coins + 25 levels |
| Legendary | 3,000 | 8 | 45,000 Coins + 40 levels |
| Ultimate | 10,000 | 15 | tier III: 60,000 Coins + 45 levels |

Removal refunds `costs.refund-percent` (default 50) of the summed tier
prices at today's config/difficulty in Coins, plus the same percent
of the minimum XP points those tier level-costs could have cost
(paid as XP points, never levels, so removing at a high level cannot
amplify XP). Validation caps the percent at 90, so buy → remove can
never profit.

## The 28 enchants

Strength is the per-tier effect value (`enchants.<id>.strength`).

| Enchant | Rarity | Tiers | Applies | Effect (default strength) |
|---|---|---|---|---|
| Lifesteal | Rare | I–V | Weapon | Heal 0.5% of melee damage per tier (cap `effects.lifesteal-cap`) |
| Critical | Rare | I–V | Weapon | 4% chance per tier for +50% damage |
| First Strike | Uncommon | I–V | Weapon | +20% first-hit damage per tier |
| Giant Killer | Rare | I–V | Weapon | +0.25% per tier per 1% target max-health advantage (capped) |
| Execute | Uncommon | I–V | Weapon | +8% per tier scaled by target missing health |
| Thunderlord | Epic | I–V | Weapon | Every 3rd hit: lightning + 2 damage per tier |
| Venom | Uncommon | I–V | Weapon | Poison level I/II/III (tier I/II/III+), 3s per tier |
| Experience | Common | I–V | Weapon/tool | +20% XP per tier from kills and mined blocks |
| Scavenger | Common | I–V | Weapon | 2 Coins per tier per mob kill (difficulty `coins` scaled) |
| Looting+ | Epic | I–V | Weapon | 10% chance per tier to duplicate one mob drop stack |
| Ultimate Soul Eater | Ultimate | I–III | Weapon | Kill charges next hit: 10% of victim max health per tier (capped) |
| Ultimate Chimera | Ultimate | I–III | Weapon | +2% damage per tier per other Lotus enchant on the weapon (cap 30%) |
| Ultimate Combo | Ultimate | I–III | Weapon | +3% damage per tier per consecutive-hit stack (max 10 stacks) |
| Ultimate Fatal Tempo | Ultimate | I–III | Weapon | Hits stack +4% attack speed per tier (max 5 stacks, decay after 4s) |
| Ultimate Inferno | Ultimate | I–III | Weapon | Every 5th hit ignites nearby enemies (radius 4) for 2s per tier |
| Ultimate Swarm | Ultimate | I–III | Weapon | +2% damage per tier per nearby mob (max 10 mobs, cap 60%) |
| Ultimate One For All | Ultimate | I–III | Weapon | +50% damage per tier; blocks every other Lotus enchant on the weapon |
| Fortune Soul | Epic | I–V | Tool | 8% chance per tier to duplicate one block drop stack |
| Replenish | Rare | I | Hoe | Harvested mature crops replant, consuming one seed |
| Growth | Rare | I–V | Armor | +1 max health per tier per piece |
| Protection+ | Epic | I–V | Armor | −1.5% damage taken per tier per piece (total cap 60%) |
| Feather Falling+ | Uncommon | I–V | Boots | −10% fall damage per tier: I 10, II 20, III 30, IV 40, V 50 |
| Depth Strider+ | Uncommon | I–V | Boots | +6% swim velocity/s per tier (horizontal, every 20t) |
| Sugar Rush | Rare | I–V | Boots | Speed while sprinting (I–II Speed I, III–IV II, V III) |
| Thorns+ | Legendary | I–V | Armor | Reflect 1% of melee damage taken per tier per piece (total cap 25%) |
| Ultimate Wisdom | Ultimate | I–III | Armor | +10% XP gained per tier per piece (total cap 100%) |
| Ultimate Legion | Ultimate | I–III | Armor | +1% damage dealt per tier per piece per nearby player (max 5 players, cap 15%) |
| Ultimate Last Stand | Ultimate | I–III | Armor | −5% damage taken per tier per piece at ≤40% HP (total cap 40%) |

Conflicts (never on one item): First Strike ↔ Execute,
Lifesteal ↔ Venom, Critical ↔ Combo. **Only one ultimate per
item**, enforced on GUI buy, anvil merge and join migration.
One For All blocks every other enchant on its item.
`limits.max-normal-enchants-per-item` (default 8) caps NORMAL enchants per item; the one ultimate slot is separate and always fits on top (SkyBlock). Legacy `limits.max-enchants-per-item` still read.
Normal enchants tier I–V; ultimates tier I–III. The GUI Ultimate
tab shows the 7 weapon ultimates on a weapon and the 3 armor
ultimates on armor; armor ultimates also appear in the Armor tab
(boots: Growth, Protection+, Thorns+, Feather Falling+, Depth
Strider+, Sugar Rush, Wisdom, Legion, Last Stand).

## Fall-damage cap (75% total)

Total fall-damage reduction from **all Lotus sources combined** —
Feather Falling+ (this module) + Building buff (LotusSkills, up to
−30%) + Fall Guard perk (LotusShop, 50/75/100%) — is hard-capped at
**75%**. Sources combine multiplicatively (each cuts what the previous
left), then the cap applies: at least 25% of the fall damage always
lands. This fixes Fall Guard III full fall immunity when combined
with the other sources. `effects.fall-reduction-cap-percent` can lower
the cap; validation refuses values above 75. Lobby fall protection and Second Wind cancels are not overridden.
The floor is measured against the original BASE damage, so vanilla
Feather Falling and Resistance count inside the 75% total: at least
25% of the unmodified fall always lands.

For other plugins: `EnchantMath.combinedFallReductionPercent(feather,
building, fallGuard)` is the shared formula,
`EnchantsService.featherFallingPercent(player)` is this module's
contribution, and `%lotus_feather_falling_percent%` exposes it.

## Removed enchants and join migration

Telekinesis and Magnet were removed: LotusSkills owns both
(Level 6 Telekinesis unlock; Magnet radius from total skill
level). Bank was removed: it duplicated the LotusShop Keeper
perk's death-XP retention; Thorns+ replaces it. Wisdom and Combo
moved to ultimate (I–III).

On join (storage + armor + offhand; ender-chest items migrate on
a later join once carried), carried gear and books are migrated:

- Telekinesis/Magnet/Bank strip with a **full** refund of the
  summed tier Coin cost at the rarity they were sold at
  (Telekinesis I = 250, Magnet V = 8,750, Bank V = 105,000 Coins
  at default bases), difficulty-scaled once. An old config's
  `enchants.telekinesis/magnet/bank.cost-multiplier` keys are
  still read for the refund basis.
- Wisdom/Combo tiers above III clamp to III; excess tiers refund
  full at the old rarity (Wisdom V→III = 37,500, Combo V→III =
  15,000 Coins at default bases).
- Extra ultimates on one item strip with a full refund; the
  ultimate with the highest summed refund-basis value stays.
- Legacy conflict pairs (First Strike/Execute, Lifesteal/Venom,
  Critical/Combo) strip the cheaper with a full refund; normal
  enchants over `limits.max-normal-enchants-per-item` strip the
  cheapest excess the same way.
- A book with nothing surviving is removed and refunded per book
  in the stack; gear refunds once per stack.
- Payment happens before any item is touched. If the economy
  refuses (e.g. max balance), nothing changes, the player is told
  the exact pending amount, and the next join retries. The
  player message states the exact Coins refunded.

Removing an enchant in the GUI pays the partial Coin refund
(`costs.refund-percent`, default 50) **before** stripping, so a
paid enchant can never refund 0 Coins because payment was
blocked; if payment is refused the enchant stays. Example:
Growth V removal refunds exactly 10,500 Coins + 562 XP points at
defaults (Rare total 600×(1+3+6+10+15)=21,000 Coins; 50% of 1,125
minimum points for tier costs 3/6/9/12/15 levels:
27+102+207+324+465=1,125). Ultimate I–III total is exactly
100,000 Coins (10,000×(1+3+6)) + 15/30/45 levels in sequence
(315+1,395+4,020=5,730 XP points minimum). Stacked gear must be unstacked first: one price never
enchants a stack and one refund never strips one.

## XP sanity caps

Hard caps, not configurable: Wisdom total bonus max +100%
(`effects.wisdom-cap-percent` is clamped to at most 100),
Experience/Wisdom final XP amount max **20,000 per event**, the
remove-refund XP points are exact (refund XP is never boosted
by Wisdom or any other XP multiplier, on Paper or the mod ports), and
buying floors the level at 0.
These are sanity bounds on rates, nothing more. Combined maximum
kill-XP rate at defaults is multiplicative: Experience V 2x ×
XP Boost perk 1.8x × Enchanting buff 1.15x × Wisdom full set 2x
= **8.28x**.

## Item lore

SkyBlock-style block appended after foreign lore (full standard:
`docs/LORE-STANDARD.md`), names only: blue enchant pairs (at
most 28 visible chars per line, wider pairs split), the
Ultimate bold pink on its own line, blank, bold footer in
the item-rarity colour (for example `MYTHIC AXE`). There is
no Stats block on the item; the full exact stats live on the
Enchants GUI cards and enchant books. Items still carrying
the retired Stats block are cleaned by the rebuild below.
Item rarity is earned by enchant count: 1-2 Rare, 3-4 Epic,
5-7 Legendary, 8+ Mythic; Ultimate counts 2 with an Epic floor.
The item name recolours to the rarity (custom rename text
preserved, restored when the last enchant is removed).
GUI cards: pips, plain effect, cost, click action, refund lines
(percent of total paid, Coins back, XP points back), footer
`Rarity · Category`. Ultimate enchants appear ONLY in the
Ultimate tab. Scavenger lore shows live difficulty-scaled Coins.
Lore rebuild is idempotent: all old Lotus lines are stripped
anywhere first (duplicated footers clean up), foreign lore is
kept, existing items relore on join, inventory open and click.
Books keep book lore.

## Modularity

LotusEnchants is optional. Removing its jar leaves item PDC and
lore as inert vanilla item data — harmless, ignored by every
other module, nothing breaks. No other module hard-depends on
LotusEnchants (all depend only on LotusCore); the Core menu
renders the Enchants card gray with an install hint when the jar
is absent. Reinstalling the jar reactivates the enchants on the
items exactly as stored.

## Items, books, anvil, grindstone

Enchants live in the item's PersistentDataContainer (`lotus:enchants`,
e.g. `lifesteal:3,critical:2`); the lore block is a rendering
tracked in `lotus:enchants_lore` PDC. Renaming an item keeps its
enchants; editing lore cannot create them.

Admin books (`/lotus enchants admin give <player> <enchant> <tier>`,
alias `/lotus enchants book <player> <enchant> <tier>`)
apply in an anvil for `costs.anvil-xp-levels-per-enchant` XP levels
per enchant gained/upgraded, added to the vanilla repair/rename
cost. Book lore shows the exact effect + `Rarity • Category`. Gear + gear and book + book merge the same way
(higher tier wins; a conflicting or no-gain merge is refused so
nothing is eaten for nothing; book + gear never transfers enchants
back into a book). Weapon enchants apply to swords, axes, trident,
mace and spears. Crafting with enchanted gear is refused.
Grindstone strips Lotus enchants with the vanilla ones (a Lotus book becomes a plain book with no Lotus name/lore/mark), no refund
(Paper servers; on Classic the grindstone event may not exist
and Lotus enchants stay — the console says so at startup).

## Admin

`/lotus enchants admin toggle <enchant> [on|off]` writes
`enchants.<id>.enabled` to config.yml and reloads (note: Bukkit
rewrites the file, comments are lost — same as other Lotus toggles).
Disabled enchants stay on existing items but their effects stop and
they cannot be bought or anvil-applied. `admin reload` re-reads
config + messages. Permissions: `lotus.enchants.use` (default true; children
`lotus.enchants.enchants`, `lotus.enchants.list`),
`lotus.enchants.admin` (default op; children
`lotus.enchants.admin.toggle/give/reload` plus use); use/admin
are children of the Core `lotus.player` / `lotus.admin` parents.

Admin edits: `/lotus config get|set enchants <path> [value]` (scalar values, validated, saved, module reloaded). Align GUI filler to `docs/GUI-STANDARD.md`: black border, gray uniform inner, purple corners only.

## Fabric / NeoForge parity

Same catalogue, prices, lore shape, category tabs
(Weapon 10 / Tool 12 / Armor 14 / Ultimate 16, header 4,
Legend 49, Back 45, Close 53), buy/remove refunds, anvil
full-or-cancel merge, grindstone strip and `effects.*` tuning
keys are read live. Known drift: no join migration and no
crafting refusal on the mod side (Paper only); mod GUI title is
`gui.titles.enchants` in the one-file suite config, other GUI/message
text is built in; world blacklist and the
all-sources fall/damage floor guards are Paper-only (mod caps
its own Protection+/Last Stand/Feather Falling+ totals).

## Config keys (all, 158 leaves)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

Every leaf key in `config.yml` with its default.
Per-enchant rows repeat for all 28 enchants.

- `config-version` = `1`
- `commands.short-aliases` = `true`
- `features.gui` = `true`
- `features.effects` = `true`
- `features.anvil` = `true`
- `features.grindstone` = `true`
- `features.books` = `true`
- `features.list` = `true`
- `costs.common` = `{coins: 100,   xp-levels: 1}`
- `costs.uncommon` = `{coins: 250,   xp-levels: 2}`
- `costs.rare` = `{coins: 600,  xp-levels: 3}`
- `costs.epic` = `{coins: 1500,  xp-levels: 5}`
- `costs.legendary` = `{coins: 3000, xp-levels: 8}`
- `costs.ultimate` = `{coins: 10000, xp-levels: 15}`
- `costs.refund-percent` = `50`
- `costs.anvil-xp-levels-per-enchant` = `2`
- `limits.max-normal-enchants-per-item` = `8`
- `enchants.<id>.enabled` / `.strength` / `.cost-multiplier` (all 28)
- `effects.lifesteal-cap` = `4.0               # max health healed per hit`
- `effects.critical-bonus-percent` = `50       # extra damage when Critical rolls`
- `effects.first-strike-window-seconds` = `10  # no hit on target for this long = first strike again`
- `effects.giant-killer-cap-percent` = `100`
- `effects.thunderlord-hits` = `3              # strike on every Nth hit`
- `effects.thunderlord-cooldown-seconds` = `2`
- `effects.combo-window-seconds` = `4`
- `effects.combo-max-stacks` = `10`
- `effects.soul-eater-cap` = `40               # max charged bonus damage`
- `effects.protection-cap-percent` = `60       # Protection+ total over all pieces`
- `effects.wisdom-cap-percent` = `100          # Wisdom total over all pieces (hard max 100 = 2x XP)`
- `effects.thorns-plus-cap-percent` = `25      # Thorns+ total reflect over all pieces`
- `effects.chimera-cap-percent` = `30          # Chimera total bonus cap`
- `effects.legion-radius` = `10                # blocks counted for Legion players`
- `effects.legion-max-players` = `5            # players counted at most`
- `effects.legion-cap-percent` = `15           # Legion total bonus cap`
- `effects.last-stand-health-percent` = `40    # Last Stand active at/below this HP %`
- `effects.last-stand-cap-percent` = `40       # Last Stand total reduction cap`
- `effects.fatal-tempo-max-stacks` = `5`
- `effects.fatal-tempo-window-seconds` = `4     # stacks decay after this long`
- `effects.inferno-hits` = `5                  # proc on every Nth hit`
- `effects.inferno-radius` = `4                # AoE ignite radius`
- `effects.inferno-cooldown-seconds` = `3`
- `effects.swarm-radius` = `8                  # blocks counted for Swarm mobs`
- `effects.swarm-max-mobs` = `10               # mobs counted at most`
- `effects.swarm-cap-percent` = `60            # Swarm total bonus cap`
- `effects.fall-reduction-cap-percent` = `75`
- `effects.damage-reduction-cap-percent` = `75`
- `effects.armor-interval-ticks` = `20         # Growth / Sugar Rush / Depth Strider+ refresh`
- `effects.scavenger-on-players` = `false      # pay Scavenger Coins for player kills too`
- `effects.looting-plus-on-players` = `false   # duplicate a player-death drop stack too`
- `effects.world-blacklist` = `[]              # worlds where enchant effects do nothing`
- `gui.title` = `"&d&l✦ ENCHANTS ✦"`
- `gui.filler` = `BLACK_STAINED_GLASS_PANE   # border`
- `gui.checker` = `GRAY_STAINED_GLASS_PANE   # uniform inner fill`
- `gui.corner` = `PURPLE_STAINED_GLASS_PANE  # four corners only`
- `gui.accent` = `GRAY_STAINED_GLASS_PANE    # separators between tabs`
- `gui.header` = `ENCHANTING_TABLE           # empty-tab card icon`
- `gui.disabled` = `GRAY_DYE                 # locked (disabled) enchant icon`
- `gui.sounds.open` = `{sound: BLOCK_ENCHANTMENT_TABLE_USE, volume: 0.8, pitch: 1.0}`
- `gui.sounds.buy` = `{sound: ENTITY_PLAYER_LEVELUP, volume: 0.8, pitch: 1.2}`
- `gui.sounds.remove` = `{sound: BLOCK_GRINDSTONE_USE, volume: 0.8, pitch: 1.0}`
- `gui.sounds.denied` = `{sound: ENTITY_VILLAGER_NO, volume: 0.8, pitch: 1.0}`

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
