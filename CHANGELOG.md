# Changelog

## 1.0.0-alpha.1 - 2026-12-10

Initial independent Potato Engine modernization branch.

- Target Paper 26.4 only and Java 25.
- Move build to Gradle 9.9.3 and Shadow 9.6.1.
- Update Paper, Geyser, PlaceholderAPI, MythicMobs, WorldGuard, Citizens,
  Night Config and JUnit dependency targets.
- Add Minecraft 26.4 resource-pack format handling.
- Replace removed Spigot configuration access with a Paper-compatible
  server-file read.
- Update Geyser sound registry and resource-pack registration calls.
- Replace deprecated Paper inventory, potion, recipe, anvil and attribute
  modifier APIs with current view/component APIs.
- Disable upstream telemetry, update checking and Studio editor defaults.
- Use local same-port resource-pack hosting by default.
- Add config migration, fork notice and GitHub Actions build/test workflow.
