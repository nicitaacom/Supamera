"""Verify the two public downloads against a fresh unsigned build of this commit."""

import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from zipfile import ZipFile


PACKAGE = "com.nicitaacom.supamera"
# Public certificate fingerprint since 1.0.17. The key before it is lost. Never use a new one.
SIGNER = "0211a471a37ceb62a2f3388f336dd3f90cdabfbd6165618e22449a49f6611441"
TOOLS = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.1.0"
BUILD = Path("app/build/outputs/apk/release")
APK = Path("release/Supamera.apk")


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def apk_version(path):
    badging = subprocess.check_output([TOOLS / "aapt2", "dump", "badging", path], text=True)
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    require(package and package[1] == PACKAGE, f"Unexpected Android package in {path}")
    require("application-debuggable" not in badging, "Cannot publish a debug build")
    return int(package[2]), package[3]


def verify(previous=None):
    metadata = json.loads((BUILD / "output-metadata.json").read_text())
    [output] = metadata["elements"]
    version = output["versionName"]
    require(metadata["applicationId"] == PACKAGE, "Expected the daily Supamera package")
    require(re.fullmatch(r"[0-9]{1,9}(\.[0-9]{1,9}){2}", version), "Expected a stable version")

    checksum = hashlib.sha256(APK.read_bytes()).hexdigest()
    require(
        APK.with_suffix(".sha256").read_text() == f"{checksum}  Supamera.apk\n",
        "Supamera.sha256 does not match Supamera.apk",
    )
    signature = subprocess.check_output(
        [TOOLS / "apksigner", "verify", "--print-certs", APK], text=True
    )
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", signature, re.M)
    require(signers == [SIGNER], "Unexpected signing certificate")
    subprocess.run([TOOLS / "zipalign", "-c", "-P", "16", "4", APK], check=True)
    code, name = apk_version(APK)
    require((code, name) == (output["versionCode"], version), "Unexpected APK version")
    if previous:
        old_code, old_name = apk_version(previous)
        require(code > old_code, "Increase versionCode before publishing an update")
        require(
            tuple(map(int, name.split("."))) > tuple(map(int, old_name.split("."))),
            "Increase versionName before publishing an update",
        )

    # Signing adds a signing block and may add only these three JAR signature entries.
    # apksigner names the last two after the key alias, `androiddebugkey` in build-release.sh.
    added_by_signing = {"META-INF/MANIFEST.MF", "META-INF/ANDROIDD.SF", "META-INF/ANDROIDD.RSA"}
    with ZipFile(BUILD / output["outputFile"]) as built, ZipFile(APK) as signed:
        entries = set(signed.namelist())
        require(len(entries) == len(signed.namelist()), "Duplicate APK entries")
        require(entries - added_by_signing == set(built.namelist()), "Different APK file list")
        for name in built.namelist():
            require(built.read(name) == signed.read(name), f"Different APK contents in {name}")
        revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
        info = signed.read("META-INF/version-control-info.textproto").decode()
        require(f'revision: "{revision}"' in info, "APK built from another revision")
    print(f"v{version}")


if __name__ == "__main__":
    verify(*sys.argv[1:])
