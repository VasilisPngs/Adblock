#!/usr/bin/env python3
import os
import re
import sys
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

NO_NIGHT_DRAWABLES = {
    "banner.xml",
    "ic_launcher_foreground.xml",
    "ic_source_apkmirror.xml",
    "ic_source_play.xml",
}

FORBIDDEN_BUILD_TOKENS = (
    "androidx.tv",
    "tv-material",
    "ui-text-google-fonts",
    "compose-bom-alpha",
)

REQUIRED_THEME_TOKENS = (
    "MaterialExpressiveTheme",
    "MotionScheme.expressive()",
    "R.font.google_sans_flex",
    "FontVariation.Settings",
    "RippleDefaults.InsetFocusRingThemeConfiguration",
    "dynamicLightColorScheme",
    "dynamicDarkColorScheme",
)

OPERATOR_IMPORTS = {
    "getValue",
    "setValue",
    "provideDelegate",
    "get",
    "set",
    "plus",
    "minus",
    "times",
    "div",
    "rem",
    "unaryMinus",
    "unaryPlus",
    "compareTo",
    "contains",
    "rangeTo",
    "rangeUntil",
    "invoke",
    "iterator",
    "component1",
    "component2",
    "component3",
    "component4",
    "component5",
}

COMMENTED_CODE_RE = re.compile(
    r"^(?://+|/\*+)\s*(?:@Composable|@OptIn|@Test|@Suppress|import\s+|package\s+|"
    r"(?:private|internal|public|override|suspend|inline)\s+|"
    r"(?:fun|val|var|class|object|interface|if|when|for|while|return)\b)"
)
TODO_MARKER_RE = re.compile(r"\b(?:TODO|FIXME|HACK|XXX)\b", re.I)

PERF_LINE_RULES = [
    ("collectAsState(", r"\bcollectAsState\s*\(", "prefer collectAsStateWithLifecycle()"),
    ("GlobalScope", r"\bGlobalScope\b", "avoid unstructured GlobalScope"),
    ("runBlocking", r"\brunBlocking\s*[({]", "avoid runBlocking in app/src/main"),
    ("android.util.Log", r"\bandroid\.util\.Log\b", "avoid shipping android.util.Log calls"),
    ("SharedPreferences", r"\bSharedPreferences\b|\bgetSharedPreferences\b", "use DataStore instead"),
    ("AndroidViewModel", r"\bAndroidViewModel\b", "prefer ViewModel"),
]

ALLOC_RE = re.compile(r"\b(?:Regex|SimpleDateFormat)\s*\(|\bDateTimeFormatter\.ofPattern\s*\(")
LAZY_ITEMS_RE = re.compile(r"\b(?:items|itemsIndexed)\s*\(([^)]*)\)")
ASSERT_RE = re.compile(
    r"\b(?:assert\w*|verify\w*|fail|expect\w*|should\w*|check\w*|onNode\w*\(|perform\w*\()\b"
)

TEST_FAIL_PATTERNS = [
    ("@Ignore", r"@Ignore\b"),
    ("ShadowWindowManagerGlobal", r"\bShadowWindowManagerGlobal\b"),
    ("legacy createComposeRule", r"\bcreateComposeRule\s*\("),
    ("runBlocking+delay", r"runBlocking[\s\S]{0,400}\bdelay\s*\("),
]
TEST_INFO_PATTERNS = [
    ("sleep", r"\b(?:Thread|SystemClock)\.sleep\s*\("),
    ("reflection", r"\b(?:ReflectionHelpers|java\.lang\.reflect)\b"),
]


def annotate(level: str, message: str, path: Path | None = None, line: int | None = None) -> None:
    if os.environ.get("GITHUB_ACTIONS") == "true":
        loc = []
        if path is not None:
            loc.append(f"file={path.as_posix()}")
        if line is not None:
            loc.append(f"line={line}")
        prefix = f"::{level}" + (f" {','.join(loc)}" if loc else "") + "::"
        print(f"{prefix}{message}")
    else:
        loc_str = f" ({path}:{line})" if path and line else (f" ({path})" if path else "")
        print(f"[{level.upper()}]{loc_str} {message}")


def find_bad_kotlin_comments(text: str) -> list[tuple[int, str]]:
    found: list[tuple[int, str]] = []
    i = 0
    n = len(text)
    line = 1
    while i < n:
        ch = text[i]
        if ch == "\n":
            line += 1
            i += 1
            continue
        if text.startswith('"""', i):
            i += 3
            while i < n and not text.startswith('"""', i):
                if text[i] == "\n":
                    line += 1
                i += 1
            i += 3
            continue
        if ch == '"':
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == '"':
                    i += 1
                    break
                if text[i] == "\n":
                    line += 1
                i += 1
            continue
        if ch == "'":
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == "'":
                    i += 1
                    break
                i += 1
            continue
        if text.startswith("//", i):
            end = text.find("\n", i)
            raw = text[i : end if end != -1 else n]
            if COMMENTED_CODE_RE.search(raw.strip()) or TODO_MARKER_RE.search(raw):
                found.append((line, raw[:80]))
            i = end if end != -1 else n
            continue
        if text.startswith("/*", i):
            end = text.find("*/", i + 2)
            raw = text[i : (end + 2 if end != -1 else n)]
            snippet = raw.replace("\n", " ")[:80]
            if COMMENTED_CODE_RE.search(raw.strip()) or TODO_MARKER_RE.search(raw):
                found.append((line, snippet))
            if end == -1:
                break
            line += text.count("\n", i, end + 2)
            i = end + 2
            continue
        i += 1
    return found


def check_unused_imports(path: Path) -> list[tuple[int, str]]:
    lines = path.read_text(encoding="utf-8").splitlines()
    imports: list[tuple[int, str, str]] = []
    body_lines: list[str] = []
    for idx, line in enumerate(lines, 1):
        m = re.match(r"^\s*import\s+([A-Za-z0-9_.]+)(?:\s+as\s+([A-Za-z0-9_]+))?\s*$", line)
        if m:
            fqn, alias = m.group(1), m.group(2)
            if fqn.endswith(".*"):
                continue
            sym = alias or fqn.rsplit(".", 1)[-1]
            if sym in OPERATOR_IMPORTS:
                continue
            imports.append((idx, fqn, sym))
        else:
            body_lines.append(line)
    body = "\n".join(body_lines)
    return [(idx, fqn) for idx, fqn, sym in imports if not re.search(rf"\b{re.escape(sym)}\b", body)]


def collect_resources(base: Path) -> list[tuple[str, str]]:
    res_dir = base / "app/src/main/res"
    if not res_dir.exists():
        return []
    found: set[tuple[str, str]] = set()
    for p in res_dir.rglob("*"):
        if not p.is_file():
            continue
        base_type = p.parent.name.split("-", 1)[0]
        if base_type in ("drawable", "mipmap", "xml", "raw", "font", "layout"):
            found.add((base_type, p.stem))
        elif base_type == "values" and p.suffix == ".xml":
            try:
                root = ET.parse(p).getroot()
            except ET.ParseError:
                continue
            for child in root:
                name = child.attrib.get("name")
                if not name:
                    continue
                tag = child.tag
                if tag in ("string", "color", "plurals", "dimen", "bool", "integer"):
                    found.add((tag, name))
                elif tag in ("string-array", "integer-array", "array"):
                    found.add(("array", name))
    return sorted(found)


def check_unused_resources(base: Path) -> list[str]:
    parts: list[str] = []
    for p in base.rglob("*"):
        if not p.is_file() or any(part in (".git", "build") for part in p.parts):
            continue
        if p.suffix in (".kt", ".java", ".xml", ".kts"):
            try:
                parts.append(p.read_text(encoding="utf-8", errors="ignore"))
            except OSError:
                continue
    corpus = "\n".join(parts)
    unused: list[str] = []
    for rtype, name in collect_resources(base):
        if f"R.{rtype}.{name}" not in corpus and f"@{rtype}/{name}" not in corpus:
            if rtype in ("string", "drawable") and f"{rtype}.{name}" in corpus:
                continue
            unused.append(f"{rtype}/{name}")
    return unused


def check_unused_toml(base: Path) -> list[str]:
    toml = tomllib.loads((base / "gradle/libs.versions.toml").read_text(encoding="utf-8"))
    gradle_text = "\n".join(
        p.read_text(encoding="utf-8", errors="ignore")
        for p in base.rglob("*.gradle.kts")
        if "build" not in p.parts
    )
    unused: list[str] = []
    used_ver_refs: set[str] = set()
    for section in ("libraries", "plugins"):
        for alias, entry in toml.get(section, {}).items():
            if isinstance(entry, dict) and isinstance(entry.get("version"), dict) and "ref" in entry["version"]:
                used_ver_refs.add(entry["version"]["ref"])
            accessor = alias.replace("-", ".").replace("_", ".")
            pat = rf"libs\.plugins\.{re.escape(accessor)}\b" if section == "plugins" else rf"libs\.{re.escape(accessor)}\b"
            if not re.search(pat, gradle_text):
                unused.append(f"[{section}] {alias}")
    for ver_key in toml.get("versions", {}):
        if ver_key not in used_ver_refs and not re.search(rf"libs\.versions\.{re.escape(ver_key)}\b", gradle_text):
            unused.append(f"[versions] {ver_key}")
    return unused


def scan_composables(text: str) -> list[tuple[int, str]]:
    findings: list[tuple[int, str]] = []
    in_composable = False
    depth = 0
    seen_brace = False
    for idx, line in enumerate(text.splitlines(), 1):
        if "@Composable" in line:
            in_composable = True
            seen_brace = False
            depth = 0
        if in_composable:
            if ALLOC_RE.search(line) and "remember" not in line:
                findings.append((idx, f"unremembered allocation in @Composable: {line.strip()}"))
            if "{" in line:
                seen_brace = True
            depth += line.count("{") - line.count("}")
            if seen_brace and depth <= 0:
                in_composable = False
                seen_brace = False
    return findings


def scan_lazy_keys(text: str) -> list[tuple[int, str]]:
    findings: list[tuple[int, str]] = []
    for m in re.finditer(r"\b(?:LazyColumn|LazyRow)\b", text):
        window = text[m.start() : m.start() + 3000]
        for im in LAZY_ITEMS_RE.finditer(window):
            args = im.group(1)
            if "key =" not in args and "key=" not in args:
                line_no = text.count("\n", 0, m.start() + im.start()) + 1
                findings.append((line_no, f"Lazy items without key=: {im.group(0).strip()}"))
    return findings


def extract_test_methods(text: str) -> list[tuple[int, str, str]]:
    results: list[tuple[int, str, str]] = []
    pattern = re.compile(
        r"@Test(?:\([^)]*\))?\s+(?:suspend\s+)?fun\s+(`[^`]+`|\w+)\s*\([^)]*\)[^{=]*([\{=])"
    )
    for m in pattern.finditer(text):
        line_no = text.count("\n", 0, m.start()) + 1
        name, opener = m.group(1), m.group(2)
        if opener == "=":
            line_end = text.find("\n", m.end())
            first_line = text[m.end() : line_end if line_end != -1 else len(text)]
            brace_idx = first_line.find("{")
            if brace_idx != -1:
                depth = 1
                pos = m.end() + brace_idx + 1
                while pos < len(text) and depth > 0:
                    if text[pos] == "{":
                        depth += 1
                    elif text[pos] == "}":
                        depth -= 1
                    pos += 1
                body = text[m.end() : pos]
            else:
                body = first_line
        else:
            depth = 1
            pos = m.end()
            while pos < len(text) and depth > 0:
                if text[pos] == "{":
                    depth += 1
                elif text[pos] == "}":
                    depth -= 1
                pos += 1
            body = text[m.end() : pos]
        results.append((line_no, name, body))
    return results


def main() -> int:
    base = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else Path.cwd()
    errors: dict[str, int] = {"design": 0, "leftovers": 0, "performance": 0, "tests": 0}
    warnings: list[str] = []
    notes: list[str] = []

    theme_files = list((base / "app/src/main").rglob("Theme.kt"))
    if not theme_files:
        annotate("error", "Theme.kt missing")
        errors["design"] += 1
    else:
        tf = theme_files[0]
        raw = tf.read_text(encoding="utf-8")
        for tok in REQUIRED_THEME_TOKENS:
            if tok not in raw:
                annotate("error", f"Theme.kt missing required token: {tok}", tf.relative_to(base))
                errors["design"] += 1

    font_file = base / "app/src/main/res/font/google_sans_flex.ttf"
    if not font_file.exists() or font_file.stat().st_size == 0:
        annotate("error", "Bundled res/font/google_sans_flex.ttf missing or empty")
        errors["design"] += 1

    for rel_str in ("gradle/libs.versions.toml", "app/build.gradle.kts"):
        p = base / rel_str
        if p.exists():
            text = p.read_text(encoding="utf-8")
            for tok in FORBIDDEN_BUILD_TOKENS:
                if tok in text:
                    annotate("error", f"Forbidden token '{tok}'", Path(rel_str))
                    errors["design"] += 1

    themes_xml = base / "app/src/main/res/values/themes.xml"
    if not themes_xml.exists():
        annotate("error", "res/values/themes.xml missing")
        errors["design"] += 1
    else:
        xml = themes_xml.read_text(encoding="utf-8")
        if "Theme.DeviceDefault.DayNight" not in xml:
            annotate("error", "themes.xml missing Theme.DeviceDefault.DayNight", themes_xml.relative_to(base))
            errors["design"] += 1
        if re.search(r"Theme\.Material\b", xml):
            annotate("error", "themes.xml uses forbidden Theme.Material", themes_xml.relative_to(base))
            errors["design"] += 1

    day_dir = base / "app/src/main/res/drawable"
    night_dir = base / "app/src/main/res/drawable-night"
    day_files = {p.name for p in day_dir.glob("*.xml")} if day_dir.exists() else set()
    night_files = {p.name for p in night_dir.glob("*.xml")} if night_dir.exists() else set()
    missing_night = sorted((day_files - NO_NIGHT_DRAWABLES) - night_files)
    extra_night = sorted(night_files - day_files)
    if missing_night:
        annotate("error", f"Drawables missing in drawable-night/: {', '.join(missing_night)}")
        errors["design"] += len(missing_night)
    if extra_night:
        annotate("error", f"Orphaned drawables in drawable-night/: {', '.join(extra_night)}")
        errors["design"] += len(extra_night)

    gradle_app = base / "app/build.gradle.kts"
    gradle_text = gradle_app.read_text(encoding="utf-8")
    if not re.search(r"optimization\s*\{\s*enable\s*=\s*true", gradle_text):
        annotate("error", "Missing AGP 9 optimization { enable = true }", gradle_app.relative_to(base))
        errors["performance"] += 1
    if not (base / "baselineprofile").is_dir() or 'baselineProfile(project(":baselineprofile"))' not in gradle_text:
        annotate("error", "Missing :baselineprofile module wiring", gradle_app.relative_to(base))
        errors["performance"] += 1

    for kt in sorted((base / "app/src/main").rglob("*.kt")):
        rel = kt.relative_to(base)
        text = kt.read_text(encoding="utf-8")
        for tok in ("androidx.tv.", "GoogleFont("):
            if tok in text:
                annotate("error", f"Forbidden '{tok}'", rel)
                errors["design"] += 1
        if kt.name != "Theme.kt":
            for idx, line in enumerate(text.splitlines(), 1):
                if re.search(r"\bColor\s*\(\s*0x[0-9A-Fa-f]+", line):
                    annotate("error", f"Hardcoded Color outside Theme.kt: {line.strip()}", rel, idx)
                    errors["design"] += 1
        for idx, line in enumerate(text.splitlines(), 1):
            for label, pat, hint in PERF_LINE_RULES:
                if re.search(pat, line):
                    annotate("error", f"{label} ({hint}): {line.strip()}", rel, idx)
                    errors["performance"] += 1
        for idx, msg in scan_composables(text):
            annotate("error", msg, rel, idx)
            errors["performance"] += 1
        for idx, msg in scan_lazy_keys(text):
            annotate("error", msg, rel, idx)
            errors["performance"] += 1

    all_kt = sorted(p for p in base.rglob("*.kt") if "build" not in p.parts and ".git" not in p.parts)
    for kt in all_kt:
        rel = kt.relative_to(base)
        text = kt.read_text(encoding="utf-8")
        for line_no, snippet in find_bad_kotlin_comments(text):
            annotate("error", f"Commented-out code or TODO marker: {snippet}", rel, line_no)
            errors["leftovers"] += 1
        for line_no, fqn in check_unused_imports(kt):
            annotate("error", f"Unused import: {fqn}", rel, line_no)
            errors["leftovers"] += 1

    for res_name in check_unused_resources(base):
        annotate("error", f"Unused Android resource: {res_name}")
        errors["leftovers"] += 1

    for entry in check_unused_toml(base):
        annotate("error", f"Unused version catalog entry: {entry}", Path("gradle/libs.versions.toml"))
        errors["leftovers"] += 1

    for pro in sorted(base.rglob("*.pro")):
        if "build" in pro.parts or ".git" in pro.parts:
            continue
        rel = pro.relative_to(base)
        for idx, line in enumerate(pro.read_text(encoding="utf-8").splitlines(), 1):
            stripped = line.strip()
            if stripped and not stripped.startswith("#"):
                msg = f"ProGuard keep rule present: {stripped}"
                annotate("warning", msg, rel, idx)
                warnings.append(f"{rel}:{idx}: {stripped}")

    unit_tests = 0
    android_tests = 0
    for kind, root in (("test", base / "app/src/test"), ("androidTest", base / "app/src/androidTest")):
        if not root.exists():
            continue
        for kt in sorted(root.rglob("*.kt")):
            rel = kt.relative_to(base)
            text = kt.read_text(encoding="utf-8")
            methods = extract_test_methods(text)
            if kind == "test":
                unit_tests += len(methods)
            else:
                android_tests += len(methods)
            for line_no, name, body in methods:
                if not ASSERT_RE.search(body):
                    annotate("error", f"Test {name} has no recognized assertion", rel, line_no)
                    errors["tests"] += 1
            for label, pat in TEST_FAIL_PATTERNS:
                for m in re.finditer(pat, text):
                    line_no = text.count("\n", 0, m.start()) + 1
                    annotate("error", f"Forbidden test pattern ({label})", rel, line_no)
                    errors["tests"] += 1
            for label, pat in TEST_INFO_PATTERNS:
                for m in re.finditer(pat, text):
                    line_no = text.count("\n", 0, m.start()) + 1
                    notes.append(f"`{rel}:{line_no}` ({label})")

    total_errors = sum(errors.values())
    summary_lines = [
        "### Static Audit",
        "",
        "| Check | Status | Errors |",
        "| --- | --- | ---: |",
        f"| Design & Material 3 Expressive | {'PASS' if errors['design'] == 0 else 'FAIL'} | {errors['design']} |",
        f"| Leftovers, imports, resources & catalog | {'PASS' if errors['leftovers'] == 0 else 'FAIL'} | {errors['leftovers']} |",
        f"| Performance & AGP 9 / Baseline Profile | {'PASS' if errors['performance'] == 0 else 'FAIL'} | {errors['performance']} |",
        f"| Test hygiene ({unit_tests} unit, {android_tests} androidTest) | {'PASS' if errors['tests'] == 0 else 'FAIL'} | {errors['tests']} |",
    ]
    if warnings:
        summary_lines.extend(["", "**Warnings:**", *[f"- `{w}`" for w in warnings]])
    if notes:
        summary_lines.extend(["", "**Documented test notes:**", *[f"- {n}" for n in notes]])

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as fh:
            fh.write("\n".join(summary_lines) + "\n\n")

    print("\n".join(summary_lines))
    return 1 if total_errors > 0 else 0


if __name__ == "__main__":
    sys.exit(main())
