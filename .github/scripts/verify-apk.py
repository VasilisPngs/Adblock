#!/usr/bin/env python3
import argparse
import os
import struct
import sys
import zipfile
from pathlib import Path

PAGE_16KB = 16384
DEFAULT_FORBIDDEN_SUFFIXES = (
    "DebugProbesKt.bin",
    "libdatastore_shared_counter.so",
    ".kotlin_builtins",
)


def annotate(level: str, message: str) -> None:
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print(f"::{level}::{message}")
    else:
        print(f"[{level.upper()}] {message}")


def check_elf64_16kb_align(data: bytes) -> list[int]:
    if len(data) < 64 or data[:4] != b"\x7fELF":
        return []
    if data[4] != 2:
        return []
    endian = "<" if data[5] == 1 else ">"
    e_phoff = struct.unpack_from(f"{endian}Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from(f"{endian}HH", data, 54)
    bad: list[int] = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        if off + 56 > len(data):
            break
        p_type = struct.unpack_from(f"{endian}I", data, off)[0]
        if p_type == 1:
            p_align = struct.unpack_from(f"{endian}Q", data, off + 48)[0]
            if p_align == 0 or p_align % PAGE_16KB != 0:
                bad.append(p_align)
    return bad


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--require-ffmpeg", action="store_true")
    parser.add_argument("--forbid-prefix", action="append", default=[])
    args = parser.parse_args()

    if not args.apk.is_file():
        annotate("error", f"APK not found: {args.apk}")
        return 1

    errors: list[str] = []
    elf64_checked = 0
    buckets = {"dex": 0, "lib": 0, "res": 0, "assets": 0, "other": 0}

    with zipfile.ZipFile(args.apk) as zf:
        names = set(zf.namelist())
        for required in ("assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"):
            if required not in names:
                errors.append(f"Missing required Baseline Profile entry: {required}")

        if args.require_ffmpeg:
            for abi in ("arm64-v8a", "armeabi-v7a"):
                entry = f"lib/{abi}/libffmpegJNI.so"
                if entry not in names:
                    errors.append(f"Missing required FFmpeg decoder library: {entry}")

        for info in zf.infolist():
            fn = info.filename
            size = info.compress_size
            if fn.endswith(".dex"):
                buckets["dex"] += size
            elif fn.startswith("lib/"):
                buckets["lib"] += size
            elif fn.startswith("res/") or fn == "resources.arsc":
                buckets["res"] += size
            elif fn.startswith("assets/"):
                buckets["assets"] += size
            else:
                buckets["other"] += size

            for suf in DEFAULT_FORBIDDEN_SUFFIXES:
                if fn.endswith(suf):
                    errors.append(f"Forbidden trimmed entry present in APK: {fn}")
            for pref in args.forbid_prefix:
                if fn.startswith(pref):
                    errors.append(f"Forbidden trimmed prefix present in APK: {fn}")

            if fn.startswith("lib/") and fn.endswith(".so"):
                data = zf.read(fn)
                if len(data) >= 5 and data[:4] == b"\x7fELF" and data[4] == 2:
                    elf64_checked += 1
                    bad_aligns = check_elf64_16kb_align(data)
                    if bad_aligns:
                        errors.append(f"ELF64 library {fn} is not 16 KB aligned (PT_LOAD p_align={bad_aligns})")

    total_mb = args.apk.stat().st_size / (1024 * 1024)
    for err in errors:
        annotate("error", err)

    lines = [
        f"### Release APK Verification (`{args.apk.name}` — **{total_mb:.2f} MB**)",
        "",
        "| Component | Compressed Size |",
        "| --- | ---: |",
        f"| DEX | {buckets['dex'] / 1024:.1f} KB |",
        f"| Native libs (`{elf64_checked}` ELF64 verified 16 KB) | {buckets['lib'] / 1024:.1f} KB |",
        f"| Resources | {buckets['res'] / 1024:.1f} KB |",
        f"| Assets (incl. Baseline Profile) | {buckets['assets'] / 1024:.1f} KB |",
        f"| Other | {buckets['other'] / 1024:.1f} KB |",
        f"| **Total APK** | **{total_mb:.2f} MB** |",
    ]
    if errors:
        lines.extend(["", "**Errors:**", *[f"- {e}" for e in errors]])

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as fh:
            fh.write("\n".join(lines) + "\n\n")

    print("\n".join(lines))
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
