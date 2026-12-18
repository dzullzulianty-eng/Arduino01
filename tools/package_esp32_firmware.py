#!/usr/bin/env python3
"""Create a validated NOVAL flash bundle from Arduino-ESP32 build outputs."""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import zipfile
from pathlib import Path


def one_file(candidates: list[Path], label: str) -> Path:
    unique = sorted(set(candidates))
    if len(unique) != 1:
        raise SystemExit(f"Expected exactly one {label}, found {len(unique)}: {unique}")
    return unique[0]


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--boot-app0", required=True, type=Path)
    parser.add_argument("--fqbn", default="esp32:esp32:esp32")
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()

    build = args.output_dir
    if not build.is_dir():
        raise SystemExit(f"Missing Arduino build output directory: {build}")
    bootloader = one_file(list(build.glob("*.bootloader.bin")), "ESP32 bootloader binary")
    partitions = one_file(list(build.glob("*.partitions.bin")), "ESP32 partition table binary")
    app_bins = [
        path for path in build.glob("*.bin")
        if path.name.endswith(".ino.bin")
    ]
    application = one_file(app_bins, "Arduino application binary")
    if not args.boot_app0.is_file():
        raise SystemExit(f"Missing boot_app0.bin: {args.boot_app0}")

    files = [
        ("bootloader.bin", bootloader, "0x1000"),
        ("partitions.bin", partitions, "0x8000"),
        ("boot_app0.bin", args.boot_app0, "0xE000"),
        ("application.bin", application, "0x10000"),
    ]
    for label, source, _offset in files:
        if not source.is_file() or source.stat().st_size <= 0:
            raise SystemExit(f"Invalid or empty {label}: {source}")

    staging = args.output.parent / "esp32-bundle"
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    manifest_files = []
    for bundle_name, source, offset in files:
        destination = staging / bundle_name
        shutil.copyfile(source, destination)
        manifest_files.append({
            "path": bundle_name,
            "offset": offset,
            "size": destination.stat().st_size,
            "sha256": sha256(destination),
        })

    manifest = {
        "format": "noval-esp32-flash-bundle-v1",
        "chip": "esp32",
        "fqbn": args.fqbn,
        "framework": "Arduino-ESP32",
        "core_version": "3.3.12",
        "files": manifest_files,
    }
    (staging / "flash_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    (staging / "README.txt").write_text(
        "NOVAL ESP32 firmware bundle\n"
        "Target: original ESP32 / ESP32-WROOM-32 DevKit\n"
        "Flash with NOVAL Robot Lab > FLASH ESP32 over USB OTG.\n"
        "Addresses are recorded in flash_manifest.json.\n"
        "Do not use this package for ESP32-C3/S2/S3/C6 or another target.\n",
        encoding="utf-8",
    )
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(staging.iterdir()):
            archive.write(path, path.name)

    with zipfile.ZipFile(args.output, "r") as archive:
        damaged_entry = archive.testzip()
        if damaged_entry is not None:
            raise SystemExit(f"Generated firmware ZIP failed CRC verification: {damaged_entry}")
        required_entries = {"bootloader.bin", "partitions.bin", "boot_app0.bin",
                            "application.bin", "flash_manifest.json", "README.txt"}
        if set(archive.namelist()) != required_entries:
            raise SystemExit("Generated firmware ZIP does not contain the exact required file set.")

    print(f"Created {args.output} ({args.output.stat().st_size} bytes)")
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
