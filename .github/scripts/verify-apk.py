#!/usr/bin/env python3
import argparse
import json
import os
import re
import struct
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

PAGE_16KB = 16384
DEFAULT_FORBIDDEN_SUFFIXES = (
    "DebugProbesKt.bin",
    "libdatastore_shared_counter.so",
    ".kotlin_builtins",
)
OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"
OSV_VULN_URL = "https://api.osv.dev/v1/vulns/{}"
OSV_ID_RE = re.compile(r"^[A-Za-z0-9._-]+$")
HTTP_HEADERS = {"User-Agent": "vasilispngs-apk-verify/1.0"}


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


def parse_maven_purl(purl: str) -> tuple[str, str] | None:
    if not purl.startswith("pkg:maven/"):
        return None
    base = purl[len("pkg:maven/") :].split("?", 1)[0].split("#", 1)[0]
    if "@" not in base or "/" not in base:
        return None
    coord, version = base.rsplit("@", 1)
    if "/" not in coord:
        return None
    group, artifact = coord.split("/", 1)
    group = urllib.parse.unquote(group)
    artifact = urllib.parse.unquote(artifact)
    version = urllib.parse.unquote(version)
    if not group or not artifact or not version:
        return None
    return f"{group}:{artifact}", version


def load_runtime_maven_packages(report_dir: Path) -> list[tuple[str, str]]:
    pkgs: set[tuple[str, str]] = set()
    for path in sorted(report_dir.glob("*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
        manifests = data.get("manifests")
        if not isinstance(manifests, dict):
            continue
        for manifest in manifests.values():
            if not isinstance(manifest, dict):
                continue
            resolved = manifest.get("resolved")
            if not isinstance(resolved, dict):
                continue
            for dep in resolved.values():
                if not isinstance(dep, dict):
                    continue
                if dep.get("scope") == "development":
                    continue
                parsed = parse_maven_purl(str(dep.get("package_url") or ""))
                if parsed and parsed[0] != "org.gradle:gradle-build-tool":
                    pkgs.add(parsed)
    return sorted(pkgs)


def fetch_osv_vuln(vid: str, pkg_name: str, cache: dict[str, dict]) -> dict:
    if vid not in cache:
        data: dict = {}
        if OSV_ID_RE.fullmatch(vid):
            req = urllib.request.Request(OSV_VULN_URL.format(vid), headers=HTTP_HEADERS)
            try:
                with urllib.request.urlopen(req, timeout=15) as resp:
                    data = json.loads(resp.read().decode("utf-8", errors="replace"))
            except (urllib.error.URLError, TimeoutError, OSError, json.JSONDecodeError):
                data = {}
        cache[vid] = data
    data = cache[vid]
    severity = str((data.get("database_specific") or {}).get("severity") or "UNKNOWN")
    cves = [a for a in (data.get("aliases") or []) if isinstance(a, str) and a.startswith("CVE-")]
    summary = str(data.get("summary") or "").strip()
    fixed: list[str] = []
    for affected in data.get("affected") or []:
        if not isinstance(affected, dict):
            continue
        if (affected.get("package") or {}).get("name") != pkg_name:
            continue
        for rng in affected.get("ranges") or []:
            if not isinstance(rng, dict):
                continue
            for ev in rng.get("events") or []:
                if isinstance(ev, dict) and ev.get("fixed"):
                    val = str(ev["fixed"])
                    if val not in fixed:
                        fixed.append(val)
    return {
        "id": vid,
        "severity": severity,
        "cve": ", ".join(cves),
        "summary": summary,
        "fixed": ", ".join(fixed),
    }


def scan_runtime_dependencies(report_dir: Path, required: bool) -> tuple[int, list[dict], str | None, bool]:
    json_files = sorted(report_dir.glob("*.json")) if report_dir.is_dir() else []
    if not json_files:
        if required:
            return 0, [], f"Dependency graph report not found in {report_dir}", True
        return 0, [], None, False

    packages = load_runtime_maven_packages(report_dir)
    if not packages:
        return 0, [], f"No runtime Maven dependencies found in {report_dir}", True

    findings: list[dict] = []
    vuln_cache: dict[str, dict] = {}
    for start in range(0, len(packages), 500):
        chunk = packages[start : start + 500]
        payload = {
            "queries": [
                {"package": {"ecosystem": "Maven", "name": name}, "version": version}
                for name, version in chunk
            ]
        }
        req = urllib.request.Request(
            OSV_BATCH_URL,
            data=json.dumps(payload).encode("utf-8"),
            headers={**HTTP_HEADERS, "Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=20) as resp:
                body = json.loads(resp.read().decode("utf-8", errors="replace"))
        except (urllib.error.URLError, TimeoutError, OSError, json.JSONDecodeError) as exc:
            return len(packages), [], f"OSV security scan skipped (API unreachable: {exc})", False

        results = body.get("results") or []
        for (name, version), item in zip(chunk, results):
            for entry in item.get("vulns") or []:
                vid = str(entry.get("id") or "")
                if not vid:
                    continue
                detail = fetch_osv_vuln(vid, name, vuln_cache)
                findings.append({"package": name, "version": version, **detail})

    return len(packages), findings, None, False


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

    dep_env = os.environ.get("DEPENDENCY_GRAPH_REPORT_DIR")
    report_dir = Path(dep_env) if dep_env else Path("dependency-graph-reports")
    pkg_count, osv_findings, osv_note, osv_fatal = scan_runtime_dependencies(report_dir, required=bool(dep_env))
    if osv_note:
        if osv_fatal:
            errors.append(osv_note)
        else:
            annotate("warning", osv_note)
    for finding in osv_findings:
        cve_part = f" ({finding['cve']})" if finding["cve"] else ""
        fix_part = f" [fixed: {finding['fixed']}]" if finding["fixed"] else ""
        annotate(
            "warning",
            f"Runtime CVE [{finding['severity']}] {finding['package']}@{finding['version']} "
            f"{finding['id']}{cve_part}: {finding['summary']}{fix_part}",
        )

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
    if pkg_count > 0:
        lines.append("")
        if osv_note:
            lines.append(f"- Runtime Maven dependencies: **{pkg_count}** ({osv_note})")
        elif not osv_findings:
            lines.append(f"- Runtime Maven dependencies scanned via Google OSV: **{pkg_count}** packages, **0** vulnerabilities")
        else:
            lines.extend(
                [
                    f"- Runtime Maven dependencies scanned via Google OSV: **{pkg_count}** packages, **{len(osv_findings)}** vulnerability(ies)",
                    "",
                    "| Package | Version | Advisory | Severity | Fixed | Summary |",
                    "| --- | --- | --- | --- | --- | --- |",
                    *[
                        f"| `{f['package']}` | `{f['version']}` | `{f['id']}`{(' / `' + f['cve'] + '`') if f['cve'] else ''} | `{f['severity']}` | `{f['fixed'] or '-'}` | {f['summary']} |"
                        for f in osv_findings
                    ],
                ]
            )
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
