"""Build Photon canopy.dat from an unpacked Golden Erdtree V2 snapshot.

Requires Python 3.10+, numpy and nbtlib. Run
    python canopy.py path/to/plaincraft_erdtree_snapshot/active output_directory

Each RGBA8 pixel covers 4x4 columns. The first pixel starts at local (-2048, -2048).
X increases within a row, Z increases between rows. R is the foot Y on exposed
ground, G the diffuse fill mask, BA the lower and upper overhead opacity.
"""

import argparse
from concurrent.futures import ProcessPoolExecutor
from functools import lru_cache
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import zlib

import nbtlib
import numpy as np


RADIUS = 2048
PIXEL_SIZE = 4
SIZE = RADIUS * 2 // PIXEL_SIZE
# The authored ridges reach well above Y=256. Only use the high branches
# and upper crown as long-distance shadow casters.
LOWER = 512
SPLIT = 1152
TOP = 2048
# Rounded medians of column centroids on the V2 template, in absolute world Y.
PROJECTION_Y = (960, 1344)
HEADROOM = 48
COLUMNS = np.arange(256)
OFFSETS = np.arange(HEADROOM)[:, None]

AIR, GROUND, PAVING, SOLID, LEAVES, GLASS, THIN, CAVE = range(8)
# Repeated leaf/glass layers transmit progressively less light.
TRANSMISSION = np.array([1, 0, 0, 0, 0.75, 0.96, 0.5, 1], dtype=np.float32)
GROUND_NAMES = {
    "dirt", "coarse_dirt", "rooted_dirt", "grass_block", "podzol", "farmland",
    "mud", "packed_mud", "clay", "gravel", "sand", "water", "moss_block",
    "stone", "andesite", "granite", "diorite", "tuff", "calcite", "sandstone",
}
PAVING_NAMES = {
    "dirt_path", "smooth_sandstone", "cut_sandstone", "smooth_quartz", "smooth_stone",
    "stone_bricks", "mossy_stone_bricks", "cobblestone", "mossy_cobblestone",
    "bricks", "mud_bricks", "polished_andesite", "polished_diorite", "polished_granite",
}
OPEN_NAMES = {
    "air", "void_air", "structure_void", "light", "waterlily", "lily_pad", "fern",
    "wheat", "carrots", "potatoes", "beetroots", "grass_sprouts", "moss_carpet",
    "pink_petals", "poppy", "allium", "cornflower", "oxeye_daisy", "dandelion",
    "azure_bluet", "blue_orchid", "lily_of_the_valley", "vine", "seagrass",
}


@lru_cache(maxsize=None)
def material(identifier):
    name = identifier.rsplit(":", 1)[-1]
    if name == "cave_air":
        return CAVE
    if name in OPEN_NAMES or name.endswith((
        "_grass", "_fern", "_tulip", "flower", "_lily", "_leaf_litter", "_leaf_pile",
    )):
        return AIR
    if name in GROUND_NAMES or name.endswith(("_grass_block", "_sand", "_dirt")):
        return GROUND
    if name in PAVING_NAMES or name.endswith(("_planks", "_stairs", "_slab")):
        return PAVING
    if name.endswith("_leaves"):
        return LEAVES
    if name.endswith(("glass", "glass_pane")):
        return GLASS
    if name in ("lantern", "chain", "end_rod") or name.endswith(("_fence", "_trapdoor")):
        return THIN
    return SOLID


def decode(states):
    """Unpack modern Anvil's padded, least-significant-entry-first long arrays."""
    palette = states["palette"]
    if len(palette) == 1:
        kind = material(str(palette[0]["Name"]))
        if kind == AIR:
            return None
        return np.full((16, 256), kind, dtype=np.uint8)
    types = np.array([material(str(item["Name"])) for item in palette], dtype=np.uint8)
    bits = max(4, (len(types) - 1).bit_length())
    shifts = np.arange(64 // bits, dtype=np.uint64) * bits
    words = np.asarray(states["data"], dtype=np.uint64)
    indices = (words[:, None] >> shifts) & ((1 << bits) - 1)
    return types[indices.ravel()[:4096]].reshape(16, 256)


def surface(blocks):
    # Use the first two-block opening from below the waterline. Ascending again
    # after hitting a village ceiling would turn the roof into a ground sample.
    air = blocks == AIR
    opening = air[56:LOWER] & air[57:LOWER + 1]
    feet = opening.argmax(axis=0) + 56
    floor = blocks[feet - 1, COLUMNS]
    grounded = (blocks[feet - np.arange(2, 6)[:, None], COLUMNS] == GROUND).any(axis=0)
    valid = grounded & ((floor == GROUND) | (floor == PAVING))
    clear = air[feet + OFFSETS, COLUMNS]
    clearance = np.where(clear.all(axis=0), HEADROOM, (~clear).argmax(axis=0))
    valid &= clearance > 20
    openness = np.clip((clearance - 20) / (HEADROOM - 20), 0, 1)
    # Saturate mountain elevations but avoid emitting fill at an unrelated Y.
    return np.where(valid, feet.clip(max=255), 0), np.where(valid & (feet <= 255), openness, 0)


def tiles(columns):
    return columns.reshape(4, 4, 4, 4).transpose(0, 2, 1, 3).reshape(4, 4, 16)


def rasterize(chunk, histogram, centroids):
    blocks = np.full((LOWER + HEADROOM, 256), AIR, dtype=np.uint8)
    transmission = np.ones((2, 256), dtype=np.float32)
    column_blocks = np.zeros((2, 256), dtype=np.int32)
    column_y = np.zeros_like(column_blocks)
    for section in chunk["sections"]:
        y = int(section["Y"]) * 16
        if y < 48 or y >= TOP or "block_states" not in section:
            continue
        kinds = decode(section["block_states"])
        if kinds is None:
            continue
        if y < len(blocks):
            blocks[y:y + 16] = kinds
        if y >= LOWER:
            band = int(y >= SPLIT)
            light = TRANSMISSION[kinds]
            transmission[band] *= light.prod(axis=0)
            occupied = light < 1
            histogram[y // 64] += np.count_nonzero(occupied)
            column_blocks[band] += occupied.sum(axis=0, dtype=np.int32)
            column_y[band] += np.arange(y, y + 16, dtype=np.int32) @ occupied

    for band in (0, 1):
        present = column_blocks[band] > 0
        centers = column_y[band, present] // column_blocks[band, present]
        centroids[band] += np.bincount(centers, minlength=TOP)

    feet, openness = surface(blocks)
    heights = np.sort(tiles(feet), axis=-1)[..., ::-1]
    count = (heights > 0).sum(axis=-1)
    # The upper median resists isolated steps. All-invalid tiles yield zero.
    median_index = np.maximum(count - 1, 0) // 2
    ground = np.take_along_axis(heights, median_index[..., None], axis=-1)
    covered = 1 - transmission[0] * transmission[1]
    fill = tiles(openness * covered).mean(axis=-1)
    # Suppress leakage where a tile barely clips a street beside a building.
    fill *= np.clip((count - 4) / 8, 0, 1)
    middle, crown = (tiles(1 - band).mean(axis=-1) for band in transmission)
    rgba = np.stack((ground[..., 0], 255 * fill, 255 * middle, 255 * crown), axis=-1)
    return np.rint(rgba).astype(np.uint8)


def read_region(path, info):
    raw = path.read_bytes()
    if len(raw) != info["bytes"] or sha256(raw).hexdigest() != info["sha256"].lower():
        raise ValueError(f"Snapshot region checksum mismatch: {path}")
    pixels = np.zeros((128, 128, 4), dtype=np.uint8)
    histogram = np.zeros(TOP // 64, dtype=np.int64)
    centroids = np.zeros((2, TOP), dtype=np.int64)
    locations = np.frombuffer(raw, dtype=">u4", count=1024)
    if np.count_nonzero(locations) != info["chunks"]:
        raise ValueError(f"Incorrect chunk count: {path}")
    for slot in np.flatnonzero(locations):
        offset = (int(locations[slot]) >> 8) * 4096
        length = int.from_bytes(raw[offset:offset + 4], "big")
        if raw[offset + 4] != 2:
            raise ValueError(f"Expected zlib chunk: {path} slot {slot}")
        chunk = nbtlib.File.parse(BytesIO(zlib.decompress(raw[offset + 5:offset + 4 + length])))
        z, x = divmod(int(slot), 32)
        if chunk["xPos"] != 32 * info["region_x"] + x or chunk["zPos"] != 32 * info["region_z"] + z:
            raise ValueError(f"Misplaced chunk: {path} slot {slot}")
        pixels[4 * z:4 * z + 4, 4 * x:4 * x + 4] = rasterize(chunk, histogram, centroids)
    return pixels, histogram, centroids


def build(snapshot, output):
    manifest_bytes = (snapshot / "manifest.json").read_bytes()
    manifest = json.loads(manifest_bytes)
    if manifest["format"] != "erdtree_snapshot_v1" or manifest["max_y"] != TOP:
        raise ValueError("Expected the 2048-high Erdtree snapshot")
    center_x, center_z = manifest["template_center_x"], manifest["template_center_z"]
    if center_x % 512 or center_z % 512:
        raise ValueError("Expected a region-aligned template center")
    pixels = np.zeros((SIZE, SIZE, 4), dtype=np.uint8)
    histogram = np.zeros(TOP // 64, dtype=np.int64)
    centroids = np.zeros((2, TOP), dtype=np.int64)
    regions = {}
    with ProcessPoolExecutor(max_workers=2) as pool:
        for info in manifest["region_files"]:
            dx = info["region_x"] * 512 - center_x
            dz = info["region_z"] * 512 - center_z
            if not (-RADIUS <= dx < RADIUS and -RADIUS <= dz < RADIUS):
                continue
            x, z = (dx + RADIUS) // PIXEL_SIZE, (dz + RADIUS) // PIXEL_SIZE
            path = snapshot / "region" / f'r.{info["region_x"]}.{info["region_z"]}.mca'
            regions[x, z] = (pool.submit(read_region, path, info), info["chunks"])
        if len(regions) != 64:
            raise ValueError("Incomplete 4096x4096 region footprint")
        for i, ((x, z), (future, _)) in enumerate(regions.items(), 1):
            tile, counts, centers = future.result()
            pixels[z:z + 128, x:x + 128] = tile
            histogram += counts
            centroids += centers
            print(f"Verified and sampled {i}/{len(regions)} regions", flush=True)
    source = {
        "terrain_id": manifest["terrain_id"],
        "manifest_sha256": sha256(manifest_bytes).hexdigest(),
        "regions": len(regions),
        "chunks": sum(count for _, count in regions.values()),
        "non_air_blocks_by_y": {str(y): int(histogram[y // 64]) for y in range(LOWER, TOP, 64)},
        "bands_y_half_open": [[LOWER, SPLIT], [SPLIT, TOP]],
        "median_column_y": [int(np.searchsorted(band.cumsum(), band.sum() / 2)) for band in centroids],
        "projection_y": PROJECTION_Y,
        "nonzero_texels_rgba": np.count_nonzero(pixels, axis=(0, 1)).tolist(),
        "canopy_sha256": sha256(pixels).hexdigest(),
    }
    output.mkdir(parents=True, exist_ok=True)
    staging = output / "canopy.dat.tmp"
    pixels.tofile(staging)
    staging.replace(output / "canopy.dat")
    (output / "canopy.json").write_text(json.dumps(source, indent=2) + "\n", encoding="utf8")
    print(source["canopy_sha256"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.snapshot, args.output)
