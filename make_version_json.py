#!/usr/bin/env python3
"""Generate /app/version.json from an APK, so the published metadata cannot drift from the file.

usage: make_version_json.py <apk> <apk-url> [--notes "text"] [-o out.json]

Everything except apkUrl and notes is read from the APK itself:
  package, versionCode, versionName, sizeBytes, sha256, minSdk, publishedAt (now, UTC).
"""
import argparse, hashlib, json, os, re, subprocess, sys
from datetime import datetime, timezone

BT = "/home/sandbox/android_sdk/build-tools/34.0.0"
AAPT2 = os.path.join(BT, "aapt2")


def badging(apk):
    out = subprocess.run([AAPT2, "dump", "badging", apk], capture_output=True, text=True).stdout
    pkg = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']*)'", out)
    sdk = re.search(r"sdkVersion:'([^']+)'", out)
    label = re.search(r"application-label:'([^']*)'", out)
    if not pkg:
        raise SystemExit("could not read package info from " + apk)
    return {
        "package": pkg.group(1),
        "versionCode": int(pkg.group(2)),
        "versionName": pkg.group(3),
        "minSdk": int(sdk.group(1)) if sdk else 0,
        "label": label.group(1) if label else "",
    }


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("apk_url")
    ap.add_argument("--notes", default="")
    ap.add_argument("-o", "--out", default=None)
    a = ap.parse_args()

    info = badging(a.apk)
    doc = {
        "package": info["package"],
        "versionCode": info["versionCode"],
        "versionName": info["versionName"],
        "sizeBytes": os.path.getsize(a.apk),
        "sha256": sha256(a.apk),
        "apkUrl": a.apk_url,
        "minSdk": info["minSdk"],
        "label": info["label"],
        "publishedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "notes": a.notes,
    }
    text = json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
    if a.out:
        open(a.out, "w", encoding="utf-8").write(text)
        print("wrote", a.out)
    else:
        sys.stdout.write(text)


if __name__ == "__main__":
    main()
