<div align="center">

<img src="branding/banners/lotus-core.png" alt="Lotus" width="720">

# Lotus

**A free SkyBlock-style RPG suite for Minecraft servers.**

Economy, skills, a GUI shop, custom enchants, crates, pets, claims and a
lobby — seven modules, one project. Players need no client mods.

[![Release](https://img.shields.io/github/v/release/iK4w4/Lotus?color=8b5cf6)](https://github.com/iK4w4/Lotus/releases)
[![Downloads](https://img.shields.io/github/downloads/iK4w4/Lotus/total?color=ec4899)](https://github.com/iK4w4/Lotus/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![CurseForge](https://img.shields.io/badge/CurseForge-download-f16436)](https://www.curseforge.com/minecraft/bukkit-plugins/lotus)
[![Hangar](https://img.shields.io/badge/Hangar-Paper-2ea44f)](https://hangar.papermc.io/iK4w4/LotusCore)

**[Download](#download)** · **[Modules](#modules)** · **[Screenshots](#screenshots)** · **[Install](#install)** · **[FAQ](#faq)** · **[Support](#support)**

</div>

---

## Download

| Where | What |
|---|---|
| [**CurseForge**](https://www.curseforge.com/minecraft/bukkit-plugins/lotus) | All loaders, one project — easiest |
| [**Hangar**](https://hangar.papermc.io/iK4w4/LotusCore) | Paper / Purpur |
| [**GitHub Releases**](https://github.com/iK4w4/Lotus/releases) | Every jar, attached to each release |

Download **LotusCore** plus only the modules you want. Every file must have
the **same loader ending** — never mix loaders.

| Your server | File ending | Example |
|---|---|---|
| Paper 1.20.5 – 26.4.1 | `paper-modern` | `LotusCore-0.1.0-paper-modern.jar` |
| Paper 1.16.5 – 1.20.4 | `paper-classic` | `LotusCore-0.1.0-paper-classic.jar` |
| Purpur 1.20.6 – 26.4.1 | `paper-modern` | same file as Paper |
| Fabric 26.3 / 26.4.1 | `fabric-26.3` / `fabric-26.4.1` | plus Fabric API |
| NeoForge 26.3 / 26.4.1 | `neoforge-26.3` / `neoforge-26.4.1` | |
| Quilt 26.3 | `fabric-26.3` | no separate Quilt file |

## Modules

Core is required. Every other module is optional — take one, take all.

| | Module | What it adds |
|---|---|---|
| <img src="branding/icons/lotus-core-icon.png" width="40"> | **LotusCore** | Coins economy, player Level to 120, menus, sidebar, difficulty presets |
| <img src="branding/icons/lotus-skills-icon.png" width="40"> | **LotusSkills** | 7 skills to level 60, quests, jobs, abilities |
| <img src="branding/icons/lotus-shop-icon.png" width="40"> | **LotusShop** | GUI shop, sell loot, permanent perks, backpack |
| <img src="branding/icons/lotus-world-icon.png" width="40"> | **LotusWorld** | Protected lobby, land claims, homes, RTP, shared boss |
| <img src="branding/icons/lotus-enchants-icon.png" width="40"> | **LotusEnchants** | 28 custom enchants, Ultimate enchants, item rarity by enchant count |
| <img src="branding/icons/lotus-chance-icon.png" width="40"> | **LotusChance** | 6 crate tiers and coin games, honest average return 92.4%–92.6% |
| <img src="branding/icons/lotus-pets-icon.png" width="40"> | **LotusPets** | Companion pets that follow, sit and swim beside you |

## Why Lotus

- **One suite, not seven plugins to glue together** — shared Coins, menus,
  config style and difficulty across every module.
- **SkyBlock-style progression for survival/SMP** — skills, levels, shop,
  enchants and crates without island generation.
- **Honest numbers** — crate return, prices and refunds are shown in game
  and match the code. No hidden odds.
- **Difficulty presets** — super-easy to hard scale earnings, prices and
  XP together. Odds and fairness never change.
- **No client mods** — everything runs on the server. Players just join.
- **Free and open source** — MIT, no paid tiers, no locked features.

## Screenshots

<div align="center">

| | |
|---|---|
| <img src="branding/gallery/lotus-01-menu-preview.jpg" width="420"><br>**Main menu** | <img src="branding/gallery/lotus-10-sidebar-tab-preview.jpg" width="420"><br>**Sidebar and tab list** |
| <img src="branding/gallery/lotus-03-skills-preview.jpg" width="420"><br>**Skills** | <img src="branding/gallery/lotus-05-shop-preview.jpg" width="420"><br>**GUI shop** |
| <img src="branding/gallery/lotus-12-enchants-mythic-item-preview.jpg" width="420"><br>**Mythic item** | <img src="branding/gallery/lotus-15-pets-called-preview.jpg" width="420"><br>**Companion pet** |

</div>

More screenshots on [CurseForge](https://www.curseforge.com/minecraft/bukkit-plugins/lotus).

## Install

1. Download **LotusCore** and the modules you want, all with the same
   loader ending (see the table above).
2. Put the jars in `plugins/` (Paper/Purpur) or `mods/` (Fabric/NeoForge/Quilt).
   Fabric servers also need Fabric API.
3. Restart the server.
4. Run `/lotus setup` in game and follow the menu.
5. Players open everything with `/lotus menu`.

Back up your server before updating or switching loaders.

## FAQ

<details>
<summary><b>Is Lotus free?</b></summary>

Yes. Free and open source under the MIT license. No paid version.

</details>

<details>
<summary><b>Do players need mods?</b></summary>

No. Lotus runs on the server only. Players join normally.

</details>

<details>
<summary><b>Is this island SkyBlock?</b></summary>

No. Lotus is SkyBlock-style progression for survival and SMP servers:
economy, skills, shop, enchants, crates, pets, claims and lobby. It does
not generate SkyBlock islands.

</details>

<details>
<summary><b>Which files do I download?</b></summary>

LotusCore plus the modules you want, all with the same loader ending.
Paper/Purpur use `paper-modern`, older Paper uses `paper-classic`,
Fabric 26.4.1 uses `fabric-26.4.1` files plus Fabric API.

</details>

<details>
<summary><b>Can I use only some modules?</b></summary>

Yes. LotusCore is required; every other module is optional.

</details>

## Building

Paper modules build with Maven:

```bash
./mvnw package -Pmodern
./mvnw package -Pclassic
```

Fabric/NeoForge sources live in `platforms26/`. Docs for config,
permissions and the API are in [`docs/`](docs/).

## Support

- **Telegram:** [@AskKawaBot](https://t.me/AskKawaBot)
- **Issues:** [GitHub Issues](https://github.com/iK4w4/Lotus/issues)
- **Website:** [ik4w4.github.io](https://ik4w4.github.io/)

---

<div align="center">

Made with AI help · Free and open source · [MIT License](LICENSE)

</div>
