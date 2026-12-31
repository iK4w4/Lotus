package io.github.ik4w4.lotus.platform;
import io.github.ik4w4.lotus.core.api.Difficulty;
import java.io.*; import java.nio.file.*; import java.util.*;
/** Config layer: <gamedir>/lotus/config.yml + messages.yml.
 *  Small YAML subset (nested maps by indent, scalar values, # comments,
 *  quoted strings) - enough for Lotus settings, no dependency.
 *  One file for the whole suite; key names follow the Paper modules
 *  (profile/setup/features/lobby/crate/gamble/boss) where feasible,
 *  with legacy mod keys (features.crates, world.lobby-radius,
 *  shop.boss-pool...) still honoured as aliases. Defaults are the
 *  shipped baked values (normal difficulty). /lotus reload re-reads
 *  both files; setup/lobby wizards write back through set()/setAll()
 *  (backup config.yml.bak + atomic rename, comments survive).
 *  No telemetry, no personal names. */
public final class Cfg {
  private Cfg(){}
  static Path dir;
  static volatile Map<String,String> V=Map.of(), M=Map.of();
  static volatile Difficulty diff=Difficulty.NORMAL;
  static volatile long generation=0;
  /** Bumps on every reload; catalog caches key on this. */
  public static long generation(){return generation;}
  public static Path dir(){return dir;}
  public static final String DEFAULT_CONFIG="""
# Lotus config (Fabric/NeoForge). ONE file for the whole suite.
# Key names and defaults match the Paper modules wherever the mod
# reads the key; Paper-only keys that would be fake here (GUI slot
# layout - canonical, storage/integrations, per-module duplicate
# commands/features) are NOT shipped. See docs/CONFIG-*.md
# "Fabric/NeoForge surface" for the exact list and drift.
# Edit, then run /lotus reload in game (op) or restart.
# Wizards: /lotus setup (server profile), /lotus lobby setup.
# World blacklists accept Paper names (world, world_nether,
# world_the_end), dimension paths (overworld, the_nether,
# the_end) or full ids (minecraft:overworld).
profile:
  # casual | skyblock | hardcore | minimal | custom (label only;
  # applying a profile writes difficulty + features below)
  current: custom
setup:
  completed: false
  prompt-admins: true
commands:
  # Short top-level aliases (/menu /shop /pets ...), same key as
  # Paper. Read at command registration: restart to change.
  short-aliases: true
difficulty:
  # normal | super-easy | easy | hard | custom
  # Curve (skill-xp/level-xp/coins/shop-price/claim-cost):
  # super-easy 2.6667/2/2/0.75/0.5, easy 1.5/1.25/1.5/0.9/0.75,
  # normal 1/1/1/1/1, hard 0.6/0.75/0.75/1.25/1.5. Coins scales
  # rewards, shop-price every coin cost, claim-cost land.
  preset: normal
  # Optional per-preset overrides, same shape as Paper, e.g.
  #presets:
  #  super-easy:
  #    coins: 2.0
  custom:
    skill-xp: 1.0
    level-xp: 1.0
    coins: 1.0
    shop-price: 1.0
    claim-cost: 1.0
economy:
  starting-balance: 1000
  # purse cap is fixed at 100T by design (not configurable)
  pay:
    min-amount: 1
    max-amount: 0
    cooldown-seconds: 0
    tax-percent: 0.0
level:
  telekinesis-unlock-level: 6
  progress-bar-width: 20
  progress-bar-filled: "|"
  progress-bar-empty: "-"
# Granular permission overrides (Paper node names). Unset = Paper
# default: lotus.*.use + lotus.chance.gamble for everyone, admin
# nodes op only. Example: lotus.chance.gamble: false
permissions:
features:
  menu: true
  balance: true
  pay: true
  level: true
  quests: true
  jobs: true
  telekinesis: true
  magnet: true
  streak: true
  xpfb: true
  skills-gui: true
  shop: true
  sellall: true
  mobmoney: true
  perks: true
  backpack: true
  lobby: true
  npc: true
  claim: true
  rtp: true
  homes: true
  back: true
  tpa: true
  chat: true
  tab: true
  sidebar: true
  daily: true
  rules: true
  commands: true
  starter-kit: true
  welcome: true
  death-messages: true
  boss: true
  enchants-gui: true
  enchants-effects: true
  anvil: true
  grindstone: true
  books: true
  list: true
  crate: true
  gamble: true
  pets: true
# Shared GUI surface (Paper gui.* per module, merged: one frame,
# one sound set, one Back/Purse for every Lotus GUI on mods).
# Sound names: Bukkit enum (UI_BUTTON_CLICK) or vanilla id
# (ui.button.click); bad names fall back to click. "none" = silent.
gui:
  titles:
    crate: "&d&l✦ LOTUS CRATE ✦"
    crate-anim: "&d&l✦ LOTUS CRATE ✦"
    crate-result: "&d&l✦ LOTUS CRATE ✦"
    gamble: "&c&l✦ GAMBLE ✦"
    boss: "&c&l✦ LOTUS BOSS ✦"
    skills: "&d&l✦ SKILLS ✦"
    quests: "&6&l✦ QUESTS ✦"
    jobs: "&a&l✦ JOBS ✦"
    shop: "&d&l✦ LOTUS SHOP ✦"
    category: "{category}"
    quantity: "&5&lBuy {item}"
    perks: "&d&l✦ PERKS ✦"
    perks-category: "&d&l✦ PERKS ✦ &7{category}"
    sell: "&d&l✦ SELL ✦"
    backpack: "&d&l✦ BACKPACK ✦ &7{slots} slots"
    enchants: "&d&l✦ ENCHANTS ✦"
  filler:
    border: BLACK_STAINED_GLASS_PANE
    checker: GRAY_STAINED_GLASS_PANE
    corner: PURPLE_STAINED_GLASS_PANE
    name: " "
  sounds:
    click: {sound: UI_BUTTON_CLICK, volume: 0.6, pitch: 1.2}
    buy: {sound: ENTITY_EXPERIENCE_ORB_PICKUP, volume: 0.7, pitch: 1.4}
    crate-spin: {sound: UI_BUTTON_CLICK, volume: 0.6, pitch: 1.0}
    crate-win: {sound: ENTITY_PLAYER_LEVELUP, volume: 0.8, pitch: 1.2}
    crate-plain: {sound: UI_BUTTON_CLICK, volume: 0.6, pitch: 0.9}
    gamble-win: {sound: ENTITY_PLAYER_LEVELUP, volume: 0.8, pitch: 1.2}
    gamble-lose: {sound: ENTITY_VILLAGER_NO, volume: 0.7, pitch: 1.0}
    error: {sound: ENTITY_VILLAGER_NO, volume: 0.7, pitch: 1.0}
  # Double-click / macro guard on money actions (ms, 0 = off).
  click-cooldown-ms: 300
  back:
    name: "&e← Back to {destination}"
    lore: ["&e▶ Click to go back"]
  purse:
    name: "&6&lPurse"
    lore:
      - "&7Bal &6{coins} Coins"
      - "&7Discount &a{discount}%"
  # Crate GUI text. Placeholders: {keys} {keys-after} {ev}
  # {pity-ev} {chance} {one-in} {rarity} {coins} {value}
  # {amount} {reward} {tier} {key} {player} {key-price}
  # {net} {rtp} {house-edge} {profit-hit} {profit-one-in}
  # {median} {house-100} {jackpot-chance} {jackpot-one-in}
  # {opens} {session-net} {today-net}. Odds lines are appended
  # when a template omits {one-in}/{profit-hit} (disclosure).
  crate:
    center-material: ENDER_CHEST
    center-name: "&d&l✦ LOTUS CRATE ✦"
    loot-lore:
      - "&7Chance: &f{chance}% &7({one-in})"
      - "&7Coins &6{coins}"
      - "&7Value &6{value} Coins"
    open-material: EMERALD
    open-disabled-material: RED_STAINED_GLASS_PANE
    open-name: "&a&lOpen Crate"
    open-lore:
      - "&7Cost &d1 Key"
      - "&7Left after &d{keys-after}"
      - "&7EV &6{ev} Coins"
    open-again-name: "&a&lOpen Again"
    no-keys-name: "&c&lNo Crate Keys"
    no-keys-lore:
      - "&c✖ No Crate Keys"
      - "&7Earn: skill levels + boss"
    won-line: "&a✔ YOU WON"
    won-lore:
      - "&a✔ YOU WON"
      - "&7Odds &f{chance}% &7({one-in})"
      - "&7Value &6{value} Coins"
      - "&7Key price &6{key-price} Coins"
      - "&7Net &a{net} Coins"
    plain-line: "&7Result"
    plain-lore:
      - "&7Result"
      - "&7Odds &f{chance}% &7({one-in})"
      - "&7Value &6{value} Coins"
      - "&7Key price &6{key-price} Coins"
      - "&7Net &c{net} Coins"
    rolling-line: "&7Rolling..."
    close-name: "&c✖ Close"
    close-lore: ["&e▶ Click to close"]
world-blacklists:
  crate: []
  gamble: []
  boss: []
  shop: []
  sellall: []
  mobmoney: []
  perks: []
  backpack: []
# Legacy mod aliases (claim.* below wins when both are set)
world:
  claim-cost-per-block: 1
  claim-max-per-player: 3
claim:
  cost-per-block: 1
  min-side: 8
  max-side: 64
  max-area: 4096
  max-per-player: 3
  refund-percent: 50
  separation-buffer: 0
  trust-limit: 20
  admin-bypass: true
  fire-protection: true
  fluid-protection: true
  block-mob-spawn: false
  world-blacklist: []
homes:
  default-limit: 1
  limits:
    guest: 1
    friend: 2
    vip: 5
    admin: 5
  world-blacklist: []
  allow-in-lobby: false
  name-max-length: 16
  teleport-cooldown-seconds: 0
back:
  cooldown-seconds: 60
  expire-seconds: 0
tpa:
  timeout-seconds: 60
  cooldown-seconds: 0
daily:
  timezone: "UTC"
  rewards: [200, 300, 450, 650, 900, 1300, 2000]
  rewards-table:
    14: 3000
    21: 4500
    30: 7500
rtp:
  world: "world"
  radius: 12000
  min-radius: 1000
  cooldown-seconds: 60
  max-attempts: 12
  warmup-seconds: 3
  avoid-players-radius: 32
  max-slope: 3
  center-on-spawn: true
  generate-chunks: true
  avoid-claims: true
  avoid-lobby: true
  biome-blacklist: [OCEAN, DEEP_OCEAN, RIVER, FROZEN_OCEAN, DEEP_DARK, LUSH_CAVES, DRIPSTONE_CAVES]
  biome-whitelist: []
  ground-blacklist: [LAVA, MAGMA_BLOCK, CACTUS, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE, SWEET_BERRY_BUSH, POWDER_SNOW, POINTED_DRIPSTONE, WITHER_ROSE, WATER]
  world-blacklist: []
lobby:
  join-to-lobby: true
  block-mob-spawn: true
  protection-radius: 32
  op-bypass: false
  spawn: ""
  npc-ring-radius: 6.0
  starter-kit:
    - "STONE_SWORD:1"
    - "STONE_PICKAXE:1"
    - "STONE_AXE:1"
    - "BREAD:16"
    - "TORCH:32"
    - "PURPLE_BED:1"
    - "OAK_BOAT:1"
  protection:
    break: true
    place: true
    interact: true
    bucket: true
    pvp: true
    mob-damage: true
    explosions: true
    pistons: true
    fluid: true
    fire: true
    mob-spawn: true
    hunger: false
    fall-damage: false
    environment-damage: false
    item-drop: false
    item-pickup: false
  template:
    type: "void-island"
    size: 16
    depth: 6
    min-size: 4
    max-size: 48
    max-depth: 32
    max-blocks: 120000
    palette: "lotus"
  hologram:
    enabled: true
    offset-y: 3.4
    line-spacing: 0.28
    max-lines: 8
  particles:
    enabled: true
npc:
  click-cooldown-ms: 500
  survival-teleport: false
  names:
    shop: "&6&lSHOP"
    quests: "&b&lQUESTS"
    level: "&d&lLEVEL"
    daily: "&e&lDAILY"
    survival: "&a&lSURVIVAL"
    menu: "&f&lMENU"
  helmets:
    shop: "GOLDEN_HELMET"
    quests: "CHAINMAIL_HELMET"
    level: "DIAMOND_HELMET"
    daily: "IRON_HELMET"
    survival: "NETHERITE_HELMET"
    menu: ""
  commands:
    shop: "lotus shop"
    quests: "lotus quests"
    level: "lotus level"
    daily: "lotus daily"
    menu: "lotus menu"
boss:
  name: "&d&lLotus Warden"
  entity-preference: [WARDEN, WITHER, ELDER_GUARDIAN]
  hp-base: 300
  hp-per-extra-player: 0
  radius: 32
  cooldown-hours: 20
  # -1 = use cooldown-hours; >=0 wins over it (Paper key).
  cooldown-minutes: -1
  reward-radius: 0
  reward-pool: 12000
  min-damage-percent: 1
  crate-key-each: false
  level-xp: 0
crate:
  animation:
    steps: 10
    period-ticks: 4
  auto-reopen: false
  auto-reopen-delay-ticks: 60
  key:
    material: TRIPWIRE_HOOK
    name: "&d&lCrate Key"
    lore: ["&e▶ Right-click to open the crate", "&fLotus"]
  # Common loot (Paper crate.loot). Chances normalise; invalid
  # entries are skipped, an all-invalid table keeps the built-in.
  loot:
    - {id: common_small_a, rarity: COMMON, chance: 35, coins: 125, material: EXPERIENCE_BOTTLE, amount: 4, item-value: 25, name: "125 Coins + 4 XP Bottles"}
    - {id: common_small_b, rarity: COMMON, chance: 20, coins: 35, material: GOLDEN_APPLE, amount: 1, item-value: 340, name: "35 Coins + Golden Apple"}
    - {id: common_small_c, rarity: COMMON, chance: 25, coins: 500, material: EXPERIENCE_BOTTLE, amount: 10, item-value: 25, name: "500 Coins + 10 XP Bottles"}
    - {id: common_rare, rarity: RARE, chance: 12, coins: 1820, material: DIAMOND, amount: 1, item-value: 280, name: "1,820 Coins + Diamond"}
    - {id: common_epic, rarity: EPIC, chance: 5, coins: 4050, material: SHULKER_SHELL, amount: 1, item-value: 750, name: "4,050 Coins + Shulker Shell"}
    - {id: common_legendary, rarity: LEGENDARY, chance: 2, coins: 9750, material: SHULKER_SHELL, amount: 1, item-value: 750, name: "9,750 Coins + Shulker Shell"}
    - {id: common_mythic, rarity: MYTHIC, chance: 0.9, coins: 21375, material: TOTEM_OF_UNDYING, amount: 1, item-value: 5625, name: "21,375 Coins + Totem"}
    - {id: common_jackpot, rarity: MYTHIC, chance: 0.1, coins: 195940, material: ENCHANTED_GOLDEN_APPLE, amount: 1, item-value: 14060, name: "JACKPOT 195,940 + God Apple"}
crates:
  enabled: true
  duplicate-protection: true
  upgrade-cost: 4
  downgrade-yield: 3
  key-price-multiplier: 1.08
  key-prices: {common: 0, rare: 0, epic: 0, legendary: 0, mythic: 0, divine: 0}
  tiers:
    common:
      enabled: true
      name: "&f&lCommon Crate"
      icon: CHEST
      pity-threshold: 30
      key: {material: TRIPWIRE_HOOK, name: "&f&lCommon Crate Key"}
    rare:
      enabled: true
      name: "&9&lRare Crate"
      icon: BLUE_SHULKER_BOX
      pity-threshold: 30
      key: {material: TRIPWIRE_HOOK, name: "&9&lRare Crate Key"}
      # loot: same entry format as crate.loot overrides built-in
    epic:
      enabled: true
      name: "&5&lEpic Crate"
      icon: PURPLE_SHULKER_BOX
      pity-threshold: 25
      key: {material: TRIPWIRE_HOOK, name: "&5&lEpic Crate Key"}
    legendary:
      enabled: true
      name: "&6&lLegendary Crate"
      icon: ORANGE_SHULKER_BOX
      pity-threshold: 20
      key: {material: TRIPWIRE_HOOK, name: "&6&lLegendary Crate Key"}
    mythic:
      enabled: true
      name: "&d&lMythic Crate"
      icon: MAGENTA_SHULKER_BOX
      pity-threshold: 15
      key: {material: TRIPWIRE_HOOK, name: "&d&lMythic Crate Key"}
    divine:
      enabled: true
      name: "&b&lDivine Crate"
      icon: BEACON
      pity-threshold: 12
      key: {material: TRIPWIRE_HOOK, name: "&b&lDivine Crate Key"}
gamble:
  enabled: true
  world-blacklist: []
  daily-loss-limit: 50000
  daily-wager-limit: 250000
  bet-presets: [100, 500, 1000, 5000, 10000, 100000, 1000000, 10000000, 100000000, 1000000000, 10000000000, 100000000000, 1000000000000]
  bet-presets-percent: [0.1, 0.5, 1, 5, 10]
  wealth-tiers:
    - {balance: 1000000, max-bet: 100000, daily-loss-limit: 500000, daily-wager-limit: 2500000}
    - {balance: 10000000, max-bet: 1000000, daily-loss-limit: 5000000, daily-wager-limit: 25000000}
    - {balance: 100000000, max-bet: 10000000, daily-loss-limit: 50000000, daily-wager-limit: 250000000}
    - {balance: 1000000000, max-bet: 100000000, daily-loss-limit: 500000000, daily-wager-limit: 2500000000}
    - {balance: 10000000000, max-bet: 1000000000, daily-loss-limit: 5000000000, daily-wager-limit: 25000000000}
    - {balance: 100000000000, max-bet: 10000000000, daily-loss-limit: 50000000000, daily-wager-limit: 250000000000}
    - {balance: 1000000000000, max-bet: 100000000000, daily-loss-limit: 500000000000, daily-wager-limit: 2500000000000}
    - {balance: 10000000000000, max-bet: 1000000000000, daily-loss-limit: 5000000000000, daily-wager-limit: 25000000000000}
  animation:
    steps: 10
    period-ticks: 4
  jackpot:
    seed: 1000
  coinflip-streak-protection: 8
  games:
    coinflip: {enabled: true, min-bet: 100, max-bet: 10000, cooldown-seconds: 3}
    dice: {enabled: true, min-bet: 100, max-bet: 10000, cooldown-seconds: 3}
    slots: {enabled: true, min-bet: 100, max-bet: 10000, cooldown-seconds: 3}
    roulette: {enabled: true, min-bet: 100, max-bet: 10000, cooldown-seconds: 3}
    jackpot: {enabled: true, min-bet: 500, max-bet: 10000, cooldown-seconds: 3}
responsible-play:
  reality-check-every-plays: 50
  limit-warning-percent: 80
backpack:
  start-slots: 9
  unlocks:
    18: 5000
    27: 10000
    36: 20000
# Shop catalog base prices (before difficulty/discount). Custom
# XP bottles key by XP: xp_bottle_500 / _2500 / _6000.
shop:
  prices:
    cooked_beef: 19
    bread: 7
    golden_carrot: 47
    golden_apple: 680
    oak_log: 7
    cobblestone: 2
    glass: 5
    obsidian: 36
    torch: 3
    purple_bed: 300
    coal: 8
    iron_ingot: 40
    gold_ingot: 94
    diamond: 560
    emerald: 380
    redstone: 13
    ender_pearl: 68
    blaze_rod: 90
    experience_bottle: 56
    arrow: 4
    bow: 900
    shield: 680
    fishing_rod: 500
    water_bucket: 450
    lava_bucket: 450
    name_tag: 1100
    saddle: 1500
    anvil: 1200
    enchanting_table: 3800
    ender_chest: 2200
    shulker_shell: 1500
    beacon: 6000
    netherite_ingot: 11250
    totem_of_undying: 11250
    enchanted_golden_apple: 28120
    elytra: 56250
    xp_bottle_500: 750
    xp_bottle_2500: 3000
    xp_bottle_6000: 6000
sell:
  prices:
    rotten_flesh: 2
    bone: 3
    string: 3
    gunpowder: 8
    spider_eye: 6
    slime_ball: 12
    magma_cream: 15
    ghast_tear: 40
    prismarine_shard: 10
    prismarine_crystals: 12
    blaze_powder: 20
    nether_wart: 4
    wheat: 3
    carrot: 3
    potato: 3
    sugar_cane: 3
    oak_log: 3
    cobblestone: 1
    glass: 2
    torch: 1
    bread: 3
    cooked_beef: 9
    golden_carrot: 23
    golden_apple: 340
    coal: 4
    iron_ingot: 23
    gold_ingot: 47
    diamond: 280
    emerald: 190
    redstone: 6
    obsidian: 18
    ender_pearl: 34
    blaze_rod: 45
    shulker_shell: 750
    netherite_ingot: 5625
mob-money:
  enabled: true
  cap-coins: 7000
  window-minutes: 20
  prices:
    zombie: 23
    husk: 23
    drowned: 27
    zombie_villager: 27
    skeleton: 23
    stray: 27
    spider: 23
    cave_spider: 30
    creeper: 45
    slime: 15
    magma_cube: 23
    silverfish: 15
    endermite: 22
    phantom: 38
    witch: 60
    pillager: 45
    vindicator: 68
    evoker: 180
    vex: 38
    ravager: 375
    guardian: 68
    elder_guardian: 600
    shulker: 90
    enderman: 57
    blaze: 57
    ghast: 90
    wither_skeleton: 90
    hoglin: 45
    zoglin: 53
    piglin_brute: 120
    warden: 3000
    wither: 4500
    ender_dragon: 6000
# Perk tier-1 base price (tiers x1/3/8/16/32).
perks:
  vampire:
    price: 5000
  armor:
    price: 8000
  resistance:
    price: 8000
  second_wind:
    price: 12000
  might:
    price: 9000
  dodge:
    price: 9000
  swift:
    price: 4000
  leap:
    price: 3000
  fall_guard:
    price: 4000
  swim_soul:
    price: 7000
  endurance:
    price: 4000
  elytra_guard:
    price: 6000
  night_eyes:
    price: 3000
  regeneration:
    price: 9000
  water_breathing:
    price: 3000
  fire_resistance:
    price: 6000
  keeper:
    price: 6000
  antidote:
    price: 5000
  haste:
    price: 6000
  fortune_soul:
    price: 7000
  xp_boost:
    price: 8000
  coin_boost:
    price: 10000
  shop_discount:
    price: 5000
  durability_soul:
    price: 8000
# Pet base prices (Paper pets.<id>.price).
pets:
  invulnerable: true
  friendly-fire: false
  wolf:
    price: 3000
  cat:
    price: 3000
  parrot:
    price: 4000
  fox:
    price: 4000
  axolotl:
    price: 5000
  allay:
    price: 8000
# Skills catalogs (Paper LotusSkills keys/defaults).
skills:
  daily-bonus-enabled: true
  daily-bonus-percent: 100
  key-counts: {10: 1, 20: 1, 30: 2, 40: 2, 50: 3, 60: 5}
  milestone-items: {30: "GOLDEN_APPLE:2", 45: "ENCHANTED_GOLDEN_APPLE:1", 60: "TOTEM_OF_UNDYING:1"}
xp:
  multiplier:
    global: 1.0
    mining: 1.0
    farming: 1.0
    combat: 1.0
    foraging: 1.0
    fishing: 1.0
    enchanting: 1.0
    building: 1.0
  # Per-material overrides win over xp.blocks, e.g.
  #overrides:
  #  mining:
  #    STONE: 5
  #placing:
  #  DIAMOND_BLOCK: 10
  building-per-block: 1
  fishing-per-catch: 12
  enchanting-per-level: 4
  combat-default: 6
  blocks:
    mining:
      - "STONE:2"
      - "COBBLESTONE:1"
      - "COAL_ORE:6"
      - "DEEPSLATE_COAL_ORE:6"
      - "IRON_ORE:10"
      - "DEEPSLATE_IRON_ORE:10"
      - "GOLD_ORE:14"
      - "DEEPSLATE_GOLD_ORE:14"
      - "REDSTONE_ORE:10"
      - "DEEPSLATE_REDSTONE_ORE:10"
      - "LAPIS_ORE:12"
      - "DEEPSLATE_LAPIS_ORE:12"
      - "DIAMOND_ORE:30"
      - "DEEPSLATE_DIAMOND_ORE:30"
      - "EMERALD_ORE:36"
      - "DEEPSLATE_EMERALD_ORE:36"
      - "NETHER_QUARTZ_ORE:8"
      - "NETHER_GOLD_ORE:8"
      - "ANCIENT_DEBRIS:60"
      - "OBSIDIAN:8"
      - "COPPER_ORE:6"
      - "DEEPSLATE_COPPER_ORE:6"
    foraging:
      - "OAK_LOG:3"
      - "SPRUCE_LOG:3"
      - "BIRCH_LOG:3"
      - "JUNGLE_LOG:3"
      - "ACACIA_LOG:3"
      - "DARK_OAK_LOG:3"
      - "MANGROVE_LOG:3"
      - "CHERRY_LOG:3"
      - "CRIMSON_STEM:3"
      - "WARPED_STEM:3"
      - "OAK_WOOD:3"
      - "SPRUCE_WOOD:3"
      - "BIRCH_WOOD:3"
      - "JUNGLE_WOOD:3"
      - "ACACIA_WOOD:3"
      - "DARK_OAK_WOOD:3"
      - "MANGROVE_ROOTS:2"
      - "BAMBOO_BLOCK:2"
    farming:
      - "WHEAT:3"
      - "CARROTS:3"
      - "POTATOES:3"
      - "BEETROOTS:3"
      - "NETHER_WART:4"
      - "SUGAR_CANE:2"
      - "BAMBOO:2"
      - "KELP_PLANT:2"
      - "MELON:4"
      - "PUMPKIN:4"
      - "COCOA:4"
      - "SWEET_BERRY_BUSH:3"
      - "CAVE_VINES:3"
      - "CAVE_VINES_PLANT:3"
      - "CHORUS_PLANT:4"
      - "CHORUS_FLOWER:4"
      - "TORCHFLOWER:5"
      - "PITCHER_CROP:5"
  mobs:
    - "ZOMBIE:6"
    - "SKELETON:6"
    - "SPIDER:6"
    - "CREEPER:8"
    - "ENDERMAN:14"
    - "BLAZE:14"
    - "WITHER_SKELETON:16"
    - "WARDEN:100"
    - "WITHER:100"
    - "ENDER_DRAGON:100"
quests:
  timezone: "UTC"
  daily:
    easy:
      - "OAK_LOG:64:600:100"
      - "WHEAT:64:600:100"
      - "COBBLESTONE:128:400:100"
      - "COAL:32:400:100"
      - "CARROT:64:600:100"
      - "SUGAR_CANE:64:600:100"
      - "BONE:32:300:100"
    medium:
      - "IRON_INGOT:16:1100:250"
      - "GOLD_INGOT:8:1150:250"
      - "ENDER_PEARL:8:850:250"
      - "BLAZE_ROD:8:1100:250"
      - "DIAMOND:3:2550:250"
      - "EMERALD:4:2300:250"
      - "OBSIDIAN:16:900:250"
    hard:
      - "DIAMOND:8:6750:600:1"
      - "ANCIENT_DEBRIS:2:9000:600:1"
      - "WITHER_SKELETON_SKULL:1:3000:600:1"
      - "SHULKER_SHELL:2:4500:600:1"
      - "ECHO_SHARD:2:2400:600:1"
      - "HEART_OF_THE_SEA:1:3000:600:1"
      - "NETHERITE_SCRAP:1:4400:600:1"
  weekly:
    - "DIAMOND:24:20250:1500:2"
    - "NETHERITE_INGOT:1:17000:1500:2"
    - "EMERALD:32:18300:1500:2"
    - "ENDER_PEARL:64:6600:1500:2"
    - "BLAZE_ROD:32:4350:1500:2"
    - "SHULKER_SHELL:8:18000:1500:2"

jobs:
  pay-per-xp:
    miner: 3
    farmer: 3
    hunter: 4
    lumberjack: 3
    fisher: 4
    enchanter: 4
  disabled: []
telekinesis:
  world-blacklist: []
  block-drops: true
  entity-drops: true
magnet:
  thresholds: [25, 75, 150, 300]
  radii: [3, 5, 7, 10]
  interval-ticks: 10
  pull-items: true
  pull-xp-orbs: true
  respect-owner: true
  respect-pickup-delay: true
  skip-spectators: true
  max-entities-per-player: 64
  world-blacklist: []
xpfb:
  interval-ticks: 20
buffs:
  enabled: true
  interval-ticks: 10
  world-blacklist: []
  mining:
    enabled: true
    extra-drop: {enabled: true, per-level: 0.25, max: 15}
    ore-xp: {enabled: true, per-level: 0.5, max: 30}
  farming:
    enabled: true
    extra-drop: {enabled: true, per-level: 0.25, max: 15}
    saturation: {enabled: true, per-level: 0.01, max: 0.6}
  combat:
    enabled: true
    apply-to-players: true
    damage: {enabled: true, per-level: 0.2, max: 12}
    crit: {enabled: true, per-level: 0.15, max: 9, damage-multiplier: 1.5}
  foraging:
    enabled: true
    extra-drop: {enabled: true, per-level: 0.25, max: 15}
    apple: {enabled: true, per-level: 0.25, max: 15}
  fishing:
    enabled: true
    treasure:
      enabled: true
      per-level: 0.2
      max: 12
      items: [NAME_TAG, SADDLE, BOW, FISHING_ROD, ENCHANTED_BOOK, NAUTILUS_SHELL, HEART_OF_THE_SEA]
    catch-xp: {enabled: true, per-level: 0.5, max: 30}
  enchanting:
    enabled: true
    xp-gain: {enabled: true, per-level: 0.25, max: 15}
    lapis-refund: {enabled: true, per-level: 0.25, max: 15}
  building:
    enabled: true
    fall-damage: {enabled: true, per-level: 0.5, max: 30}
    block-speed: {enabled: true, per-level: 0.2, max: 12}

streak:
  rewards: [200, 300, 450, 650, 900, 1300, 2000]
  key-every-days: 7
  item-every-days: 30
  item: GOLDEN_APPLE
  item-amount: 3
costs:
  common:    {coins: 100,   xp-levels: 1}
  uncommon:  {coins: 250,   xp-levels: 2}
  rare:      {coins: 600,   xp-levels: 3}
  epic:      {coins: 1500,  xp-levels: 5}
  legendary: {coins: 3000,  xp-levels: 8}
  ultimate:  {coins: 10000, xp-levels: 15}
  # Removing an enchant refunds this percent of the summed tier
  # Coin prices at today's config/difficulty, plus this percent of
  # the minimum XP POINTS the tier level-costs could have cost
  # (never XP levels: refunding levels at a high current level
  # would pay back far more points than were spent).
  # Capped at 90 by validation: buy -> remove can never profit.
  refund-percent: 50
  # Anvil XP levels per enchant gained/upgraded, ADDED to vanilla cost.
  anvil-xp-levels-per-enchant: 2

limits:
  # Normal enchants per item. The ONE ultimate slot is
  # separate (SkyBlock): always allowed on top of this cap.
  max-normal-enchants-per-item: 8
  # Legacy key, read when the key above is absent:
  # max-enchants-per-item: 8

# Per-enchant switches. strength = effect value per tier (meaning in
# the comment). cost-multiplier scales only that enchant's Coins.
# Admin toggle (/lotus enchants admin toggle <enchant> [on|off])
# writes enabled here and reloads.
enchants:
  lifesteal:           {enabled: true, strength: 0.5,  cost-multiplier: 1.0} # % of melee damage healed per tier
  critical:            {enabled: true, strength: 4.0,  cost-multiplier: 1.0} # % chance per tier for +50% damage
  first_strike:        {enabled: true, strength: 20.0, cost-multiplier: 1.0} # bonus % first-hit damage per tier
  giant_killer:        {enabled: true, strength: 0.25, cost-multiplier: 1.0} # bonus % per tier per 1% target max-health advantage
  execute:             {enabled: true, strength: 8.0,  cost-multiplier: 1.0} # bonus % per tier at 0 target health, scaled by missing health
  thunderlord:         {enabled: true, strength: 2.0,  cost-multiplier: 1.0} # flat bonus damage per tier on the strike
  venom:               {enabled: true, strength: 3.0,  cost-multiplier: 1.0} # poison seconds per tier (level I/II/III at tier I/II/III+)
  experience:          {enabled: true, strength: 20.0, cost-multiplier: 1.0} # bonus % kill + mining XP per tier
  scavenger:           {enabled: true, strength: 2.0,  cost-multiplier: 1.0} # Coins per tier per mob kill
  looting_plus:        {enabled: true, strength: 10.0, cost-multiplier: 1.0} # % chance per tier to duplicate one mob drop
  soul_eater:          {enabled: true, strength: 10.0, cost-multiplier: 1.0} # ULTIMATE I-III; % of victim max health charged per tier
  chimera:             {enabled: true, strength: 2.0,  cost-multiplier: 1.0} # ULTIMATE; bonus % damage per tier per other enchant on the weapon
  combo:               {enabled: true, strength: 3.0,  cost-multiplier: 1.0} # ULTIMATE; bonus % damage per tier per combo stack
  fatal_tempo:         {enabled: true, strength: 4.0,  cost-multiplier: 1.0} # ULTIMATE; bonus % attack speed per tier per stack
  inferno:             {enabled: true, strength: 2.0,  cost-multiplier: 1.0} # ULTIMATE; ignite seconds per tier on the AoE proc
  swarm:               {enabled: true, strength: 2.0,  cost-multiplier: 1.0} # ULTIMATE; bonus % damage per tier per nearby mob
  one_for_all:         {enabled: true, strength: 50.0, cost-multiplier: 1.0} # ULTIMATE; bonus % damage per tier, blocks all other enchants
  fortune_soul:        {enabled: true, strength: 8.0,  cost-multiplier: 1.0} # % chance per tier to duplicate one block drop
  replenish:           {enabled: true, strength: 1.0,  cost-multiplier: 1.0} # single tier; replants using a seed
  growth:              {enabled: true, strength: 1.0,  cost-multiplier: 1.0} # +max health per tier per piece
  protection_plus:     {enabled: true, strength: 1.5,  cost-multiplier: 1.0} # -% damage taken per tier per piece
  feather_falling_plus: {enabled: true, strength: 10.0, cost-multiplier: 1.0} # -% fall damage per tier: I 10 II 20 III 30 IV 40 V 50
  depth_strider_plus:  {enabled: true, strength: 6.0,  cost-multiplier: 1.0} # bonus % swim speed per tier
  sugar_rush:          {enabled: true, strength: 1.0,  cost-multiplier: 1.0} # Speed while sprinting, level rises with tier
  thorns_plus:         {enabled: true, strength: 1.0,  cost-multiplier: 1.0} # % melee damage reflected per tier per piece
  wisdom:              {enabled: true, strength: 10.0, cost-multiplier: 1.0} # ULTIMATE armor; bonus % XP gained per tier per piece
  legion:              {enabled: true, strength: 1.0,  cost-multiplier: 1.0} # ULTIMATE armor; bonus % damage per tier per piece per nearby player
  last_stand:          {enabled: true, strength: 5.0,  cost-multiplier: 1.0} # ULTIMATE armor; -% damage taken per tier per piece at low health

effects:
  lifesteal-cap: 4.0               # max health healed per hit
  critical-bonus-percent: 50       # extra damage when Critical rolls
  first-strike-window-seconds: 10  # no hit on target for this long = first strike again
  giant-killer-cap-percent: 100
  thunderlord-hits: 3              # strike on every Nth hit
  thunderlord-cooldown-seconds: 2
  combo-window-seconds: 4
  combo-max-stacks: 10
  soul-eater-cap: 40               # max charged bonus damage
  protection-cap-percent: 60       # Protection+ total over all pieces
  wisdom-cap-percent: 100          # Wisdom total over all pieces (hard max 100 = 2x XP)
  thorns-plus-cap-percent: 25      # Thorns+ total reflect over all pieces
  chimera-cap-percent: 30          # Chimera total bonus cap
  legion-radius: 10                # blocks counted for Legion players
  legion-max-players: 5            # players counted at most
  legion-cap-percent: 15           # Legion total bonus cap
  last-stand-health-percent: 40    # Last Stand active at/below this HP %
  last-stand-cap-percent: 40       # Last Stand total reduction cap
  fatal-tempo-max-stacks: 5
  fatal-tempo-window-seconds: 4     # stacks decay after this long
  inferno-hits: 5                  # proc on every Nth hit
  inferno-radius: 4                # AoE ignite radius
  inferno-cooldown-seconds: 3
  swarm-radius: 8                  # blocks counted for Swarm mobs
  swarm-max-mobs: 10               # mobs counted at most
  swarm-cap-percent: 60            # Swarm total bonus cap
  # HARD CAP: total fall-damage reduction from ALL Lotus sources
  # (Feather Falling+ + LotusSkills Building buff + LotusShop Fall
  # Guard perk, combined multiplicatively) never passes this.
  # Validation clamps it to at most 75 - fall damage can never be
  # fully negated by Lotus, whatever the perk/buff/enchant combo.
  # Lower it here if you want falls to hurt more.
  fall-reduction-cap-percent: 75
  # HARD CAP: total NON-FALL damage reduction from ALL Lotus
  # sources (Protection+ + Last Stand here, Resistance / Water
  # Breathing perks in LotusShop, combined multiplicatively)
  # never passes this percent of the pre-Lotus damage. Validation
  # clamps it to at most 75. Poison/Wither are exempt (Antidote
  # perk owns them, up to full immunity at tier V); void/suicide/
  # starvation/magic are never reduced; Poison/Wither still get
  # Protection+/Last Stand but are exempt from this cap. Keep the same value in
  # LotusShop perks.damage-reduction-cap-percent - the stricter
  # (lower) cap wins when both modules are installed.
  damage-reduction-cap-percent: 75
  armor-interval-ticks: 20         # Growth / Sugar Rush / Depth Strider+ refresh
  scavenger-on-players: false      # pay Scavenger Coins for player kills too
  looting-plus-on-players: false   # duplicate a player-death drop stack too
  world-blacklist: []              # worlds where enchant effects do nothing

# 54 slots, every slot filled: black border, uniform dark-gray
# inner fill, purple corners only. Slot 4 previews the hand item;
# row 1 is Weapon/Tool/Armor/Ultimate tabs; bottom row is the
# Back arrow 45, Legend 49 (right/shift-click removes), Close barrier 53.
# Legacy alias enchants.anvil-xp-levels-per-enchant still read
# when costs.anvil-xp-levels-per-enchant is absent.
rules:
  - "&d&l✦ LOTUS RULES ✦"
  - "&e1. &fNo griefing or stealing."
  - "&e2. &fNo hacks, dupes or exploits."
  - "&e3. &fBe kind. Small server, friends first."
  - "&e4. &fClaim: &e/lotus claim pos1&f, &epos2&f, &ebuy"
""";
  public static final String DEFAULT_MESSAGES="""
# Lotus messages. & colour codes, placeholders in {braces}.
welcome: "&d&l✦ LOTUS ✦ &fWelcome, &a{player}&f! &e/lotus menu &7· &e/lotus rtp &fto play"
join: "&a+ {identity}"
leave: "&c- {identity}"
death: "&c☠ {identity} &7· &f{detail}"
no-permission: "&cNo permission."
claim-denied: "&c✖ This land is claimed by &f{owner}&c."
lobby-denied: "&c✖ Lobby is protected."
feature-disabled: "&c✖ That feature is disabled in config."
setup-prompt: "&d&l✦ Lotus &7not set up yet. Run &e/lotus setup &7(1 click)."
preset-applied: "&a✔ Profile &f{preset}&a applied &7({toggles} toggles, live)."
preset-failed: "&cProfile {preset} failed to save. Check the console log."
preset-invalid: "&cUnknown profile: &f{input}&c. Use casual, skyblock, hardcore, minimal or custom."
features-set: "&a✔ &f{feature}&a is now {state}&a. Profile: custom."
lobby-spawn-set: "&a✔ Lobby spawn set here."
lobby-generated: "&a✔ Lobby generated: &f{template} &7({blocks} blocks). Undo: &e/lotus lobby undo"
lobby-undone: "&a✔ Lobby region restored from backup."
lobby-no-backup: "&c✖ No lobby backup yet."
crate-duplicate: "&7Duplicate → &6+{coins} Coins"
boss-reward: "&a✔ Boss down! &6+{coins} Coins &7· &d+Crate Key &7(top fighter)"
boss-reward-no-key: "&a✔ Boss down! &6+{coins} Coins"
boss-not-qualified: "&c✖ Boss: under {percent}% of credited player damage = 0 Coins, no key"
reality-check: "&e⚠ Reality check: session net &f{session-net} &7· today &f{today-net} &7Coins ({plays} plays)"
limit-warning: "&e⚠ Daily {kind} limit &f{percent}% &7· &6{amount}&7/&6{limit} Coins"
world-blocked: "&cDisabled in this world."
reloaded: "&a✔ Reloaded."
""";
  public static synchronized void init(Path lotusDir){
    dir=lotusDir;
    try{Files.createDirectories(dir);
      writeIfAbsent(dir.resolve("config.yml"),DEFAULT_CONFIG);
      writeIfAbsent(dir.resolve("messages.yml"),DEFAULT_MESSAGES);
    }catch(Exception ignored){}
    reload();
  }
  static void writeIfAbsent(Path f,String body)throws IOException{
    if(!Files.exists(f))Files.writeString(f,body);}
  public static synchronized String reload(){
    Map<String,String> v=parse(dir.resolve("config.yml"));
    Map<String,String> m=parse(dir.resolve("messages.yml"));
    V=v; M=m; generation++;
    String preset=v.getOrDefault("difficulty.preset","normal");
    Difficulty d=Difficulty.preset(preset);
    if(d==null&&!"custom".equalsIgnoreCase(preset))d=Difficulty.NORMAL;
    if(d==null){ // explicit custom only, clamped by Difficulty
      d=new Difficulty("custom",
        num(v,"difficulty.custom.skill-xp",1),num(v,"difficulty.custom.level-xp",1),
        num(v,"difficulty.custom.coins",1),num(v,"difficulty.custom.shop-price",1),
        num(v,"difficulty.custom.claim-cost",1));}
    else{ // Paper difficulty.presets.<preset>.* single-field overrides
      String pre="difficulty.presets."+d.preset+".";
      if(v.keySet().stream().anyMatch(k->k.startsWith(pre)))
        d=new Difficulty(d.preset,
          num(v,pre+"skill-xp",d.skillXp),num(v,pre+"level-xp",d.levelXp),
          num(v,pre+"coins",d.coins),num(v,pre+"shop-price",d.shopPrice),
          num(v,pre+"claim-cost",d.claimCost));}
    diff=d;
    return d.toString();
  }
  static double num(Map<String,String> v,String k,double def){
    try{return Double.parseDouble(v.getOrDefault(k,""+def));}
    catch(Exception e){return def;}}
  /** YAML subset: indent-nested "key: value", comments, quotes,
   *  block lists, inline lists and flow maps ({a: 1, b: 2}) incl.
   *  block-list flow-map entries (crate.loot) - the exact shapes
   *  the Paper configs use, so Paper values paste in unchanged. */
  static Map<String,String> parse(Path f){
    Map<String,String> out=new LinkedHashMap<>();
    if(f==null||!Files.exists(f))return out;
    List<String> stack=new ArrayList<>(); List<Integer> indents=new ArrayList<>();
    try{for(String raw:Files.readAllLines(f)){
      String line=raw.replace("\t","  ");
      String trimmed=line.trim();
      if(trimmed.isEmpty()||trimmed.startsWith("#"))continue;
      if(trimmed.startsWith("- ")){ // block list item under last section
        if(!stack.isEmpty()){
          String base=String.join(".",stack); int n=0;
          while(out.containsKey(base+"."+n)
              ||hasPrefix(out,base+"."+n+"."))n++;
          putValue(out,base+"."+n,stripComment(trimmed.substring(2).trim()));}
        continue;}
      int indent=line.length()-line.stripLeading().length();
      int colon=keyColon(trimmed);
      if(colon<=0)continue;
      String key=unquote(trimmed.substring(0,colon).trim());
      String val=trimmed.substring(colon+1).trim();
      while(!indents.isEmpty()&&indents.get(indents.size()-1)>=indent){
        indents.remove(indents.size()-1); stack.remove(stack.size()-1);}
      if(val.isEmpty()||val.startsWith("#")){
        stack.add(key); indents.add(indent); continue;}
      List<String> path=new ArrayList<>(stack); path.add(key);
      putValue(out,String.join(".",path),stripComment(val));
    }}catch(Exception ignored){}
    return out;
  }
  static boolean hasPrefix(Map<String,String> m,String pre){
    for(String k:m.keySet())if(k.startsWith(pre))return true;
    return false;}
  /** Colon ending the key (not inside quotes/flow). */
  static int keyColon(String t){
    boolean q=false; char qc=0;
    for(int i=0;i<t.length();i++){char c=t.charAt(i);
      if(q){if(c==qc)q=false;}
      else if(c=='"'||c=='\''){q=true;qc=c;}
      else if(c==':')return i;}
    return -1;}
  static String stripComment(String val){
    if(val.startsWith("\"")||val.startsWith("'"))return val;
    int depth=0; boolean q=false; char qc=0;
    for(int i=0;i+1<val.length();i++){char c=val.charAt(i);
      if(q){if(c==qc)q=false;continue;}
      if(c=='"'||c=='\''){q=true;qc=c;}
      else if(c=='['||c=='{')depth++;
      else if(c==']'||c=='}')depth--;
      else if(depth==0&&c==' '&&val.charAt(i+1)=='#')
        return val.substring(0,i).trim();}
    return val;}
  static String unquote(String v){
    v=v.trim();
    if(v.length()>=2&&((v.startsWith("\"")&&v.endsWith("\""))
        ||(v.startsWith("'")&&v.endsWith("'"))))
      return v.substring(1,v.length()-1);
    return v;}
  /** Split on top-level commas (quotes/flow aware). */
  static List<String> splitFlow(String inner){
    List<String> parts=new ArrayList<>(); int depth=0,start=0;
    boolean q=false; char qc=0;
    for(int i=0;i<inner.length();i++){char c=inner.charAt(i);
      if(q){if(c==qc)q=false;continue;}
      if(c=='"'||c=='\''){q=true;qc=c;}
      else if(c=='['||c=='{')depth++;
      else if(c==']'||c=='}')depth--;
      else if(c==','&&depth==0){parts.add(inner.substring(start,i));start=i+1;}}
    parts.add(inner.substring(start));
    return parts;}
  /** Store one value: scalar, [list] -> key.N, {map} -> key.field
   *  (recursive, so loot entries land at crate.loot.0.chance etc). */
  static void putValue(Map<String,String> out,String joined,String val){
    val=val.trim();
    if(val.startsWith("[")&&val.endsWith("]")){
      String inner=val.substring(1,val.length()-1).trim();
      if(inner.isEmpty()){out.put(joined+".__empty","");return;}
      List<String> parts=splitFlow(inner);
      for(int i=0;i<parts.size();i++)
        putValue(out,joined+"."+i,parts.get(i));
    }else if(val.startsWith("{")&&val.endsWith("}")){
      String inner=val.substring(1,val.length()-1).trim();
      if(inner.isEmpty()){out.put(joined+".__empty","");return;}
      for(String part:splitFlow(inner)){
        int colon=keyColon(part.trim());
        if(colon<=0)continue;
        String k=unquote(part.trim().substring(0,colon).trim());
        putValue(out,joined+"."+k,part.trim().substring(colon+1));}
    }else out.put(joined,unquote(val));}
  public static String get(String k,String def){return V.getOrDefault(k,def);}
  public static boolean has(String k){return V.containsKey(k);}
  public static boolean bool(String k,boolean def){
    String v=V.get(k); if(v==null)return def;
    v=v.trim().toLowerCase(java.util.Locale.ROOT);
    if(v.equals("true")||v.equals("yes")||v.equals("on")||v.equals("1"))return true;
    if(v.equals("false")||v.equals("no")||v.equals("off")||v.equals("0"))return false;
    return def; // typo never silently enables a feature
  }
  /** Paper commands.short-aliases (registration-time on mods). */
  public static boolean shortAliases(){return bool("commands.short-aliases",true);}
  /** Block/inline YAML list at key (key.0, key.1, ...), else def. */
  public static List<String> list(String k,List<String> def){
    List<String> out=new ArrayList<>();
    for(int i=0;V.containsKey(k+"."+i);i++)out.add(V.get(k+"."+i));
    return out.isEmpty()?def:out;}
  /** Sorted config keys under prefix (prefix itself excluded). */
  public static List<String> keys(String prefix){
    List<String> out=new ArrayList<>();
    for(String k:V.keySet())
      if(k.startsWith(prefix+".")&&!k.endsWith(".__empty"))out.add(k);
    Collections.sort(out); return out;}
  /** True when any list key blacklists this dimension. Entries may
   *  be Paper world names (world/world_nether/world_the_end),
   *  dimension paths (overworld/the_nether/the_end) or full ids
   *  (minecraft:overworld); case-insensitive, Paper semantics. */
  public static boolean worldBlocked(String dimId,String... listKeys){
    if(dimId==null)return false;
    String path=dimId.contains(":")?dimId.substring(dimId.indexOf(':')+1):dimId;
    String paper=switch(path){case "overworld"->"world";
      case "the_nether"->"world_nether";case "the_end"->"world_the_end";
      default->path;};
    for(String lk:listKeys)for(String w:list(lk,List.of())){
      String e=w.trim();
      if(e.equalsIgnoreCase(dimId)||e.equalsIgnoreCase(path)
          ||e.equalsIgnoreCase(paper))return true;}
    return false;}
  /** Material config value -> item id: Bukkit UPPER_SNAKE and
   *  vanilla lower_snake / namespaced ids all accepted. */
  public static String mat(String k,String def){
    String v=get(k,null);
    if(v==null||v.isBlank())return def;
    return v.trim().toLowerCase(java.util.Locale.ROOT);}
  /** {name} placeholder fill for config text templates. */
  public static String fill(String template,String... kv){
    String out=template==null?"":template;
    for(int i=0;i+1<kv.length;i+=2)
      out=out.replace("{"+kv[i]+"}",kv[i+1]==null?"":kv[i+1]);
    return out;}
  /** Config text list with placeholders; baked default when absent. */
  public static List<String> textList(String k,List<String> def,String... kv){
    List<String> raw=list(k,def); List<String> out=new ArrayList<>();
    for(String line:raw)out.add(fill(line,kv));
    return out;}
  public static double dbl(String k,double def){return num(V,k,def);}
  /** Legacy mod feature names -> canonical Paper names. */
  static final Map<String,String> FEAT_ALIAS=Map.of(
    "crates","crate","claims","claim","lobby-protection","lobby",
    "chat-format","chat","enchants-anvil","anvil",
    "enchants-grindstone","grindstone","enchants-books","books",
    "gui","skills-gui");
  public static boolean feat(String k){
    String canon=FEAT_ALIAS.getOrDefault(k,k);
    // An explicit legacy key in an old config still wins.
    if(!canon.equals(k)&&V.containsKey("features."+k))
      return bool("features."+k,true);
    return bool("features."+canon,true);}
  public static long lng(String k,long def){
    try{return Long.parseLong(V.getOrDefault(k,""+def).trim());}
    catch(Exception e){return def;}}
  /** First present key wins (Paper name, then legacy alias). */
  public static long lngAny(long def,String... keys){
    for(String k:keys)if(V.containsKey(k))return lng(k,def);
    return def;}
  public static Difficulty difficulty(){return diff;}
  public static long scaleSkillXp(long base){return Difficulty.scale(base,diff.skillXp);}
  public static long scaleLevelXp(long base){return Difficulty.scale(base,diff.levelXp);}
  public static long scaleCoins(long base){return Difficulty.scale(base,diff.coins);}
  /** Quest coins: multiplier floored at 1 so collecting always
   *  beats selling (hard margin, Paper DifficultyScale parity). */
  public static long scaleQuestCoins(long base){
    return Difficulty.scale(base,Math.max(1.0,diff.coins));}
  public static long scaleShopPrice(long base){return Difficulty.scale(base,diff.shopPrice);}
  public static long scaleClaimCost(long base){return Difficulty.scale(base,diff.claimCost);}
  /** Message with {name} placeholders; falls back to baked default. */
  public static String msg(String key,String... kv){
    String s=M.get(key);
    if(s==null)s=parseDefault(key);
    for(int i=0;i+1<kv.length;i+=2)s=s.replace("{"+kv[i]+"}",kv[i+1]);
    return s;
  }
  static String parseDefault(String key){
    for(String line:DEFAULT_MESSAGES.split("\n")){
      if(line.startsWith(key+":")){
        String v=line.substring(key.length()+1).trim();
        if(v.startsWith("\"")&&v.endsWith("\""))v=v.substring(1,v.length()-1);
        return v;}}
    return key;
  }
  /** Persist difficulty preset choice (used by /lotus difficulty). */
  public static synchronized boolean setPreset(String preset){
    return set("difficulty.preset",preset);}
  public static synchronized boolean set(String path,String value){
    Map<String,String> one=new LinkedHashMap<>(); one.put(path,value);
    return setAll(one);}
  /** Line-edit config.yml: set dotted paths, creating sections as
   *  needed, comments preserved. Backup + atomic rename, then
   *  reload live. False = nothing written. */
  public static synchronized boolean setAll(Map<String,String> writes){
    try{Path f=dir.resolve("config.yml");
      List<String> lines=new ArrayList<>(Files.readAllLines(f));
      for(Map.Entry<String,String> w:writes.entrySet())
        setLine(lines,w.getKey(),w.getValue());
      Path bak=dir.resolve("config.yml.bak");
      Files.copy(f,bak,StandardCopyOption.REPLACE_EXISTING);
      Path tmp=dir.resolve("config.yml.tmp");
      Files.write(tmp,lines);
      try{Files.move(tmp,f,StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);}
      catch(AtomicMoveNotSupportedException e){
        Files.move(tmp,f,StandardCopyOption.REPLACE_EXISTING);}
      reload(); return true;
    }catch(Exception e){return false;}
  }
  /** One dotted path in the line list: replace the scalar, or
   *  insert under the deepest existing parent section. */
  static void setLine(List<String> lines,String path,String value){
    // Permission nodes stay one flat key: lotus.chance.gamble: false
    String[] parts=path.startsWith("permissions.")
        ?new String[]{"permissions",path.substring("permissions.".length())}
        :path.split("\\.");
    // Walk sections, tracking the path of each line.
    List<String> stack=new ArrayList<>(); List<Integer> indents=new ArrayList<>();
    int parentLine=-1,parentDepth=0,parentIndent=-1,insertAt=lines.size();
    for(int i=0;i<lines.size();i++){
      String raw=lines.get(i).replace("\t","  ");
      String trimmed=raw.trim();
      if(trimmed.isEmpty()||trimmed.startsWith("#")||trimmed.startsWith("- "))
        continue;
      int indent=raw.length()-raw.stripLeading().length();
      int colon=trimmed.indexOf(':');
      if(colon<=0)continue;
      String key=trimmed.substring(0,colon).trim();
      String val=trimmed.substring(colon+1).trim();
      while(!indents.isEmpty()&&indents.get(indents.size()-1)>=indent){
        indents.remove(indents.size()-1); stack.remove(stack.size()-1);}
      List<String> here=new ArrayList<>(stack); here.add(key);
      boolean section=val.isEmpty()||val.startsWith("#");
      if(String.join(".",here).equals(path)&&!section){
        lines.set(i," ".repeat(indent)+key+": "+value); return;}
      if(section&&here.size()<parts.length
          &&path.startsWith(String.join(".",here)+".")
          &&here.size()>=parentDepth){
        parentLine=i; parentDepth=here.size(); parentIndent=indent;
        insertAt=lines.size();}
      else if(parentLine>=0&&indent<=parentIndent&&i>parentLine
          &&insertAt==lines.size()){
        insertAt=i;} // first line after the parent block
      if(section){stack.add(key); indents.add(indent);}
    }
    // Indent: top-level sections at 0, children +2 per depth.
    List<String> add=new ArrayList<>();
    for(int d=parentDepth;d<parts.length-1;d++)
      add.add(" ".repeat(d*2)+parts[d]+":");
    add.add(" ".repeat((parts.length-1)*2)+parts[parts.length-1]+": "+value);
    lines.addAll(insertAt,add);
  }
}
