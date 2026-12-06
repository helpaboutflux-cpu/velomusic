#!/usr/bin/env python3
"""Deploy the VeloMusic proxy Worker without wrangler.

  CF_API_TOKEN=... python3 deploy.py

Account id and script name are constants below; the token only needs
"Workers Scripts: Edit" on the account.
"""
import json
import os
import sys
import urllib.error
import urllib.request

API = "https://api.cloudflare.com/client/v4"
ACCOUNT = "a8f9603ce20f95c8699616d1f008da79"
SCRIPT = "velomusic-proxy"
HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "worker.js")


def call(method, path, token, data=None, ctype=None):
    req = urllib.request.Request(API + path, data=data, method=method)
    req.add_header("Authorization", "Bearer " + token)
    if ctype:
        req.add_header("Content-Type", ctype)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return {"success": False, "http": e.code, "body": e.read().decode()[:1200]}


def main():
    token = os.environ.get("CF_API_TOKEN") or (sys.argv[1] if len(sys.argv) > 1 else "")
    if not token:
        sys.exit("CF_API_TOKEN 필요")
    with open(SRC, "rb") as f:
        src = f.read()

    meta = {
        "main_module": "worker.js",
        "compatibility_date": "2025-01-01",
        "observability": {"enabled": True},
    }
    boundary = "----veloproxyboundary3b7c1d"
    body = b""
    body += (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"metadata\"\r\n"
        f"Content-Type: application/json\r\n\r\n{json.dumps(meta)}\r\n"
    ).encode()
    body += (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\n"
        f"Content-Type: application/javascript+module\r\n\r\n"
    ).encode()
    body += src + f"\r\n--{boundary}--\r\n".encode()

    res = call("PUT", f"/accounts/{ACCOUNT}/workers/scripts/{SCRIPT}", token, body, f"multipart/form-data; boundary={boundary}")
    print(json.dumps(res)[:1500])
    if not res.get("success"):
        sys.exit(1)

    sub = call("POST", f"/accounts/{ACCOUNT}/workers/scripts/{SCRIPT}/subdomain", token, b'{"enabled":true}', "application/json")
    print("subdomain:", json.dumps(sub)[:600])


if __name__ == "__main__":
    main()
