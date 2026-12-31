# Lotus platforms26 — Fabric/NeoForge Core proof

Local proof only, 2026-12-29. Minecraft 26.3, Java 25.

## What works

- Gradle is broken on this VM (daemon IPC garbage, also `--no-daemon`).
  Workaround used: `javac --release 25` + jars downloaded with curl.
  Java egress through the VM proxy fails, so every jar was pre-downloaded
  with curl and both servers booted fully offline.
- Common code: 21 platform-neutral LotusCore files (economy/level/data/
  config math, no Bukkit imports) + `LotusCommon`, 33 classes compiled.
  Excluded: `LevelSummary`, `SubcommandRouter` (transitive Bukkit deps).
- Fabric: `lotuscore-fabric-26.3.jar` (67,235 B), loader 0.20.1,
  KnotServer boot, `Done (0.438s)`, log line
  `LotusCore common proof on Fabric 26.3 | maxBalance=100T | milestones=6`.
- NeoForge: `lotuscore-neoforge-26.3.jar` (67,298 B), NeoForge 26.3.0.119.
  Installer cannot download its manifest through the proxy, so libraries
  were pre-downloaded with curl (SHA-1 verified) and the
  `PROCESS_MINECRAFT_JAR` processor was run manually offline.
  Boot `Done (1.805s)`, same proof line on NeoForge.
- Minecraft server jar SHA-1 verified exact:
  `33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c`.

## Honest limits

- This is a Core logic proof, not the full port. 28/51 Core files and
  most sibling modules are Bukkit-coupled (GUI, events, commands,
  entities) and need a platform adapter layer per loader.
- No Architectury/Gradle build yet: Gradle cannot run on this VM.
  Real multiloader build needs CI or a PC with working Gradle.
- Test servers/libs here are ~457 MB of downloaded jars and generated
  worlds. Do not commit them; keep `src/` + this README.

## Layout

- `src/common` shared proof entry, `src/fabric`, `src/neoforge` entrypoints
- `fabric-test/`, `neoforge-test/` boot test servers with logs
- `libs/`, `mc-libs/` downloaded jars (curl, offline boot)

## Full port 2026-12-29 (all 7 modules)
- Common platform layer src/common/.../platform (Txt/Data/Gui/It/Lotus registry),
  module code src/modules/{core,skills,shop,world,enchants,chance,pets},
  Fabric/NeoForge hooks + generated per-module entrypoints.
- Build: bash build26.sh -> dist26/fabric/*.jar + dist26/neoforge/*.jar (7+7, Java 25, MC 26.3)
- Boot proof: Fabric Done, 7 modules, /lotus version OK, ERROR 0 (fabric-test/boot-full-fabric.log);
  NeoForge Done, 7 modules, /lotus version OK (neoforge-test/boot-full-neoforge.log).
- Data: per-player properties KV in <gamedir>/lotus/players (not Paper SQLite).
- Gaps: no config/messages layer (Paper defaults baked, normal difficulty),
  no cancellable break/place/damage hooks (claim protection warn-only,
  damage enchants/perks stored not enforced), Building/Fishing/Enchanting
  XP hooks missing, telekinesis/magnet toggles only, no in-game GUI click test yet.
- Presentation 2026-12-30: per-player fake-packet sidebar (LOTUS title,
  World/Purse/Level/Rank/Players/Ping, blank numbers, 40-tick refresh,
  /lotus sidebar on|off), sorted nametag/tab teams (owner first, rank,
  level), tab header/footer, formatted chat both loaders, Fabric
  join/leave/death formats, /lotus rank <player> [rank]. NeoForge
  join/leave/death still vanilla. Deployed live server Fabric, ERROR 0.
- Command rework 2026-12-30: admin XP exact (creative/spectator bypass,
  no daily double/job pay), case-insensitive players everywhere, tab
  complete players/skills/ranks/pets/amounts, usage on incomplete admin
  commands, /lotus admin hub, /lotus level admin, /lotus broadcast
  (branded, no [Rcon]), /commands + short aliases all modules, welcome
  one block once/session. Crate loot full-inventory -> pending collect
  (/lotus crate collect + GUI button + join auto-collect), never dropped;
  skill prize items/keys same, shop buy space-check, backpack withdraw
  keeps remainder. Deployed live server Fabric ERROR 0.
- XP/pending fix 2026-12-30: ROOT CAUSE pending loss = vanilla
  Inventory.add() in creative (hasInfiniteMaterials) silently deletes
  leftover stack when nothing fits. All gives now It.give() manual
  merge+empty-slot insertion (crate/skills/shop/world), leftover goes
  pending. Admin XP add shows requested/applied/discarded over cap
  (skill Lv60 = 54,442 XP, extra discarded; second add at MAX = ⚠ +0
  with discarded amount, not ✔). Award job-pay/feedback count gained
  only, overflow-clamped. Level milestone banner only when reached
  level IS milestone (Lv10 crossed en route to Lv24 noted in summary).
  Crate summary embeds pending total + /lotus crate collect, warning
  line lists pending items. Data save serialized (no stale overwrite).
  Math verified: Farming Lv60 prizes 119,504 Coins + 11,037 Level XP
  + 14 keys exact; 11,037 Level XP -> Lv24 (cum24=10,028, cum25=
  11,117), prize Lv2-24 = 11,850 exact. Lost Divine loot restored as
  pending on live server (4 enchanted golden apple, 2 elytra, 24 emerald,
  16 shulker shell). Deployed live server Fabric Done 0.435s ERROR 0.
- NeoForge 26.4.1 2026-12-30: NeoForge 26.4.1.7-beta (latest, beta),
  manual offline install (curl libraries SHA-1 verified, MC server
  26.4.1 sha1 20079a47... exact, PROCESS_MINECRAFT_JAR processor).
  Build: bash build-neoforge-2641.sh -> dist26/neoforge-26.4.1/*.jar (7).
  26.4.1 breaks fixed in common code (same source both versions):
  SharedSuggestionProvider removed -> manual suggest; raw Brigadier
  String/Long argument types crash command sync -> reflective
  StringArgument/LongArgument wrappers; raw suggestion lambdas crash ->
  reflective ServerOnlyCustomSuggestion proxy; .requires predicate
  crash -> reflective PermissionProviderCheck LEVEL_ADMINS.
  Platform label dynamic SharedConstants version (no hardcode 26.3).
  Boot proof: NeoForge 26.3 Done 0.526s 7 modules /lotus version OK;
  NeoForge 26.4.1 Done 2.245s 7 modules, version/admin/commands OK
  (neoforge-2641-test/boot-neoforge-26.4.1.log). Known non-Lotus
  ERRORs: DebugFile appender kqueue (OSX class on Linux), copied
  flat generator-settings layers key. No in-game GUI click test yet.
  live server Fabric lane untouched.
- Gaps part 1 2026-12-30 (local only, NOT deployed to live):
  Shared Fx pipeline in LotusCore jar (platform/Fx.java + Lotus.Module
  phase callbacks shop0/enchants1/skills3): mutable damage event,
  one-crit/one-extra-drop claims, vanilla-XP tick watch with scopes
  (kill/ore/catch), attribute helpers, drop scans, Telekinesis manual
  break. Fabric damage = ALLOW_DAMAGE cancel+rehurt at scaled amount
  (boolean-only event); NeoForge = LivingIncomingDamageEvent setAmount.
  Death gate both loaders (Fabric ALLOW_DEATH, Neo LivingDeathEvent).
  Perks 24/24 enforced: +Resistance/Second Wind (30/20/10/7/5m cd,
  absorption+resistance trigger)/Might/Dodge/Swift attribute/Fall Guard/
  Endurance food watch/Elytra Guard+Durability Soul damage watch/
  Keeper (XP% + hotbar IV / inventory V, death drops removed, orbs
  scaled)/Antidote (magic+wither types)/XP Boost; bundles finished:
  Swim Soul velocity, Night Eyes hostile glow 8-24, Water Breathing
  underwater reduction, Fire Resistance cooked drops.
  Skill buffs 14/14: extra ore/crop/log +1 (claim vs Fortune Soul),
  ore XP scope, saturation, combat damage+crit x1.5 (one proc),
  apple chance, fishing treasure+catch XP, enchanting XP gain+lapis
  refund, building fall reduction + block-hold speed attribute.
  Telekinesis (Level 6 auto, toggle): manual break intercept gives
  loot-table drops to inventory (block-entity/multi-part blocks fall
  back to vanilla+magnet), mob drops collected, leftover drops at
  player; ore XP via reflective spawnAfterBreak. Magnet (total skill
  25/75/150/300 -> 3/5/7/10): items+orbs pulled, owner/pickup-delay
  respected, 64/run cap.
  Enchants 28/28 enforced: weapon pool (First Strike/Giant Killer/
  Execute/Critical/Combo/Chimera/Swarm/Legion/One For All/Soul Eater
  charge), Lifesteal/Venom/Thunderlord visual lightning+flat/Fatal
  Tempo attack-speed stacks/Inferno ignite, Scavenger coins, Looting+
  + Fortune Soul duplicate one plain stack (claim), Replenish mature
  crop replant consuming seed, Growth max-health attribute, Protection+
  /Last Stand/Feather Falling+/Thorns+ reflect guarded, Depth Strider+
  swim velocity, Sugar Rush sprint Speed, Wisdom+Experience XP scopes.
  XP sources: Fishing 12/catch (hook biting reflective watch, treasure
  list, catch-XP scope), Enchanting 4/level spent at table (menu watch,
  anvil excluded, lapis refund), Building 1/block placed (Neo place
  event; Fabric use-block candidate confirmed next tick). Fisher/
  Enchanter job pay flows through award() (3 coins/XP); no Builder job
  exists in the baked job list. Free farm, no caps except shipped
  75% fall + 75% non-fall Lotus reduction floors (fall floor corrected
  post-vanilla in afterDamage) and 20,000 XP/event ceiling.
  Proof: build26.sh + build-neoforge-2641.sh OK (64 common classes);
  Fabric 26.3 Done 1.094s 7 modules /lotus version OK ERROR 0
  (fabric-test/boot-gaps1-fabric.log); NeoForge 26.3 Done 0.843s and
  26.4.1 Done 0.722s, 7 modules, version OK, only known DebugFile
  kqueue ERROR (neoforge-test/boot-gaps1-neoforge.log,
  neoforge-2641-test/boot-gaps1-neoforge-26.4.1.log).
  Still display-only / not ported: anvil/grindstone/books for enchants,
  boss reward entity tie, crate stats, config layer, claim protection
  (part 2 scope). Approximations: XP bonuses via tick watch (source
  scopes, not per-orb event), fishing catch = biting-then-reeled,
  endurance/durability via tick watches, Antidote covers magic+wither
  damage types (no poison type in vanilla), Second Wind before totem
  on Fabric / after totem on NeoForge, manual-break stats/criteria
  partial. No in-game player test yet.
- Gaps part 2 2026-12-30 (DEPLOYED live server Fabric): Boss reward tied to
  the summoned entity UUID (any warden/wither no longer pays): pool
  split by actual damage taken, contributors only (>=1% of player
  damage), bystander/AFK/alt get nothing and alts only split the
  fixed pool, key to top contributor, cooldown summoner+rewarded,
  timeout discards the boss. Crate stats: paid-key accounting
  (chance.keys.paid.<tier>), wagered charges paid keys only, free
  keys (boss/skills/streak/admin/legacy) wager 0, stats show
  paid/free opens + realized RTP on paid keys; exchange carries
  paid status proportionally. Cap-clamp reporting: Lotus.coins()
  warns applied-vs-asked at 100T (crate/sell/boss/mob/daily/quest/
  prizes/refunds/job), Level/skill XP cap discard messages.
  Config layer: lotus/config.yml + messages.yml auto-created,
  defaults = baked values (normal), difficulty presets
  super-easy/easy/normal/hard/custom multipliers (skill/level XP,
  coins, shop price, claim cost; admin grants exact), feature
  toggles (boss/crates/gamble/claims/lobby/anvil/grindstone/books/
  chat/sidebar), /lotus reload, /lotus difficulty [preset] (op,
  saved), basic messages (welcome/join/leave/death/denied).
  Ranks default owner/admin/vip/friend/member/guest; stored rank
  wins (OWNER preserved). Claim enforcement both loaders:
  break/place/interact/entity attack+use/damage cancellable,
  trust/untrust per owner, server claim registry (offline owners
  protected, overlap checked), lobby radius protection, explosion
  (Neo event / Fabric ServerExplosion mixin), piston boundary
  (Neo event / Fabric PistonBaseBlock mixin), cross-boundary
  hoppers frozen (cooldown hold, owner hoppers inside claim work).
  Enchants: anvil merge (book+gear/gear+gear/book+book, Paper
  full-or-cancel, XP cost per changed enchant, config), grindstone
  strips Lotus enchants (book -> plain book, no refund), admin
  /lotus enchants book <player> <enchant> <tier>; menu tick-watch
  both loaders. NeoForge join/leave/death parity via PlayerList
  broadcastSystemMessage mixin -> same gameMessage gate as Fabric.
  Deep check: crate chance sums 100 all tiers, gamble RTP
  coinflip 95% / dice 95% / slots 94.8% win 10% / roulette 94.6%,
  sell cap re-checked at every shop-price multiplier (sell scaled
  + hard cap vs scaled buy), 26.4.1 raw Integer argument crash
  found+fixed (Cmd.longArg). Proof: build26.sh +
  build-neoforge-2641.sh OK (65 common classes); Fabric Done
  0.687s ERROR 0 (fabric-test/boot-gaps2-fabric.log), NeoForge
  26.3 Done 0.850s / 26.4.1 Done 0.500s, 7 modules, only known
  DebugFile kqueue ERROR. Live: 0 online, branded tellraw warn,
  backup lotus-fabric-backup-20261230-001441.tgz (75 MB), jars
  sha256-matched, restart Done 0.519s ERROR 0, 7 modules,
  whitelist + rank=owner intact, config.yml/messages.yml
  created, external status online 26.3 0/5 (mcsrvstat).
  Remaining honest: no in-game player click test yet (GUI/anvil/
  grindstone/claim/boss need his screen); crafting with enchanted
  gear not refused (enchants lost, no dupe); hopper freeze scans
  chunks near online players only; paid-key accounting is per
  buyer (traded keys open free for receiver); Fabric piston mixin
  blocks head entry even into air across boundary.

## Fabric 26.4.1 (2026-12-30 Tehran)
- Build: `bash build-fabric-2641.sh` -> `dist26/fabric-26.4.1/*.jar` (7 jars, Java 25, MC ~26.4.1, compiled vs 26.4.1 server jar)
- live lane upgraded 26.3 -> 26.4.1 same data/whitelist: Fabric API 0.170.1+26.4.1, ViaFabric 0.4.22+207-26.x + ViaBackwards/ViaRewind 5.13.3/4.2.2-SNAPSHOT (older clients join), MOTD `Lotus Fabric 26.4.1 Test`, boot Done 0.506s ERROR 0, external ping version 26.4.1 protocol 779.
- Backup before: `~/lotus-fabric-backup-pre-2641-20261230-005253.tar.gz` (141,166,249 B) on live server.
- NeoForge live lane 2026-12-30 Tehran: Fabric backed up
  (`lotus-fabric-backup-pre-neoforge-20261230-010927.tar.gz`, 81M on live server)
  + stopped/disabled, NeoForge 26.4.1.7-beta installed on live server
  (`~/lotus-neoforge-test`, service `lotus-neoforge-test`),
  same world/lotus data/whitelist/OP, MOTD `Lotus NeoForge
  26.4.1 Test`, port 25565, boot Done 0.508s ERROR 0, external ping
  26.4.1 verified. mods.toml displayTest=IGNORE_ALL_VERSION added
  (build-neoforge-2641.sh + build26.sh) for vanilla client join.
  Rollback: stop neoforge, enable --now lotus-fabric-test.
  No Via on NeoForge (26.4.1 client only), offline+whitelist, no AuthMe.
- Nav/pets/UI rework 2026-12-30 (DEPLOYED live server NeoForge 26.4.1):
  Gui.java real per-player history stack: Back returns to the
  screen actually came from (Menu->Backpack backs to Menu,
  Shop->Backpack backs to Shop), label names real parent,
  back(label,action) is direct-open fallback only, refresh/
  pagination replace top entry (nav key), chat open resets
  history, Close/quit clears. Distinct keys crate hub/tier,
  gamble hub/game, sell/confirm, shop cat/buy. Layout: Gui.spaced/
  grid/centeredRow symmetric helpers; shop cats 3+2, category/
  enchants grid, crate loot 4+4 spaced, tier downgrade 47 /
  upgrade 51, gamble games spaced + bets centred, info rows
  38/40/42 aligned (crate/gamble/boss/perks/enchants/sell),
  backpack empty vs locked distinct, frame purple header accents.
  Pets no-push: scoreboard team zzlotuspets collisionRule NEVER
  (vanilla pushableBy excludes NEVER both ways), reasserted tick,
  cleaned dismiss/death/quit, navigation stops when close, spawn
  offset side. Paper parity: PetService same team + setCollidable
  (false); Paper backs already parent-correct (no shop sub-cards),
  backpack storage GUI still has no Back button. Proof: Fabric
  26.3 + NeoForge 26.3/26.4.1 + Fabric 26.4.1 builds OK, local
  NeoForge 26.4.1 Done 0.827s + Fabric 26.3 Done 0.792s 7 modules,
  Paper classic+modern build + logic tests pass. Live: warned
  branded tellraw, backup
  lotus-neoforge-backup-pre-navpets-20261230-012709.tar.gz,
  restart Done 0.424s ERROR 0, RCON version/whitelist OK,
  external ping NeoForge 26.4.1. Owed: his in-game screenshot
  Menu->Backpack->Back, pet push test.
- Paper parity 2026-12-30: pets no-push team zzlotuspets already in
  PetService + setCollidable(false); backpack GUI now 54-slot with
  Back 45 (to Menu, saves first) + Close 53, storage slots untouched.
  Modern jars boot Paper 26.3 (Done 34.3s, 7/7) + 26.4.1 beta93
  (Done 33.2s, 7/7; only offline-auth ERROR in local test, AuthMe
  present live). live lane swapped NeoForge -> Paper 26.4.1,
  AuthMe+Via+whitelist5+owner OP kept, ERROR 0, Done 18.940s.
- Audit 2026-12-30 Tehran (local only, no deploy/upload): personal
  defaults clean (normal/custom, ranks owner/admin/vip/friend/
  member/guest, no personal names in src or jar metadata);
  presets = Paper ServerProfile table, difficulty normal default.
  Fixes: fabric.mod.json duplicate minecraft key removed, display
  names LotusCore..LotusPets (was CoreModule..), NeoForge 26.3
  mods.toml gained minecraft [26.3,26.4) + neoforge
  [26.3.0.119,) deps; backpack tier snap rounds UP like Paper
  (was shrink to 9) + backpack.start-slots/unlocks config wired
  (5000/10000/20000 defaults); dead boss.min-damage-percent/
  fade-minutes config keys removed (fixed 1%/30m by design);
  pets Legend/buy use config price, spawn at anchor (right 1.1 +
  back 1.0), feature-off/cooldown no longer bypassed on join/tick;
  crate duplicate guard amount>0 (Paper); admin rank display
  validates stored rank. Rebuilt all 4 sets (28 jars, 70 common
  classes each). Boots: Fabric 26.3 Done 0.624s 7/7 ERROR 0
  (fabric-test/boot-audit2-fabric-26.3.log, KnotServer direct -
  fabric-server-launch.jar tries to download, offline VM);
  NeoForge 26.4.1 Done 0.959s 7/7, only known DebugFile ERROR
  (neoforge-2641-test/boot-audit2-neoforge-26.4.1.log).
  /lotus version+preset+difficulty OK both (custom/normal).
  Gaps: no in-game GUI click test (backpack move/shift, gamble
  10% win+lose, pet push) - code-audited only; Paper pet GUI
  slots contiguous 10-15 vs mod spaced 20/22/24/29/31/33
  (canonical spaced = mod; Paper drift); undecodable backpack
  raw can be overwritten by placing an item in its empty slot
  (same on Paper); gamble preset config replaces list on mods,
  Paper merges with built-ins.
- Boss Shop->World 2026-12-30 (local only, no deploy): Boss feature
  moved ShopModule -> WorldModule whole (GUI canonical in World,
  back=Menu/history, summon, damage credit, reward split, fade,
  admin reset). Shop hub Boss card removed (Sell/Perks/Backpack
  respaced 38/40/42); shop module + jar zero boss refs. Commands:
  /lotus boss + /boss alias now World-owned; admin reset at
  /lotus world boss reset and /lotus admin boss reset (World).
  Numbers/rules identical: pool 12000, HP 300 flat, cooldown 20h,
  1%+ credited qualifies, top-fighter key, fade 30m, exact
  largest-remainder split (math copied exact from Paper ShopMath
  into World, no shop-math dependency). Store keys world.boss.*
  with legacy shop.boss.* read-once migration (cleared on write);
  config boss.* + legacy shop.boss-pool/cooldown aliases and
  boss-* messages unchanged; feature toggle grouped under world.
  Proof: build26.sh + build-fabric-2641.sh + build-neoforge-2641.sh
  exit 0 (28 jars); shop jars 0 boss strings, world jars carry
  boss; math check split 12000=[6000,4000,2000] exact.
- World parity audit 2026-12-30 (local only, no deploy/upload):
  Boss stays World (shop jar 0 boss strings); GUI Warden 21 /
  Wither 23 / clock 31 / Legend 49 / Back 45 / Close 53.
  Drift fixed: reward cooldown now set for EVERY qualified
  fighter (was top-key only, alt-summoner farm), Coin Boost
  per fighter on top of exact split (0 without Shop),
  boss.min-damage-percent / crate-key-each / level-xp /
  hp-base+hp-per-extra-player read (defaults 1/false/0/300+0
  unchanged), lotus.world.boss permission (child of world.use)
  on GUI+summon, Paper claim.* + homes.limits.* keys read
  (defaults 8/64/4096/3/50%, homes 1/2/5/5), lobby Back label
  (was "Back to Back"), lobby Size count=radius, 7 dead
  duplicate slot-45 handlers removed (Gui intercepts Back).
  Proof: build26.sh + build-fabric-2641.sh +
  build-neoforge-2641.sh exit 0 (28 jars); split math
  12000@[150,100,50]=[6000,4000,2000] exact. No boot/in-game
  test this round. Remaining: boss.radius/reward-radius/
  entity-preference/name/blacklist not read on mods, summon
  claim/lobby check stricter than Paper, offline key paid
  via Data (Paper needs online).
