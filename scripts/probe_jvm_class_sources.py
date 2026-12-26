#!/usr/bin/env python3
"""Bounded observation of JVM class sources in the isolated patched build.
No raw JVM traces published; no negative reachability or trust guarantee.
"""
import hashlib
import json
import re
from collections import Counter
from pathlib import Path
from urllib.parse import unquote, urlsplit

LINE = re.compile(r"\[class,load\]\s+(\S+)\s+source: (.+)$")
LOG = re.compile(r"classes-(\d+)\.log")
FAMILIES = {"io.netty.": "netty", "com.google.common.": "guava",
            "org.bouncycastle.": "bouncycastle", "org.apache.commons.lang3.": "commons-lang3",
            "org.apache.http.": "httpclient"}
MAX_LOG = 64 * 1024 * 1024
MAX_FILES = 128
MAX_SOURCES = 4096
MAX_HASH_BYTES = 2 * 1024 * 1024 * 1024


def trace_env(env, directory):
    directory.mkdir()
    if not re.fullmatch(r"[A-Za-z0-9_./-]+", str(directory)):
        raise ValueError("unsafe JVM trace path")
    if env.get("JAVA_TOOL_OPTIONS") or env.get("JDK_JAVA_OPTIONS") or env.get("_JAVA_OPTIONS"):
        raise ValueError("unexpected pre-existing JVM instrumentation")
    return {**env, "JAVA_TOOL_OPTIONS": (
        f"-Xlog:class+load=info:file={directory}/classes-%p.log:"
        "uptime,level,tags:filecount=2,filesize=64M")}


def local_path(source):
    if source.startswith("jar:file:"):
        source = source[4:].split("!/", 1)[0]
    try:
        uri = urlsplit(source)
    except ValueError:
        return None
    if uri.scheme != "file" or uri.netloc not in ("", "localhost") or uri.query or uri.fragment:
        return None
    path = Path(unquote(uri.path))
    return path if path.is_absolute() else None


def classify(source, work, sdk, jdk, residual_hashes, residual_names, budget):
    path = local_path(source)
    if path is None:
        return {"location": "non_file_or_unknown", "name": None, "sha256": None,
                "exact_residual": None, "name_residual": None}
    path = path.resolve()
    location = next((label for root, label in ((work, "isolated_work"), (sdk, "sdk"),
                     (jdk, "jdk")) if path.is_relative_to(root.resolve())), "outside_scope")
    # Never publish raw absolute paths or hash outside authorized roots.
    name = path.name if location != "outside_scope" else None
    digest = None
    if location != "outside_scope" and path.suffix == ".jar" and path.is_file():
        size = path.stat().st_size
        if size <= 0 or size > 256 * 1024 * 1024 or budget[0] + size > MAX_HASH_BYTES:
            raise ValueError("JAR hashing budget exceeded")
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        budget[0] += size
    named = residual_names.get(name)
    # Gradle transforms may change a JAR's name and bytes.
    if named is None and name:
        named = next((coord for n, coord in residual_names.items()
                      if name in ("instrumented-" + n, "original-" + n)), None)
    return {"location": location, "name": name, "sha256": digest,
            "exact_residual": residual_hashes.get(digest), "name_residual": named}


def observe(work, sdk, jdk, inventory, stages):
    binary = [x for x in inventory if x["binary"]]
    residual_hashes = {x["retrieved_sha256"]: x["coordinate"] for x in binary}
    residual_names = {x["name"]: x["coordinate"] for x in binary}
    if len(binary) != 18 or len(residual_hashes) != 18 or len(residual_names) != 18:
        raise ValueError("review changed residual binary inventory")
    cache, budget = {}, [0]
    summaries, hits = [], []
    total_files = 0
    for stage in stages:
        directory = work / ("trace-" + stage)
        paths = sorted(directory.iterdir())
        total_files += len(paths)
        if not paths or total_files > MAX_FILES:
            raise ValueError("missing or excessive JVM logs")
        # Rotation means potential lost records. No incomplete result is accepted.
        if any(not LOG.fullmatch(p.name) or not p.is_file() or p.is_symlink() or
               p.stat().st_size > MAX_LOG for p in paths):
            raise ValueError("rotated, invalid or oversized JVM log")
        counts, classes, process_count, unknown = {}, 0, 0, 0
        for p in paths:
            process_classes = 0
            with p.open(encoding="utf-8", errors="strict") as stream:
                for line in stream:
                    match = LINE.search(line.rstrip("\n"))
                    if not match:
                        if "[class,load]" in line:
                            raise ValueError("unparsed class-load line")
                        continue
                    cls, source = match.groups()
                    process_classes += 1
                    if source not in cache:
                        if len(cache) >= MAX_SOURCES:
                            raise ValueError("class-source count limit")
                        cache[source] = classify(source, work, sdk, jdk, residual_hashes,
                                                 residual_names, budget)
                    info = cache[source]
                    family = next((v for k, v in FAMILIES.items() if cls.startswith(k)), None)
                    if info["exact_residual"] or info["name_residual"] or family:
                        # Aggregate counts, not raw JVM log data or class names.
                        key = (source, family)
                        counts[key] = counts.get(key, 0) + 1
                    if info["location"] in ("outside_scope", "non_file_or_unknown"):
                        unknown += 1
            if not process_classes:
                raise ValueError("JVM log contains no parsed class records")
            classes += process_classes
            process_count += 1
        for (source, family), count in sorted(counts.items(), key=lambda x: (x[0][0], x[0][1] or "")):
            hits.append({"stage_started": stage, "family": family, "class_load_events": count,
                         **cache[source]})
        summaries.append({"stage_started": stage, "jvm_logs": process_count,
                          "class_load_events": classes, "unknown_or_external_source_events": unknown})
    result = {"stages": summaries, "source_count": len(cache), "hashed_bytes": budget[0],
              "exact_residual_coordinates": sorted({x["exact_residual"] for x in hits if x["exact_residual"]}),
              "name_residual_coordinates": sorted({x["name_residual"] for x in hits if x["name_residual"]}),
              "family_event_counts": dict(Counter({family: sum(x["class_load_events"] for x in hits
                    if x["family"] == family) for family in FAMILIES.values()})),
              "coverage": "inherited_hotspot_class_load_logs_only",
              "negative_reachability_proven": False, "independent_binary_trust": False,
              "dependency_adoption": False, "product_runtime": "not_run"}
    for hit in hits:
        print("CLASS_SOURCE " + json.dumps(hit), flush=True)
    print("CLASS_SCOPE " + json.dumps(result), flush=True)
    return result


def self_test():
    import tempfile
    with tempfile.TemporaryDirectory(prefix="filerion-trace-test-") as td:
        work = Path(td)
        sdk, jdk = work / "sdk", work / "jdk"
        sdk.mkdir()
        jdk.mkdir()
        jar = work / "renamed.jar"
        jar.write_bytes(b"synthetic")
        h = hashlib.sha256(b"synthetic").hexdigest()
        args = (work, sdk, jdk, {h: "example:lib:1"}, {"old.jar": "example:lib:1"}, [0])
        assert classify(jar.as_uri(), *args)["exact_residual"] == "example:lib:1"
        transformed = work / "instrumented-old.jar"
        transformed.write_bytes(b"changed")
        t = classify(transformed.as_uri(), *args)
        assert t["name_residual"] == "example:lib:1" and t["exact_residual"] is None
        assert classify("shared objects file", *args)["location"] == "non_file_or_unknown"
        assert classify("file:///etc/passwd", *args)["location"] == "outside_scope"
        assert local_path("jar:" + jar.as_uri() + "!/class") == jar
        assert local_path("file://other/path") is None
        assert LINE.search("[0.1s][info][class,load] io.netty.X source: " + jar.as_uri()).groups()[0] == "io.netty.X"
        e = trace_env({}, work / "trace-test")
        assert "filecount=2,filesize=64M" in e["JAVA_TOOL_OPTIONS"]
        try:
            trace_env({"JAVA_TOOL_OPTIONS": "existing"}, work / "trace-invalid")
        except ValueError:
            pass
        else:
            raise AssertionError("accepted pre-existing instrumentation")
    print("CLASS_SCOPE_FIXTURES 9 passed", flush=True)


if __name__ == "__main__":
    self_test()
