# Lotus presets — beginner guide

No config editing needed. Install **LotusCore** plus any modules you
want, start the server, join as op, run:

```text
/lotus setup
```

Pick a profile card. Done — difficulty and every feature toggle are
set for you and applied live, no restart.

## The profiles

| Profile | For | Difficulty | Features |
|---|---|---|---|
| **Casual** | Friends server, relaxed | super-easy | Everything friendly on, gambling off |
| **SkyBlock** | Full grind, long-term goals | super-easy | Every system on, incl. crates + gambling |
| **Hardcore** | Slow, earned progress | hard | No daily/streak handouts, no /back or TPA |
| **Minimal** | Lightest server | normal | Coins + Level only, all extras off |
| **Custom** | Technical owners | unchanged | Nothing touched — your config rules |

Same thing without the GUI:

```text
/lotus preset            show profiles + current
/lotus preset casual     apply one
```

## What a profile does and does not do

- Writes `difficulty.preset` in LotusCore and `features.*` toggles in
  each **installed** module's `config.yml`, then reloads live.
- Modules you did not install are skipped. Core + Skills alone is a
  valid, light install; add Shop/World/etc. later and re-apply.
- Never touches player data, balances, prices or XP tables.
- Fresh install before any preset: difficulty `normal`, profile `custom`, every feature on (including gambling), UTC reset timezone. Picking Casual turns gambling off; super-easy only comes from Casual/SkyBlock.
- `features.nametag` in LotusWorld is not part of any preset; presets leave it as-is (on by default), even Minimal. Flip it by hand with `/lotus features world nametag off`.
- Safe to re-apply or switch any time.
- Every module config is backed up, then written atomically. If a
  module's config is corrupt or a write/reload fails, the reply
  says the profile only partially applied and names the failed
  modules - the counts are toggles actually written, never
  planned. Fix the named config and re-apply.

## After the preset: small tweaks

```text
/lotus features                      list every toggle + state
/lotus features chance gamble off    flip one feature
/lotus difficulty easy               change only the reward speed
/lotus config get core economy.starting-balance
/lotus config set core economy.starting-balance 500
```

Flipping a toggle by hand marks the profile `custom` — that is
normal, nothing breaks.

## Custom items without code

Edit `plugins/LotusCore/custom-items.yml`, then `/lotus reload`:

```yaml
items:
  dragon-token:
    material: DRAGON_EGG
    name: "&5&lDragon Token"
    lore: ["&7Trade it in."]
    glow: true
```

```text
/lotus item give dragon-token Steve 1
/lotus item list
```

Shop items/categories and quests are config too:
`plugins/LotusShop/config.yml` (`shop.categories`) and
`plugins/LotusSkills/config.yml` (`quests.daily` / `quests.weekly`).

Technical owners: see [EXPANDING.md](EXPANDING.md) and
[API.md](API.md).
