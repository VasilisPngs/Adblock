#!/usr/bin/env python3
from collections import Counter
import os
import sys
from pathlib import Path
from PIL import Image, ImageStat

DARK_ONLY_PREFIXES = ("player_controls",)
DIALOG_MARKERS = ("_theme_", "server_url_")


def annotate(level: str, message: str) -> None:
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print(f"::{level}::{message}")
    else:
        print(f"[{level.upper()}] {message}")


def rgb_dist(a: tuple[int, int, int], b: tuple[int, int, int]) -> int:
    return max(abs(a[0] - b[0]), abs(a[1] - b[1]), abs(a[2] - b[2]))


def rel_lum(rgb: tuple[int, int, int]) -> float:
    def ch(c: int) -> float:
        v = c / 255.0
        return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4

    return 0.2126 * ch(rgb[0]) + 0.7152 * ch(rgb[1]) + 0.7220 * ch(rgb[2])


def contrast_ratio(c1: tuple[int, int, int], c2: tuple[int, int, int]) -> float:
    l1, l2 = rel_lum(c1), rel_lum(c2)
    hi, lo = max(l1, l2), min(l1, l2)
    return (hi + 0.05) / (lo + 0.05)


def detect_surface_and_card(im: Image.Image, mode: str) -> tuple[tuple[int, int, int], tuple[int, int, int] | None]:
    w, h = im.size
    px = im.load()
    gutter = max(2, int(w * 0.015))
    samples = Counter()
    for y in range(int(h * 0.14), int(h * 0.90), 4):
        samples[px[gutter, y]] += 1
        samples[px[w - 1 - gutter, y]] += 1
    surface = samples.most_common(1)[0][0]

    interior = Counter()
    for y in range(int(h * 0.16), int(h * 0.85), 4):
        for x in range(int(w * 0.10), int(w * 0.90), 4):
            c = px[x, y]
            if rgb_dist(c, surface) >= 4:
                interior[c] += 1

    s_lum = rel_lum(surface)
    card_rgb = None
    for c, count in interior.most_common(12):
        if count < 12:
            break
        dist = rgb_dist(c, surface)
        if 4 <= dist <= 45:
            c_lum = rel_lum(c)
            if (mode == "light" and c_lum < s_lum) or (mode == "dark" and c_lum > s_lum):
                card_rgb = c
                break
    return surface, card_rgb


def analyze_phone_screenshot(path: Path) -> tuple[dict, list[str], list[str]]:
    hard_errors: list[str] = []
    warnings: list[str] = []
    im_full = Image.open(path).convert("RGB")
    w_full, h_full = im_full.size
    stat = ImageStat.Stat(im_full)
    mean_lum = sum(stat.mean) / 3.0
    if max(stat.stddev) < 1.0:
        hard_errors.append(f"{path.name}: blank or solid-color capture")

    name = path.stem
    mode = "dark" if name.endswith("_dark") else "light"
    is_dialog = any(m in name for m in DIALOG_MARKERS)
    is_dark_only = any(name.startswith(p) for p in DARK_ONLY_PREFIXES)

    if mode == "light" and not is_dialog and not is_dark_only and mean_lum < 160.0:
        warnings.append(f"{path.name}: dimmed light screenshot (mean={mean_lum:.1f}, possible emulator system dialog)")

    scale = 4
    small = im_full.resize((max(1, w_full // scale), max(1, h_full // scale)), Image.Resampling.NEAREST)
    w, h = small.size
    px = small.load()
    surface, card_rgb = detect_surface_and_card(small, mode)

    cards_checked = 0
    if not is_dialog and not is_dark_only and card_rgb is not None and mean_lum >= 160.0 or (mode == "dark" and not is_dialog and not is_dark_only and card_rgb is not None):
        row_spans = []
        for y in range(int(h * 0.08), int(h * 0.94)):
            xs = [x for x in range(w) if rgb_dist(px[x, y], card_rgb) <= 4]
            if len(xs) > w * 0.35:
                row_spans.append((y, xs[0], xs[-1]))
        boxes = []
        for y, x0, x1 in row_spans:
            if not boxes or y > boxes[-1]["y1"] + 2:
                boxes.append({"y0": y, "y1": y, "x0": x0, "x1": x1})
            else:
                boxes[-1]["y1"] = y
                boxes[-1]["x0"] = min(boxes[-1]["x0"], x0)
                boxes[-1]["x1"] = max(boxes[-1]["x1"], x1)
        min_h = max(8, int(h * 0.02))
        for b in boxes:
            if b["y1"] - b["y0"] + 1 < min_h:
                continue
            cards_checked += 1
            left_m = b["x0"] * scale
            right_m = (w - 1 - b["x1"]) * scale
            if abs(left_m - right_m) > 8:
                warnings.append(f"{path.name}: card horizontal asymmetry L={left_m}px R={right_m}px")

    info = {
        "name": path.name,
        "size": f"{w_full}x{h_full}",
        "mean": round(mean_lum, 1),
        "cards": cards_checked,
    }
    return info, hard_errors, warnings


def analyze_tv_screenshot(path: Path) -> tuple[dict, list[str], list[str]]:
    hard_errors: list[str] = []
    warnings: list[str] = []
    im_full = Image.open(path).convert("RGB")
    w_full, h_full = im_full.size
    stat = ImageStat.Stat(im_full)
    mean_lum = sum(stat.mean) / 3.0
    if (w_full, h_full) != (3840, 2160):
        hard_errors.append(f"{path.name}: expected 3840x2160 4K TV capture, got {w_full}x{h_full}")
    if max(stat.stddev) < 1.0:
        hard_errors.append(f"{path.name}: blank or solid-color capture")
    name = path.stem
    mode = "dark" if name.endswith("_dark") else "light"
    is_dialog = any(m in name for m in DIALOG_MARKERS)
    is_dark_only = any(name.startswith(p) for p in DARK_ONLY_PREFIXES)
    if mode == "light" and not is_dialog and not is_dark_only and mean_lum < 160.0:
        warnings.append(f"{path.name}: dimmed TV light screenshot (mean={mean_lum:.1f})")
    return {"name": path.name, "size": f"{w_full}x{h_full}", "mean": round(mean_lum, 1)}, hard_errors, warnings


def check_light_dark_pairs(pngs: list[Path]) -> tuple[list[str], list[str]]:
    hard_errors: list[str] = []
    warnings: list[str] = []
    by_name = {p.name: p for p in pngs}
    stems = sorted({p.stem.rsplit("_", 1)[0] for p in pngs if p.stem.endswith(("_light", "_dark"))})
    for st in stems:
        lp = by_name.get(f"{st}_light.png")
        dp = by_name.get(f"{st}_dark.png")
        if not lp or not dp:
            continue
        im1 = Image.open(lp).convert("RGB").resize((120, 120), Image.Resampling.BILINEAR)
        im2 = Image.open(dp).convert("RGB").resize((120, 120), Image.Resampling.BILINEAR)
        b1 = im1.tobytes()
        b2 = im2.tobytes()
        diff = sum(abs(a - b) for a, b in zip(b1, b2)) / len(b1)
        if diff < 5.0:
            hard_errors.append(f"{st}: light and dark screenshots are nearly identical (diff={diff:.1f})")
        elif diff < 12.0:
            warnings.append(f"{st}: small light/dark difference (diff={diff:.1f})")
    return hard_errors, warnings


def main() -> int:
    if len(sys.argv) < 3 or sys.argv[1] not in ("phone", "tv"):
        print("Usage: audit-screenshots.py <phone|tv> <directory>", file=sys.stderr)
        return 2
    mode = sys.argv[1]
    root = Path(sys.argv[2])
    pngs = sorted(root.rglob("*.png")) if root.exists() else []
    if not pngs:
        annotate("error", f"No {mode} screenshots found under {root}")
        return 1

    hard_errors: list[str] = []
    warnings: list[str] = []
    rows: list[dict] = []

    for p in pngs:
        try:
            info, errs, warns = analyze_phone_screenshot(p) if mode == "phone" else analyze_tv_screenshot(p)
            rows.append(info)
            hard_errors.extend(errs)
            warnings.extend(warns)
        except Exception as exc:
            hard_errors.append(f"{p.name}: failed to decode PNG ({exc})")

    pair_errs, pair_warns = check_light_dark_pairs(pngs)
    hard_errors.extend(pair_errs)
    warnings.extend(pair_warns)

    for err in hard_errors:
        annotate("error", err)
    for warn in warnings:
        annotate("warning", warn)

    label = "Phone" if mode == "phone" else "Android TV 4K"
    lines = [
        f"### {label} Screenshot Audit ({len(pngs)} captures)",
        "",
        f"- Hard failures: **{len(hard_errors)}**",
        f"- Visual warnings: **{len(warnings)}**",
    ]
    if hard_errors:
        lines.extend(["", "**Errors:**", *[f"- {e}" for e in hard_errors]])
    if warnings:
        lines.extend(["", "**Warnings:**", *[f"- {w}" for w in warnings]])

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as fh:
            fh.write("\n".join(lines) + "\n\n")

    print("\n".join(lines))
    return 1 if hard_errors else 0


if __name__ == "__main__":
    sys.exit(main())
