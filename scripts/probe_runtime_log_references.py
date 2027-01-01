#!/usr/bin/env python3
"""Passive logging-reference inventory of previously pinned runtime JARs.

Constant-pool references are candidates, not executed calls, proof of log
absence or a runtime redaction test. Never execute or extract dependencies.
"""
import json
import os
import re
import struct
import tempfile
import zipfile
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_runtime_license_sources import bounded_entries, COORDINATES, CENTRAL

ROOT = Path(__file__).resolve().parents[1]
PINS = {
    "org.jetbrains:annotations:13.0": (17536, "ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478"),
    "org.jetbrains.kotlin:kotlin-stdlib:2.4.20": (1853314, "2226de463d309d4a5500a481320b3dea515a6981dcae1def531fbc158884e25f"),
}
MAX_CLASS = 1024 * 1024
MAX_TOTAL = 32 * 1024 * 1024
MAX_CLASSES = 8192
MAX_EXAMPLES = 128
SAFE_ENTRY = re.compile(r"[A-Za-z0-9_$/.-]+\.class\Z")

def category(owner, name, tag):
    if tag == 9 and owner == b"java/lang/System" and name in (b"out", b"err"):
        return "system_console_field"
    if owner in (b"java/io/PrintStream", b"java/io/PrintWriter") and name in (
            b"print", b"println", b"printf", b"format", b"write", b"append"):
        return "print_output_reference"
    if name == b"printStackTrace":
        return "stack_trace_output_reference"
    if owner == b"java/lang/System" and name in (b"setOut", b"setErr", b"getLogger"):
        return "system_console_or_logger_reference"
    if owner in (b"android/util/Log", b"android/util/Slog"):
        return "android_log_reference"
    if owner.startswith((b"java/util/logging/", b"java/lang/System$Logger",
                         b"org/slf4j/", b"org/apache/logging/", b"org/apache/log4j/",
                         b"ch/qos/logback/", b"timber/log/", b"io/sentry/",
                         b"com/google/firebase/crashlytics/",
                         b"com/google/firebase/analytics/", b"okhttp3/logging/")):
        return "logging_or_telemetry_library_reference"
    if owner.startswith(b"kotlin/io/ConsoleKt") and name in (b"print", b"println"):
        return "kotlin_console_reference"
    return None

def class_categories(data):
    # Parse all JVM constant-pool tag widths, including double-slot constants
    # and invokedynamic. Compare ASCII owner/member bytes directly; modified
    # UTF-8 strings are not decoded, printed or mistaken for invocations.
    pos = 0
    def take(n):
        nonlocal pos
        if n < 0 or pos+n > len(data):
            raise ValueError("Truncated class constant pool")
        part = data[pos:pos+n]
        pos += n
        return part
    def u1():
        return take(1)[0]
    def u2():
        return int.from_bytes(take(2), "big")
    if take(4) != b"\xca\xfe\xba\xbe":
        raise ValueError("Unsupported class magic")
    take(4)
    count = u2()
    if count < 1:
        raise ValueError("Empty class constant pool")
    pool = [None] * count
    index = 1
    while index < count:
        tag = u1()
        if tag == 1:
            item = take(u2())
        elif tag in (3,4):
            item = take(4)
        elif tag in (5,6):
            item = take(8)
            if index+1 >= count:
                raise ValueError("Invalid double-slot constant")
        elif tag in (7,8,16,19,20):
            item = u2()
        elif tag in (9,10,11,12,17,18):
            item = (u2(),u2())
        elif tag == 15:
            item = (u1(),u2())
        else:
            raise ValueError("Unknown class constant tag")
        pool[index] = (tag,item)
        index += 2 if tag in (5,6) else 1
    take(6)  # access flags, this class, superclass
    def at(index, tag):
        if not 0 < index < count or pool[index] is None or pool[index][0] != tag:
            raise ValueError("Invalid member reference")
        return pool[index][1]
    found = set()
    for entry in pool:
        if entry is None or entry[0] not in (9,10,11):
            continue
        tag, (class_id, nat_id) = entry
        owner = at(at(class_id,7),1)
        name_id, descriptor_id = at(nat_id,12)
        name = at(name_id,1)
        at(descriptor_id,1)
        kind = category(owner,name,tag)
        if kind:
            found.add(kind)
    return sorted(found)

def self_check():
    def utf(value):
        return b"\x01"+struct.pack(">H",len(value))+value
    # A String literal with the same name is not a member reference.
    header = b"\xca\xfe\xba\xbe\x00\x00\x00\x34"
    body = (utf(b"java/lang/System")+b"\x07\x00\x01"+utf(b"out")+
            utf(b"Ljava/io/PrintStream;")+b"\x0c\x00\x03\x00\x04")
    tail = b"\x00"*6
    assert class_categories(header+b"\x00\x07"+body+b"\x09\x00\x02\x00\x05"+tail) == ["system_console_field"]
    assert class_categories(header+b"\x00\x07"+body+b"\x08\x00\x03"+tail) == []
    try:
        class_categories(header+b"\x00\x07"+body)
    except ValueError:
        pass
    else:
        raise AssertionError("Accepted truncated class pool")
    assert category(b"java/io/PrintWriter",b"write",10) == "print_output_reference"
    assert category(b"java/lang/Throwable",b"printStackTrace",10) == "stack_trace_output_reference"

def inspect(path):
    classes = total = candidates = 0
    counts = {}
    examples = []
    with zipfile.ZipFile(path) as jar:
        for item in bounded_entries(jar):
            if not item.filename.endswith(".class"):
                continue
            if not SAFE_ENTRY.fullmatch(item.filename):
                raise ValueError("Unexpected class entry name")
            classes += 1
            total += item.file_size
            if classes > MAX_CLASSES or total > MAX_TOTAL or not 0 < item.file_size <= MAX_CLASS:
                raise ValueError("Class inventory exceeds bound")
            with jar.open(item) as stream:
                data = stream.read(item.file_size+1)
            if len(data) != item.file_size:
                raise ValueError("Class entry length mismatch")
            kinds = class_categories(data)
            if kinds:
                candidates += 1
                for kind in kinds:
                    counts[kind] = counts.get(kind,0)+1
                if len(examples) < MAX_EXAMPLES:
                    examples.append({"entry":item.filename,"categories":kinds})
    if not classes:
        raise ValueError("Missing class inventory")
    return {"classes":classes,"class_bytes":total,"candidate_classes":candidates,
            "category_class_counts":counts,"examples":examples,
            "examples_truncated":candidates>len(examples)}

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_check()
    graph = json.loads((ROOT/"docs/quality/PATCHED-GRADLE-GRAPH-52287893680.json").read_text())
    artifacts = graph["runtime_graph"]["artifacts"]
    if graph["run_id"] != 52287893680 or len(artifacts) != len(PINS):
        raise ValueError("Unexpected historical runtime graph")
    expected = {x["coordinate"]:x for x in artifacts}
    if set(expected) != set(PINS) or set(COORDINATES) != set(PINS):
        raise ValueError("Unexpected runtime coordinates")
    with tempfile.TemporaryDirectory(prefix="filerion-runtime-log-") as tmp:
        for coordinate in COORDINATES:
            group,module,version = coordinate.split(":")
            size,sha = PINS[coordinate]
            name = module+"-"+version+".jar"
            old = expected[coordinate]
            if (old["name"],old["bytes"],old["sha256"]) != (name,size,sha):
                raise ValueError("Runtime artifact identity mismatch")
            path = Path(tmp)/name
            fetch(CENTRAL+"/"+group.replace(".","/")+"/"+module+"/"+version+"/"+name,
                  path,size,45)
            if path.stat().st_size != size:
                raise ValueError("Runtime artifact size mismatch")
            verify_sha(path,sha)
            print("RUNTIME_LOG_REFERENCE_INVENTORY "+json.dumps({
                "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
                "coordinate":coordinate,"jar_bytes":size,"jar_sha256":sha,
                "historical_graph_run":graph["run_id"],"inventory":inspect(path),
                "scope":"all class entries in exact pinned JAR; constant-pool member reference candidates only",
                "product_status":"not_run"},sort_keys=True),flush=True)
    print("RUNTIME_LOG_REFERENCE_SCOPE "+json.dumps({
        "coordinates":len(PINS),"build":"not_run","artifact_execution":"not_run",
        "artifacts_retained":False,"complete_current_runtime_graph_verified":False,
        "runtime_redaction_verified":False,"product_status":"not_run"}),flush=True)

if __name__ == "__main__":
    main()
