#!/usr/bin/env python3
"""Verify an explicitly signed in-place KMP Dudu7 APK; never upload or publish."""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import zipfile

PACKAGE = "com.metrolist.music.dudu7.debug"
CERT = "138bf5c8338174eb09a847b7a1e60462b6ca1a108b04d512cc79fcfc150a06ee"
BASELINE = 1370092

def verify(apk, badging, signature, minimum):
    match = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.M)
    if not match:
        raise ValueError("Missing APK package metadata")
    package, code, version = match.groups()
    if package != PACKAGE or int(code) <= max(minimum, BASELINE):
        raise ValueError("Wrong package or non-increasing versionCode")
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-dudu7)?", version):
        raise ValueError("Unexpected release versionName")
    certificates = re.findall(r"^(?:Signer #\d+|V[1-4](?:\.\d+)? Signer(?: #\d+)?):? certificate SHA-256 digest: ([0-9a-fA-F]+)\s*$", signature, re.M)
    signer_numbers = re.findall(r"^.*?Signer #(\d+):? certificate SHA-256 digest:", signature, re.M)
    if {v.lower() for v in certificates} != {CERT} or any(int(n) != 1 for n in signer_numbers):
        raise ValueError("APK is not signed with the original Dudu7 certificate")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        for abi in ("arm64-v8a", "armeabi-v7a"):
            if not any(n.startswith(f"lib/{abi}/") and n.endswith(".so") for n in names):
                raise ValueError(f"Missing native library for {abi}")
    if not re.fullmatch(r"[A-Za-z0-9._-]+\.apk", apk.name):
        raise ValueError("Unsafe release asset name")
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    return {"versionCode": int(code), "versionName": version, "packageName": package,
            "signerSha256": CERT, "apkAsset": apk.name, "sha256": digest}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=pathlib.Path)
    parser.add_argument("--build-tools", type=pathlib.Path, required=True)
    parser.add_argument("--minimum-version-code", type=int, required=True,
                        help="Current highest published Dudu7 versionCode")
    parser.add_argument("--output", type=pathlib.Path, required=True)
    args = parser.parse_args()
    badging = subprocess.check_output([str(args.build_tools / "aapt"), "dump", "badging", str(args.apk)], text=True)
    signature = subprocess.check_output([str(args.build_tools / "apksigner"), "verify", "--verbose", "--print-certs", str(args.apk)], text=True)
    manifest = verify(args.apk, badging, signature, args.minimum_version_code)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "dudu7-update.json").write_text(json.dumps(manifest, indent=2) + "\n")
    (args.output / (args.apk.name + ".sha256")).write_text(manifest["sha256"] + "  " + args.apk.name + "\n")
    (args.output / "apk-badging.txt").write_text(badging)
    (args.output / "apk-signature.txt").write_text(signature)
    print(json.dumps(manifest, indent=2))

if __name__ == "__main__":
    main()
