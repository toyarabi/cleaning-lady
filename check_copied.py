#!/usr/bin/env python3
"""Check that every file in ALPHA is also in BETA, by content.

Usage: ./check_copied.py ALPHA BETA

Both folders are scanned with all their subfolders. Files are compared by their
SHA-256, not by name or path, so a file renamed or moved to another subfolder in
BETA still counts as there. Hidden files (.DS_Store and other names starting with
a dot) and Windows system files (Thumbs.db, desktop.ini) are left out. Files only in BETA are fine.

Exit code: 0 = BETA has everything ALPHA has, 1 = something is missing, 2 = bad arguments.
"""
import hashlib
import os
import sys

# System junk that is never filed: Windows thumbnail caches and folder settings.
IGNORED = {"thumbs.db", "ehthumbs.db", "ehthumbs_vista.db", "desktop.ini"}


def files(root):
    for folder, dirs, names in os.walk(root):
        dirs[:] = sorted(d for d in dirs if not d.startswith("."))
        for name in sorted(names):
            if not name.startswith(".") and name.lower() not in IGNORED:
                path = os.path.join(folder, name)
                if os.path.isfile(path) and not os.path.islink(path):
                    yield path


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def scan(root, label):
    hashes = {}
    paths = list(files(root))
    for i, path in enumerate(paths, 1):
        print(f"\rScanning {label}: {i}/{len(paths)}", end="", file=sys.stderr, flush=True)
        try:
            hashes.setdefault(sha256(path), []).append(path)
        except OSError as e:
            print(f"\nCan't read {path}: {e}", file=sys.stderr)
    print(file=sys.stderr)
    return hashes, len(paths)


def main():
    if len(sys.argv) != 3:
        print("Usage: check_copied.py ALPHA BETA", file=sys.stderr)
        return 2
    alpha, beta = (os.path.abspath(os.path.expanduser(a)) for a in sys.argv[1:])
    for d in (alpha, beta):
        if not os.path.isdir(d):
            print(f"Not a folder: {d}", file=sys.stderr)
            return 2

    a, a_count = scan(alpha, "alpha")
    b, b_count = scan(beta, "beta")

    missing = sorted(p for h, ps in a.items() if h not in b for p in ps)
    print(f"Alpha: {a_count} files ({len(a)} different contents)  {alpha}")
    print(f"Beta:  {b_count} files ({len(b)} different contents)  {beta}")
    if not missing:
        print("All good: beta has everything alpha has.")
        return 0
    print(f"\nMISSING in beta: {len(missing)} files")
    for p in missing:
        print("  " + os.path.relpath(p, alpha))
    return 1


if __name__ == "__main__":
    sys.exit(main())
