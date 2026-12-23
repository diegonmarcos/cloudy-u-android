# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud_android_app_dirs.py ───
"""Which top-level folders are apps of THIS repo. A symlink that leaves the repo (aa_cloud-superapp-web -> ../cloudy-h-webapps-desk/...)
is not one: in CI the sibling is not checked out and the link dangles, so a clone that happens to have it must generate the same."""
import os
import sys


def foreign(root, path):
    """True for a symlink whose real path is outside root, whether or not the target exists."""
    base = os.path.realpath(root)
    return os.path.islink(path) and os.path.commonpath([base, os.path.realpath(path)]) != base


if __name__ == "__main__":   # <root> <dir>: exit 0 when <dir> is foreign (for the shell engine)
    sys.exit(0 if foreign(sys.argv[1], sys.argv[2]) else 1)
