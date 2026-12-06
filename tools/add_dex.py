#!/usr/bin/env python3
"""Append classes.dex to an APK produced by aapt2 link."""
import os
import shutil
import sys
import zipfile

if len(sys.argv) != 4:
    print("usage: add_dex.py BASE_APK CLASSES_DEX OUT_APK")
    sys.exit(2)

base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(base, out)
with zipfile.ZipFile(out, "a", zipfile.ZIP_DEFLATED) as z:
    names = set(z.namelist())
    if "classes.dex" in names:
        raise SystemExit("classes.dex already present")
    z.write(dex, "classes.dex")
print("added classes.dex:", os.path.getsize(dex), "bytes")
