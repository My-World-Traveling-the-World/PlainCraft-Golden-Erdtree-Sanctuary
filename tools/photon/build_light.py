"""Add world-relative terrain lighting to a local copy of the Wayfaring Photon pack."""
import argparse
import hashlib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


def replace_once(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f"Unexpected Photon source at {old!r}")
    return source.replace(old, new)


def patch(path, data):
    if path == "shaders/shaders.properties":
        marker = "texture.noise = image/noise.png"
        text = replace_once(data.decode(), marker, marker + """
#ifdef IS_IRIS
customTexture.plaincraftSkyField = plaincraft_erdtree_sanctuary:dynamic/sky_field
customTexture.plaincraftCanopy = image/plaincraft_canopy.dat TEXTURE_2D RGBA8 1024 1024 RGBA UNSIGNED_BYTE
#endif""")
    elif path == "shaders/program/d4_deferred_shading.fsh":
        marker = '#include "/include/lighting/diffuse_lighting.glsl"'
        text = replace_once(data.decode(), marker, """#if defined WORLD_OVERWORLD && defined IS_IRIS
#include "/include/lighting/plaincraft_sky.glsl"
#endif
""" + marker)
        marker = "        vec3 shadows = vec3(0.0);"
        text = replace_once(text, marker, """#ifdef PLAINCRAFT_SKY
        vec2 pcLight = vec2(0.0);
        if (!is_hand && isEyeInWater == 0) {
            pcLight = pcShelter(position_scene, light_levels.y, ao, clamp01(flat_normal.y));
            pcSkyFloor = pcLight.x;
        }
#endif
""" + marker)
        marker = "            shadows =\n                mix(shadow_near,"
        text = replace_once(text, marker, """#ifdef PLAINCRAFT_SKY
            shadow_distant *= 1.0 - pcLight.y;
#endif
""" + marker)
    elif path == "shaders/include/lighting/diffuse_lighting.glsl":
        text = replace_once(data.decode(), "    lighting += skylight * get_skylight_falloff(light_levels.y);",
                            """    float skyWeight = get_skylight_falloff(light_levels.y);
#ifdef PLAINCRAFT_SKY
    skyWeight = max(skyWeight, pcSkyFloor);
#endif
    lighting += skylight * skyWeight;""")
    else:
        return data
    return text.encode()


def build(original, mask, output):
    if output.resolve() in (original.resolve(), mask.resolve()):
        raise ValueError("Choose a separate output file")
    additions = {
        "shaders/include/lighting/plaincraft_sky.glsl": Path(__file__).with_name("plaincraft_sky.glsl").read_bytes(),
        "shaders/image/plaincraft_canopy.dat": mask.read_bytes(),
        "shaders/image/plaincraft_canopy.dat.mcmeta": b'{"texture":{"blur":true,"clamp":true}}\n',
    }
    if mask.stat().st_size != 1024 * 1024 * 4:
        raise ValueError("Expected a 1024 x 1024 RGBA8 canopy map")
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = output.with_suffix(output.suffix + ".tmp")
    with ZipFile(original) as source:
        if additions.keys() & set(source.namelist()):
            raise ValueError("Already patched")
        changed = []
        with ZipFile(temp, "w") as dest:
            dest.comment = source.comment
            for entry in source.infolist():
                data = source.read(entry)
                updated = patch(entry.filename, data)
                if updated != data:
                    changed.append(entry.filename)
                dest.writestr(entry, updated)
            for path, payload in additions.items():
                dest.writestr(ZipInfo(path), payload, compress_type=ZIP_DEFLATED)
        if len(changed) != 3:
            raise ValueError(f"Missing a required shader stage: {changed}")
        with ZipFile(temp) as result:
            if result.testzip() or len(result.infolist()) != len(source.infolist()) + len(additions):
                raise ValueError("Shader archive validation failed")
    temp.replace(output)
    print(hashlib.sha256(output.read_bytes()).hexdigest(), output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("mask", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.original, args.mask, args.output)
