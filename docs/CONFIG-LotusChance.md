# LotusChance configuration

Edit `plugins/LotusChance/config.yml` and `messages.yml`, then `/lotus chance admin reload` (live, no restart).
Bad values log `WARN <key> ... using default` and fall back safely - the plugin never crashes on config.
Colors: `&` codes and hex `&#RRGGBB` everywhere.

Split out of LotusShop: on first enable, the `crate`, `crates`, `gamble`, feature/blacklist and GUI sections migrate from `plugins/LotusShop/config.yml` (messages likewise), `chance.db` moves over, and pending crate rewards import from `shop.db`. The boss (config, cooldowns, `/lotus boss`) is in LotusWorld; with LotusChance installed its top damage dealer also gets a Common Crate Key (`boss.crate-key-each: true` in LotusWorld config = each qualified fighter). Migration imports only rows LotusChance does not have yet; LotusShop files are left untouched. Before any migration write to an existing `config.yml`/`messages.yml`, the file is copied to a timestamped `config.yml.bak-<yyyyMMdd-HHmmss>` backup beside it (never overwritten); if the backup cannot be made, the write is skipped. Data writes queue on one bounded async writer (1024 pending, WAL, `synchronous=NORMAL`): the main thread never waits on disk, state saves coalesce per player, and a full queue refuses a new bet/crate open before any Coins or keys move. The queue drains on disable.

## Difficulty multipliers

Crate coin rewards are **normal-preset base values** scaled by the LotusCore difficulty `coins` multiplier at roll time; item rewards and `item-value` are unscaled. The LotusShop Coin Boost perk adds on top when LotusShop is installed (0 without it). Gambling bets and payouts are **never** scaled and Coin Boost never applies. A positive base amount never scales to 0 (floor 1); a configured 0 stays 0.

## Keys (148 leaf values)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

| Key | Default |
|---|---|
| `config-version` | `1` |
| `commands.short-aliases` | `True` |
| `features.crate` | `True` |
| `features.gamble` | `True` |
| `world-blacklists.crate` | `list of 0` |
| `world-blacklists.gamble` | `list of 0` |
| `gui.titles.crate` | `'&d&l✦ LOTUS CRATE ✦'` |
| `gui.titles.crate-anim` | `'&d&l✦ LOTUS CRATE ✦'` |
| `gui.titles.crate-result` | `'&d&l✦ LOTUS CRATE ✦'` |
| `gui.titles.gamble` | `'&c&l✦ GAMBLE ✦'` |
| `gui.filler.border` | `'BLACK_STAINED_GLASS_PANE'` |
| `gui.filler.checker` | `'GRAY_STAINED_GLASS_PANE'` |
| `gui.filler.corner` | `'PURPLE_STAINED_GLASS_PANE'` |
| `gui.filler.name` | `' '` |
| `gui.sounds.click.sound` | `'UI_BUTTON_CLICK'` |
| `gui.sounds.click.volume` | `0.6` |
| `gui.sounds.click.pitch` | `1.2` |
| `gui.sounds.buy.sound` | `'ENTITY_EXPERIENCE_ORB_PICKUP'` |
| `gui.sounds.buy.volume` | `0.7` |
| `gui.sounds.buy.pitch` | `1.4` |
| `gui.sounds.crate-spin.sound` | `'UI_BUTTON_CLICK'` |
| `gui.sounds.crate-spin.volume` | `0.6` |
| `gui.sounds.crate-spin.pitch` | `1.0` |
| `gui.sounds.crate-win.sound` | `'ENTITY_PLAYER_LEVELUP'` |
| `gui.sounds.crate-win.volume` | `0.8` |
| `gui.sounds.crate-win.pitch` | `1.2` |
| `gui.sounds.crate-plain.sound` | `'UI_BUTTON_CLICK'` |
| `gui.sounds.crate-plain.volume` | `0.6` |
| `gui.sounds.crate-plain.pitch` | `0.9` |
| `gui.sounds.gamble-win.sound` | `'ENTITY_PLAYER_LEVELUP'` |
| `gui.sounds.gamble-win.volume` | `0.8` |
| `gui.sounds.gamble-win.pitch` | `1.2` |
| `gui.sounds.gamble-lose.sound` | `'ENTITY_VILLAGER_NO'` |
| `gui.sounds.gamble-lose.volume` | `0.7` |
| `gui.sounds.gamble-lose.pitch` | `1.0` |
| `gui.sounds.error.sound` | `'ENTITY_VILLAGER_NO'` |
| `gui.sounds.error.volume` | `0.7` |
| `gui.sounds.error.pitch` | `1.0` |
| `gui.click-cooldown-ms` | `300` |
| `gui.back.name` | `'&e← Back to {destination}'` |
| `gui.back.lore` | `list of 1` |
| `gui.purse.name` | `'&6&lPurse'` |
| `gui.purse.lore` | `list of 2` |
| `gui.crate.center-material` | `'ENDER_CHEST'` |
| `gui.crate.center-name` | `'&d&l✦ LOTUS CRATE ✦'` |
| `gui.crate.loot-lore` | `list of 3` |
| `gui.crate.open-material` | `'EMERALD'` |
| `gui.crate.open-disabled-material` | `'RED_STAINED_GLASS_PANE'` |
| `gui.crate.open-name` | `'&a&lOpen Crate'` |
| `gui.crate.open-lore` | `list of 3` |
| `gui.crate.open-again-name` | `'&a&lOpen Again'` |
| `gui.crate.no-keys-name` | `'&c&lNo Crate Keys'` |
| `gui.crate.no-keys-lore` | `list of 2` |
| `gui.crate.won-line` | `'&a✔ YOU WON'` |
| `gui.crate.won-lore` | `list of 5` |
| `gui.crate.plain-line` | `'&7Result'` |
| `gui.crate.plain-lore` | `list of 5` |
| `gui.crate.rolling-line` | `'&7Rolling...'` |
| `gui.crate.close-name` | `'&c✖ Close'` |
| `gui.crate.close-lore` | `list of 1` |
| `crate.animation.steps` | `10` |
| `crate.animation.period-ticks` | `4` |
| `crate.auto-reopen` | `False` |
| `crate.auto-reopen-delay-ticks` | `60` |
| `crate.key.material` | `'TRIPWIRE_HOOK'` |
| `crate.key.name` | `'&d&lCrate Key'` |
| `crate.key.lore` | `list of 2` |
| `crate.loot` | `list of 8` |
| `crates.enabled` | `True` |
| `crates.duplicate-protection` | `True` |
| `crates.upgrade-cost` | `4` |
| `crates.downgrade-yield` | `3` |
| `crates.key-price-multiplier` | `1.08` |
| `crates.key-prices.common` | `0` |
| `crates.key-prices.rare` | `0` |
| `crates.key-prices.epic` | `0` |
| `crates.key-prices.legendary` | `0` |
| `crates.key-prices.mythic` | `0` |
| `crates.key-prices.divine` | `0` |
| `crates.tiers.common.enabled` | `True` |
| `crates.tiers.common.name` | `'&f&lCommon Crate'` |
| `crates.tiers.common.icon` | `'CHEST'` |
| `crates.tiers.common.pity-threshold` | `30` |
| `crates.tiers.common.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.common.key.name` | `'&f&lCommon Crate Key'` |
| `crates.tiers.rare.enabled` | `True` |
| `crates.tiers.rare.name` | `'&9&lRare Crate'` |
| `crates.tiers.rare.icon` | `'BLUE_SHULKER_BOX'` |
| `crates.tiers.rare.pity-threshold` | `30` |
| `crates.tiers.rare.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.rare.key.name` | `'&9&lRare Crate Key'` |
| `crates.tiers.epic.enabled` | `True` |
| `crates.tiers.epic.name` | `'&5&lEpic Crate'` |
| `crates.tiers.epic.icon` | `'PURPLE_SHULKER_BOX'` |
| `crates.tiers.epic.pity-threshold` | `25` |
| `crates.tiers.epic.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.epic.key.name` | `'&5&lEpic Crate Key'` |
| `crates.tiers.legendary.enabled` | `True` |
| `crates.tiers.legendary.name` | `'&6&lLegendary Crate'` |
| `crates.tiers.legendary.icon` | `'ORANGE_SHULKER_BOX'` |
| `crates.tiers.legendary.pity-threshold` | `20` |
| `crates.tiers.legendary.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.legendary.key.name` | `'&6&lLegendary Crate Key'` |
| `crates.tiers.mythic.enabled` | `True` |
| `crates.tiers.mythic.name` | `'&d&lMythic Crate'` |
| `crates.tiers.mythic.icon` | `'MAGENTA_SHULKER_BOX'` |
| `crates.tiers.mythic.pity-threshold` | `15` |
| `crates.tiers.mythic.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.mythic.key.name` | `'&d&lMythic Crate Key'` |
| `crates.tiers.divine.enabled` | `True` |
| `crates.tiers.divine.name` | `'&b&lDivine Crate'` |
| `crates.tiers.divine.icon` | `'BEACON'` |
| `crates.tiers.divine.pity-threshold` | `12` |
| `crates.tiers.divine.key.material` | `'TRIPWIRE_HOOK'` |
| `crates.tiers.divine.key.name` | `'&b&lDivine Crate Key'` |
| `gamble.enabled` | `True` |
| `gamble.world-blacklist` | `list of 0` |
| `gamble.daily-loss-limit` | `50000` |
| `gamble.daily-wager-limit` | `250000` |
| `gamble.bet-presets` | `list of 13` |
| `gamble.bet-presets-percent` | `list of 5` |
| `gamble.wealth-tiers` | `list of 8` |
| `gamble.animation.steps` | `10` |
| `gamble.animation.period-ticks` | `4` |
| `gamble.jackpot.seed` | `1000` |
| `gamble.coinflip-streak-protection` | `8` |
| `gamble.games.coinflip.enabled` | `True` |
| `gamble.games.coinflip.min-bet` | `100` |
| `gamble.games.coinflip.max-bet` | `10000` |
| `gamble.games.coinflip.cooldown-seconds` | `3` |
| `gamble.games.dice.enabled` | `True` |
| `gamble.games.dice.min-bet` | `100` |
| `gamble.games.dice.max-bet` | `10000` |
| `gamble.games.dice.cooldown-seconds` | `3` |
| `gamble.games.slots.enabled` | `True` |
| `gamble.games.slots.min-bet` | `100` |
| `gamble.games.slots.max-bet` | `10000` |
| `gamble.games.slots.cooldown-seconds` | `3` |
| `gamble.games.roulette.enabled` | `True` |
| `gamble.games.roulette.min-bet` | `100` |
| `gamble.games.roulette.max-bet` | `10000` |
| `gamble.games.roulette.cooldown-seconds` | `3` |
| `gamble.games.jackpot.enabled` | `True` |
| `gamble.games.jackpot.min-bet` | `500` |
| `gamble.games.jackpot.max-bet` | `10000` |
| `gamble.games.jackpot.cooldown-seconds` | `3` |
| `responsible-play.reality-check-every-plays` | `50` |
| `responsible-play.limit-warning-percent` | `80` |

## Message keys (49)

- `prefix`
- `not-enough`
- `crate-won`
- `crate-cancelled`
- `crate-pending-none`
- `crate-pending-broken`
- `crate-pending-coins`
- `crate-empty`
- `crate-key-unplaceable`
- `already-opening`
- `player-only`
- `feature-disabled`
- `world-blocked`
- `no-permission`
- `reloaded`
- `alias-disabled`
- `admin-usage`
- `admin-unknown-player`
- `admin-bad-amount`
- `admin-key-done`
- `admin-key-received`
- `admin-reset-done`
- `crate-no-tier-key`
- `crate-pity`
- `crate-key-upgraded`
- `crate-key-downgraded`
- `crate-key-exchange-short`
- `gamble-won`
- `gamble-refunded`
- `gamble-lost`
- `gamble-pending`
- `gamble-game-disabled`
- `gamble-bad-bet`
- `gamble-cooldown`
- `gamble-daily-wager-limit`
- `gamble-daily-limit`
- `gamble-payout-pending`
- `gamble-max-balance`
- `gamble-unavailable`
- `admin-gamble-done`
- `admin-jackpot-done`
- `storage-unavailable`
- `crate-key-bought`
- `crate-result`
- `reality-check`
- `limit-warning`
- `crate-bulk-header`
- `crate-bulk-line`
- `crate-bulk-total`


## Tiered crates and gambling

`/lotus crate` opens the tier hub: Common, Rare, Epic, Legendary,
Mythic, Divine. Common loot is the `crate.loot` table and legacy
Crate Keys count as Common keys (no key loss on upgrade; existing
servers keep their own `crate.loot`). Other tiers use built-in
tables unless `crates.tiers.<id>.loot` overrides them (same entry
format, chances should sum to 100). A tier can be turned off with
`crates.tiers.<id>.enabled: false`: its card shows disabled,
open/buy/exchange-into are refused, and owned keys are kept.

High variance, weak/long pity, exact math. Every tier: 80% small,
12% rare, 5% epic, 2% legendary, 0.9% mythic, 0.1% jackpot entry
(about 140x tier Average prize); rare-or-better is 20%. Defaults at normal
preset, Average prize (pity-adjusted Average prize, pity threshold, key price):
Common 1,496.25 (1,497.58, 30, 1,620), Rare 4,643.5 (4,647.67,
30, 5,020), Epic 14,812.5 (14,853.21, 25, 16,050), Legendary
46,499.5 (46,894.74, 20, 50,650), Mythic 147,105 (151,027.94,
15, 163,120), Divine 470,898.125 (496,311.37, 12, 536,020).
Key price = ceil(`crates.key-price-multiplier` x pity Average prize / 10) x
10, default multiplier 1.08, so price is always above average
return (92.443% Common, 92.543-92.592% other tiers; about 92.6% Average return) and expected buy-open-sell profit is
negative; per-tier floors in `crates.key-prices`. Shift-click
buys, opens and exchanges x10 (all-or-nothing, one deduction).

Pity: after threshold-1 consecutive non-rare opens in a tier, the
next open is guaranteed rare-or-better (0 = off). Duplicate
protection (`crates.duplicate-protection`): a duplicate item part
converts to Coins at exactly its item value, so the Average prize is unchanged.
Exchange: `crates.upgrade-cost` lower keys -> 1 higher key, 1
higher key -> `crates.downgrade-yield` lower keys; both lose Average prize
at every step (checked at coin x1 and x3.5, base and
pity-adjusted; downgrade yield is clamped below upgrade cost).

`/lotus gamble` (node `lotus.chance.gamble`, default true) is
in-game Coins only: no real money, no purchases, no cash-out.
High variance: most plays lose the whole bet. Exact defaults,
shown per bet in the GUI: Coin Flip true 50/50 pays x1.90 (base Average return 95%; with default
streak protection 95.098%, house keep 4.902%); Dice exactly 7 or any double, win 6/36 = 16.667% pays
x5.70 (Average return 95%); Slots triples only, pairs pay 0, x3/x8/x30/x300,
P(any win) 10%, P(Lotus x300) 0.1% (Average return 94.8%); Roulette pick 7, 13 or 21 in the GUI, win 1/37 = 2.703% pays x35 (Average return 94.595%); Jackpot win 1%,
95% of each bet feeds the progressive pool, winner takes the
pool plus their own contribution and it reseeds
(`gamble.jackpot.seed`; live one-bet Average return shown on the card;
long-run Average return = 95% + seed x 1% / bet, so 97% at a 500 bet and
95.1% at 10,000 with the default seed). Per game:
`gamble.games.<id>.enabled/min-bet/max-bet/cooldown-seconds`, live
admin toggle `/lotus chance admin gamble <game> on|off`
(persisted, wins over config), `/lotus chance admin jackpot set
<amount>`, `/lotus chance admin reset <player> gamble` clears
stats/daily (a funded bet still settles once). Personal stats
show realized return %. Bets are journaled in `chance.db` before
the animation and settle exactly once on animation end, GUI
close, quit, join recovery or disable. `gamble.daily-loss-limit`
and `gamble.daily-wager-limit` refuse a bet that could push
today's net loss or wagered total past the limit (0 = off and
scaling never re-enables it; open bets count). Wealth scaling,
every game: max bet = balance/10 (100M balance -> 10M max,
roulette included), daily loss limit = wealth/2, daily wager
limit = 5*wealth/2, where daily-limit wealth = balance + today's
net loss + open-bet exposure, so losing today never shrinks
today's limit under recorded usage. `gamble.wealth-tiers` is a
floor with the same ratios; on load the tiers and both preset
lists merge with the built-in scale, so an old live config stuck
at max-bet 1M rises in memory (file untouched, custom higher
rows kept). Hub presets cap at the smallest effective max across
games and the selected bet clamps into each game's range on open,
so presets place in every game. Daily Limits lore shows exact
used/limit and left/over amounts with the percent capped at 100. Placeholders: `crate_keys`, `crate_keys_<tier>`,
`crate_pity_<tier>`, `crate_pending`, `jackpot_pool`,
`gamble_net`, `gamble_daily_loss`.

## Odds disclosure and responsible play

GUI numbers are computed from the live config tables and the
shared ChanceMath constants (multipliers, slot weights), not
retyped per card. Lore lines are kept to 32 visible characters
or less at default values; custom lore templates are shown as
written. Each loot entry and gamble game shows its chance
as % plus 1-in-X (0.1% = 1 in 1,000; 35% = 1 in 2.9). Each crate
tier card shows the profit-hit chance (P(value > key price); 20%
= 1 in 5 on every default tier at normal preset), the median
return (half of opens return this or less; Common 375 Coins),
the expected house keep per 100 opens (100 x (key price - pity
Average prize); Common about 12,242 Coins), Average prize,
Average return and house keep. Gamble cards show win %,
1-in-X, Average return and house keep per bet. Lore uses
plain words only (Average return/prize, Balance, Level). Old lore
templates that omit `{one-in}` / `{profit-hit}` get the odds
lines appended automatically, so disclosure survives upgrades.

Animation is honest: crate spin frames sample the same weighted
distribution as the real roll (a 0.1% jackpot icon appears in
about 0.1% of frames, not 1 in 8), and coin-flip frames are a
true 50/50. Celebration is
honest too: YOU WON and the level-up sound (`gui.sounds.crate-win`
/ `gamble-win`) fire only on a real profit (crate value > key
price, gamble payout > bet); otherwise the result is a plain
Result / YOU LOST with the neutral `crate-plain` / `gamble-lose`
sound. Shift-open x10 keeps working (no autoplay) and its summary
shows the batch net against the key prices.

Session net (crates + gamble, crate net = value - key price)
shows in both hubs, on tier/result pages and in stats, next to
net today (persisted per day in `chance.db`). Crate opens per
tier and in total show in the hub; gamble stats show realized
Average return (returned / wagered) and net today. Every
`responsible-play.reality-check-every-plays` plays (default 50,
0 = off, crates + gamble combined, bulk opens count) a chat
reality check summarises session and today net. At
`responsible-play.limit-warning-percent` (default 80, 0 = off)
of a daily loss/wager limit, the Daily Limits lore warns and one
chat warning per day per limit is sent.

## Commands and permissions

Primary form `/lotus <sub>` via the LotusCore router: `crate`, `gamble`; admin under `/lotus chance admin ...`. Short aliases (`/crate`, `/gamble`, `/lotuschance`) run the same executor; `commands.short-aliases: false` disables only the short forms.

Player commands need `lotus.chance.use` plus `lotus.chance.crate`
(crate) or `lotus.chance.gamble` (gambling), all default `true`.
Admin needs `lotus.chance.admin` (default `op`, also grants use +
crate + gamble) and works from console; granular admin nodes:
`lotus.chance.admin.key/gamble/jackpot/crate/reset/reload`.
Full table: `docs/PERMISSIONS.md`.

## Fabric/NeoForge parity and known drift

The mod shares the same math, odds disclosure, pity thresholds,
daily limits, reality check, jackpot pool-plus-contribution and
profit-only celebration, and auto-collects pending crate items
on hub/tier open like Paper (no Stats/Collect hub buttons).
Now read live on the mod (2026-12-30 Tehran): `crate.loot` and
`crates.tiers.<id>.loot` overrides with Paper validation and
fallback semantics (absent = built-in table; Common present but
all-invalid = tier disabled; Rare+ present but all-invalid =
built-in fallback), GUI titles/text (`gui.titles.*`, `gui.crate.*`,
merged `gui.filler/back/purse`), GUI sounds (`gui.sounds.*`), tier
name/icon/key material/key name, crate auto-reopen, key lore,
`gamble.wealth-tiers` (tier values are floors under the smooth
wealth formula; a daily limit of 0 stays off), and the world
blacklists (`world-blacklists.crate/gamble`,
`gamble.world-blacklist`). Remaining drift: bought-key scaling
snapshot is Paper-only (the mod tracks paid keys in aggregate);
coin-flip loss streak persists on the mod and is in-memory on
Paper (resets on restart); the gamble hub purse `{discount}`
placeholder renders 0 on the mod.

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
