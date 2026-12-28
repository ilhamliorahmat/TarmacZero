#!/usr/bin/env python3
"""
Package modular TarmacZero asset packs from asset_packs_src/<packId>/ into
<= 9.0 MB zip parts (safe under 10 MB per-file host caps) and emit manifest.json.
Uses Python standard library only.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import zipfile
from pathlib import Path
from typing import Any

PACK_ID_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,47}$")
IGNORED_NAMES = {".DS_Store", "Thumbs.db", ".gitkeep"}
FIXED_ZIP_TIME = (2026, 1, 1, 0, 0, 0)
DEFAULT_MAX_PART_BYTES = 9_000_000


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def collect_pack_files(pack_dir: Path) -> list[Path]:
    files: list[Path] = []
    for root, dirs, names in os.walk(pack_dir):
        dirs[:] = sorted(d for d in dirs if not d.startswith("."))
        for name in sorted(names):
            if name.startswith(".") or name in IGNORED_NAMES:
                continue
            if name.lower().startswith("readme") and name.lower().endswith(".md"):
                continue
            files.append(Path(root) / name)
    return sorted(files, key=lambda p: p.relative_to(pack_dir).as_posix().lower())


def read_pack_meta(pack_dir: Path, pack_id: str) -> dict[str, str]:
    meta_path = pack_dir / "pack.json"
    default_name = pack_id.replace("_", " ").replace("-", " ").title()
    meta = {
        "name": default_name,
        "version": "1.0.0",
        "description": "",
        "category": "data",
        "minAppVersion": "",
    }
    if meta_path.is_file():
        data = json.loads(meta_path.read_text(encoding="utf-8"))
        if isinstance(data.get("name"), str) and data["name"].strip():
            meta["name"] = data["name"].strip()[:64]
        if isinstance(data.get("version"), str) and data["version"].strip():
            meta["version"] = data["version"].strip()[:32]
        if isinstance(data.get("description"), str):
            meta["description"] = data["description"].strip()[:240]
        if isinstance(data.get("category"), str) and data["category"].strip():
            meta["category"] = data["category"].strip().lower()[:24]
        if isinstance(data.get("minAppVersion"), str):
            meta["minAppVersion"] = data["minAppVersion"].strip()[:32]
    return meta


def write_zip_part(out_path: Path, pack_dir: Path, files: list[Path]) -> None:
    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        for file_path in files:
            rel = file_path.relative_to(pack_dir).as_posix()
            info = zipfile.ZipInfo(filename=rel, date_time=FIXED_ZIP_TIME)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, file_path.read_bytes())


def estimate_compressed_size(file_path: Path) -> int:
    # Already-compressed formats stay near raw size; uncompressed text/obj/wav shrink noticeably.
    ext = file_path.suffix.lower()
    raw = file_path.stat().st_size
    if ext in {".png", ".jpg", ".jpeg", ".webp", ".ogg", ".mp3", ".zip"}:
        return raw + 256
    return max(256, int(raw * 0.72) + 256)


def pack_directory(
    pack_id: str,
    pack_dir: Path,
    out_dir: Path,
    max_part_bytes: int,
) -> dict[str, Any] | None:
    files = collect_pack_files(pack_dir)
    if not files:
        print(f"Skipping empty pack directory: {pack_dir}")
        return None

    meta = read_pack_meta(pack_dir, pack_id)

    # First try single zip when total estimate fits comfortably.
    single_path = out_dir / f"{pack_id}.zip"
    write_zip_part(single_path, pack_dir, files)
    if single_path.stat().st_size <= max_part_bytes:
        parts = [{
            "filename": single_path.name,
            "sha256": sha256_file(single_path),
            "sizeBytes": single_path.stat().st_size,
        }]
        return {"packId": pack_id, **meta, "parts": parts}

    # Otherwise split cleanly across <packId>-partN.zip files, each <= max_part_bytes.
    single_path.unlink(missing_ok=True)
    buckets: list[list[Path]] = []
    current: list[Path] = []
    est_total = 0

    for fp in files:
        est = estimate_compressed_size(fp)
        if current and est_total + est > max_part_bytes:
            buckets.append(current)
            current = [fp]
            est_total = est
        else:
            current.append(fp)
            est_total += est
    if current:
        buckets.append(current)

    parts_out: list[dict[str, Any]] = []
    part_num = 1
    for bucket in buckets:
        part_path = out_dir / f"{pack_id}-part{part_num}.zip"
        write_zip_part(part_path, pack_dir, bucket)
        size_bytes = part_path.stat().st_size
        if size_bytes > max_part_bytes:
            if len(bucket) == 1:
                raise RuntimeError(
                    f"Single file {bucket[0]} compresses to {size_bytes} bytes, "
                    f"exceeding max_part_bytes={max_part_bytes}."
                )
            part_path.unlink(missing_ok=True)
            mid = len(bucket) // 2
            sub_buckets = [bucket[:mid], bucket[mid:]]
            for sub in sub_buckets:
                sub_path = out_dir / f"{pack_id}-part{part_num}.zip"
                write_zip_part(sub_path, pack_dir, sub)
                sub_size = sub_path.stat().st_size
                if sub_size > max_part_bytes:
                    raise RuntimeError(
                        f"Split part {sub_path.name} still exceeds {max_part_bytes} bytes ({sub_size})."
                    )
                parts_out.append({
                    "filename": sub_path.name,
                    "sha256": sha256_file(sub_path),
                    "sizeBytes": sub_size,
                })
                part_num += 1
        else:
            parts_out.append({
                "filename": part_path.name,
                "sha256": sha256_file(part_path),
                "sizeBytes": size_bytes,
            })
            part_num += 1

    return {"packId": pack_id, **meta, "parts": parts_out}


def render_manifest(pack_entries: list[dict[str, Any]], base_url: str, updated_at: str) -> dict[str, Any]:
    clean_base = base_url.rstrip("/")
    packs: list[dict[str, Any]] = []
    for entry in pack_entries:
        parts = [
            {
                "filename": p["filename"],
                "url": f"{clean_base}/{p['filename']}",
                "sha256": p["sha256"],
                "sizeBytes": p["sizeBytes"],
            }
            for p in entry["parts"]
        ]
        packs.append({
            "packId": entry["packId"],
            "name": entry["name"],
            "version": entry["version"],
            "description": entry["description"],
            "category": entry.get("category", "data"),
            "minAppVersion": entry.get("minAppVersion", ""),
            "parts": parts,
        })
    return {
        "schemaVersion": 2,
        "updatedAt": updated_at,
        "packs": packs,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Build modular TarmacZero asset packs.")
    parser.add_argument("--src", default="asset_packs_src", help="Source directory containing <packId>/ subfolders")
    parser.add_argument("--out", default="dist-assets", help="Output directory for zip parts and manifest JSON")
    parser.add_argument("--base-url", default="", help="Base HTTPS URL for manifest.json")
    parser.add_argument("--manifest-name", default="manifest.json", help="Output manifest filename")
    parser.add_argument("--mirror-base-url", default="", help="Optional second base HTTPS URL for mirror manifest")
    parser.add_argument("--mirror-manifest-name", default="manifest-mirror.json", help="Optional mirror manifest filename")
    parser.add_argument("--max-part-bytes", type=int, default=DEFAULT_MAX_PART_BYTES)
    args = parser.parse_args()

    src_dir = Path(args.src)
    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    # Clear old generated zip/manifest artifacts in output dir.
    for old in out_dir.glob("*.zip"):
        old.unlink()

    pack_entries: list[dict[str, Any]] = []
    if src_dir.is_dir():
        for child in sorted(src_dir.iterdir(), key=lambda p: p.name.lower()):
            if not child.is_dir() or child.name.startswith("."):
                continue
            pack_id = child.name.lower()
            if not PACK_ID_RE.match(pack_id):
                raise ValueError(f"Invalid pack folder name '{child.name}'. Use lowercase letters, numbers, '-' or '_'.")
            built = pack_directory(pack_id, child, out_dir, args.max_part_bytes)
            if built is not None:
                pack_entries.append(built)
                total_mb = sum(p["sizeBytes"] for p in built["parts"]) / (1024 * 1024)
                print(f"Built pack '{pack_id}': {len(built['parts'])} part(s), {total_mb:.2f} MB total")
    else:
        print(f"Source directory '{src_dir}' not found; emitting empty manifest.")

    updated_at = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    if args.base_url:
        manifest = render_manifest(pack_entries, args.base_url, updated_at)
        (out_dir / args.manifest_name).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        print(f"Wrote {out_dir / args.manifest_name} ({len(pack_entries)} pack(s))")

    if args.mirror_base_url:
        mirror_manifest = render_manifest(pack_entries, args.mirror_base_url, updated_at)
        (out_dir / args.mirror_manifest_name).write_text(
            json.dumps(mirror_manifest, indent=2) + "\n",
            encoding="utf-8",
        )
        print(f"Wrote {out_dir / args.mirror_manifest_name} ({len(pack_entries)} pack(s))")

    return 0


if __name__ == "__main__":
    sys.exit(main())
