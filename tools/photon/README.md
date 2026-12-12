# Smooth unit lighting in Photon

Photon can show triangular patches across rounded unit surfaces even when the model has smooth vertex normals. This optional client tool makes a separate shader pack for Iris. It preserves the original ZIP and leaves the shader switch and game settings alone.

## Use

Use Python 3.10 or newer with your own copy of Photon. Run the command from this directory with the path to your ZIP.

```sh
python patch_photon.py /path/to/shaderpacks/photon-main.zip
```

Select **photon-main-CapsuleArena.zip** in Iris. To undo the change, select your original pack. The output name can be supplied as a second argument. The tool refuses to replace existing files.

This version accepts the Photon build with SHA-256 `b04afe7ec9d8c2f745ec236983af559d953091f71f11d2f4a383d3f65bafb77a`. Repacked or modified archives need separate verification. Check that you have the supported input before reporting a mismatch.

## Scope

The entity shaders carry a smooth normal alongside the existing flat tangent frame and normalize it per fragment for `capsulearena:unit`. This applies to opaque and translucent units. Other entities keep their original lighting. The supported build leaves ID 8999 unused and assigns it the default material mask.

Use this with an existing matching client and server installation. No game JAR, server, content format or model edits are required. The supported ZIP contains the original author's license and the tool preserves it.

Run the standalone tests with `python -m unittest discover -s tools/photon` from the repository root.
