#!/usr/bin/env python3
"""
Upload staged site files or modular asset packs over FTPS using FTPS_SECRET.
Never prints host, username, password, or secret JSON content.
"""

from __future__ import annotations

import argparse
import ftplib
import json
import os
import posixpath
import ssl
import sys
from pathlib import Path


def mask_value(val: str) -> None:
    if val:
        print(f"::add-mask::{val}", flush=True)


def load_config() -> dict:
    raw = os.environ.get("FTPS_SECRET", "").strip()
    if not raw:
        raise RuntimeError("FTPS_SECRET is empty")
    cfg = json.loads(raw)
    required = ("host", "user", "password", "remote_dir")
    for key in required:
        if not cfg.get(key):
            raise RuntimeError(f"FTPS_SECRET missing required key: {key}")
    mask_value(str(cfg["user"]))
    mask_value(str(cfg["password"]))
    return cfg


def connect_ftp(cfg: dict) -> ftplib.FTP:
    host = str(cfg["host"]).strip()
    port = int(cfg.get("port", 21))
    user = str(cfg["user"])
    password = str(cfg["password"])
    use_tls = bool(cfg.get("use_tls", True))

    if use_tls:
        ctx = ssl.create_default_context()
        ftp = ftplib.FTP_TLS(context=ctx)
        ftp.connect(host=host, port=port, timeout=30)
        ftp.auth()
        ftp.login(user=user, passwd=password)
        ftp.prot_p()
    else:
        ftp = ftplib.FTP()
        ftp.connect(host=host, port=port, timeout=30)
        ftp.login(user=user, passwd=password)

    ftp.set_pasv(True)
    return ftp


def ensure_remote_dir(ftp: ftplib.FTP, remote_dir: str) -> None:
    parts = [p for p in remote_dir.replace("\\", "/").split("/") if p]
    if remote_dir.startswith("/"):
        ftp.cwd("/")
    for part in parts:
        try:
            ftp.cwd(part)
        except ftplib.error_perm:
            ftp.mkd(part)
            ftp.cwd(part)


def upload_file(ftp: ftplib.FTP, local_path: Path, remote_filename: str) -> None:
    with local_path.open("rb") as f:
        ftp.storbinary(f"STOR {remote_filename}", f)


def upload_assets(ftp: ftplib.FTP, local_dir: Path, remote_dir: str, manifest_local_name: str) -> None:
    target_dir = posixpath.join(remote_dir.rstrip("/") or "/", "game/assets")
    ensure_remote_dir(ftp, target_dir)

    zips = sorted(local_dir.glob("*.zip"), key=lambda p: p.name.lower())
    for zp in zips:
        print(f"Uploading asset archive: {zp.name} ({zp.stat().st_size} bytes)")
        upload_file(ftp, zp, zp.name)

    manifest_path = local_dir / manifest_local_name
    if not manifest_path.is_file():
        raise RuntimeError(f"Expected manifest file not found: {manifest_path}")
    print("Uploading manifest.json last (atomic switch)")
    upload_file(ftp, manifest_path, "manifest.json")


def upload_site(ftp: ftplib.FTP, local_dir: Path, remote_dir: str) -> None:
    base_remote = remote_dir.rstrip("/") or "/"
    ensure_remote_dir(ftp, base_remote)

    for root, dirs, files in os.walk(local_dir):
        dirs.sort()
        files.sort()
        rel_dir = Path(root).relative_to(local_dir).as_posix()
        # Never overwrite or touch game/assets/ from promo site uploads.
        if rel_dir == "game/assets" or rel_dir.startswith("game/assets/"):
            continue
        remote_sub = base_remote if rel_dir == "." else posixpath.join(base_remote, rel_dir)
        ensure_remote_dir(ftp, remote_sub)
        for name in files:
            if name == ".nojekyll" or name.lower() == "tarmaczero.apk":
                continue
            local_file = Path(root) / name
            print(f"Uploading site file: {local_file.relative_to(local_dir).as_posix()}")
            upload_file(ftp, local_file, name)


def main() -> int:
    parser = argparse.ArgumentParser(description="Upload files via FTPS using FTPS_SECRET.")
    parser.add_argument("--mode", choices=("assets", "site"), required=True)
    parser.add_argument("--local-dir", required=True)
    parser.add_argument("--manifest-name", default="manifest-mirror.json")
    args = parser.parse_args()

    local_dir = Path(args.local_dir)
    if not local_dir.is_dir():
        raise RuntimeError(f"Local directory not found: {local_dir}")

    cfg = load_config()
    remote_dir = str(cfg["remote_dir"])
    ftp = connect_ftp(cfg)
    try:
        if args.mode == "assets":
            upload_assets(ftp, local_dir, remote_dir, args.manifest_name)
        else:
            upload_site(ftp, local_dir, remote_dir)
    finally:
        try:
            ftp.quit()
        except Exception:
            ftp.close()

    print(f"FTPS {args.mode} upload complete.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"::error::FTPS upload failed: {exc}", file=sys.stderr)
        sys.exit(1)
