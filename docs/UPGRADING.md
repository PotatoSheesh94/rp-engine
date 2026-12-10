# Upgrading to Potato Engine 1.0.0-alpha.1

## Server requirements

- Paper 26.4
- Java 25 or newer
- A matching Minecraft Java 26.4 client

This build is Paper-only. Do not install it on Spigot, Bukkit-only servers,
Folia, Fabric, NeoForge or Forge.

## Upgrading from ResourcePack AI RP Engine

1. Back up the entire server, especially `plugins/RPEngine/`, worlds and
   resource-pack files.
2. Stop the server.
3. Remove the old RP Engine jar from `plugins/`.
4. Install `PotatoEngine.jar`.
5. Start the server and inspect the console for migration or compatibility
   warnings.

The plugin identifier deliberately remains `RPEngine`. The existing data
folder, persistent-data namespaced keys, command namespace and public Java API
package are retained. Your existing content and placed-model records therefore
remain in their original location.

The first startup migrates `config.yml` to version 13:

- The default ResourcePack AI upload host changes to local same-port hosting
  when its original default address is unchanged.
- The Studio editor is disabled by default.
- Anonymous upstream telemetry is disabled.
- The upstream SpigotMC update checker is removed.

A custom external pack-host address is preserved. If you intentionally use
ResourcePack AI hosting, Studio editing, sync or distribution, review the
relevant settings and explicitly enable those integrations.

## Resource-pack delivery

The default `host.mode: same-port` serves the generated pack on the Minecraft
server port. It does not require a second port or an external host, but it
does not work behind a proxy that only forwards Minecraft traffic. For a
proxy deployment, configure `own-port` and set the public address to a
reachable host and allocated port.

## Rollback

Do not downgrade the jar after the config migration without restoring your
backup. Keep the old jar and backup until the Paper 26.4 server has been
tested with players and all custom content has been checked.
