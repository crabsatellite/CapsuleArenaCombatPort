# Capsule Arena Combat Port

Capsule Arena is a mecha combat framework for Minecraft Java 1.21.1 and
NeoForge. It models actors, moves, weapons, and presentation through
external content packs. The project draws on compatibility research
with SD Gundam Online.

## Gameplay showcase

[![Mecha combat in a Minecraft city at night](docs/media/bilibili-showcase.webp)](https://www.bilibili.com/video/BV1nbnb6BECp/)

[Watch 我把SD敢达搬进了MC! on Bilibili](https://www.bilibili.com/video/BV1nbnb6BECp/).
The still is taken from the development showcase at 5:15.

## Development

Use Java 21. Use a C compiler on PATH to build the bundled Lua runtime. Build the framework JAR with Gradle.

```powershell
.\gradlew.bat jar
```

## Photon shader compatibility

If rounded unit surfaces show triangular patches in Iris, use the optional
[Photon compatibility tool](tools/photon/README.md) to generate a separate shader pack.

## Install content

With no external packs configured, the framework JAR loads its 4 bundled
built-in default units (`90001`–`90004`) out of the box. When external packs are
installed, those built-in default units automatically coexist (merging with
custom standalone packs, adapting missing `90001`–`90004` entries into an
external content identity root when absent, or yielding cleanly when the
installed collection already provides `90001`–`90004`).

Each entry in `capsulearena/content-roots.txt` points to a collection
directory with its `content-identity.json` and immediate child packs
containing `pack.json` or `pack.mcmeta`.
For the default `capsulearena/packs/` installation, copy the **contents**
of the exporter collection into `packs/` so each pack is directly beneath
that directory. Add-on collections require their base collection and its shared tables. Install matching protocol packs on the server and client
for multiplayer. A Minecraft media resource pack can be enabled separately
from `resourcepacks/`; it supplies textures and sounds. It can also provide an animated
sniper frame through the scoped camera overlay definition.

The Capsule Arena creative tab lists the initial forms identified by the unit
catalogue. A host can hide additional stage items by listing their item IDs
in the `capsulearena:hidden_creative_items` item tag in a data pack. This also
hides those items in creative search.

The content protocol, combat kernel, runtime and glTF converter are in
`framework/`. See the [framework design](docs/framework/DESIGN_TARGET.md)
and [AI guide](docs/framework/AI.md). For local SDGO media conversion, see [SDGO to Capsule Arena Exporter](https://github.com/crabsatellite/SDGO-to-CapsuleArena-Exporter).

## Versions

See [v0.1.55 release notes](docs/releases/v0.1.55.md) for recent changes and the
[v0.1.4 release guide](docs/releases/v0.1.4.md) for supported platforms, the
matching exporter, and installation steps.

## Pack compatibility

Use the [content protocol specification](framework/content-protocol/SPEC.md)
to identify pack types and schema versions. The
[exporter guide](https://github.com/crabsatellite/SDGO-to-CapsuleArena-Exporter#输出协议与版本)
documents what each command writes. When a release adds an output type or
changes a format, list the minimum supported framework version, whether older
packs still load, and one fixture verified against both the exporter and the
framework.

For a directed form family, `runtime/unit_form_routes.json` lists its inventory
root and the source, destination and event for each route. The host observes
manual input, skill activation or deactivation, ammunition spent from the
selected weapon and elapsed time since entering a form. The server discards
these observations when the actor leaves its form or room.
Each animated route selects a clock for its exact source, destination and bank
from `runtime/form_route_action_timing.json` or the existing paired-form clock.
The optional `withoutChangeMa` and `withoutChangeMs` arrays in the route timing
table declare edges whose active carrier model lacks `change_ma` (bank zero,
destination carrier) or `change_ms` (bank one, source carrier). Each entry
names its `source`, `target` and carrier `model`. The host checks the bound
model and action table before using the existing animation-free Wait path.

Capsule Arena Combat Port 0.1.57 and later accept schema 3 of
`runtime/charge_weapons.json`. A weapon can declare `holdStartUpdates` to
choose when its first stage starts. Schema 2 continues to start on update 11.

## License

Project code is available under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for
project attribution. NeoForge template
files retain their [original notice](TEMPLATE_LICENSE.txt). The bundled Lua
source and generated native library retain the Lua copyright notice.
