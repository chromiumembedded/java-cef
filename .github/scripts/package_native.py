#!/usr/bin/env python3
"""Package a jcef native Release directory as a downloadable GitHub Actions artifact."""

import argparse
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

EXCLUDED_SUFFIXES = {".exp", ".lib", ".pdb", ".ilk", ".obj"}


def parse_args():
    parser = argparse.ArgumentParser()
    parser.add_argument("--release", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--platform", required=True)
    parser.add_argument("--cef-platform", required=True)
    parser.add_argument("--resource-dir", required=True)
    return parser.parse_args()


def main():
    args = parse_args()
    release = Path(args.release)
    if not release.is_dir():
        raise SystemExit(f"Release directory not found: {release}")

    package = Path("package")
    shutil.rmtree(package, ignore_errors=True)
    package.mkdir()

    # Copy the whole release tree (macOS app bundles and framework symlinks included).
    target = package / "Release"
    shutil.copytree(release, target, symlinks=True)

    # Windows/Linux release trees contain link-only artifacts. macOS bundles are
    # kept untouched so framework symlinks are not traversed or broken.
    if sys.platform != "darwin":
        for path in target.rglob("*"):
            if path.is_file() and path.suffix.lower() in EXCLUDED_SUFFIXES:
                path.unlink()

    build_info = (
        f"platform: {args.platform}\n"
        f"cef_platform: {args.cef_platform}\n"
        f"cef_version: 152.0.6+g708dc14+chromium-152.0.7977.83\n"
        f"commit: {os.environ.get('GITHUB_SHA', '')}\n"
        f"repository: {os.environ.get('GITHUB_REPOSITORY', '')}\n"
        f"target_resource_dir: {args.resource_dir}\n"
    )
    (package / "BUILD_INFO.txt").write_text(build_info, encoding="utf-8")

    output = Path(args.output)
    output.unlink(missing_ok=True)

    if sys.platform == "darwin":
        # ditto preserves symlinks, resource forks and executable bits.
        subprocess.check_call([
            "ditto", "-c", "-k", "--sequesterRsrc",
            str(package), str(output),
        ])
    else:
        with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, allowZip64=True) as archive:
            for path in sorted(package.rglob("*")):
                arcname = path.relative_to(package)
                if path.is_dir():
                    archive.writestr(str(arcname) + "/", "")
                elif path.is_symlink():
                    archive.writestr(str(arcname), os.readlink(path))
                else:
                    archive.write(path, arcname)

    print(f"Created {output} ({output.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
