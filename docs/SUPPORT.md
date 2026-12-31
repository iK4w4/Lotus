# Lotus support

Support: @AskKawaBot on Telegram

Lotus is free and open source under the MIT license, by iK4w4. Disclosure: Lotus was developed with AI assistance. Test it on a copy of your server and keep backups before using it on a live world.

## Before asking

Check these in order; most install problems are one of them:

1. **Paper jars are Paper only. Folia is not supported.** Do not install the Paper jars on a Folia server. Modern jars are boot-tested on Purpur 26.4.1 (build 2670, all 7 modules); other Purpur versions, Spigot and Bukkit are not claimed. Fabric and NeoForge have separate 26.3 / 26.4.1 jars — never mix them with Paper jars; the Fabric 26.3 jars are boot-tested on Quilt Loader 0.30.2 (Minecraft 26.3 only), Quilt 26.4.1 is not claimed.
2. **Tier match.** Modern (primary) is Paper 1.20.5 – 26.4.1. Classic is Paper 1.16.5 – 1.20.4 and is frozen at 0.1. One tier per server; do not mix Classic and Modern jars.
3. **LotusCore installed.** Every other module requires LotusCore from the same tier and the same release version, and refuses to load without it.
4. **Same release everywhere.** Keep every Lotus jar on the same version.
5. **Fresh defaults.** Before any preset: difficulty normal, profile custom, every feature on including gambling, UTC reset timezone. That is the shipped default, not a bug.
6. **Preset picked.** Join as op and run `/lotus setup`, or apply one with `/lotus preset casual|skyblock|hardcore|minimal|custom`. See [PRESETS.md](PRESETS.md).
7. **Offline-mode auth.** Lotus has no login system. On an offline-mode server, run an auth plugin and keep registration on; without it, player names can be impersonated. LotusCore logs a severe startup warning when it detects that setup.
8. **Console log.** Read the startup lines for each Lotus module. A missing dependency, a wrong tier or a config error is named there.

## What to send with a bug report

Send the whole block, filled in. A report without versions and log lines usually cannot be acted on.

```text
Lotus version:
Tier: Modern / Classic
Paper version and build:
Java version:
Modules installed (jar file names):
Preset: Casual / SkyBlock / Hardcore / Minimal / Custom
Online-mode or offline-mode (auth plugin name if offline):
What I did (exact command or GUI click):
What I expected:
What happened instead:
Console log lines around the problem (paste text, not a screenshot):
Config changes from default (file and lines):
```

Rules for the report:

- Paste log text. Do not send a screenshot of the console.
- Never send passwords, tokens, server IPs you keep private, or player data files.
- Say whether the problem also happens with default config on a test copy. That one answer separates a Lotus bug from a config or plugin conflict.
- One problem per report. Include the exact command or the GUI name and the slot you clicked.

## Common answers

**A module does not load.**
LotusCore is missing, from the wrong tier, or from a different release. Install the matching LotusCore jar and restart. The console dependency error names the missing plugin.

**A menu card is gray.**
That module is not installed. The gray card is an install hint, not an error. Add the module jar from the same tier and release, then restart.

**A feature is off.**
Check the preset and toggles: `/lotus preset` shows the current profile, `/lotus features` lists every toggle and its state, and `/lotus features <module> <feature> on|off` flips one live.

**Rewards feel too slow or too fast.**
Change reward speed with `/lotus difficulty super-easy|easy|normal|hard|custom`, or pick another preset with `/lotus setup`. Presets never touch player data, balances, prices or XP tables.

**Prices, XP or rewards need changing.**
Numbers live in `config.yml` in each plugin folder, and messages in `messages.yml`. Edit, then run the module reload command or `/lotus reload` where supported; number changes that need a restart are called out in the config comments. Per-module config guides: `docs/CONFIG-LotusCore.md`, `docs/CONFIG-LotusSkills.md`, `docs/CONFIG-LotusShop.md`, `docs/CONFIG-LotusWorld.md`, `docs/CONFIG-LotusEnchants.md`, `docs/CONFIG-LotusChance.md`, `docs/CONFIG-LotusPets.md`.

**Crates or gambling look wrong.**
Crates and gambling use in-game Coins only, with exact chances and return rates shown in the GUI and config. Send the tier or game, the bet, your balance before and after, and the console lines. A crash during a gamble refunds the bet instead of paying the rolled outcome.

**Data safety and backups.**
Each module keeps its own SQLite file inside its plugin folder. Back up the whole `plugins/Lotus*` folders together with your world backups, and restore them together.

**Removing a module.**
Remove that module jar and restart. The remaining modules keep loading; the removed module's commands and menu card disappear. Enchanted items from LotusEnchants stay harmless vanilla items without the jar.

## Where things are documented

- Presets and beginner setup: [PRESETS.md](PRESETS.md)
- Dependencies and tier rules: [DEPENDENCIES.md](DEPENDENCIES.md)
- Permissions: [PERMISSIONS.md](PERMISSIONS.md)
- Custom items, config-defined content and the addon API: [EXPANDING.md](EXPANDING.md) and [API.md](API.md)
- Listing text: `listings/lotus.md` (flagship) plus one file per module in `listings/`
