# LotusPets configuration

Edit `plugins/LotusPets/config.yml` and `messages.yml`, then `/lotus reload` (live, no restart).
Bad values log `WARN <key> ... using default` and fall back safely - the plugin never crashes on config.
Colors: `&` codes and hex `&#RRGGBB` everywhere.

Split out of LotusShop: on first enable, the `pets`, feature/blacklist and GUI sections migrate from `plugins/LotusShop/config.yml` (messages likewise), and every player's owned/active pets import from `shop.db` into `plugins/LotusPets/pets.db`. Migration imports only players LotusPets does not have yet; LotusShop files are left untouched. Before any migration write to an existing `config.yml`/`messages.yml`, the file is copied to a timestamped `config.yml.bak-<yyyyMMdd-HHmmss>` backup beside it (never overwritten); if the backup cannot be made, the write is skipped. Data writes queue on one bounded async writer (1024 pending, WAL, `synchronous=NORMAL`), coalesced per player: the main thread never waits on disk, and a full queue refuses a pet purchase before charging. The queue drains on disable. Pet base prices scale by difficulty shop-price (super-easy 0.75, easy 0.9, normal 1, hard 1.25) like every coin cost.

## Pets

Default list (`pets.list`, edit freely): wolf/cat 3,000 Coins,
parrot/fox 4,000, axolotl 5,000, allay 8,000 (collection total
27,000). Pets are cosmetic only: no stats, perks, levels,
upgrades, sell or refund path. A pet whose entity type does not
exist on the server version stays listed but refuses cleanly
when bought/called. Buying calls the pet immediately;
`/lotus pets buy <pet>`, `/lotus pets call <pet>`,
`/lotus pets recall` (teleports the active pet to the visible
anchor instantly; also `/pets recall`) and
`/lotus pets dismiss` manage the active pet. If the active
pet's entity dies, despawns or chunk-unloads, it auto-resummons
(with summon message + sound) on Paper, as on the mod.
Pets are tamed to their owner; direct interaction and leashing are refused for
everyone (bucket/milk/shear/ride/storage farming guards) -
control is the GUI and commands. Pets never deal damage.
Pets are cosmetic and invulnerable by default
(`pets.invulnerable: true`): every damage cause is cancelled, so
a pet cannot die. Only if an admin turns invulnerable off does
`pets.friendly-fire: false` (default) cancel player-caused damage
(direct, projectile, TNT, ender crystal) while mobs and the
environment can hurt them; a dead active pet then respawns after
`pets.respawn-cooldown-seconds` (default 60) and returns on join.
Per-player noise and particle toggles live in the GUI (slots
47/51) and as `/lotus pets noise|particles`, persisted per player
over the `pets.noise.default-on` (default off) /
`pets.particles.enabled` defaults. Follow is natural velocity movement, updated every tick:
entity AI stays on (limb/wing animation and block physics
alive) with every vanilla goal removed, awareness off and
target null, so no wander/flee/hunt/water-seek goal can run
and a pet can never escape. The pet runs/flies by velocity
to an anchor right 1.65 + forward 1.65 of the owner
(`pets.follow.right` / `pets.follow.forward`): 2.33 blocks
away, 45 degrees right of view centre - peripheral inside
the 51-degree half-FOV at FOV 70, clear of the crosshair.
The anchor yaw arcs toward the owner at
`pets.follow.anchor-turn-speed` (6 deg/tick) instead of
whipping rigidly on a turn; if the anchor spot is inside a
solid block the mirrored left anchor is used, then straight
behind the owner, and the target is pushed out of the
owner's 1.6-block personal space (a pet the owner backs
into yields aside). Desired velocity is proportional to
anchor error plus the anchor's own velocity, capped at
`pets.follow.max-speed` (0.42 blocks/tick ground) /
`pets.follow.flyer-speed` (0.50 flyer/axolotl) and
acceleration-limited by `pets.follow.accel` (0.08
blocks/tick^2 ground, 0.05 flyer), holding still inside
`pets.follow.settle-radius` (0.35). There is no teleport
along the way: teleport is rescue only, past
`pets.follow.teleport-distance` (14) from the owner, on
world change, or when stuck (wanting to move but barely
displaced for 60 ticks with the owner over 5 away), always
with a particle + sound cue; recall and spawn also
teleport. Wolf/cat/fox stay on their own ground via gravity
(step-assist jump of one block; an owner jump never lifts
them, and below a flying/elytra/boat owner they run
underneath until the rescue), swim at filtered ownerY-0.2
in water, and sit after the owner stands still for
`pets.follow.sit-after-seconds` (20, 0 = never), standing
the tick the owner moves. Parrot/allay hover at
`pets.follow.hover` (1.05), the axolotl hovers at
`pets.follow.swim-hover` (0.9) on land and floats at
filtered ownerY+0.1 in water; hover height follows a
low-pass filtered owner Y (`pets.follow.y-filter` 0.04,
held through a jump arc, rate-clamped 0.03/tick, 0.06 while
the owner flies/glides), hover pets bob gently
(`pets.follow.bob-*`, 0.05 over 60 ticks), and facing turns
at `pets.follow.turn-speed` (10 deg/tick) toward movement,
or toward the owner when settled, with gentle pitch.
Right-clicking
your pet gives hearts + sound (`pets.interact-cooldown-ms`
1500); vanilla interaction stays refused. Pets never push
(no collision). Name `pets.name.format` supports
`{player}` and `{pet}` (legacy `pets.name-format` still read);
`pets.name.visible` defaults `true`: the short pink name is
always visible; set `false` to show it only when looking at
the pet. GUI: pink corners 0/8,
header 4, default 6 cards spaced 20/22/24/29/31/33, Back 45,
noise 47, Legend 49, particles 51, Close 53 barrier, lore
lines at most 32 visible chars.

Placeholders: `pets_owned`, `pets_owned_list`, `pet_active`,
`pet_active_name`.

## Commands and permissions

Primary form `/lotus pets` via the LotusCore router (`buy <pet>`, `call <pet>`, `recall`, `dismiss`, `noise`, `particles`, `admin ...`). Short aliases `/pets` and `/lotuspets` run the same executor; `commands.short-aliases: false` disables only the short forms.

Player commands need `lotus.pets.use` plus the granular node
for the action (`lotus.pets.pets|buy|call|recall|dismiss|noise|particles`,
all default `true`, also enforced on GUI clicks). Admin needs `lotus.pets.admin` (default `op`, also grants the use node) and works from console: `/lotus pets admin reset <player>`, `/lotus pets admin reload`. Full table: `docs/PERMISSIONS.md`.

## Keys (47 leaf values)

| Key | Default |
|---|---|
| `config-version` | `1` |
| `commands.short-aliases` | `True` |
| `features.pets` | `True` |
| `world-blacklists.pets` | `list of 0` |
| `gui.titles.pets` | `'&d&l✦ PETS ✦'` |
| `gui.filler.border` | `'BLACK_STAINED_GLASS_PANE'` |
| `gui.filler.checker` | `'GRAY_STAINED_GLASS_PANE'` |
| `gui.filler.corner` | `'PINK_STAINED_GLASS_PANE'` |
| `gui.filler.name` | `' '` |
| `gui.sounds.click.sound` | `'UI_BUTTON_CLICK'` |
| `gui.sounds.click.volume` | `0.6` |
| `gui.sounds.click.pitch` | `1.2` |
| `gui.sounds.pet.sound` | `'ENTITY_EXPERIENCE_ORB_PICKUP'` |
| `gui.sounds.pet.volume` | `0.7` |
| `gui.sounds.pet.pitch` | `1.4` |
| `gui.sounds.error.sound` | `'ENTITY_VILLAGER_NO'` |
| `gui.sounds.error.volume` | `0.7` |
| `gui.sounds.error.pitch` | `1.0` |
| `gui.click-cooldown-ms` | `300` |
| `pets.respawn-cooldown-seconds` | `60` |
| `pets.invulnerable` | `True` |
| `pets.friendly-fire` | `False` |
| `pets.name.format` | `"&d{pet}"` |
| `pets.name.visible` | `True` |
| `pets.noise.default-on` | `False` |
| `pets.follow.enabled` | `True` |
| `pets.follow.teleport-distance` | `14.0` |
| `pets.follow.right` | `1.65` |
| `pets.follow.forward` | `1.65` |
| `pets.follow.anchor-turn-speed` | `6.0` |
| `pets.follow.hover` | `1.05` |
| `pets.follow.swim-hover` | `0.9` |
| `pets.follow.bob-amplitude` | `0.05` |
| `pets.follow.bob-period-ticks` | `60` |
| `pets.follow.max-speed` | `0.42` |
| `pets.follow.flyer-speed` | `0.50` |
| `pets.follow.accel` | `0.08` |
| `pets.follow.turn-speed` | `10.0` |
| `pets.follow.settle-radius` | `0.35` |
| `pets.follow.y-filter` | `0.04` |
| `pets.follow.sit-after-seconds` | `20` |
| `pets.interact-cooldown-ms` | `1500` |
| `pets.particles.enabled` | `True` |
| `pets.particles.type` | `'HEART'` |
| `pets.particles.count` | `3` |
| `pets.particles.interval-ticks` | `20` |
| `pets.list` | `list of 6` |

## Message keys (26)

- `prefix`
- `not-enough`
- `pet-bought`
- `pet-called`
- `pet-dismissed`
- `pet-none`
- `pet-died`
- `pet-unavailable`
- `pet-unknown`
- `pet-not-owned`
- `usage`
- `player-only`
- `feature-disabled`
- `world-blocked`
- `no-permission`
- `reloaded`
- `alias-disabled`
- `admin-unknown-player`
- `admin-reset-done`
- `admin-usage`
- `pet-cooldown`
- `storage-unavailable`
- `pet-noise-on`
- `pet-noise-off`
- `pet-particles-on`
- `pet-particles-off`
