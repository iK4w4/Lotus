# Lotus dependency rule

**LotusCore is required for every module. Modules are optional to each other.**

| Module | Requires | Optional siblings |
|---|---|---|
| LotusCore | — | Vault, LuckPerms, PlaceholderAPI, auth plugins (AuthMe etc.) |
| LotusSkills | LotusCore | Shop, World, Enchants, Chance, Pets, LuckPerms |
| LotusShop | LotusCore | Skills, World, Enchants, Chance, Pets, LuckPerms |
| LotusWorld | LotusCore | Skills, Shop, Enchants, Chance, Pets, LuckPerms |
| LotusEnchants | LotusCore | Skills, Shop, World, Chance, Pets, LuckPerms |
| LotusChance | LotusCore | Shop (Coin Boost read), LuckPerms |
| LotusPets | LotusCore | LuckPerms |

- `plugin.yml`: `depend: [LotusCore]`, siblings in `softdepend` only.
- Missing Core: Paper refuses the module with a clear console dependency error. Install LotusCore same tier (Classic 1.16.5–1.20.4 / Modern 1.20.5–26.4.1) and same release version.
- Wrong tier/version: match tier + version across all jars; do not mix Classic/Modern.
- Menu cards for missing modules show install hint, never crash.
- Removing any sibling module: others keep loading; its commands/cards disappear.

## Advice: friction vs listings
More listings = more discovery surfaces, but every extra required download loses
installs. Core-required is standard (like LuckPerms/Vault ecosystems) and keeps
economy/API single-source. Mitigate friction: bundle all-in-one zip, link Core
first in every listing, state "Requires LotusCore" in first line, same version
train. Do not make siblings depend on each other.
