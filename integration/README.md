# Paper 26.4 integration harness

This harness boots a real Paper 26.4 server with Potato Engine and a small
companion test plugin. It needs no Minecraft client or external plugins.

```bash
node integration/run.mjs                 # all scenarios
node integration/run.mjs buckets events  # selected scenarios and prerequisites
node integration/run.mjs --keep          # leave the server folder behind
```

It builds the plugin and harness jars, downloads the latest Paper 26.4 build
(cached in `integration/.cache`), and boots a fresh test server for each
scenario. Every check prints an `RPTEST` line; the runner exits non-zero if
any check fails. A full run takes several minutes.

The Paper jar can be supplied with `--paper <path>` or
`RPENGINE_TEST_PAPER`.

## Scenarios

- Content loading and dialogs
- Generated liquid biomes and restart behavior
- Bucket placement and reload behavior
- Command registration and disabling
- Public event behavior
- Block placement and bookkeeping
- Orphaned model-rig cleanup

The harness deliberately uses a real Paper server because biome registration,
chunk updates, persistent entity data and command registration cannot be
validated by isolated unit tests.

## Scope

Potato Engine supports Paper 26.4 only. The old Folia session test is retained
under `integration/folia/` as historical source material, but it is not part
of this project and is not a supported test target.
