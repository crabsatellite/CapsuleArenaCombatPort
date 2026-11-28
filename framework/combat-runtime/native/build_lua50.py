"""Build the generic JNI adapter against a caller-supplied official Lua source archive."""
from pathlib import Path
import argparse
import hashlib
import os
import platform
import shutil
import subprocess
import tarfile


def build(archive: Path, output: Path, java: Path, compiler: str) -> None:
    expected = "1193a61b0e08acaa6eee0eecf29709179ee49c71baebc59b682a25c3b5a45671"
    if hashlib.sha256(archive.read_bytes()).hexdigest() != expected:
        raise ValueError("Official Lua 5.0.3 source archive SHA-256 differs")
    work = output.parents[4] / "lua50-build"
    work.mkdir(parents=True, exist_ok=True)
    source = work / "lua-5.0.3"
    # Always read the verified archive, including its exact member list. An old
    # extracted tree must not silently become a different native source input.
    with tarfile.open(archive) as bundle:
        members = bundle.getmembers()
        bundle.extractall(work, members=members, filter="data")
    core = sorted(work / member.name for member in members
                  if member.isfile() and Path(member.name).parent == Path("lua-5.0.3/src")
                  and member.name.endswith(".c") and Path(member.name).name != "ltests.c")
    libs = [source / "src/lib" / name for name in
            ("lauxlib.c", "lbaselib.c", "ltablib.c", "lstrlib.c", "lmathlib.c")]
    system = "win32" if platform.system() == "Windows" else "linux"
    output.parent.mkdir(parents=True, exist_ok=True)
    command = [compiler, "-std=c99", "-O2", "-shared", "-static-libgcc",
               "-I" + str(source / "include"), "-I" + str(source / "src"),
               "-I" + str(java / "include"), "-I" + str(java / "include" / system),
               "-o", str(output), str(Path(__file__).with_name("lua50_bridge.c")),
               *map(str, core), *map(str, libs), "-lm"]
    if system != "win32":
        command.insert(1, "-fPIC")
    subprocess.run(command, check=True)
    shutil.copy2(source / "COPYRIGHT", output.with_name("LUA-LICENSE.txt"))
    # Remove only the previous builder's known, task-owned source extraction
    # from the resource directory so it is not embedded in runtime JARs.
    obsolete = output.parent / "lua-5.0.3"
    if obsolete.is_dir() and obsolete.resolve().parent == output.parent.resolve():
        shutil.rmtree(obsolete)


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--archive", type=Path, required=True)
    cli.add_argument("--output", type=Path, required=True)
    cli.add_argument("--java", type=Path, required=True)
    cli.add_argument("--compiler", default=os.environ.get("CC", "gcc"))
    args = cli.parse_args()
    build(args.archive, args.output, args.java, args.compiler)
