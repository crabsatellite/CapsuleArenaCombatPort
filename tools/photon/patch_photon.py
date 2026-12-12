"""Build an optional Iris shader pack with smooth Capsule Arena unit normals."""
import argparse
import hashlib
from pathlib import Path
import sys
from zipfile import BadZipFile, ZipFile

# A different Photon revision may have different shader interfaces or ID rules.
# Check the input before writing anything. The original pack is supplied locally.
SOURCE_SHA256 = "b04afe7ec9d8c2f745ec236983af559d953091f71f11d2f4a383d3f65bafb77a"
ROOT = "photon-main/shaders/"
IDS = ROOT + "entity.properties"
SOLID = ROOT + "program/gbuffer/solid.glsl"
TRANSLUCENT = ROOT + "program/gbuffer/translucent.glsl"
FILES = {IDS, SOLID, TRANSLUCENT}


def shader(source: bytes, translucent: bool) -> bytes:
    text = source.decode("utf-8")
    program = "PROGRAM_GBUFFERS_ENTITIES"
    if translucent:
        program += "_TRANSLUCENT"

    output = "flat out mat3 tbn;"
    stage_input = "flat in mat3 tbn;"
    init = "tbn           = get_tbn_matrix();"
    if any(text.count(anchor) != 1 for anchor in (output, stage_input, init)):
        raise ValueError("Unsupported Photon shader interface")

    vertex, fragment = text.split(stage_input)
    vertex = vertex.replace(output, output + f"""
#if defined {program}
smooth out vec3 caVertexNormal;
flat out int caSmooth;
#endif""")
    vertex = vertex.replace(init, init + f"""
#if defined {program}
    caVertexNormal = tbn[2];
    caSmooth = (entityId == 8999) ? 1 : 0;
#endif""")
    # Preserve Photon's flat tangent frame for other draws. Interpolate the
    # authored normal only on unit geometry, then renormalize per fragment.
    bridge = stage_input + f"""
#if defined {program}
smooth in vec3 caVertexNormal;
flat in int caSmooth;
vec3 caReadNormal() {{
    if (caSmooth == 0) return tbn[2];
    float m=dot(caVertexNormal,caVertexNormal);
    return m > 1e-8 ? caVertexNormal * inversesqrt(m) : tbn[2];
}}
#else
vec3 caReadNormal() {{ return tbn[2]; }}
#endif
"""
    fragment = fragment.replace("tbn[2]", "caReadNormal()")
    fragment = fragment.replace("normal = tbn * normal;",
                                "normal = mat3(tbn[0], tbn[1], caReadNormal()) * normal;")
    return (vertex + bridge + fragment).encode("utf-8")


def build(source: Path, output: Path) -> None:
    with source.open("rb") as data:
        if hashlib.sha256(data.read()).hexdigest() != SOURCE_SHA256:
            raise ValueError("Unsupported Photon ZIP. Check the SHA-256 in the README.")
        data.seek(0)
        with ZipFile(data) as pack:
            # 8999 is unused in this build. Its entity mask remains zero
            # because Photon subtracts 10000 and clamps negative IDs to zero.
            ids = pack.read(IDS)
            if b"entity.8999" in ids or b"capsulearena:unit" in ids:
                raise ValueError("Conflicting entity mapping")
            changes = {
                IDS: ids + b"\n# Interpolate vertex normals for Capsule Arena meshes only.\n"
                           b"entity.8999 = capsulearena:unit\n",
                SOLID: shader(pack.read(SOLID), False),
                TRANSLUCENT: shader(pack.read(TRANSLUCENT), True),
            }
            with output.open("xb") as dest:
                try:
                    with ZipFile(dest, "w") as result:
                        for info in pack.infolist():
                            name = info.filename
                            result.writestr(info, changes[name] if name in changes else pack.read(info))
                except BaseException:
                    dest.close()
                    output.unlink(missing_ok=True)
                    raise


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Original Photon ZIP")
    parser.add_argument("output", type=Path, nargs="?", help="New ZIP to create")
    args = parser.parse_args()
    target = args.output or args.source.with_name("photon-main-CapsuleArena.zip")
    try:
        build(args.source, target)
    except (OSError, ValueError, BadZipFile) as error:
        print(error, file=sys.stderr)
        return 1
    print(target)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
