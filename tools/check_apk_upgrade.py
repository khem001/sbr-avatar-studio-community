"""Read-only preflight comparing two actual signed APKs. No keys or installation."""
import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess

PACKAGES = ("com.sbr.avatar.foundation", "com.sbr.avatar.community")


@dataclass(frozen=True)
class Identity:
    package: str
    code: int
    signer: str


def parse_identity(badging, certificates):
    package = re.findall(r"^package: name='([^']+)' versionCode='([0-9]+)'", badging, re.M)
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$",
                         certificates, re.M)
    if len(package) != 1 or len(signers) != 1:
        raise ValueError("Unable to verify a single package and signer")
    name, code = package[0]
    if not 0 < int(code) <= 2100000000:
        raise ValueError("Unsupported versionCode")
    return Identity(name, int(code), signers[0].lower())


def check_upgrade(old, new, expected_package):
    if expected_package not in PACKAGES or old.package != expected_package or new.package != expected_package:
        raise ValueError("Package mismatch: Personal and Community cannot update each other")
    if new.signer != old.signer:
        raise ValueError("Signing certificate mismatch; do not uninstall to bypass")
    if new.code <= old.code:
        raise ValueError("Candidate versionCode must exceed installed versionCode for this release gate")


def inspect(apk, build_tools):
    if not apk.is_file():
        raise ValueError("APK file unavailable")
    aapt, signer = build_tools / "aapt", build_tools / "apksigner"
    if not aapt.is_file() or not signer.is_file():
        raise ValueError("Android SDK build-tools unavailable")
    def run(*args):
        return subprocess.check_output([str(arg) for arg in args], text=True,
                                       stderr=subprocess.DEVNULL)
    return parse_identity(run(aapt, "dump", "badging", apk),
                          run(signer, "verify", "--print-certs", apk))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--old-apk", type=Path, required=True)
    parser.add_argument("--new-apk", type=Path, required=True)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--package", choices=PACKAGES, required=True)
    args = parser.parse_args()
    try:
        old = inspect(args.old_apk, args.build_tools)
        new = inspect(args.new_apk, args.build_tools)
        check_upgrade(old, new, args.package)
        print(f"APK identity gate passed: {new.package}, versionCode {old.code} -> {new.code}")
        print("Physical install and data migration still require device QA.")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        raise SystemExit("BLOCK: " + (str(error) if isinstance(error, ValueError)
                                     else "APK/SDK verification failed"))


if __name__ == "__main__":
    main()
