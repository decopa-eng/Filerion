#!/usr/bin/env python3
"""Bounded attribution leads from the two previously observed source archives."""
import hashlib
import json
import os
import re
import tempfile
import zipfile
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_runtime_license_sources import bounded_entries, COORDINATES, CENTRAL

ROOT = Path(__file__).resolve().parents[1]
RECEIPT = "docs/quality/RUNTIME-LICENSE-SOURCES-52408343297.json"
# Only already observed public source archive bytes are admitted.
PINS = {
    "org.jetbrains:annotations:13.0": (17566, "42a5e144b8e81d50d6913d1007b695e62e614705268d8cf9f13dbdc478c2c68e"),
    "org.jetbrains.kotlin:kotlin-stdlib:2.4.20": (767009, "9a2ce1266925b3cb0ff361392b91c3e288d3e78ca0961bb39e33e27aa6d1749a"),
}
COPYRIGHT = re.compile(r"(?i)^copyright\b")
NOTICE = re.compile(r"(?i)(?:\bSPDX-License-Identifier:|\bcopyright\b)")
MAX_BYTES = 16 * 1024 * 1024
PREFIX_BYTES = 64 * 1024
MAX_DECLARED_ENTRY = 4 * 1024 * 1024
RETRY_COORDINATE = "org.jetbrains.kotlin:kotlin-stdlib:2.4.20"

def inspect(path):
    groups = {}
    total = 0
    files = 0
    no_header = 0
    other_leads = []
    empty_entries = 0
    prefix_only_entries = 0
    incomplete_headers = 0
    marker_files = 0
    with zipfile.ZipFile(path) as archive:
        for item in bounded_entries(archive):
            if not item.filename.endswith((".java",".kt")):
                continue
            if not 0 <= item.file_size <= MAX_DECLARED_ENTRY:
                raise ValueError("Source attribution entry size outside bound")
            files += 1
            if item.file_size == 0:
                empty_entries += 1
                no_header += 1
                continue
            # Attribution is a leading-comment observation, not a full
            # source audit. Avoid inflating the read budget for large files.
            length = min(item.file_size,PREFIX_BYTES)
            partial = length < item.file_size
            if total+length > MAX_BYTES:
                raise ValueError("Source attribution prefix budget exceeded")
            with archive.open(item) as stream:
                data = stream.read(length if partial else length+1)
            if len(data) != length:
                raise ValueError("Source attribution length mismatch")
            total += length
            if partial:
                prefix_only_entries += 1
            # Read leading comment lines only. Do not emit arbitrary source
            # statements, URLs, contact addresses, or full file contents.
            # An arbitrary byte prefix may end within a UTF-8 character.
            # Decode complete lines only; do not report a cut attribution.
            if partial:
                data = data[:data.rfind(b"\n")+1]
            text = data.decode("utf-8-sig",errors="strict")
            header = []
            block = False
            reached_code = False
            for line in text.splitlines():
                stripped = line.strip()
                if not stripped:
                    continue
                if block or stripped.startswith("/*"):
                    block = True
                    header.append(stripped.removeprefix("/*").removeprefix("*").removesuffix("*/").strip())
                    if "*/" in stripped:
                        block = False
                elif stripped.startswith("//"):
                    header.append(stripped[2:].strip())
                else:
                    reached_code = True
                    break
                if len(header) >= 256:
                    break
            if len(header) >= 256 or block or (partial and not reached_code):
                incomplete_headers += 1
            lines = set()
            for line in header:
                if not NOTICE.search(line):
                    continue
                if len(line) > 240 or not line.isprintable() or "@" in line:
                    raise ValueError("Unreviewed attribution line")
                if COPYRIGHT.match(line) or line.lower().startswith("spdx-license-identifier:"):
                    lines.add(line)
            if not lines:
                no_header += 1
            for line in sorted(lines):
                if line not in groups:
                    if len(groups) >= 128:
                        raise ValueError("Attribution group count exceeds bound")
                    groups[line] = []
                groups[line].append(item.filename)
            lower = data.lower()
            markers = [name for name, token in (
                ("threeten",b"threeten"),("colebourne",b"colebourne"),
                ("boost",b"boost software license"),("guava",b"guava authors"),
                ("gwt",b"google inc.")) if token in lower]
            if markers:
                marker_files += 1
                if len(other_leads) < 128:
                    other_leads.append({"entry":item.filename,"markers":markers})
    return {"source_files":files,"uncompressed_bytes_read":total,
            "empty_source_entries":empty_entries,"prefix_only_entries":prefix_only_entries,
            "incomplete_headers":incomplete_headers,"marker_files_in_inspected_bytes":marker_files,
            "marker_examples_truncated":marker_files>len(other_leads),
            "scope":"leading comments and markers in first 64 KiB per source entry",
            "files_without_selected_leading_lines":no_header,
            "attribution_lines":[{"line":line,"file_count":len(names),"example_entry":sorted(names)[0]}
                                 for line,names in sorted(groups.items())],
            "additional_marker_leads":sorted(other_leads,key=lambda x:x["entry"]),
            "complete_license_audit":False}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    receipt=json.loads((ROOT/RECEIPT).read_text())
    if receipt["conclusion"]!="success" or receipt["run_id"]!=52408343297:
        raise ValueError("Prior receipt mismatch")
    records={x["coordinate"]:x for x in receipt["records"]}
    if set(records)!=set(COORDINATES) or set(PINS)!=set(COORDINATES):
        raise ValueError("Unexpected source coordinates")
    with tempfile.TemporaryDirectory(prefix="filerion-attribution-") as tmp:
        for coordinate in (RETRY_COORDINATE,):
            group,module,version=coordinate.split(":")
            size,sha=PINS[coordinate]
            prior=records[coordinate]["sources"]
            if (prior["bytes"],prior["sha256"])!=(size,sha):
                raise ValueError("Prior source identity mismatch")
            name=module+"-"+version+"-sources.jar"
            path=Path(tmp)/name
            fetch(CENTRAL+"/"+group.replace(".","/")+"/"+module+"/"+version+"/"+name,
                  path,size,45)
            if path.stat().st_size!=size:
                raise ValueError("Source archive size mismatch")
            verify_sha(path,sha)
            print("RUNTIME_ATTRIBUTION_EVIDENCE "+json.dumps({
                "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
                "coordinate":coordinate,"source_sha256":sha,"source_bytes":size,
                "prior_run":receipt["run_id"],"inventory":inspect(path),
                "publisher_trust_verified":False,"license_clearance":False,
                "release":"not_run"}),flush=True)
    print("RUNTIME_ATTRIBUTION_SCOPE "+json.dumps({
        "source_archives":1,"binary_downloads":0,"pom_downloads":0,
        "reused_annotations_run":52409640340,
        "build":"not_run","artifact_execution":"not_run","artifacts_retained":False,
        "release":"not_run"}),flush=True)

if __name__=="__main__":
    main()
