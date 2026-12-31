# LotusShop configuration

Edit `plugins/LotusShop/config.yml` and `messages.yml`, then `/lotus reload` (live, no restart).
Bad values log `WARN <key> ... using default` and fall back safely - the plugin never crashes on config.
Colors: `&` codes and hex `&#RRGGBB` everywhere. Placeholders in messages/GUI: `{player} {coins} {level}` plus module keys below.
GUI lore lines wrap at 32 visible characters (SkyBlock card width); numbers are comma-grouped.

## Difficulty multipliers

All prices/rewards in this config are **normal-preset base values**. The LotusCore difficulty preset scales them at use time; changing the preset needs no edit here. If Core has no difficulty API (older Core) or returns none, every multiplier falls back to **1.0**.

- **Shop item prices** x `shopPrice`, then the total discount (level discount + Shop Discount perk, hard cap 20%): `total = scale(price, shopPrice) x amount x (1 - discount)`. Category lore, the struck-through "was" price and quantity totals all show the effective price. 39 shop entries in 5 categories (Food 4, Blocks 6, Materials 12 incl. 3 custom XP bottles, Tools 11, Rare 6).
- **XP bottles**: vanilla bottle 56 Coins; Grand 500 XP / 750 Coins, Titanic 2,500 XP / 3,000 Coins, Colossal 6,000 XP / 6,000 Coins (normal base, 1.5/1.2/1 Coins per XP; scaled by difficulty shop-price: super-easy 563/2,250/4,500, hard 938/3,750/7,500; lore shows exact price + rate). Custom bottles pay exact XP points on right-click or `/lotus xp` (XP Boost never multiplies them) and never sell.
- **Mob money** pay per mob and the window cap x `coins` (super-easy x2: cap `7000 -> 14000` per 20-minute window; Coin Boost pays above the cap). The actionbar shows the scaled pay; `mob_money_cap` / `mob_money_remaining` placeholders are scaled too. 34 mob prices.
- **Sell payouts** x `coins` multiplier + Coin Boost perk, then capped per unit at the safe price (below), so super-easy sell income cannot outrun the buy price. Perks and backpack unlock prices are never scaled.
- Crates and gambling live in LotusChance (`docs/CONFIG-LotusChance.md`); pets live in LotusPets (`docs/CONFIG-LotusPets.md`); the boss lives in LotusWorld (`docs/CONFIG-LotusWorld.md`). First enable of those modules migrates the old crate/gamble/pet/boss sections from this file automatically (boss cooldowns too; this file is left untouched as the migration source); edit the boss in `plugins/LotusWorld/config.yml`, not here. The LotusShop Coin Boost perk still adds on top of the LotusWorld boss pool when both are installed (optional read).
- **Arbitrage audit** runs on effective buy prices: `sell x 1.35 < effectiveBuy x 0.80` (configured market/discount percents, worst case discount 20% + market +35%). Default worst base ratio is iron ingot `23 x 1.35 / (40 x 0.80) = 0.9703125`. Loop items log a WARN and their sell payout is capped at the safe unit price `floor(effectiveBuy x 0.80 / 1.35)`. The audit re-runs on reload and automatically when the difficulty preset changes.
- **Shop-bought items** are tagged `lotus:shop_bought=1` (BYTE) on give. LotusSkills quests ignore tagged stacks, and sell paths always skip them (no buy->sell loop); `/worth` reports them as not sellable. The tag propagates through crafting, smithing, anvil, grindstone, smelting, brewing, stonecutting, villager trading and placed-block drops, so transformed bought items still cannot be sold or quest-delivered.
- **Balance cap**: sell paths refuse a payout that would clamp at the LotusCore max balance (100T default) instead of taking items for a partial payout; mob money counts only the landed share against its window cap.
- A positive base amount never scales to 0 (floor 1); a configured 0 stays 0.

## Keys (161 leaf values)

Count formula (2026-12-30 Tehran, counted programmatically from the shipped file): one leaf per scalar; a list counts once as a whole; flow-map entries count per entry; an empty list counts once.

| Key | Default |
|---|---|
| `config-version` | `1` |
| `commands.short-aliases` | `True` |
| `features.shop` | `True` |
| `features.sellall` | `True` |
| `features.mobmoney` | `True` |
| `features.perks` | `True` |
| `features.backpack` | `True` |
| `world-blacklists.shop` | `list of 0` |
| `world-blacklists.sellall` | `list of 0` |
| `world-blacklists.mobmoney` | `list of 0` |
| `world-blacklists.perks` | `list of 0` |
| `world-blacklists.backpack` | `list of 0` |
| `gui.titles.shop` | `'&d&l✦ LOTUS SHOP ✦'` |
| `gui.titles.category` | `'{category}'` |
| `gui.titles.quantity` | `'&5&lBuy {item}'` |
| `gui.titles.perks` | `'&d&l✦ PERKS ✦'` |
| `gui.titles.perks-category` | `'&d&l✦ PERKS ✦ &7{category}'` |
| `gui.titles.sell` | `'&d&l✦ SELL ✦'` |
| `gui.titles.backpack` | `'&d&l✦ BACKPACK ✦ &7{slots} slots'` |
| `gui.filler.border` | `'BLACK_STAINED_GLASS_PANE'` |
| `gui.filler.checker` | `'GRAY_STAINED_GLASS_PANE'` |
| `gui.filler.corner` | `'PURPLE_STAINED_GLASS_PANE'` |
| `gui.filler.locked` | `'GRAY_STAINED_GLASS_PANE'` |
| `gui.filler.name` | `' '` |
| `gui.sounds.click.sound` | `'UI_BUTTON_CLICK'` |
| `gui.sounds.click.volume` | `0.6` |
| `gui.sounds.click.pitch` | `1.2` |
| `gui.sounds.buy.sound` | `'ENTITY_EXPERIENCE_ORB_PICKUP'` |
| `gui.sounds.buy.volume` | `0.7` |
| `gui.sounds.buy.pitch` | `1.4` |
| `gui.sounds.sell.sound` | `'ENTITY_EXPERIENCE_ORB_PICKUP'` |
| `gui.sounds.sell.volume` | `0.7` |
| `gui.sounds.sell.pitch` | `1.2` |
| `gui.sounds.perk.sound` | `'ENTITY_PLAYER_LEVELUP'` |
| `gui.sounds.perk.volume` | `0.7` |
| `gui.sounds.perk.pitch` | `1.4` |
| `gui.sounds.error.sound` | `'ENTITY_VILLAGER_NO'` |
| `gui.sounds.error.volume` | `0.7` |
| `gui.sounds.error.pitch` | `1.0` |
| `gui.click-cooldown-ms` | `300` |
| `gui.category-lore` | `list of 2` |
| `gui.quantity-lore` | `list of 2` |
| `gui.back.name` | `'&e← Back to {destination}'` |
| `gui.back.lore` | `list of 1` |
| `gui.purse.name` | `'&6&lPurse'` |
| `gui.purse.lore` | `list of 1` |
| `gui.sell.confirm-name` | `'&a&lConfirm Sell'` |
| `gui.sell.info-name` | `'&6&lSell Box'` |
| `gui.locked.name` | `'&c✖ Locked'` |
| `gui.locked.lore` | `list of 1` |
| `gui.unlock.name` | `'&a&lUnlock {slots} slots'` |
| `gui.unlock.lore` | `list of 2` |
| `shop.quantities` | `list of 5` |
| `shop.audit.market-boost-percent` | `35` |
| `shop.audit.max-discount-percent` | `20` |
| `shop.categories.food.name` | `'&6&lFood'` |
| `shop.categories.food.icon` | `'COOKED_BEEF'` |
| `shop.categories.food.items` | `list of 4` |
| `shop.categories.blocks.name` | `'&a&lBlocks'` |
| `shop.categories.blocks.icon` | `'OAK_LOG'` |
| `shop.categories.blocks.items` | `list of 6` |
| `shop.categories.materials.name` | `'&b&lMaterials'` |
| `shop.categories.materials.icon` | `'DIAMOND'` |
| `shop.categories.materials.items` | `list of 12` |
| `shop.categories.tools.name` | `'&e&lTools'` |
| `shop.categories.tools.icon` | `'IRON_PICKAXE'` |
| `shop.categories.tools.items` | `list of 11` |
| `shop.categories.rare.name` | `'&d&lRare'` |
| `shop.categories.rare.icon` | `'NETHERITE_INGOT'` |
| `shop.categories.rare.items` | `list of 6` |
| `sell.skip-named-items` | `True` |
| `sell.skip-enchanted-items` | `False` |
| `sell.sellall-include-gear` | `False` |
| `sell.fallback.enabled` | `True` |
| `sell.fallback.multiplier` | `1.0` |
| `sell.fallback.values` | `{}` |
| `sell.durability.enabled` | `True` |
| `sell.durability.min-fraction` | `0.1` |
| `sell.enchant-bonus.percent-per-level` | `5.0` |
| `sell.enchant-bonus.max-percent` | `100.0` |
| `sell.prices.ROTTEN_FLESH` | `2` |
| `sell.prices.BONE` | `3` |
| `sell.prices.STRING` | `3` |
| `sell.prices.GUNPOWDER` | `8` |
| `sell.prices.SPIDER_EYE` | `6` |
| `sell.prices.SLIME_BALL` | `12` |
| `sell.prices.MAGMA_CREAM` | `15` |
| `sell.prices.GHAST_TEAR` | `40` |
| `sell.prices.PRISMARINE_SHARD` | `10` |
| `sell.prices.PRISMARINE_CRYSTALS` | `12` |
| `sell.prices.BLAZE_POWDER` | `20` |
| `sell.prices.NETHER_WART` | `4` |
| `sell.prices.WHEAT` | `3` |
| `sell.prices.CARROT` | `3` |
| `sell.prices.POTATO` | `3` |
| `sell.prices.SUGAR_CANE` | `3` |
| `sell.prices.OAK_LOG` | `3` |
| `sell.prices.COBBLESTONE` | `1` |
| `sell.prices.GLASS` | `2` |
| `sell.prices.TORCH` | `1` |
| `sell.prices.BREAD` | `3` |
| `sell.prices.COOKED_BEEF` | `9` |
| `sell.prices.GOLDEN_CARROT` | `23` |
| `sell.prices.GOLDEN_APPLE` | `340` |
| `sell.prices.COAL` | `4` |
| `sell.prices.IRON_INGOT` | `23` |
| `sell.prices.GOLD_INGOT` | `47` |
| `sell.prices.DIAMOND` | `280` |
| `sell.prices.EMERALD` | `190` |
| `sell.prices.REDSTONE` | `6` |
| `sell.prices.OBSIDIAN` | `18` |
| `sell.prices.ENDER_PEARL` | `34` |
| `sell.prices.BLAZE_ROD` | `45` |
| `sell.prices.SHULKER_SHELL` | `750` |
| `sell.prices.NETHERITE_INGOT` | `5625` |
| `mob-money.enabled` | `True` |
| `mob-money.cap-coins` | `7000` |
| `mob-money.window-minutes` | `20` |
| `mob-money.spawner-blacklist` | `True` |
| `mob-money.prices.ZOMBIE` | `23` |
| `mob-money.prices.HUSK` | `23` |
| `mob-money.prices.DROWNED` | `27` |
| `mob-money.prices.ZOMBIE_VILLAGER` | `27` |
| `mob-money.prices.SKELETON` | `23` |
| `mob-money.prices.STRAY` | `27` |
| `mob-money.prices.SPIDER` | `23` |
| `mob-money.prices.CAVE_SPIDER` | `30` |
| `mob-money.prices.CREEPER` | `45` |
| `mob-money.prices.SLIME` | `15` |
| `mob-money.prices.MAGMA_CUBE` | `23` |
| `mob-money.prices.SILVERFISH` | `15` |
| `mob-money.prices.ENDERMITE` | `22` |
| `mob-money.prices.PHANTOM` | `38` |
| `mob-money.prices.WITCH` | `60` |
| `mob-money.prices.PILLAGER` | `45` |
| `mob-money.prices.VINDICATOR` | `68` |
| `mob-money.prices.EVOKER` | `180` |
| `mob-money.prices.VEX` | `38` |
| `mob-money.prices.RAVAGER` | `375` |
| `mob-money.prices.GUARDIAN` | `68` |
| `mob-money.prices.ELDER_GUARDIAN` | `600` |
| `mob-money.prices.SHULKER` | `90` |
| `mob-money.prices.ENDERMAN` | `57` |
| `mob-money.prices.BLAZE` | `57` |
| `mob-money.prices.GHAST` | `90` |
| `mob-money.prices.WITHER_SKELETON` | `90` |
| `mob-money.prices.HOGLIN` | `45` |
| `mob-money.prices.ZOGLIN` | `53` |
| `mob-money.prices.PIGLIN_BRUTE` | `120` |
| `mob-money.prices.WARDEN` | `3000` |
| `mob-money.prices.WITHER` | `4500` |
| `mob-money.prices.ENDER_DRAGON` | `6000` |
| `perks.effect-caps.max-amplifier` | `4` |
| `perks.config-version` | `3` |
| `perks.second-wind-cooldown-minutes` | `list of 5` |
| `perks.damage-reduction-cap-percent` | `75` |
| `perks.list` | `list of 24` |
| `perks.vampire-heal` | `2.0` |
| `perks.effect-duration-seconds` | `90` |
| `backpack.start-slots` | `9` |
| `backpack.unlocks.18` | `5000` |
| `backpack.unlocks.27` | `10000` |
| `backpack.unlocks.36` | `20000` |

## Message keys (43)

- `prefix`
- `xp-bottle-used`
- `xp-bottle-none`
- `bought`
- `not-enough`
- `no-space`
- `buy-cancelled`
- `sold-all`
- `nothing-to-sell`
- `purse-clamped`
- `purse-full`
- `worth`
- `not-sellable`
- `hold-item`
- `perk-bought`
- `perk-upgraded`
- `perk-maxed`
- `perk-toggled-on`
- `perk-toggled-off`
- `perk-disabled`
- `perk-not-owned`
- `perk-second-wind`
- `perk-keeper`
- `sold-hand`
- `sell-gui-sold`
- `sell-empty`
- `sell-unsellable`
- `sell-returned`
- `sell-journal-returned`
- `sell-usage`
- `backpack-unlocked`
- `backpack-max`
- `backpack-no-price`
- `mob-money`
- `player-only`
- `feature-disabled`
- `world-blocked`
- `no-permission`
- `reloaded`
- `alias-disabled`
- `admin-usage`
- `admin-unknown-player`
- `admin-reset-done`

## Commands and permissions

Primary form `/lotus <sub>` via the LotusCore router: `shop`, `sell`, `sellall`, `worth`, `perks`, `backpack`, `xp`. Short aliases (`/shop`, `/lotusshop`, ...) run the same executor; `commands.short-aliases: false` disables only the short forms. With an older LotusCore without the router, short forms stay on regardless.

Player commands need `lotus.shop.use` (default `true`) plus the granular node (`lotus.shop.shop` / `.sell` / `.sellall` / `.worth` / `.perks` / `.backpack` / `.xp`, all default `true`); revoking either blocks the command. Admin needs `lotus.shop.admin` (default `op`, also grants the use node; granular `lotus.shop.admin.reset` / `.reload`, default `op`) and works from console:

- `/lotus shop admin reset <player> [perks|backpack|all]` - default `all`; backpack reset deletes stored items, no refund
- `/lotus shop admin reload`

Targets may be offline when LotusCore knows the name. Full table: `docs/PERMISSIONS.md`.

## Perks and backpack

- 24 tiered perks I/II/III/IV/V (Leap I..III only: Jump Boost III max), 6 each in Combat/Movement/Survival/Economy. Default price law II = 3x I, III = 8x I, IV = 16x I, V = 32x I; exact totals tier I 155,000 + II 465,000 + III 1,240,000 + IV 2,432,000 + V 4,864,000 = **9,156,000 Coins** to max all 24. Base prices scale by difficulty shop-price (super-easy 0.75, easy 0.9, normal 1, hard 1.25; sink 6,867,000 super-easy / 9,156,000 normal / 11,445,000 hard), no level discount; perks cannot be sold. Left-click buys/upgrades, right-click (or shift-click) toggles an owned perk.
- Hard caps in code (config values clamp to these): potion amplifier 4 = level V (Haste/Luck only; Jump Boost hard-caps at amplifier 2 = level III; `perks.effect-caps.max-amplifier` may lower it, never raise it), XP Boost +80%, Coin Boost +75%, flat Resistance 25%, Might +10%, Dodge 5%, Endurance/Durability Soul 50%, Fall Guard 75% with total fall reduction from all sources capped at 75%, Elytra Guard/Antidote/Keeper/Second Wind 100%, Shop Discount +5% (total discount cap 20%). Same potion effect from several perks: highest level only.
- `perks.damage-reduction-cap-percent` (default 75, hard max 75): total non-fall damage reduction from all Lotus sources never passes this percent of pre-Lotus damage. Poison/Wither are exempt (Antidote owns them). Keep the same value in LotusEnchants; the stricter cap wins.
- Backpack: 9 start slots, unlock 18 for 5,000 / 27 for 10,000 / 36 for 20,000 Coins (not difficulty-scaled). Real storage, any item; locked filler below storage, unlock emerald at slots+4, Back 45, Close 53.

## Sell everything, conversion cap, toggles

- Every obtainable item sells (sell box, `/lotus sell hand`,
  `/lotus sellall`, `/lotus worth`). Value order: `sell.prices.<MATERIAL>`
  (whole Coins, exact override) > `sell.fallback.values.<category>`
  > built-in table (dirt 1, log 3, plank 0.6, wool 3, feather 2,
  flowers 2, raw meat 4, cooked 9, golden apple 340, diamond 280,
  netherite ingot 5625, elytra 28125) > category fallback, fallback
  scaled by `sell.fallback.multiplier` (0..10, `sell.fallback.enabled`
  turns fallback off). Fractional values keep craft loops closed:
  crafted sell <= ingredients sell x 0.95, payout floors.
- Tools/armor scale by durability (`sell.durability.enabled`,
  `sell.durability.min-fraction` 0.10 = broken value). Enchanted gear
  earns `sell.enchant-bonus.percent-per-level` (5) per total enchant
  level, capped at `sell.enchant-bonus.max-percent` (100);
  `sell.skip-enchanted-items: true` restores the old block.
  `sell.sellall-include-gear: false` keeps sellall off gear.
- Never sell: crate keys, shop-bought tagged stacks, any PDC-tagged special (backpack etc.), renamed/lored (`sell.skip-named-items`), filled shulker/bundle (empty it first; contents are never valued or deleted), unobtainable materials.
- Conversion-aware payout cap: payout per unit is capped at
  `floor(cheapest acquisition cost x 0.80 / 1.35)` where acquisition
  cost is the shop buy price OR crafting/smelting from stocked
  ingredients (iron block from 9 ingots, planks from a log, blaze
  powder from a rod, mossy stone brick slab from cobblestone).
  Buy -> craft -> sell profit is <= 0 at every difficulty coins
  multiplier, Coin Boost and level discount. Startup audit logs
  capped conversions.
- Toggles: `features.shop/sellall/mobmoney/perks/backpack`,
  per-perk `enabled` in the perks list.
- GUI filler: `gui.filler.border` black, `gui.filler.checker` gray
  uniform inner fill, `gui.filler.corner` purple corners only.
  See `docs/GUI-STANDARD.md`.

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
