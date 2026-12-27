#!/usr/bin/env python3
import sys
import urllib.request
import xml.etree.ElementTree as ET

REPO_XML = "https://dl.google.com/android/repository/repository2-3.xml"
GOOGLE_APIS_XML = "https://dl.google.com/android/repository/sys-img/google_apis/sys-img2-3.xml"
GOOGLE_TV_XML = "https://dl.google.com/android/repository/sys-img/google-tv/sys-img2-3.xml"


def rev(url: str, target: str, channel: str | None = None) -> str:
    try:
        with urllib.request.urlopen(url, timeout=15) as response:
            root = ET.fromstring(response.read())
        best: tuple[int, ...] = ()
        for pkg in root.findall(".//remotePackage"):
            if pkg.attrib.get("path") != target:
                continue
            ch = pkg.find("channelRef")
            if channel and ch is not None and ch.attrib.get("ref") != channel:
                continue
            rv = pkg.find("revision")
            if rv is None:
                continue
            nums = tuple(int(rv.findtext(k)) for k in ("major", "minor", "micro") if rv.findtext(k))
            if nums > best:
                best = nums
        return ".".join(map(str, best)) if best else "default"
    except Exception:
        return "default"


mode = sys.argv[1]
print(f"emulator={rev(REPO_XML, 'emulator', 'channel-0')}")
if mode == "gmd":
    sdk = sys.argv[2]
    print(f"image={rev(GOOGLE_APIS_XML, f'system-images;android-{sdk}.0;google_apis_ps16k;x86_64')}")
elif mode == "tv":
    print(f"image={rev(GOOGLE_TV_XML, 'system-images;android-36;google-tv-ps16k;x86_64')}")
else:
    raise SystemExit(f"Unknown mode: {mode}")
