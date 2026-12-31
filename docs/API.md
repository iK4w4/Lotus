# Lotus API for modules and addons

LotusCore is the hub: Coins economy, player Level, difficulty, the
`/lotus` command router, and the module registry. LotusSkills,
LotusShop, LotusWorld, LotusEnchants, LotusChance and LotusPets are built on the same API addons get - there
is no private tier. A complete working addon lives in
`examples/lotus-addon-template/`; copy it.

## Getting the API

Declare the dependency so load order is guaranteed, then use any of
the three equivalent routes:

```yaml
# plugin.yml
depend: [LotusCore]
```

```java
LotusCoreApi api = LotusAPI.get();              // static facade
LotusCoreApi api = LotusCoreApi.get();          // same instance
LotusCoreApi api = Bukkit.getServicesManager()  // ServicesManager
        .load(LotusCoreApi.class);
```

All three return null when LotusCore is not enabled. With
`depend: [LotusCore]` that cannot happen inside your `onEnable`.
`LotusAPI.isAvailable()` is the null check; the facade one-liners
(`LotusAPI.economy()`, `.level()`, `.players()`) throw
`IllegalStateException` when unavailable, while `.difficulty()` and
`.currencyName()` fall back to safe defaults.

## Versioning

`LotusAPI.API_VERSION` is `"1.1"`, `API_VERSION_MAJOR` is `1`. The
major part changes only on a breaking API change; an addon compiled
against an older minor keeps working. If you use a method added in a
newer minor, check the version in `onEnable` and disable cleanly with
a clear log line instead of crashing with `NoSuchMethodError`.

Two server tiers ship: **classic** (Minecraft 1.16.5-1.20.4, Java 8,
`api-version: '1.16'`) and **modern** (1.20.5-26.4.1, Java 21,
`api-version: '1.20.5'`). Compile your addon against the LotusCore jar
of the tier you target. The API surface is identical; only the
bytecode level and Paper API differ.

## Build setup (local jar)

Lotus jars are not on Maven Central. Use the jar file directly, or
install it into your local repository once. Never shade LotusCore into
your addon - the server provides it.

Maven, system-scope jar (what the template pom does):

```xml
<dependency>
  <groupId>io.github.ik4w4</groupId>
  <artifactId>lotus-core</artifactId>
  <version>0.1.0</version>
  <scope>system</scope>
  <systemPath>${project.basedir}/libs/LotusCore-0.1.0-classic.jar</systemPath>
</dependency>
```

Maven, local repository:

```bash
mvn install:install-file -Dfile=LotusCore-0.1.0-classic.jar \
  -DgroupId=io.github.ik4w4 -DartifactId=lotus-core \
  -Dversion=0.1.0 -Dpackaging=jar
```

then a normal `<scope>provided</scope>` dependency on
`io.github.ik4w4:lotus-core:0.1.0`.

Gradle:

```groovy
dependencies {
    compileOnly files('libs/LotusCore-0.1.0-classic.jar')
    // or, after install:install-file / a local publish:
    // compileOnly 'io.github.ik4w4:lotus-core:0.1.0'
}
```

Paper API itself is `provided`/`compileOnly` from
`https://repo.papermc.io/repository/maven-public/`
(`com.destroystokyo.paper:paper-api:1.16.5-R0.1-SNAPSHOT` classic,
`1.20.5-R0.1-SNAPSHOT` modern).

## Economy

Whole Coins, atomic per player, ledgered, SQLite-backed.

```java
long balance = api.economy().getBalance(uuid);
api.economy().addCoins(uuid, 100, "my-addon-reward");   // CoinMath.Result
api.economy().removeCoins(uuid, 50, "my-addon-fee");
api.economy().setCoins(uuid, 1000, "my-addon-reset");
api.economy().transfer(from, to, 100, tax, "my-addon-pay");
```

Every call returns `CoinMath.Result` (`OK`, `INSUFFICIENT`,
`OVER_MAX`, `OVERFLOW`, `INVALID_AMOUNT`, `CANCELLED`,
`EXTERNAL_FAILURE`) - check it,
never assume success. The `reason` is a short machine string stored in
the ledger; prefix it with your addon name. Scale coin rewards by
difficulty: `Difficulty.scale(base, api.difficulty().coins)`.

## Level

```java
int level = api.level().getLevel(uuid);
api.level().addLevelXp(uuid, 50, "my-addon-quest");  // prizes + events
api.level().addLevels(uuid, 1, "my-addon-bonus");    // whole levels, prizes paid
api.level().setLevel(uuid, 10);                      // admin set: exact XP, crossed prizes paid once (claimed-guarded)
double discount = api.level().getDiscountPercent(uuid);
```

`addLevelXp` returns a `LevelUpResult` (old/new level, prize coins
actually granted, table total, first/last paid level, discount
before/after, Telekinesis newly unlocked). Natural XP, `addLevels`
and `setLevel` (upward) all pay every crossed level's prize exactly
once ever: a claimed high-water mark per player means set-down then
re-add never double-pays. Level-up celebration (broadcast, banner,
title, sound, particles, plus a readable summary to the player on
multi-level grants) is Core's job, config `celebration.*` - addons
get it for free and must not duplicate it. `LevelSummary.entries`
gives the per-level/grouped prize breakdown with exact sums.

## Difficulty

`api.difficulty()` returns the live multipliers (`skillXp`, `levelXp`,
`coins`, `shopPrice`, `claimCost`, plus the preset name). It is
swapped on `/lotus reload` and `/lotus difficulty`, so read it per
use, never cache it. `Difficulty.scale(amount, multiplier)` rounds and
never scales a positive amount below 1.

## Commands: the /lotus router

Every Lotus command is `/lotus <sub> ...`. Register yours in
`onEnable`; the router checks the permission, filters `/lotus help`
(grouped player/admin) and tab-completion, and answers unknown
subcommands with did-you-mean.

```java
api.registerSubcommand("hello", "lotus.use", handler);          // minimal
api.registerSubcommand("hello", "lotus.use", "/lotus hello", handler);
api.registerSubcommand("hello", "lotus.use", "/lotus hello [coins]",
        "greeting and your purse", false, handler, "hi");       // full
```

`handler` is `io.github.ik4w4.lotus.core.api.LotusSubcommand`:

```java
public interface LotusSubcommand {
    boolean execute(CommandSender sender, String[] args); // args AFTER the sub name
    default List<String> complete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }
}
```

Rules: names/aliases are single lowercase words; a name owned by
another subcommand is rejected (returns false, logs nothing - check
the return). Ownership: the registering class owns the entry, and
only it may replace it (re-registering your own name from the same
class replaces the handler - the reload path), unregister it
(`unregisterSubcommand(name)` on disable, from the same class), or
change its permission. Another plugin cannot steal or remove your
subcommand. Prefer the explicit owner form
`registerSubcommandOwned("MyPlugin", "hello", "lotus.use", handler)`
+ `unregisterSubcommand("MyPlugin", "hello")` when register and
unregister live in different classes. A permission
ending in `.admin` or `.others` groups the subcommand under Admin in
help unless you pass the grouping explicitly. Pass `null` permission
only for truly public subcommands (help, version). The router checks
the registered node, but finer checks (`.others`, feature toggles,
argument validation) are the handler's job. Short top-level aliases
(`/hello`) are your own plugin.yml commands; gate them behind your own
`commands.short-aliases`-style config like Core does.

Admin-grouped subcommands are shown in help, tab-completion and
did-you-mean only to `lotus.admin`/op senders or holders of that
entry's own admin node - an admin entry registered with a player node
never leaks its usage to players.

## Branded broadcast

Deploy/restart warnings without the vanilla `[Server]` / `[Rcon]`
prefix of `/say`:

```java
api.broadcast("Server restarting in 5 minutes");
// -> ✦ LOTUS ✦ Server restarting in 5 minutes
```

Same output as the admin/console-only command
`/lotus broadcast <message>` (from RCON: `lotus broadcast <message>`).
`&` colour codes in the message are honoured; a blank message sends
nothing and returns `false`. Main thread only. The API call is
trusted code - gate it in your own handler if players can reach it.

Announce your module so `/lotus version` lists it:

```java
api.registerModule(getName(), getDescription().getVersion());
```

## GUI and text helpers

`io.github.ik4w4.lotus.core.util` is public API:

```java
ItemStack item = new ItemBuilder(Material.GOLD_INGOT)
        .name("&6&lPurse")
        .lore("&7Balance: &61,000 Coins", "", "&eClick")
        .glow().build();

GuiBuilder gui = new GuiBuilder("&5&lShop", 3)
        .fill(new ItemBuilder(Material.BLACK_STAINED_GLASS_PANE)
                .name("&8").build())
        .set(13, item, player -> buy(player));
gui.register(this);      // once; clicks/drags are always cancelled
// GUI items hide vanilla tooltip lore (attributes, enchants, ...):
// ItemBuilder.build() and GuiBuilder.build() apply it for you, or
// call ItemBuilder.hideVanillaLore(meta) / (itemStack) yourself.
gui.open(player);        // build a fresh one per player if contents differ

String line = Text.render("&7{player}: &6{coins}",
        "player", name, "coins", CoinMath.format(balance));
String plain = Text.strip("&aHi &lthere");   // "Hi there"
```

Navigation follows docs/GUI-STANDARD.md: 54 slots, Back arrow
slot 49 (parent GUI, or the menu from a top-level GUI), Close
arrow slot 53. A GUI opened from the menu consumes the origin
token on open; direct opens behave the same:

```java
boolean fromMenu = api.consumeMenuOrigin(player.getUniqueId());
// store it in your holder; sub-GUIs inherit it.
// Back from a top-level GUI:
player.performCommand("lotus menu");
```

`Text.color` translates `&` codes and `&#RRGGBB` hex on both tiers;
`Text.fill` substitutes `{placeholders}`; `Text.render` does both;
`Text.progressBar(fraction, width)` is the plain-ASCII bar.

## Events

| Event | Module | Cancellable | Fired |
|---|---|---|---|
| `CoinsChangeEvent` | Core `api.event` | yes | before any coin change; cancel aborts (transfer: either side) |
| `LevelUpEvent` | Core | no | once per Lotus Level crossed, ascending |
| `SkillLevelUpEvent` | Skills | no | per skill level crossed |
| `QuestCompleteEvent` | Skills | no | quest collected |
| `ShopBuyEvent` | Shop | yes | before charge; cancel = no buy |
| `PerkChangeEvent` | Shop | no | perk bought/upgraded/toggled |
| `CrateOpenEvent` | Chance | yes | crate reward rolled, before key consume; cancel keeps key |
| `BossSummonEvent` | World | yes | before boss spawn/cooldown; cancel = no summon |
| `BossDefeatEvent` | World | no | boss died, before pool split |
| `GambleBetEvent` | Chance | yes | before bet charge/roll; cancel = no bet |
| `GambleSettleEvent` | Chance | no | bet settled exactly once, after payout |
| `PetBuyEvent` | Pets | yes | before pet charge; cancel = no buy |
| `PetCallEvent` | Pets | yes | before pet spawn; cancel = no call |
| `PetDismissEvent` | Pets | yes | before explicit dismiss; cancel = pet stays |
| `ClaimCreateEvent` | World | yes | before charge/claim; cancel = no claim |
| `LobbyJoinEvent` | World | yes | before join-to-lobby teleport |
| `EnchantApplyEvent` | Enchants | yes | before GUI purchase charge; cancel = no charge |
| `EnchantRemoveEvent` | Enchants | yes | before GUI removal refund; cancel = keep enchant |

Listen normally with `@EventHandler`. `CoinsChangeEvent` fires under
the player's balance lock: listeners must be fast and must not block
waiting on a thread that needs the same balance.

## Threading

- Economy and Level calls are thread-safe and may run async; storage
  writes are queued to Core's async writer.
- Events fire on the calling thread (the async flag follows it).
  Touching Bukkit world/player state from a listener needs the main
  thread: schedule it.
- `api.difficulty()`, currency name and config snapshots are swapped
  atomically on reload; read per use.
- GUI building/opening, titles, sounds and particles are main-thread
  only. The level celebration already hops threads for you.
- Command handlers and tab-completion run on the main thread; keep
  them fast, no blocking IO.

## PlaceholderAPI and Vault (existing integrations)

Install PlaceholderAPI and LotusCore registers the `lotus` expansion
automatically (config `integrations.placeholderapi`):
`%lotus_coins% %lotus_coins_formatted% %lotus_level% %lotus_level_xp%
%lotus_level_xp_formatted% %lotus_discount%`, plus module keys `%lotus_skill_mining%` (any skill,
`_xp` suffix for XP) `%lotus_total_skill% %lotus_streak%`
`%lotus_backpack_slots% %lotus_perks_owned% %lotus_crate_keys%`
`%lotus_jackpot_pool% %lotus_pets_owned% %lotus_pet_active%`
`%lotus_claim_count% %lotus_home_count% %lotus_rank% %lotus_online%
%lotus_ping% %lotus_world%`.

Vault works both ways, picked by `economy.provider` in LotusCore
config (default `lotus`):

- `lotus`: install Vault and LotusCore registers as the Economy
  provider automatically (config `integrations.vault`, Normal
  priority). Coins are whole numbers; Vault doubles are rounded.
- `vault-external`: Lotus uses the Economy provider another plugin
  registered with Vault (EssentialsX, CMI, ...) for every balance
  and coin movement, through the same `api.economy()` surface - an
  addon calling the Lotus API needs no change and automatically
  spends the external economy. `api.economy().isExternalActive()`
  and `.externalName()` report the live state; a provider refusal
  returns `CoinMath.Result.EXTERNAL_FAILURE` with nothing moved
  (a transfer whose deposit fails refunds the sender). When Vault
  or an external provider is missing, LotusCore logs a WARN and
  falls back to lotus balances. Balances are floored for display
  (100.9 reads 100), whole coins move, and switching provider does
  not migrate balances.

Addons should prefer the Lotus API directly - Vault is for
third-party plugins that only speak Vault.

## Reload

`/lotus reload` reloads Core plus every Lotus module live (each
module's public `reloadLotus()` is called reflectively). Config errors
warn with the key path and use safe defaults; nothing crashes on a bad
config. If your addon wants the same treatment, expose a public
no-arg `reloadLotus()` method - note Core only calls it for the suite
modules by name today, so addons should also offer their own
reload subcommand (e.g. `/lotus hello reload`, admin-gated).

## FAQ

- Wrong jar tier? Classic = 1.16.5-1.20.4, Modern = 1.20.5-26.4.1.
  LotusCore is required by the other modules and by addons.
- Placeholder shows raw? PlaceholderAPI missing or the expansion is
  disabled in Core config.
- Shop item blocked from selling? Arbitrage audit:
  `sell*1.35 < buy*0.80` must hold; fix prices in Shop config.
- GUI text colours broken? Use `&` codes or `&#RRGGBB` hex only.
- Permissions and the LuckPerms preset groups: `docs/PERMISSIONS.md`.

## LotusEnchants API

Enchants live on items (PDC `lotus:enchants`, format
`lifesteal:3,critical:2`); there is no database to query. Public
surface, all in `io.github.ik4w4.lotus.enchants`:

- `EnchantDef` - the 28-enchant catalogue (id, rarity, max tier,
  applies, conflicts). `EnchantDef.byId("first strike")` resolves
  ids, display names and `looting+`-style spellings.
- `EnchantMath` - pure price/refund/merge/effect formulas, including
  the fall cap: `combinedFallReductionPercent(feather, building,
  fallGuard)` combines the three Lotus fall sources multiplicatively
  and hard-caps the total at 75% (`FALL_REDUCTION_CAP_PERCENT`).
  Fall damage must never be fully negated by Lotus sources.
- `EnchantsService.featherFallingPercent(player)` - the Feather
  Falling+ contribution (boots tier x strength, capped), for
  LotusShop/LotusSkills or addons computing combined fall reduction.
- Events `EnchantApplyEvent` / `EnchantRemoveEvent` (cancellable,
  main thread, before charge/refund; see the events table).
- Placeholders via the Core expansion: `%lotus_enchants_held%`,
  `%lotus_enchant_<id>%` (tier on main-hand item),
  `%lotus_feather_falling_percent%`.

## LotusChance and LotusPets API

Both modules depend only on LotusCore and work without LotusShop
(removing any one module leaves the others running; menu cards for
absent modules render gray with an install hint). Public surface:

- Events in `io.github.ik4w4.lotus.chance.api.event` and
  `io.github.ik4w4.lotus.pets.api.event` (see the events table).
  Cancellable events fire before any charge/consume.
- `placeholderValue(uuid, key)` on each plugin class, also routed
  through the Core PlaceholderAPI expansion. Chance keys:
  `crate_keys`, `crate_keys_<tier>`, `crate_pity_<tier>`,
  `crate_pending`, `jackpot_pool`,
  `gamble_net`, `gamble_daily_loss`. World keys:
  `boss_cooldown_seconds/minutes`. Pets keys: `pets_owned`,
  `pets_owned_list`, `pet_active`, `pet_active_name`. Legacy
  `lotusshop_` prefixes still resolve for crate/boss/pet keys.
- `LotusPetsPlugin.ownedPets(uuid)` / `activePet(uuid)` for
  cross-module reads. `LotusShopPlugin.coinBoostPercent(player)` is
  read optionally by LotusChance and by LotusWorld for the boss pool (reflection, 0 when Shop absent).
- First-enable migration: config/messages plus `chance.db`,
  pending crate rewards move to LotusChance and owned/active pets move to LotusPets from the old
  LotusShop folder into LotusChance; owned/active pets move from
  `shop.db` into `plugins/LotusPets/pets.db`. Migration imports
  only rows the new module does not have yet, so restarts never
  overwrite newer data, and LotusShop files are left untouched.


## API 1.1 additions

- `api.profile()` — current server profile id
  (casual/skyblock/hardcore/minimal/custom), set by `/lotus preset`
  or the `/lotus setup` wizard. `%lotus_profile%` placeholder too.
- `api.registerMenuCard(id, material, name, lore, command)` — add a
  card to `/lotus menu` (6 free inner slots, first-come;
  `unregisterMenuCard(id)` on disable).
- `api.customItem(id)` — owner-defined item from
  `plugins/LotusCore/custom-items.yml`, or null.
- Events: `PresetChangeEvent` (cancellable, before a profile
  applies) and `FeatureToggleEvent` (cancellable per toggle).
- Config schema: every module config carries `config-version`;
  LotusCore migrates sibling configs before modules read them.
