# Lotus screenshots — shot list

Exact shots for the flagship listing (`listings/lotus.md`) and the seven module listings. Nothing here uploads anything; this is the capture plan for launch.

## Capture setup

- Server: Paper Modern (1.20.5 – 26.4.1), all 7 modules installed from the same tier and release, LotusCore included.
- Preset: join as op, run `/lotus setup`, pick **SkyBlock** so every system is on, including crates and gambling.
- Player state for GUI shots: survival mode, a balance that makes prices readable (`/lotus eco give <yourname> 50000`), and some progress so cards do not all read level 1 (`/lotus skills admin set <yourname> mining 10`).
- Client: vanilla client, vanilla resource pack, GUI scale set so every lore line is readable in the captured frame, F3 debug off, chat cleared before each shot.
- Frame: 1920x1080 PNG. For GUI shots, capture the open GUI with the game visible behind it; do not crop the GUI title or the bottom row.
- World shots: daytime, clear weather, no other players' names or private server addresses in frame.
- File names: `lotus-01-menu.png`, `lotus-02-setup.png`, and so on in flagship order below. Module listings reuse the same files; do not recapture per listing.
- Caption rule: caption names the GUI and the command that opens it, for example `Skills menu — /lotus skills`. No comparison claims, no ranking claims.

## Flagship order (listings/lotus.md)

| # | File | Exact command / action | What must be visible |
|---|---|---|---|
| 1 | `lotus-01-menu.png` | `/menu` | Menu hub with purse, Level and module cards; every installed module card in colour, none gray |
| 2 | `lotus-02-setup.png` | `/lotus setup` (as op) | Preset wizard with Casual, SkyBlock, Hardcore, Minimal and Custom cards |
| 3 | `lotus-03-skills.png` | `/lotus skills` | 7 skill cards with levels and progress |
| 4 | `lotus-04-quests.png` | `/lotus quests` | Daily Easy, Medium and Hard cards plus the weekly quest card |
| 5 | `lotus-05-shop.png` | `/lotus shop`, then open one category | Category items with Coin prices and the Level discount in lore |
| 6 | `lotus-06-enchants.png` | Hold a diamond sword, run `/lotus enchants` | Enchants GUI for the held item, with rarity and Coin plus XP-level costs |
| 7 | `lotus-07-crate.png` | `/lotus chance admin key give <yourname> 1 rare`, then `/lotus crate` | Crate hub with Common, Rare, Epic, Legendary, Mythic and Divine tiers |
| 8 | `lotus-08-lobby.png` | `/lotus lobby` | Lobby spawn, hologram text and NPC ring in one frame |
| 9 | `lotus-09-pets.png` | `/lotus pets` | Pet cards with Coin prices and owned or active state |
| 10 | `lotus-10-sidebar-tab.png` | Stand in the lobby, hold Tab | Fabric-style sidebar (date, ⏣ world, Purse, Level, Rank, Players, Ping, Objective/Daily, /lotus menu footer) and tab list |

## Module shots

### LotusCore — listings/lotuscore.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-01-menu.png` | `/menu` | Purse, Level and module cards |
| `lotus-02-setup.png` | `/lotus setup` (as op) | The five preset cards |
| `lotus-core-level.png` | `/level` | Level roadmap GUI with progress and next prize |
| `lotus-core-balance.png` | `/balance`, then `/lotus version` | Balance line and suite version with installed modules in chat |

### LotusSkills — listings/lotusskills.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-03-skills.png` | `/lotus skills` | 7 skill cards with levels |
| `lotus-skills-roadmap.png` | `/lotus skills`, click the Mining card | Prize roadmap page for one skill |
| `lotus-04-quests.png` | `/lotus quests` | Daily and weekly quest cards with progress |
| `lotus-skills-jobs.png` | `/lotus jobs` | Miner, Farmer, Hunter, Lumberjack, Fisher and Enchanter job cards |

### LotusShop — listings/lotusshop.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-05-shop.png` | `/lotus shop`, then open one category | Item prices and Level discount lore |
| `lotus-shop-sell.png` | `/lotus sell` | Sell box GUI |
| `lotus-shop-perks.png` | `/lotus perks` | Perk cards with tiers and Coin prices |
| `lotus-shop-backpack.png` | `/lotus backpack` | Backpack rows, with a few items stored |

### LotusWorld — listings/lotusworld.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-08-lobby.png` | `/lotus lobby` | Lobby, hologram text and NPC ring |
| `lotus-world-lobby-setup.png` | `/lotus lobby setup` (as op) | Lobby setup wizard GUI |
| `lotus-10-sidebar-tab.png` | Stand in the lobby, hold Tab | Sidebar and tab list with Level, rank, purse and ping |
| `lotus-world-boss.png` | `/lotus boss` in an open area | Lotus boss with health bar and nearby players |
| `lotus-world-claim.png` | `/lotus claim pos1`, walk 15 blocks, `/lotus claim pos2`, `/lotus claim buy`, then `/lotus claim info` | Claim info output for the bought claim |

### LotusEnchants — listings/lotusenchants.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-06-enchants.png` | Hold a diamond sword, run `/lotus enchants` | Enchant cards with rarity, tier and cost |
| `lotus-enchants-ultimates.png` | `/lotus enchants`, open the ultimates view | Ultimate enchants with tiers I to III |
| `lotus-enchants-item.png` | Buy an enchant in `/lotus enchants`, close, hover the sword in inventory | Item lore names only: blue enchant pairs, bold pink Ultimate, blank, count-rarity footer (no Stats block) |
| `lotus-enchants-list.png` | `/lotus enchants list` | The 28-enchant list in chat |

### LotusChance — listings/lotuschance.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-07-crate.png` | `/lotus chance admin key give <yourname> 1 rare`, then `/lotus crate` | Six crate tiers with key counts |
| `lotus-chance-gamble.png` | `/lotus gamble` | Coin Flip, Dice, Slots, Roulette and Jackpot cards with chances shown |
| `lotus-chance-open.png` | `/lotus crate`, open the Rare crate with the key | Crate opening result and reward line |

### LotusPets — listings/lotuspets.md

| File | Exact command / action | What must be visible |
|---|---|---|
| `lotus-09-pets.png` | `/lotus pets` | Pet cards with Coin prices and owned or active state |
| `lotus-pets-called.png` | Buy the wolf in `/lotus pets` (3,000 Coins), close the GUI | Called wolf standing next to the player in the lobby |

## Check before using any shot

- GUI title, every lore line and the bottom row are readable at listing size.
- No gray module cards in the flagship menu shot; gray means a module was missing during capture.
- No private server address, player names you do not have permission to show, or chat from other players.
- Prices, levels and balances in frame match the shipped 0.1 config defaults, apart from the balance and skill level set in Capture setup.
- The shot shows the shipped GUI as players see it: no edited text, no added arrows or labels on the image.
