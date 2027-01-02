#!/usr/bin/env python3
"""One new AndroidX certificate source; reuse all four successful pairs.
No expired-key override, clock changes, or candidate execution."""
import json
import os
import subprocess
import tempfile
import time
from pathlib import Path
from probe_vault_publisher import ROOT, EVIDENCE, AX, AX_PRIMARY, AX_SIGNER, gpg, verify, fetch, sha, LIMIT
from probe_vault_certified_keys import check_certificate

RECEIPT = ROOT / "docs/quality/VAULT-CERTIFIED-KEYS-53282886900.json"
OLD = ROOT / "docs/quality/VAULT-PUBLISHER-52231489453.json"
URL = "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x" + AX_PRIMARY

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
        "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    receipt = json.loads(RECEIPT.read_text())
    graph = json.loads(EVIDENCE.read_text())
    old = json.loads(OLD.read_text())
    if (receipt["commit"] != "4592e1c4ff283bee3f0892488c705ea488e9e23a" or receipt["run_id"] != 53282886900 or
        receipt["verified_binary_and_source_pairs"] != 4 or receipt["conclusion"] != "success" or
        old["run_id"] != 52231489453 or graph["run_id"] != 52221546696):
        raise ValueError("Historical receipt mismatch")
    rows = {r["coordinate"]: r for r in graph["records"]}
    passed = {r["coordinate"]: r for r in receipt["artifacts"] if r["both_signatures_verified"]}
    if set(passed) != set(rows) - {AX}:
        raise ValueError("Successful scope mismatch")
    for coordinate, item in passed.items():
        row = rows[coordinate]
        obs = item["observations"]
        if (len(obs) != 2 or
            [(x["artifact"], x["artifact_sha256"]) for x in obs] !=
            [(".jar", row["sha256"]), ("-sources.jar", row["source_archive"]["sha256"])] or
            not all(x["signature_verified"] and x["strong_hash"] for x in obs)):
            raise ValueError("Successful pair receipt drift")
    row = rows[AX]
    prior = next(x for x in old["artifacts"] if x["coordinate"] == AX)
    prior_observations = {x["artifact"]: x for x in prior["observations"]}
    item = {"coordinate": AX, "primary": AX_PRIMARY, "signer": AX_SIGNER,
            "both_signatures_verified": False, "certificate_source": URL}
    deadline = time.monotonic() + 120
    with tempfile.TemporaryDirectory(prefix="filerion-androidx-cert-") as tmp:
        home = Path(tmp)
        home.chmod(0o700)
        key = home / "certificate.asc"
        try:
            p = subprocess.run(["curl", "--disable", "--noproxy", "*", "--fail", "--silent",
                "--show-error", "--proto", "=https", "--connect-timeout", "5", "--max-time", "20",
                "--max-filesize", "262144", "--output", str(key), "--write-out", "%{http_code}", URL],
                capture_output=True, text=True, timeout=25)
            if (p.returncode or p.stdout.strip() != "200" or not key.is_file() or
                not 0 < key.stat().st_size <= 262144):
                raise ValueError("Certificate transport unavailable")
            raw = key.read_bytes()
            if not raw.startswith(b"-----BEGIN PGP PUBLIC KEY BLOCK-----"):
                raise ValueError("Certificate armor")
            item["certificate_sha256"] = sha(raw)
            if AX_SIGNER not in check_certificate(home, key, AX_PRIMARY):
                raise ValueError("Pinned AndroidX signing subkey missing")
            # Explicit expiration and revocation observation, without trusting UID text.
            listing = gpg(home, ["--with-colons", "--fingerprint", "--fingerprint", "--list-keys"])
            if listing.returncode:
                raise ValueError("Certificate listing")
            keys = []
            for line in listing.stdout.splitlines():
                fields = line.split(":")
                if fields[0] in ("pub", "sub"):
                    keys.append({"kind": fields[0], "validity": fields[1],
                                 "created": fields[5], "expires": fields[6]})
                elif fields[0] == "fpr" and keys and "fingerprint" not in keys[-1]:
                    keys[-1]["fingerprint"] = fields[9]
            item["certificate_status"] = [x for x in keys if x.get("fingerprint") in (AX_PRIMARY, AX_SIGNER)]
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
                if sha(sig) != prior_observations[suffix]["signature_sha256"]:
                    raise ValueError("Pinned signature drift")
                observations.append({"artifact": suffix, "artifact_sha256": digest,
                                     "signature_sha256": sha(sig),
                                     **verify(home, signature, artifact, AX_SIGNER, AX_PRIMARY)})
                item["observations"] = observations
            item["both_signatures_verified"] = len(observations) == 2 and all(
                x["signature_verified"] for x in observations)
        except (ValueError, subprocess.TimeoutExpired) as exc:
            item["reason"] = str(exc)[:180]
    print("VAULT_ANDROIDX_CERTIFICATE_RESULT " + json.dumps({
        "commit": os.environ["GITHUB_SHA"], "reused_run": 53282886900,
        "artifacts": list(passed.values()) + [item],
        "verified_binary_and_source_pairs": 4 + int(item["both_signatures_verified"]),
        "license_clearance": False, "dependency_adoption": False,
        "candidate_executed": False}), flush=True)

if __name__ == "__main__":
    main()
