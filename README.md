# Lotus

![Lotus](https://cdn.modrinth.com/data/q7iAQIAj/images/d57a741781c9b08a2af71365edb3dd7f7d7322ca.png)

**Free SkyBlock-style RPG suite for Minecraft servers.**
Economy and Coins, seven skills, quests and jobs, a GUI shop, 28 custom
enchants, crates and coin games, companion pets, land claims, a protected
lobby and a shared boss.

One project, seven modules. Download **LotusCore** plus only the modules
you want. Players need no client mods.

## Download

- **CurseForge (all loaders, one project):**
  https://www.curseforge.com/minecraft/bukkit-plugins/lotus
- **Hangar (Paper):** https://hangar.papermc.io/iK4w4/LotusCore
- **GitHub Releases:** jars attached to each release here.

## Which files?

Pick files with the **same loader suffix**, never mix loaders.

| Server | Files |
|---|---|
| Paper 1.20.5–26.4.1 | `paper-modern` |
| Paper 1.16.5–1.20.4 | `paper-classic` |
| Purpur 1.20.6–26.4.1 | `paper-modern` |
| Fabric 26.3 / 26.4.1 | `fabric-26.3` / `fabric-26.4.1` + Fabric API |
| NeoForge 26.3 / 26.4.1 | `neoforge-26.3` / `neoforge-26.4.1` |
| Quilt 26.3 | `fabric-26.3` |

Example: a Paper 26.4.1 server downloads
`LotusCore-0.1.0-paper-modern.jar` plus `LotusPets-0.1.0-paper-modern.jar`.
A Fabric 26.4.1 server downloads the `fabric-26.4.1` files plus Fabric API.

## Modules

- **LotusCore** — required. Coins, levels to 120, menus, difficulty.
- **LotusSkills** — 7 skills to level 60, quests, jobs.
- **LotusShop** — GUI shop, sell loot, perks, backpack.
- **LotusWorld** — lobby, land claims, homes, RTP, boss.
- **LotusEnchants** — 28 custom enchants, Ultimate enchants, rarity.
- **LotusChance** — 6 crate tiers, coin games, honest return 92.4%–92.6%.
- **LotusPets** — companion pets that follow you.

## Screenshots

![Menu](https://cdn.modrinth.com/data/q7iAQIAj/images/0ce57e38f1127af4ba1aa425fc6188006d597ee0.png)
![Skills](https://cdn.modrinth.com/data/QMNCQDKQ/images/aa0f09fb6aa02e22ea77fd1260ccc0a9be485b6d.png)
![Shop](https://cdn.modrinth.com/data/JYUGt3iD/images/82d8fef2af53b32258da85d481fc048e4181ff01.png)
![Mythic item](https://cdn.modrinth.com/data/teAeZ5rD/images/f26d8c7336835c8793cf979b208fa98550d9b9c0.png)

More screenshots on [CurseForge](https://www.curseforge.com/minecraft/bukkit-plugins/lotus).

## FAQ

**Is Lotus free?** Yes, free and open source under MIT.

**Do players need mods?** No. Lotus runs on the server.

**Is this island SkyBlock?** No. Lotus is SkyBlock-style progression for
survival and SMP servers. It does not generate islands.

**Can I use only some modules?** Yes. Core is required, the rest optional.

## Build

Paper modules build with Maven (`./mvnw package`, profiles `modern` and
`classic`). Fabric/NeoForge sources live in `platforms26/`.

Back up your server before updating or switching loaders.

## Support

Telegram: @AskKawaBot — https://t.me/AskKawaBot

Made with AI help. Free and open source, MIT license.
