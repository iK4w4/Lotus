# Lotus addon template

Minimal working addon: `/lotus hello [coins]`, module registration for
`/lotus version`, economy read, `CoinsChangeEvent` + `LevelUpEvent`
listeners. Copy this folder and rename package, class and plugin name.

## Rules of the contract

- `depend: [LotusCore]` in plugin.yml - Core loads first, the API is
  live in your `onEnable`.
- Primary command form is `/lotus <sub>` via
  `api.registerSubcommand(name, permission, handler)`. Short top-level
  aliases are your own plugin.yml commands; keep them optional.
- Compile against the LotusCore jar of ONE tier (classic
  1.16.5-1.20.4 / Java 8, modern 1.20.5+ / Java 21) and set
  `api-version` to match (`1.16` / `1.20.5`). Never shade LotusCore.
- Check `LotusAPI.API_VERSION_MAJOR` if you use newer API methods.
- Full guide: `../../docs/API.md`.

## Build

Maven (pom.xml points at the classic jar in this repo):

    mvn package

Or install the Core jar into your local Maven repo and use a normal
`provided` dependency:

    mvn install:install-file -Dfile=LotusCore-0.1.0-classic.jar \
      -DgroupId=io.github.ik4w4 -DartifactId=lotus-core \
      -Dversion=0.1.0 -Dpackaging=jar

Gradle equivalent is in `../../docs/API.md`. Drop the built jar next
to LotusCore in `plugins/`, restart, type `/lotus hello coins`.
