"""Single exact active candidate inventory; historical evidence remains unchanged."""
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
OLD="org.bouncycastle:bcprov-jdk18on:1.85.2"
NEW="org.bouncycastle:bcprov-jdk18on:1.87"
EXPECTED={"com.hierynomus:smbj:0.15.0","org.slf4j:slf4j-api:2.0.18",
          NEW,"net.engio:mbassador:1.3.2","com.hierynomus:asn-one:0.6.0"}

def candidate_rows():
    root=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    deps=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())
    old_proof=json.loads((ROOT/"docs/quality/SMB-SERVER-52148429684.json").read_text())
    upgrade=json.loads((ROOT/"docs/quality/SMB-BC-UPGRADE-52154715476.json").read_text())
    previous=[r for r in root["records"] if r["coordinate"]=="com.hierynomus:smbj:0.15.0"]+deps["records"]
    if (root["conclusion"]!="success" or deps["conclusion"]!="success" or
        old_proof["conclusion"]!="success" or old_proof["actual_smb_session"]!="passed" or
        len(previous)!=5 or {r["coordinate"]:r["jar_sha256"] for r in previous}!=old_proof["jar_sha256"]):
        raise ValueError("Missing historical artifact evidence")
    row=upgrade["artifact"]
    if (upgrade["conclusion"]!="success" or upgrade["coordinate"]!=NEW or
        upgrade["previous_coordinate"]!=OLD or row["coordinate"]!=NEW or
        not upgrade["publisher_key_continuity"] or upgrade["direct_advisory_matches"]!=0 or
        upgrade["primary_fingerprint"]!="7B121B76A7ED6CE6E60AD51784E913A8E3A748C0" or
        {sig["artifact"]:sig["sha256"] for sig in upgrade["signatures"]}!={"jar":row["jar_sha256"],"pom":row["pom_sha256"]} or
        any(upgrade[k]!=row[k] for k in ("jar_sha256","pom_sha256","jar_bytes")) or
        row["literal_dependencies"] or row["parent"] is not None):
        raise ValueError("Missing exact BC candidate evidence")
    active=[row if r["coordinate"]==OLD else r for r in previous]
    if len(active)!=5 or {r["coordinate"] for r in active}!=EXPECTED:
        raise ValueError("Unexpected active artifact inventory")
    return active
