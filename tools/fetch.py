#!/usr/bin/env python3
"""Small retrying downloader that works in this sandbox (TLS verification off,
proxy taken from HTTPS_PROXY). Supports HTTP Range resume via a .part file."""
import os
import ssl
import sys
import time
import urllib.request

ctx = ssl._create_unverified_context()
HEADERS = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) vpn-time-build"}


def human(n):
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.1f}{unit}"
        n /= 1024


def download(url, out, retries=8):
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    tmp = out + ".part"
    for attempt in range(1, retries + 1):
        try:
            offset = os.path.getsize(tmp) if os.path.exists(tmp) else 0
            headers = dict(HEADERS)
            if offset:
                headers["Range"] = f"bytes={offset}-"

            req = urllib.request.Request(url, headers=headers)
            with urllib.request.urlopen(req, timeout=90, context=ctx) as r:
                code = r.status
                if offset and code != 206:
                    offset = 0  # server ignored Range, start over
                length = int(r.headers.get("Content-Length") or 0)
                total = offset + length if code == 206 else length
                if total and offset == total:
                    os.replace(tmp, out)
                    print(f"already complete: {out} ({human(total)})")
                    return out
                mode = "ab" if offset else "wb"
                got = offset
                last = time.time()
                with open(tmp, mode) as f:
                    while True:
                        chunk = r.read(1024 * 256)
                        if not chunk:
                            break
                        f.write(chunk)
                        got += len(chunk)
                        if time.time() - last > 2:
                            pct = f" {got * 100 / total:.1f}%" if total else ""
                            print(f"  {human(got)}{pct}", flush=True)
                            last = time.time()
                if total and got != total:
                    raise IOError(f"short read {got}/{total}")
                os.replace(tmp, out)
                print(f"downloaded: {out} ({human(got)})")
                return out
        except Exception as e:
            print(f"attempt {attempt} failed: {type(e).__name__}: {e}", flush=True)
            if attempt == retries:
                raise
            time.sleep(min(20, 2 * attempt))
    return out


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("usage: fetch.py URL OUT")
        sys.exit(2)
    download(sys.argv[1], sys.argv[2])
