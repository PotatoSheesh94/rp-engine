# RP Engine

A custom content engine for Spigot, Paper and Folia servers. Custom items, blocks,
furniture you can place and sit on, animated model rigs, player emotes,
sounds, chat icons, GUI screens, HUD overlays, scoreboards, recipes, entities
and liquids — all defined in a folder of YAML on your own server, and all
served to players as a resource pack the plugin builds for you.

You write the content. The engine writes the pack.

```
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

`/rp reload`, then `/rp give mypack:ruby`. The texture, the model, the pack
and the `minecraft:item_model` component that ties them together are all
derived.

## Editing in a browser

`/rp edit mypack:chair` hands you a link. It opens the thing in the right
editor at [resourcepack.ai](https://resourcepack.ai), you move the cubes
around, press **Send to server**, and `assets/models/chair.bbmodel` on your own
machine changes and reloads.

```
/rp edit <id>      open it
/rp edit           the links you have open
/rp edit close     end them
```

**One argument, and it works out which editor.** An id is unique across the
registry, so the server already knows whether `mypack:chair` is an item or a
vehicle — asking you to say so again would be asking you to repeat it. A 3D
item opens in the model editor, a flat sprite in the pixel editor, a vehicle in
the vehicle editor.

**No account and no sign-in.** The link works once, lasts three hours, and
carries only the thing you named — one model, one texture, one vehicle's
settings. Nothing on your server changes until you press the button: the
editor saves as you work, and none of that reaches you.

A `.bbmodel` comes back as a `.bbmodel`, with the geometry, the bones, the
animations and the art all still inside the one file. A vehicle comes back as
the same entry in the same YAML file, with the rest of the file — its other
vehicles, your comments — untouched.

Turn it off in `config.yml` under `edit:` if you would rather nothing here
talked to the outside world. Everything else works exactly the same.

## Requirements

- **Minecraft 1.19.4 or newer.** The floor is where display entities arrived;
  a placed model is one, so there is no reduced version of the feature below
  it and the plugin refuses to start rather than half-work.
- **Java 17 or newer** for the plugin bytecode. Paper 26.4 itself requires Java 25; the engine is compiled against its API with JDK 25 but still emits Java 17 bytecode.
- Spigot, Paper, or any fork of either.

Everything between 1.19.4 and current works, degrading feature by feature
rather than refusing. The startup report names every capability your server
version does not have and what you lose without it — see `Feature` in the
`api` package, which is the whole of that policy.

## Installing

Drop `RPEngine.jar` in `plugins/` and start the server. It creates
`plugins/RPEngine/content/` and builds an empty pack; add a namespace folder
and `/rp reload`.

## Documentation

| | |
|---|---|
| [`FORMAT.md`](FORMAT.md) | The content folder. Every file, key and default. This is the reference for writing content. |
| [`API.md`](API.md) | For plugin developers: the services, the events, and what is guaranteed to keep working. |

## For plugin developers

The `ai.resourcepack.engine.api` package is the supported surface: `Items`,
`Models`, `Emotes`, `Sounds`, `Icons`, the `ContentRegistry`, and the events
in `api.event`. Nothing under `core` is API, and it changes without notice.

Everything hangs off the plugin instance, so add `softdepend: [RPEngine]` to
your own `plugin.yml` and ask for it by name:

```java
RPEnginePlugin engine = (RPEnginePlugin) Bukkit.getPluginManager().getPlugin("RPEngine");

ContentId ruby = ContentId.parse("mypack:ruby").orElseThrow();
Optional<ItemStack> stack = engine.items().create(ruby);
```

`API.md` has the rest, including which events are cancellable and what
cancelling one actually prevents.

## Building

```bash
./gradlew build
```

The jar lands in `build/libs/`. The project uses Gradle 9.9.4 and JDK 25
to compile and test against the latest Paper 26.4 API:

```bash
./gradlew clean build
```

The compiler uses the Paper 26.4 API, but the shipped plugin bytecode remains
Java 17 so the engine's 1.19.4 runtime floor is preserved. The oldest-API
source and bytecode-linkage audit runs automatically as part of Gradle's
normal `check` lifecycle. It compiles against Spigot 1.19.4 and checks the
shaded JAR for newer Bukkit references that were not isolated behind a
version-specific implementation.

`integration/` is a second plugin that drives this one against a real Paper
server; `node integration/run.mjs` runs it. Several defects have been caught
there and nowhere else.

## ResourcePack AI Studio

[resourcepack.ai](https://resourcepack.ai) is a web editor that can generate
content and push it straight to a running server, which is where this plugin
came from. It is **one content source among several, and never the contract**:
a hand-authored content folder gets a complete plugin, and anything that only
works with Studio in the picture is a bug in this repository. `/rp sync
<code>` is the whole of the connection, and a server that never runs it loses
nothing but the pushing.

## Licence

GPL-3.0-or-later. See [`LICENSE`](LICENSE).

The jar bundles [Java-WebSocket](https://github.com/TooTallNate/Java-WebSocket)
(MIT), [FastBoard](https://github.com/MrMicky-FR/FastBoard) (MIT) and
[night-config](https://github.com/TheElectronWill/night-config) (LGPL-3.0),
all relocated so this plugin cannot break another plugin's copy.
Everything else — the Spigot API, Geyser, PlaceholderAPI, MythicMobs,
WorldGuard, Citizens — is compile-only and comes from the server at runtime.
