#!/usr/bin/env python3
"""Create a validated NOVAL flash bundle from Arduino-ESP32 build outputs."""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import zipfile
from pathlib import Path


FLASH_SIZE_MB = 8
FLASH_SIZE_BYTES = FLASH_SIZE_MB * 1024 * 1024
EXPECTED_FQBN = "esp32:esp32:esp32:FlashSize=8M,PartitionScheme=default_8MB"
EXPECTED_PARTITIONS = {
    "app0": (0x10000, 0x330000),
    "app1": (0x340000, 0x330000),
    "spiffs": (0x670000, 0x180000),
    "coredump": (0x7F0000, 0x10000),
}


def validate_bootloader_flash_header(path: Path) -> None:
    header = path.read_bytes()[:4]
    if len(header) < 4 or header[0] != 0xE9:
        raise SystemExit("Invalid ESP32 bootloader image header.")
    flash_size_code = header[3] >> 4
    if flash_size_code != 3:
        raise SystemExit(
            "Bootloader image is not configured for 8 MB flash "
            f"(header code {flash_size_code}). Build with FlashSize=8M."
        )


def validate_partition_table(path: Path) -> None:
    data = path.read_bytes()
    partitions: dict[str, tuple[int, int]] = {}
    cursor = 0
    while cursor + 32 <= len(data):
        magic = int.from_bytes(data[cursor:cursor + 2], "little")
        if magic in (0xFFFF, 0xEBEB):
            break
        if magic != 0x50AA:
            raise SystemExit(f"Invalid ESP32 partition table at byte {cursor}.")
        label = data[cursor + 12:cursor + 28].split(b"\0", 1)[0].decode(
            "ascii", errors="strict"
        )
        offset = int.from_bytes(data[cursor + 4:cursor + 8], "little")
        size = int.from_bytes(data[cursor + 8:cursor + 12], "little")
        if not label or size <= 0 or offset < 0x8000 or offset + size > FLASH_SIZE_BYTES:
            raise SystemExit(
                f"Partition {label!r} does not fit inside 8 MB flash."
            )
        partitions[label] = (offset, size)
        cursor += 32

    if not partitions:
        raise SystemExit("No valid partitions found in partitions.bin.")
    for label, expected in EXPECTED_PARTITIONS.items():
        if partitions.get(label) != expected:
            raise SystemExit(
                f"8 MB partition {label} mismatch: {partitions.get(label)}; "
                f"expected {expected}."
            )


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
    parser.add_argument("--fqbn", default=EXPECTED_FQBN)
    parser.add_argument("--flash-size-mb", type=int, choices=(8,), default=8)
    parser.add_argument(
        "--partition-scheme", choices=("default_8MB",), default="default_8MB"
    )
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if args.fqbn != EXPECTED_FQBN:
        raise SystemExit(f"Unsupported board configuration: {args.fqbn}")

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
    validate_bootloader_flash_header(bootloader)
    validate_partition_table(partitions)
    if application.stat().st_size > EXPECTED_PARTITIONS["app0"][1]:
        raise SystemExit("Application binary exceeds the 8 MB app0 partition.")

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
        "flash_size_mb": args.flash_size_mb,
        "partition_scheme": args.partition_scheme,
        "framework": "Arduino-ESP32",
        "core_version": "3.3.12",
        "files": manifest_files,
    }
    (staging / "flash_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    (staging / "README.txt").write_text(
        "NOVAL ESP32 firmware bundle\n"
        "Target: original ESP32 / ESP32-WROOM-32 DevKit with physical 8 MB SPI flash.\n"
        "Arduino-ESP32 board options: FlashSize=8M, PartitionScheme=default_8MB.\n"
        "Flash with NOVAL Robot Lab > FLASH ESP32 over USB OTG.\n"
        "Addresses and 8 MB flash configuration are recorded in flash_manifest.json.\n"
        "Do not use this package for 4 MB flash boards or ESP32-C3/S2/S3/C6.\n",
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
