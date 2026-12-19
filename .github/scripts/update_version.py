# Copyright (C) 2026 ghbarker
# Originally developed for Nuvio + IPTV
# https://github.com/homelessbrian/NuvioPlusIPTV-Mobile
# SPDX-License-Identifier: GPL-3.0-only

"""Version the public APK independently of upstream's prerelease suffix."""
import os
import re
import subprocess
import sys


def next_release(base, tags, channel):
    if channel not in ("stable", "beta"):
        raise ValueError("Select stable or beta")
    versions = [tuple(map(int, t.split("."))) for t in tags if re.fullmatch(r"\d+\.\d+\.\d+", t)]
    if channel == "beta" and not versions:
        raise ValueError("Publish the first Stable release before offering Beta")

    # Beta always targets the patch after the latest Stable, even when dev has
    # moved ahead of main. A main hotfix must still be able to supersede it.
    core = tuple(map(int, base.split("-")[0].split(".")))
    if versions:
        major, minor, patch = max(versions)
        following = (major, minor, patch + 1)
        core = following if channel == "beta" else max(following, core)
    major, minor, patch = core
    if not (0 <= major <= 20 and 0 <= minor < 100 and 0 <= patch < 1000):
        raise ValueError("Version is outside Android release numbering")
    version = f"{major}.{minor}.{patch}"
    # Reserve 999 for promotion to Stable, above every Beta of this patch.
    build = 999
    tag = version
    if channel == "beta":
        prefix = f"test-{version}-beta."
        build = 1 + max((int(t[len(prefix):]) for t in tags
                         if t.startswith(prefix) and t[len(prefix):].isdigit()), default=0)
        if build >= 999:
            raise ValueError("Publish a Stable release before the next Beta")
        version += f"-beta.{build}"
        # Legacy clients automatically enrolled in beta. Hide these builds
        # from their strict SemVer parser until the user explicitly opts in.
        tag = "test-" + version
    code = major * 100_000_000 + minor * 1_000_000 + patch * 1000 + build
    return version, tag, code


if __name__ == "__main__":
    tags = subprocess.check_output(["git", "tag", "--list"], text=True).splitlines()
    version, tag, code = next_release(sys.argv[1], tags, sys.argv[2])
    print(f"Public APK {version} ({code}), GitHub tag {tag}")
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        print(f"version={version}\ntag={tag}\ncode={code}", file=output)
