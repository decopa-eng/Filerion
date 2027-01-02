#!/usr/bin/env python3
"""Passive certificate recovery for previously scoped publisher keys.
Keyserver is transport only; identity comes from pinned AndroidX scope.
Never discover trust from a short ID, UID, server response or artifact.
No candidate execution, dependency adoption or expired-key override.
"""
import json
import os
import re
import subprocess
import tempfile
import time
from pathlib import Path
from probe_vault_publisher import (ROOT, EVIDENCE, PRIOR, SCOPES, FPR, gpg, verify, fetch, sha, LIMIT)

JSR = "com.google.code.findbugs:jsr305:3.0.2"
JSR_PINS = ("3DBC5D7DC2FB8DD68AA429BD353A436E043E3145", "7616EB882DAF57A11477AAF559A252FB1199D873")
GSON = "com.google.code.gson:gson:2.13.2"
FIRST = ROOT / "docs/quality/VAULT-CERTIFIED-KEYS-53282566747.json"
PREVIOUS = ROOT / "docs/quality/VAULT-PUBLISHER-52231489453.json"
ANCHOR = ROOT / "docs/quality/VAULT-PUBLISHER-TRUST-LEADS.json"
KEY_LIMIT = 262144
KEYSERVER = "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x"
VKS = "https://keys.openpgp.org/vks/v1/by-fingerprint/"


def retrieve_certificate(fingerprint, path, deadline):
    if not FPR.fullmatch(fingerprint) or fingerprint not in {
        SCOPES[GSON][0], *JSR_PINS
    }:
        raise ValueError("Unscoped fingerprint")
    for prefix in (KEYSERVER, VKS):
        remaining = deadline - time.monotonic()
        if remaining < 5:
            raise ValueError("Time budget")
        path.unlink(missing_ok=True)
        p = subprocess.run(["curl", "--disable", "--noproxy", "*", "--fail", "--silent",
            "--show-error", "--proto", "=https", "--connect-timeout", "5",
            "--max-time", "15", "--max-filesize", str(KEY_LIMIT),
            "--output", str(path), "--write-out", "%{http_code}", prefix + fingerprint],
            capture_output=True, text=True, timeout=min(20, remaining))
        if p.returncode or p.stdout.strip() != "200":
            # Only transport unavailability permits the second fixed endpoint.
            continue
        if not path.is_file() or not 0 < path.stat().st_size <= KEY_LIMIT:
            raise ValueError("Certificate size")
        raw = path.read_bytes()
        if not raw.startswith(b"-----BEGIN PGP PUBLIC KEY BLOCK-----"):
            raise ValueError("Not an armored public certificate")
        return raw, prefix
    raise ValueError("Certificate transport unavailable")


def parse_listing(output):
    primaries, subkeys = [], []
    kind = None
    uid = False
    for line in output.splitlines():
        fields = line.split(":")
        if fields[0] in ("pub", "sub"):
            kind = fields[0]
        elif fields[0] == "fpr" and kind:
            if len(fields) <= 9 or not FPR.fullmatch(fields[9]):
                raise ValueError("Fingerprint listing shape")
            (primaries if kind == "pub" else subkeys).append(fields[9])
            kind = None
        elif fields[0] == "uid" and len(fields) > 1 and fields[1] not in ("r", "e", "i", "d"):
            uid = True
    return primaries, subkeys, uid


def check_certificate(home, path, fingerprint):
    # GPG import must accept usable self-certification. UID is not identity.
    show = gpg(home, ["--with-colons", "--fingerprint", "--fingerprint", "--show-keys", str(path)])
    before = parse_listing(show.stdout)
    if show.returncode or before[0] != [fingerprint]:
        raise ValueError("Unscoped or multiple certificate primaries")
    imported = gpg(home, ["--import", str(path)])
    listing = gpg(home, ["--with-colons", "--fingerprint", "--fingerprint", "--list-keys"])
    after = parse_listing(listing.stdout)
    if imported.returncode or listing.returncode or after[0] != [fingerprint] or not after[2]:
        raise ValueError("No usable imported certified UID")
    return after[1]


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
        "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    graph = json.loads(EVIDENCE.read_text())
    previous = json.loads(PREVIOUS.read_text())
    origin = json.loads(PRIOR.read_text())
    anchor = json.loads(ANCHOR.read_text())
    if (graph["run_id"] != 52221546696 or graph["conclusion"] != "success" or
        origin["run_id"] != 52229154319 or previous["run_id"] != 52231489453 or
        previous["verified_binary_and_source_pairs"] != 0 or
        anchor["commit"] != "b3fac68c14e7348afc85091e31f10d220272567d"):
        raise ValueError("Historical evidence mismatch")
    prior = {r["coordinate"]: r for r in origin["records"]}
    rows = {r["coordinate"]: r for r in graph["records"]}
    if set(rows) != set(SCOPES) | {JSR, "androidx.annotation:annotation-jvm:1.8.2"}:
        raise ValueError("Unexpected graph")
    deadline = time.monotonic() + 360
    first = json.loads(FIRST.read_text())
    if (first["run_id"] != 53282566747 or first["conclusion"] != "success" or
        first["commit"] != "4e09f70dfebb98b357dfac70476b4aac319a4d63" or
        first["verified_binary_and_source_pairs"] != 2):
        raise ValueError("First certificate receipt mismatch")
    results = [r for r in first["artifacts"] if r["both_signatures_verified"]]
    if {r["coordinate"] for r in results} != set(SCOPES) - {GSON}:
        raise ValueError("First receipt successful scope")
    for item in results:
        row = rows[item["coordinate"]]
        observations = item["observations"]
        if (item["pinned_primary"] != SCOPES[item["coordinate"]][0] or
            len(observations) != 2 or
            [(x["artifact"], x["artifact_sha256"]) for x in observations] !=
            [(".jar", row["sha256"]), ("-sources.jar", row["source_archive"]["sha256"])] or
            not all(x["signature_verified"] and x["strong_hash"] for x in observations)):
            raise ValueError("First successful signature receipt drift")
    scoped = [(GSON, SCOPES[GSON][0]), *((JSR, x) for x in JSR_PINS)]
    with tempfile.TemporaryDirectory(prefix="filerion-certified-keys-") as temp:
        work = Path(temp)
        for i, (coordinate, fingerprint) in enumerate(scoped):
            item = {"coordinate": coordinate, "pinned_primary": fingerprint,
                    "both_signatures_verified": False}
            try:
                previous_sig = prior[coordinate]["detached_signature"]
                if coordinate != JSR and previous_sig["issuer_fingerprints"] != [fingerprint]:
                    raise ValueError("Previously observed issuer changed")
                home = work / str(i)
                home.mkdir(mode=0o700)
                key = home / "certificate.asc"
                raw, transport = retrieve_certificate(fingerprint, key, deadline)
                item.update(certificate_sha256=sha(raw), transport=transport)
                subkeys = check_certificate(home, key, fingerprint)
                # Existing three coordinates require the original exact primary signer.
                # JSR305 has no full issuer in old packet; test independently pinned
                # coordinate-specific primary only. No guessing or short-ID matching.
                item["certified_import"] = True
                row = rows[coordinate]
                observations = []
                for suffix, digest, size in [
                    (".jar", row["sha256"], row["bytes"]),
                    ("-sources.jar", row["source_archive"]["sha256"], row["source_archive"]["bytes"])
                ]:
                    artifact = home / ("artifact" + suffix)
                    signature = home / ("artifact" + suffix + ".asc")
                    data = fetch(row["origin"] + suffix, artifact, LIMIT, deadline)
                    if (len(data), sha(data)) != (size, digest):
                        raise ValueError("Pinned artifact drift")
                    sig = fetch(row["origin"] + suffix + ".asc", signature, 65536, deadline)
                    if suffix == ".jar" and sha(sig) != previous_sig["signature_sha256"]:
                        raise ValueError("Pinned detached signature drift")
                    result = verify(home, signature, artifact, fingerprint, fingerprint)
                    # Only JSR305 may use a certified subkey of the independently
                    # scoped primary; still require the same strict signature checks.
                    if coordinate == JSR and len(result["valid_signatures"]) == 1:
                        actual = result["valid_signatures"][0]["signer"]
                        if actual in subkeys:
                            result = verify(home, signature, artifact, actual, fingerprint)
                    observations.append({"artifact": suffix, "artifact_sha256": digest,
                                         "signature_sha256": sha(sig), **result})
                    item["observations"] = observations
                item["both_signatures_verified"] = len(observations) == 2 and all(
                    x["signature_verified"] for x in observations)
            except (ValueError, subprocess.TimeoutExpired) as exc:
                item["reason"] = str(exc)[:180]
            results.append(item)
            print("VAULT_CERTIFIED_KEY_ARTIFACT " + json.dumps(item), flush=True)
    print("VAULT_CERTIFIED_KEY_RESULT " + json.dumps({
        "commit": os.environ["GITHUB_SHA"], "artifacts": results,
        "verified_binary_and_source_pairs": len({x["coordinate"] for x in results if x["both_signatures_verified"]}),
        "androidx": "unchanged historical expired signature; not re-run",
        "full_closure": False, "license_clearance": False,
        "dependency_adoption": False, "candidate_executed": False
    }), flush=True)


if __name__ == "__main__":
    main()
