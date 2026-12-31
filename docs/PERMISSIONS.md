# Lotus permissions and commands

Every Lotus command lives under one namespace: **`/lotus <sub> ...`** is the
primary form for the whole suite (Core, Skills, Shop, World, Enchants, Chance, Pets and addons).
Short top-level commands (`/menu`, `/balance`, `/shop`, ...) are only
aliases and can be turned off per module (`commands.short-aliases: false`
in LotusCore config for Core's own; modules own theirs). `/lotus` alone
opens the menu for players and prints help on console. `/lotus help` is
built live from the registered subcommands, grouped player/admin and
filtered by the sender's permissions; an unknown subcommand answers with
a did-you-mean suggestion. Tab-completion is permission-filtered the
same way, so players never see admin subcommands complete. The admin
section of `/lotus help` and `/lotus commands` is shown only to
`lotus.admin`/op senders (or the holder of that entry's own admin
node, e.g. `lotus.shop.admin`); admin usage never leaks to players.

Why a namespace: generic names like `/home`, `/shop` and `/balance`
collide with other plugins (EssentialsX registers ~150 commands, each
with an `e<name>` alias such as `/ehome` for exactly this reason, and
Bukkit's fallback namespace form `/essentials:home` exists because the
plain name cannot be trusted). LuckPerms does the same with `/lp` plus
subcommands (`/lp group admin permission set ...`) instead of dozens of
top-level commands. Lotus follows that model: one name nobody else
claims, everything else underneath, short aliases kept for convenience
only.

## Permission tree (LotusCore plugin.yml)

No permission plugin is required. Bukkit defaults make a fresh server
work: players get everything player-facing, admin is op-only. **No admin
node ever defaults to true.**

| Node | Default | Grants |
|---|---|---|
| `lotus.player` | true | parent of all player nodes below |
| `lotus.use` | true | Core: menu, balance (self), pay, level (self) |
| `lotus.skills.use` | true | LotusSkills player commands |
| `lotus.shop.use` | true | LotusShop player commands |
| `lotus.world.use` | true | LotusWorld player commands |
| `lotus.enchants.use` | true | LotusEnchants player commands |
| `lotus.chance.use` | true | LotusChance player commands (crate) |
| `lotus.chance.gamble` | true | LotusChance gambling GUI |
| `lotus.pets.use` | true | LotusPets player commands |
| `lotus.homes.guest` | true | 1 home (LotusWorld) |
| `lotus.admin` | op | parent of all admin nodes below |
| `lotus.skills.admin` | op | LotusSkills admin |
| `lotus.shop.admin` | op | LotusShop admin |
| `lotus.world.admin` | op | LotusWorld admin and bypasses |
| `lotus.enchants.admin` | op | LotusEnchants admin |
| `lotus.chance.admin` | op | LotusChance admin |
| `lotus.pets.admin` | op | LotusPets admin |
| `lotus.balance.others` | op | `/lotus balance <player>` |
| `lotus.level.others` | op | `/lotus level <player>` |
| `lotus.claim.bypass` | false | build in other players' claims (child of `lotus.admin`) |
| `lotus.rank.guest/member/friend/vip/admin/owner` | false | rank display flags, grant via groups only |

Rank flags default to false on purpose: an undeclared permission passes
for ops in Bukkit, which would make every op display as the highest
rank. Declaring them false means only an explicit grant (LuckPerms
group) counts. Custom ranks in LotusWorld config use
`lotus.rank.<name>`; declare custom names the same way if ops must not
match them.

Renaming `permissions.admin` (or an `.others` node) onto a
default-true player node is refused at load with a WARN and the
safe default kept - it would hand admin to every player. Renaming
to an undeclared node is safe: Bukkit defaults undeclared nodes to
op-only.

Core checks are auditable in one place (`CoreCommands`): menu, balance
self, pay and level self need `lotus.use` (renamable as
`permissions.use`); balance/level of others need the `.others` node or
`lotus.admin`; eco, level set/add, player info, difficulty set and
reload need `lotus.admin` (renamable as `permissions.admin`);
broadcast too. `/lotus difficulty` with no argument is a player view
(mod parity); setting a preset stays admin.

### Granular per-command nodes

Every player command also has its own node, default **true**, child of
its module `.use` node; every admin branch has its own node, default
**op**, child of its module `.admin` node. Both the coarse and the
granular node must pass, so revoking either one blocks the command:
`lotus.menu`, `lotus.balance`, `lotus.pay`, `lotus.level`;
`lotus.admin.eco|player|difficulty|broadcast|reload|config|preset|
setup|features|item|level`;
`lotus.skills.skills|quests|jobs|streak|xpfb|telekinesis|magnet`,
`lotus.skills.admin.set|add|reset|key|buffs|reload`;
`lotus.shop.shop|sell|sellall|worth|perks|backpack|xp`,
`lotus.shop.admin.reset|reload`;
`lotus.world.daily|boss|claim|home|sethome|delhome|tpa|tpaccept|tpdeny|
rtp|rtpback|back|lobby|spawn|rules|commands`,
`lotus.world.admin.setlobby|setsurvival|lobby|npc|claim|home|homes|
delhome|cooldowns|boss|reload`;
`lotus.enchants.enchants|list`, `lotus.enchants.admin.toggle|give|reload`;
`lotus.chance.crate`, `lotus.chance.gamble`,
`lotus.chance.admin.key|gamble|jackpot|crate|reset|reload`;
`lotus.pets.pets|call|buy|recall|dismiss|noise|particles`,
`lotus.pets.admin.reset|reload`.

Admin trees added for mod parity: `/lotus admin eco|level|skills|
broadcast ...`, `/lotus level admin add <player> <xp>` (exact Level
XP), `set <player> <level>`, `reset <player>` (level 1, claimed mark
kept so prizes never pay twice; legacy `/lotus level set|add <player>
<levels>` still works), `/lotus skills info`, `/lotus pets buy <pet>`,
`/lotus crate collect`, `/lotus enchants book <player> <enchant>
<tier>` (admin). `/lotus boss` (LotusWorld, `lotus.world.boss`) opens the Boss GUI (Warden/Wither
summon, pool, key, cooldown); the pool splits by damage, fighters
under 1% of credited damage and bystanders get nothing, and the
Common Crate Key goes to the top fighter only (defaults).

## Admin commands (Core)

| Command | What |
|---|---|
| `/lotus eco give\|take\|set <player> <amount>` | change a balance |
| `/lotus eco reset <player>` | back to `economy.starting-balance` |
| `/lotus level set <player> <level>` | exact start of that level's XP; setting up pays all crossed prizes like natural (claimed-guarded, never twice), summary + one celebration |
| `/lotus level add <player> <levels>` | normal XP path; every crossed level pays its prize (claimed-guarded), summary + one celebration |
| `/lotus player <name> [info]` | coins, level, XP, discount, difficulty, online |
| `/lotus difficulty [preset]` | show table / set preset live |
| `/lotus broadcast <message>` | branded announcement `✦ LOTUS ✦ <message>`, no `[Server]`/`[Rcon]` prefix; console/RCON: `lotus broadcast <message>` |
| `/lotus reload` | reload Core + every Lotus module live |
| `/lotus version` (alias `info`) | Core/API version, difficulty, modules |

## LuckPerms preset groups (optional, one-time)

With LuckPerms installed and `permissions.auto-setup: true` (default),
LotusCore creates these groups once, shortly after first enable, through
the LuckPerms API by reflection (no compile dependency, no download):

| Group | Weight | Prefix | Nodes | Inherits |
|---|---|---|---|---|
| `default` | 10 | - | `lotus.player` | - |
| `member` | 50 | `&a[Member]` | `lotus.rank.member`, `lotus.player` | `default` |
| `admin` | 80 | `&c[Admin]` | `lotus.admin`, `lotus.rank.admin` | `member` |
| `owner` | 100 | `&4&l[OWNER]` | `lotus.admin`, `lotus.rank.owner` | `admin` |

The owner group gets **no wildcard by default** - only the Lotus
admin nodes above, on top of the inherited admin/member/default
chain. Granting `*` (every permission from every plugin) is an
explicit opt-in: set `permissions.owner-wildcard: true` in
`plugins/LotusCore/config.yml` **before** the preset first runs.
An owner group that already exists is never overwritten either
way; change it in LuckPerms directly
(`/lp group owner permission set * true`).

Rules that protect an existing setup:

- A group that already exists is **skipped untouched** - nodes, prefix
  and weight are never overwritten - and the skip is logged. LuckPerms
  always ships a built-in `default` group, so on a stock install
  `default` is skipped and the Bukkit defaults above cover new players
  until you move them into `member` (`/lp user <name> parent set member`).
- After a successful run a marker file
  `plugins/LotusCore/.lp-presets-done` stops it ever running again.
  Delete the marker and restart to re-run (existing groups still skip).
- Without LuckPerms nothing is created and **no marker is written**, so
  installing LuckPerms later still triggers the setup. The same applies
  while `permissions.auto-setup` is false: turning it on and running
  `/lotus reload` (or restarting) triggers it.
- A failure logs a warning, writes no marker, and retries next enable.
  Bukkit defaults keep working either way.

Prefixes are LuckPerms meta; a chat plugin (or LotusWorld's own rank
display) renders them. To revoke a default-true node for one group, set
it explicitly false in LuckPerms, e.g.
`/lp group member permission set lotus.shop.use false`.

## LotusSkills

Player subs (node `lotus.skills.use`, default true): `/lotus skills`,
`/lotus quests`, `/lotus jobs`, `/lotus streak`, `/lotus xpfb`,
`/lotus telekinesis`, `/lotus magnet`. Short aliases `/skills`,
`/quests`, `/jobs`, `/streak`, `/xpfb`, `/telekinesis`, `/magnet`
(`commands.short-aliases` in LotusSkills config). GUI clicks re-check
the use node, so revoking it closes the GUI path too.

Admin (node `lotus.skills.admin`, default op, child
`lotus.skills.use`; console allowed; targets may be offline when
LotusCore knows the name, except key give):

| Command | What |
|---|---|
| `/lotus skills admin set <player> <skill> <level>` | set skill level; grants all crossed prizes (add noprizes to skip) |
| `/lotus skills admin add <player> <skill> <xp>` | add raw XP, capped at max level; grants crossed prizes (noprizes to skip) |
| `/lotus skills admin reset <player> [skill]` | back to Level 1 (one or all skills) |
| `/lotus skills admin key give <player> [amount]` | Crate Keys 1-64, online only |
| `/lotus skills admin reload` | config + messages live reload |

Admin set/add/reset move the claimed level with the new level, so only
future level-ups pay prizes/Coins/Level XP/keys.

## LotusShop

Player subs (node `lotus.shop.use`, default true): `/lotus shop`,
`/lotus sell`, `/lotus sellall`, `/lotus worth`, `/lotus perks`,
`/lotus backpack`. Short aliases `/shop`, `/sell`,
`/sellall`, `/worth`, `/perks`, `/backpack`, `/lotusshop`
(`commands.short-aliases` in LotusShop config). GUI clicks re-check
the use node. Crates and gambling are LotusChance; the boss is
LotusWorld (`/lotus boss`, `lotus.world.boss`); pets are LotusPets
(below).

Admin (node `lotus.shop.admin`, default op, child `lotus.shop.use`;
console allowed; targets may be offline when LotusCore knows the
name). Short form `/lotusshop ...` is the same grammar:

| Command | What |
|---|---|
| `/lotus shop admin reset <player> [perks\|backpack\|all]` | default `all`; backpack reset deletes stored items, no refund |
| `/lotus shop admin reload` | config/catalog/messages live reload |

## LotusWorld

Player subs (node `lotus.world.use`, default true): `/lotus lobby`,
`/lotus spawn`, `/lotus claim`, `/lotus rtp`, `/lotus rtpback`,
`/lotus sethome`, `/lotus home`, `/lotus delhome`, `/lotus back`,
`/lotus tpa`, `/lotus tpaccept`, `/lotus tpdeny`, `/lotus daily`,
`/lotus boss` (granular node `lotus.world.boss`),
`/lotus rules`, `/lotus commands`. Short aliases are the same names
without `/lotus`, plus `/lotusworld` for admin
(`commands.short-aliases` in LotusWorld config). Player claim removal
and homes only ever touch the sender's own data.

Admin (node `lotus.world.admin`, default op; children
`lotus.world.use`, `lotus.claim.bypass`, `lotus.homes.admin`;
cooldown and claim/lobby protection bypass; console allowed where no
player location is needed):

| Command | What |
|---|---|
| `/lotus world setlobby` / `setsurvival` | set points here (in-game player; setlobby also writes config `lobby.spawn`) |
| `/lotus lobby setup` | lobby setup wizard GUI (in-game player) |
| `/lotus lobby generate [template] [size] [depth] [palette]` | build lobby template here, region backed up first (in-game) |
| `/lotus lobby undo [backup]` / `backup [name]` | restore/snapshot lobby region (in-game) |
| `/lotus lobby export <name> [size]` / `import <name> [here]` | JSON schematic in `schematics/` (in-game) |
| `/lotus lobby setspawn` / `setnpc <type>` / `npcring` | spawn/NPC positions to config (in-game) |
| `/lotus lobby template\|size\|depth\|palette\|material\|protection\|joinspawn\|particles\|hologram ...` | lobby settings to config (console allowed) |
| `/lotus world lobby ...` | same lobby admin tree under `/lotus world` |
| `/lotus world npc create <type>` / `npc remove <id>` / `npc list` | NPCs (create is in-game) |
| `/lotus world claim remove <id> [refund]` | remove anyone's claim; `refund` pays the owner the configured percent |
| `/lotus world claim list <player>` | list anyone's claims |
| `/lotus world home <player> [name]` | teleport to another player's home |
| `/lotus world homes <player>` / `delhome <player> [name]` | list / delete another player's homes |
| `/lotus world cooldowns reset <player>` | rtp/home/back/tpa cooldowns |
| `/lotus world boss reset <player>` | clear boss cooldown (`lotus.world.admin.boss`) |
| `/lotus world reload` | config/messages/NPCs live reload |

Extra nodes: `lotus.claim.bypass` (false; moderator grant),
`lotus.homes.guest` (true, 1 home), `lotus.homes.friend` (false, 2),
`lotus.homes.vip` (false, 5), `lotus.homes.admin` (false, 5;
granted by `lotus.world.admin`), `lotus.rank.<name>` (false, declared
by LotusCore; custom rank names in LotusWorld config should be
declared the same way).

## LotusEnchants

Player sub (node `lotus.enchants.use`, default true): `/lotus enchants`
(GUI for the item in hand; left-click buy, right-click remove),
`/lotus enchants list`. Short alias `/enchants`
(`commands.short-aliases` in LotusEnchants config). Buying/removing
only ever touches the sender's own hand item, Coins and XP levels.

Admin (node `lotus.enchants.admin`, default op; child
`lotus.enchants.use`; console allowed):

| Command | What |
|---|---|
| `/lotus enchants admin toggle <enchant> [on\|off]` | enable/disable one enchant, saved to config |
| `/lotus enchants admin give <player> <enchant> <tier>` | give an enchant book (anvil-applied) |
| `/lotus enchants admin reload` | config/messages live reload |

## LotusChance

Player sub: `/lotus crate` (node
`lotus.chance.use`, default true), `/lotus gamble` (node
`lotus.chance.gamble`, default true; in-game Coins only). Short
aliases `/crate`, `/gamble`, `/lotuschance`
(`commands.short-aliases` in LotusChance config). GUI clicks
re-check the nodes. `/lotus crate` opens the tiered crate hub
(Common/Rare/Epic/Legendary/Mythic/Divine keys, pity, key exchange).

Admin (node `lotus.chance.admin`, default op, children
`lotus.chance.use` + `lotus.chance.gamble`; console allowed;
targets may be offline when LotusCore knows the name, except key
give). Short form `/lotuschance ...` is the same grammar:

| Command | What |
|---|---|
| `/lotus chance admin key give <player> [amount] [common\|rare\|epic\|legendary\|mythic\|divine]` | Crate Keys 1-64, online only |
| `/lotus chance admin gamble <coinflip\|dice\|slots\|roulette\|jackpot> <on\|off>` | live per-game gambling toggle (persisted) |
| `/lotus chance admin jackpot set <amount>` | set the progressive jackpot pool |
| `/lotus chance admin crate reset <player>` | clear pending crate reward (reward discarded) |
| `/lotus chance admin reset <player> [crate\|gamble\|all]` | default `all`; crate also clears pity, gamble clears stats/daily (journal still settles) |
| `/lotus chance admin reload` | config/messages live reload |

## LotusPets

Player sub (node `lotus.pets.use`, default true): `/lotus pets`
(menu), `/lotus pets call <pet>`, `/lotus pets recall`
(teleports the active pet to the visible front-right anchor),
`/lotus pets dismiss`. Short
alias `/pets`, admin short form `/lotuspets`
(`commands.short-aliases` in LotusPets config). GUI clicks
re-check the use node.

Admin (node `lotus.pets.admin`, default op, child
`lotus.pets.use`; console allowed; targets may be offline when
LotusCore knows the name):

| Command | What |
|---|---|
| `/lotus pets admin reset <player>` | clear owned + active pets, dismiss live pet |
| `/lotus pets admin reload` | config/messages live reload |
