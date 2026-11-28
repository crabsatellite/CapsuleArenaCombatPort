# Capsule Arena Combat Port

Capsule Arena is a mecha combat framework for Minecraft Java 1.21.1 and
NeoForge. It models actors, moves, weapons, and presentation through
external content packs. The project draws on compatibility research
with SD Gundam Online. Created by [Alex Chengyu Li](https://crabsatellite.com/) (CrabMods).

## Gameplay showcase

[![Mecha combat in a Minecraft city at night](docs/media/bilibili-showcase.webp)](https://www.bilibili.com/video/BV1nbnb6BECp/)

[Watch 我把SD敢达搬进了MC! on Bilibili](https://www.bilibili.com/video/BV1nbnb6BECp/).
The still is taken from the development showcase at 5:15.

## Development

Use Java 21. Use a C compiler on PATH to build the bundled Lua runtime. Build the framework JAR with Gradle.

```powershell
.\gradlew.bat jar
```

Install the same shared protocol packs on the server and client. List
one content directory per line in `capsulearena/content-roots.txt`, or put
the packs in `capsulearena/packs`.

The content protocol, combat kernel, runtime and glTF converter are in
`framework/`. See the [framework design](docs/framework/DESIGN_TARGET.md)
and [AI guide](docs/framework/AI.md). For local SDGO media conversion, see [SDGO to Capsule Arena Exporter](https://github.com/crabsatellite/SDGO-to-CapsuleArena-Exporter).

## Versions

See the [v0.1.0 release guide](docs/releases/v0.1.0.md) for supported
platforms, the matching exporter, and installation steps.

## Pack compatibility

Use the [content protocol specification](framework/content-protocol/SPEC.md)
to identify pack types and schema versions. The
[exporter guide](https://github.com/crabsatellite/SDGO-to-CapsuleArena-Exporter#输出协议与版本)
documents what each command writes. When a release adds an output type or
changes a format, list the minimum supported framework version, whether older
packs still load, and one fixture verified against both the exporter and the
framework.

## License

Project code is available under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for
project attribution. NeoForge template
files retain their [original notice](TEMPLATE_LICENSE.txt). The bundled Lua
source and generated native library retain the Lua copyright notice.
