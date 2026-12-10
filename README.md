# Potato Engine

**Potato Engine** is a Paper-only custom content and resource-pack engine, forked from
[ResourcePack AI RP Engine](https://github.com/ResourcePackAI/rp-engine) and independently
maintained at [PotatoSheesh94/rp-engine](https://github.com/PotatoSheesh94/rp-engine).

It provides custom items, blocks, placeable furniture, animated model rigs, player emotes,
sounds, chat icons, GUI screens, HUD overlays, scoreboards, recipes, entities and liquids.
Content is authored in files on your server and compiled into downloadable Minecraft resource
packs. It uses vanilla Java clients and server-side Paper APIs only. No Fabric, Forge,
NeoForge or client-side mod is required.

## Compatibility

- **Server:** Paper 26.4 only. Spigot, Bukkit-only servers, Folia and other forks are not supported.
- **Java:** Java 25 or newer.
- **Minecraft client:** use a 26.4 client with the server's generated resource pack.
- **Build:** Gradle 9.9.3 and the Paper 26.4 API.

The plugin deliberately retains its internal Bukkit plugin identifier, `RPEngine`, and the
`plugins/RPEngine` data directory. This preserves persistent-data keys, placed models, content,
configuration and integrations when upgrading from the upstream fork. The distributable jar
is named `PotatoEngine.jar`.

## Quick start

1. Download `PotatoEngine.jar` from the repository's Releases page.
2. Place it in the Paper server's `plugins/` directory.
3. Start Paper 26.4 once to create `plugins/RPEngine/`.
4. Add a namespace folder under `plugins/RPEngine/content/`.
5. Run `/rp reload`.

Example:

```text
plugins/RPEngine/content/
  mypack/
    pack.yml
    items/gems.yml
    assets/textures/item/ruby.png
```

```yaml
# items/gems.yml
ruby:
  material: DIAMOND
  name: "Ruby"
```

Then run `/rp give mypack:ruby`.

## Commands

The primary command is `/rp` (aliases: `/rpe`, `/rpengine`). Run `/rp` in-game for the
available command tree. Administrative permissions use the `rpengine.*` namespace, retained
for compatibility with existing permission assignments.

## Integrations

Optional integrations such as Geyser, PlaceholderAPI, MythicMobs, WorldGuard and Citizens remain
soft dependencies. They are not bundled into the plugin. ResourcePack AI Studio features are
kept as optional compatibility integrations; the core content loader and pack builder do not
require a Studio account.

Local same-port pack hosting is the default. Studio editing, upstream telemetry and the legacy
SpigotMC update checker are disabled by default. Existing configuration files are migrated to
those privacy-preserving defaults. External upload, sync and distribution integrations remain
available only when explicitly configured.

## Testing

Unit tests and a real Paper 26.4 integration harness are run by GitHub Actions.
You can run both locally with:

```bash
./gradlew clean test build
node integration/run.mjs
```

The integration harness boots real Paper servers and checks content loading, generated biomes,
buckets, commands, blocks, events and model-rig cleanup.

## Building

Requirements: JDK 25 and internet access for dependency resolution.

```bash
./gradlew clean test
./gradlew build
```

The shaded plugin jar is written to `build/libs/PotatoEngine-1.0.0-alpha.1.jar`.
The optional `deployToServer` task copies it to a Paper test server:

```bash
./gradlew deployToServer -PserverDir=/path/to/paper-26.4
```

## API compatibility

The public Java API package remains `ai.resourcepack.engine.api` in this first independent
release so existing integrations can migrate without an immediate package rename. Internal
implementation packages are not a stable API. A future major release may introduce a new
namespace with a documented migration path.

## Upstream and license

This project is a modified fork of ResourcePack AI RP Engine. The upstream project and its
contributors retain their original copyright. Changes in this fork are marked in Git history
and distributed under the upstream **GPL-3.0-or-later** license. See [LICENSE](LICENSE) and
[FORK_NOTICE.md](FORK_NOTICE.md).
