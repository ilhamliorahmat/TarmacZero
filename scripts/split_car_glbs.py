#!/usr/bin/env python3
"""
Split Cosmo CC0 low-poly car GLBs (lowpoly_cars_free/GLTF/*.glb) into:
  - asset_packs_src/cars/<carId>.glb         (body only, normalized to 4.20m length, wheels Y=0)
  - asset_packs_src/cars/<carId>_wheel.glb   (single wheel centered at origin, matching scale)
  - asset_packs_src/cars/pack.json           (pack metadata + exact wheel anchor offsets)
  - asset_packs_src/cars/License.txt         (original CC0 1.0 license)

Uses Python standard library only.
"""

from __future__ import annotations

import json
import shutil
import struct
import sys
from pathlib import Path
from typing import Any

GLB_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942
TARGET_LENGTH_M = 4.20

CAR_ID_MAP: list[tuple[str, str]] = [
    ("mobil", "monda_city"),
    ("van", "folkscart_van"),
    ("jeep", "sheep_trail"),
    ("coupe", "baguette_street"),
    ("armor", "maung_tactical"),
    ("kamaro", "murrika_marro"),
    ("police", "polvec"),
    ("rally", "rally"),
    ("lamb", "lamb"),
    ("italia", "italia"),
    ("ghini", "ghini"),
    ("fenyr", "fenyr"),
]


def read_glb(path: Path) -> tuple[dict[str, Any], bytes]:
    raw = path.read_bytes()
    magic, version, length = struct.unpack_from("<III", raw, 0)
    if magic != GLB_MAGIC or version != 2:
        raise ValueError(f"{path}: invalid GLB header")
    offset = 12
    gltf: dict[str, Any] | None = None
    bin_data = b""
    while offset + 8 <= length:
        chunk_len, chunk_type = struct.unpack_from("<II", raw, offset)
        start = offset + 8
        end = start + chunk_len
        if chunk_type == CHUNK_JSON:
            gltf = json.loads(raw[start:end].decode("utf-8").rstrip("\x00 "))
        elif chunk_type == CHUNK_BIN:
            bin_data = raw[start:end]
        offset = end
    if gltf is None:
        raise ValueError(f"{path}: missing JSON chunk")
    return gltf, bin_data


def write_glb(path: Path, gltf: dict[str, Any], bin_data: bytes) -> None:
    json_bytes = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    json_pad = (4 - (len(json_bytes) % 4)) % 4
    json_chunk = json_bytes + (b" " * json_pad)

    bin_pad = (4 - (len(bin_data) % 4)) % 4
    bin_chunk = bin_data + (b"\x00" * bin_pad)

    total_len = 12 + 8 + len(json_chunk) + 8 + len(bin_chunk)
    header = struct.pack("<III", GLB_MAGIC, 2, total_len)
    out = (
        header
        + struct.pack("<II", len(json_chunk), CHUNK_JSON)
        + json_chunk
        + struct.pack("<II", len(bin_chunk), CHUNK_BIN)
        + bin_chunk
    )
    path.write_bytes(out)


def mesh_bounds(
    gltf: dict[str, Any],
    bin_data: bytes,
    mesh_idx: int,
    offset_xyz: tuple[float, float, float],
) -> tuple[list[float], list[float]]:
    ox, oy, oz = offset_xyz
    mins = [float("inf"), float("inf"), float("inf")]
    maxs = [float("-inf"), float("-inf"), float("-inf")]
    accessors = gltf["accessors"]
    buffer_views = gltf["bufferViews"]
    mesh = gltf["meshes"][mesh_idx]
    for prim in mesh.get("primitives", []):
        pos_idx = prim.get("attributes", {}).get("POSITION")
        if pos_idx is None:
            continue
        acc = accessors[pos_idx]
        bv = buffer_views[acc["bufferView"]]
        start = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
        stride = bv.get("byteStride", 12) or 12
        count = acc["count"]
        for i in range(count):
            x, y, z = struct.unpack_from("<fff", bin_data, start + i * stride)
            wx, wy, wz = x + ox, y + oy, z + oz
            if wx < mins[0]: mins[0] = wx
            if wy < mins[1]: mins[1] = wy
            if wz < mins[2]: mins[2] = wz
            if wx > maxs[0]: maxs[0] = wx
            if wy > maxs[1]: maxs[1] = wy
            if wz > maxs[2]: maxs[2] = wz
    return mins, maxs


def compact_glb_for_meshes(
    gltf: dict[str, Any],
    bin_data: bytes,
    keep_mesh_indices: list[int],
    node_list: list[dict[str, Any]],
) -> tuple[dict[str, Any], bytes]:
    """Build a compact GLB containing only the referenced meshes, accessors, bufferViews, materials, textures, and images."""
    old_accessors = gltf.get("accessors", [])
    old_bvs = gltf.get("bufferViews", [])
    old_materials = gltf.get("materials", [])
    old_textures = gltf.get("textures", [])
    old_images = gltf.get("images", [])
    old_samplers = gltf.get("samplers", [])

    used_accessors: dict[int, int] = {}
    used_materials: dict[int, int] = {}
    used_textures: dict[int, int] = {}
    used_images: dict[int, int] = {}
    used_samplers: dict[int, int] = {}
    used_bvs: dict[int, int] = {}

    def map_bv(old_idx: int) -> int:
        if old_idx not in used_bvs:
            used_bvs[old_idx] = len(used_bvs)
        return used_bvs[old_idx]

    def map_accessor(old_idx: int) -> int:
        if old_idx not in used_accessors:
            used_accessors[old_idx] = len(used_accessors)
            acc = old_accessors[old_idx]
            if "bufferView" in acc:
                map_bv(acc["bufferView"])
        return used_accessors[old_idx]

    def map_sampler(old_idx: int) -> int:
        if old_idx not in used_samplers:
            used_samplers[old_idx] = len(used_samplers)
        return used_samplers[old_idx]

    def map_image(old_idx: int) -> int:
        if old_idx not in used_images:
            used_images[old_idx] = len(used_images)
            img = old_images[old_idx]
            if "bufferView" in img:
                map_bv(img["bufferView"])
        return used_images[old_idx]

    def map_texture(old_idx: int) -> int:
        if old_idx not in used_textures:
            used_textures[old_idx] = len(used_textures)
            tex = old_textures[old_idx]
            if "source" in tex:
                map_image(tex["source"])
            if "sampler" in tex:
                map_sampler(tex["sampler"])
        return used_textures[old_idx]

    def map_material(old_idx: int) -> int:
        if old_idx not in used_materials:
            used_materials[old_idx] = len(used_materials)
            mat = old_materials[old_idx]
            pbr = mat.get("pbrMetallicRoughness", {})
            for tex_key in ("baseColorTexture", "metallicRoughnessTexture"):
                if tex_key in pbr and "index" in pbr[tex_key]:
                    map_texture(pbr[tex_key]["index"])
            for tex_key in ("normalTexture", "occlusionTexture", "emissiveTexture"):
                if tex_key in mat and "index" in mat[tex_key]:
                    map_texture(mat[tex_key]["index"])
        return used_materials[old_idx]

    new_meshes: list[dict[str, Any]] = []
    for m_idx in keep_mesh_indices:
        old_mesh = gltf["meshes"][m_idx]
        new_prims: list[dict[str, Any]] = []
        for prim in old_mesh.get("primitives", []):
            np: dict[str, Any] = {}
            if "mode" in prim:
                np["mode"] = prim["mode"]
            if "attributes" in prim:
                np["attributes"] = {
                    k: map_accessor(v) for k, v in prim["attributes"].items()
                }
            if "indices" in prim:
                np["indices"] = map_accessor(prim["indices"])
            if "material" in prim:
                np["material"] = map_material(prim["material"])
            new_prims.append(np)
        nm: dict[str, Any] = {"primitives": new_prims}
        if "name" in old_mesh:
            nm["name"] = old_mesh["name"]
        new_meshes.append(nm)

    # Rebuild tightly-packed BIN chunk (4-byte aligned per bufferView)
    new_bin = bytearray()
    new_bvs: list[dict[str, Any]] = [{}] * len(used_bvs)
    for old_idx, new_idx in used_bvs.items():
        obv = old_bvs[old_idx]
        off = obv.get("byteOffset", 0)
        length = obv["byteLength"]
        pad = (4 - (len(new_bin) % 4)) % 4
        if pad:
            new_bin.extend(b"\x00" * pad)
        new_off = len(new_bin)
        new_bin.extend(bin_data[off : off + length])
        nbv: dict[str, Any] = {"buffer": 0, "byteOffset": new_off, "byteLength": length}
        if "byteStride" in obv:
            nbv["byteStride"] = obv["byteStride"]
        if "target" in obv:
            nbv["target"] = obv["target"]
        new_bvs[new_idx] = nbv

    new_accessors: list[dict[str, Any]] = [{}] * len(used_accessors)
    for old_idx, new_idx in used_accessors.items():
        oacc = dict(old_accessors[old_idx])
        if "bufferView" in oacc:
            oacc["bufferView"] = used_bvs[oacc["bufferView"]]
        new_accessors[new_idx] = oacc

    new_samplers: list[dict[str, Any]] = [{}] * len(used_samplers)
    for old_idx, new_idx in used_samplers.items():
        new_samplers[new_idx] = dict(old_samplers[old_idx])

    new_images: list[dict[str, Any]] = [{}] * len(used_images)
    for old_idx, new_idx in used_images.items():
        oimg = dict(old_images[old_idx])
        if "bufferView" in oimg:
            oimg["bufferView"] = used_bvs[oimg["bufferView"]]
        new_images[new_idx] = oimg

    new_textures: list[dict[str, Any]] = [{}] * len(used_textures)
    for old_idx, new_idx in used_textures.items():
        otex = dict(old_textures[old_idx])
        if "source" in otex:
            otex["source"] = used_images[otex["source"]]
        if "sampler" in otex:
            otex["sampler"] = used_samplers[otex["sampler"]]
        new_textures[new_idx] = otex

    new_materials: list[dict[str, Any]] = [{}] * len(used_materials)
    for old_idx, new_idx in used_materials.items():
        omat = json.loads(json.dumps(old_materials[old_idx]))
        pbr = omat.get("pbrMetallicRoughness", {})
        for tex_key in ("baseColorTexture", "metallicRoughnessTexture"):
            if tex_key in pbr and "index" in pbr[tex_key]:
                pbr[tex_key]["index"] = used_textures[pbr[tex_key]["index"]]
        for tex_key in ("normalTexture", "occlusionTexture", "emissiveTexture"):
            if tex_key in omat and "index" in omat[tex_key]:
                omat[tex_key]["index"] = used_textures[omat[tex_key]["index"]]
        new_materials[new_idx] = omat

    out_gltf: dict[str, Any] = {
        "asset": {"version": "2.0", "generator": "TarmacZero split_car_glbs.py"},
        "scene": 0,
        "scenes": [{"nodes": list(range(len(node_list)))}],
        "nodes": node_list,
        "meshes": new_meshes,
        "accessors": new_accessors,
        "bufferViews": new_bvs,
        "buffers": [{"byteLength": len(new_bin)}],
    }
    if new_materials:
        out_gltf["materials"] = new_materials
    if new_textures:
        out_gltf["textures"] = new_textures
    if new_images:
        out_gltf["images"] = new_images
    if new_samplers:
        out_gltf["samplers"] = new_samplers
    return out_gltf, bytes(new_bin)


def split_car(src_glb: Path, car_id: str, out_dir: Path) -> dict[str, Any]:
    gltf, bin_data = read_glb(src_glb)
    nodes = gltf["nodes"]

    # Locate parent body node (has children)
    body_node_idx = next((i for i, n in enumerate(nodes) if n.get("children")), None)
    if body_node_idx is None:
        raise ValueError(f"{src_glb}: could not find body node with wheel children")
    body_node = nodes[body_node_idx]
    body_mesh_idx = body_node["mesh"]
    bt_raw = body_node.get("translation", [0.0, 0.0, 0.0])
    bt = (float(bt_raw[0]), float(bt_raw[1]), float(bt_raw[2]))

    wheel_indices = list(body_node["children"])
    if len(wheel_indices) != 4:
        raise ValueError(f"{src_glb}: expected 4 wheels, got {len(wheel_indices)}")

    # Compute combined world-space bounds (body + 4 wheels)
    all_mins = [float("inf")] * 3
    all_maxs = [float("-inf")] * 3

    bmin, bmax = mesh_bounds(gltf, bin_data, body_mesh_idx, bt)
    for k in range(3):
        all_mins[k] = min(all_mins[k], bmin[k])
        all_maxs[k] = max(all_maxs[k], bmax[k])

    wheel_entries: list[dict[str, Any]] = []
    for wi in wheel_indices:
        wn = nodes[wi]
        wt_raw = wn.get("translation", [0.0, 0.0, 0.0])
        wt_world = (bt[0] + float(wt_raw[0]), bt[1] + float(wt_raw[1]), bt[2] + float(wt_raw[2]))
        wmin, wmax = mesh_bounds(gltf, bin_data, wn["mesh"], wt_world)
        for k in range(3):
            all_mins[k] = min(all_mins[k], wmin[k])
            all_maxs[k] = max(all_maxs[k], wmax[k])
        wcenter = (
            (wmin[0] + wmax[0]) * 0.5,
            (wmin[1] + wmax[1]) * 0.5,
            (wmin[2] + wmax[2]) * 0.5,
        )
        wheel_entries.append({
            "node": wn,
            "mesh_idx": wn["mesh"],
            "world_t": wt_world,
            "center": wcenter,
        })

    length_z = all_maxs[2] - all_mins[2]
    scale = TARGET_LENGTH_M / max(length_z, 0.01)
    cx = (all_mins[0] + all_maxs[0]) * 0.5
    cz = (all_mins[2] + all_maxs[2]) * 0.5
    min_y = all_mins[1]

    # Export body-only GLB with exact root translation & uniform scale
    body_out_node = {
        "name": car_id,
        "mesh": 0,
        "translation": [
            round((bt[0] - cx) * scale, 6),
            round((bt[1] - min_y) * scale, 6),
            round((bt[2] - cz) * scale, 6),
        ],
        "scale": [round(scale, 6), round(scale, 6), round(scale, 6)],
    }
    body_gltf, body_bin = compact_glb_for_meshes(gltf, bin_data, [body_mesh_idx], [body_out_node])
    body_path = out_dir / f"{car_id}.glb"
    write_glb(body_path, body_gltf, body_bin)

    # Export single wheel GLB centered at (0, 0, 0) using first wheel mesh
    ref_w = wheel_entries[0]
    w_local_offset = (
        ref_w["world_t"][0] - ref_w["center"][0],
        ref_w["world_t"][1] - ref_w["center"][1],
        ref_w["world_t"][2] - ref_w["center"][2],
    )
    wheel_out_node = {
        "name": f"{car_id}_wheel",
        "mesh": 0,
        "translation": [
            round(w_local_offset[0] * scale, 6),
            round(w_local_offset[1] * scale, 6),
            round(w_local_offset[2] * scale, 6),
        ],
        "scale": [round(scale, 6), round(scale, 6), round(scale, 6)],
    }
    wheel_gltf, wheel_bin = compact_glb_for_meshes(gltf, bin_data, [ref_w["mesh_idx"]], [wheel_out_node])
    wheel_path = out_dir / f"{car_id}_wheel.glb"
    write_glb(wheel_path, wheel_gltf, wheel_bin)

    # Record normalized 4 wheel corner anchors (isFront = z > 0)
    anchors = []
    for we in wheel_entries:
        nx = (we["center"][0] - cx) * scale
        ny = (we["center"][1] - min_y) * scale
        nz = (we["center"][2] - cz) * scale
        anchors.append({
            "x": round(nx, 4),
            "y": round(ny, 4),
            "z": round(nz, 4),
            "isFront": nz > 0.0,
        })
    anchors.sort(key=lambda a: (0 if a["isFront"] else 1, -a["x"]))

    return {
        "carId": car_id,
        "bodyFile": body_path.name,
        "wheelFile": wheel_path.name,
        "bodyBytes": body_path.stat().st_size,
        "wheelBytes": wheel_path.stat().st_size,
        "wheelAnchors": anchors,
    }


def main() -> int:
    src_dir = Path("lowpoly_cars_free/GLTF")
    license_src = Path("lowpoly_cars_free/License.txt")
    out_dir = Path("asset_packs_src/cars")
    out_dir.mkdir(parents=True, exist_ok=True)

    cars_meta: list[dict[str, Any]] = []
    total_bytes = 0
    for src_stem, car_id in CAR_ID_MAP:
        src_path = src_dir / f"{src_stem}.glb"
        if not src_path.is_file():
            raise FileNotFoundError(f"Missing source GLB: {src_path}")
        meta = split_car(src_path, car_id, out_dir)
        cars_meta.append({
            "carId": meta["carId"],
            "bodyFile": meta["bodyFile"],
            "wheelFile": meta["wheelFile"],
            "wheelAnchors": meta["wheelAnchors"],
        })
        pair_bytes = meta["bodyBytes"] + meta["wheelBytes"]
        total_bytes += pair_bytes
        print(
            f"Split {src_stem:7s} -> {car_id:15s} "
            f"(body={meta['bodyBytes']/1024:.1f}KB, wheel={meta['wheelBytes']/1024:.1f}KB, "
            f"frontZ={meta['wheelAnchors'][0]['z']:+.2f}, rearZ={meta['wheelAnchors'][2]['z']:+.2f})"
        )

    if license_src.is_file():
        shutil.copy2(license_src, out_dir / "License.txt")

    pack_json = {
        "packId": "cars",
        "name": "TarmacZero CC0 Cars",
        "version": "1.0.0",
        "description": "12 low-poly CC0 vehicles split into body and spinning wheel meshes (CC0 1.0 Public Domain by Cosmo).",
        "cars": cars_meta,
    }
    (out_dir / "pack.json").write_text(json.dumps(pack_json, indent=2) + "\n", encoding="utf-8")
    print(f"Total unpacked car assets: {total_bytes / (1024 * 1024):.2f} MB across {len(cars_meta)} cars")
    return 0


if __name__ == "__main__":
    sys.exit(main())
