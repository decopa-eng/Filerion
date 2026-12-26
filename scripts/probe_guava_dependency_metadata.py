#!/usr/bin/env python3
"""Metadata-only investigation of RUN-068 drift; never admits a candidate."""
import json
import os
import re
import tempfile
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_toolchain import digest
from probe_patch_candidates import coordinates
from probe_dependency_advisories import collect

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://repo.maven.apache.org/maven2"
VERSIONS = ("32.0.1-jre", "33.4.0-jre", "33.7.2-jre")
KEY = re.compile(r"[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+")
TOKEN = re.compile(r"[A-Za-z0-9_.+-]{1,100}")


def fetch_metadata(url, path, deadline, optional=False, run=subprocess.run):
    """At most three attempts; curl honors Retry-After, outer deadline is hard."""
    if not url.startswith(BASE + "/") or not re.fullmatch(
            re.escape(BASE) + r"/[A-Za-z0-9_.+/-]+", url) or ".." in url[len(BASE):]:
        raise ValueError("Unexpected metadata origin")
    remaining = deadline - time.monotonic()
    if remaining < 1:
        raise ValueError("Metadata request budget exhausted")
    path.unlink(missing_ok=True)
    cmd = ["curl", "--disable", "--fail", "--silent", "--show-error",
           "--proto", "=https", "--connect-timeout", "10", "--max-time", "25",
           "--retry", "2", "--retry-max-time", "60",
           "--max-filesize", "2000000", "--output", str(path),
           "--write-out", "%{http_code}", url]
    try:
        result = run(cmd, capture_output=True, text=True,
                     timeout=min(90, remaining), check=False)
        status = result.stdout.strip()
        print("GUAVA_HTTP " + json.dumps({"url": url, "status": status,
                                           "exit": result.returncode}), flush=True)
        if optional and result.returncode == 22 and status == "404":
            path.unlink(missing_ok=True)
            return False
        if result.returncode != 0 or status != "200" or not path.is_file() or not 0 < path.stat().st_size <= 2_000_000:
            raise ValueError("Metadata retrieval failed: HTTP " + status)
        return True
    except Exception:
        path.unlink(missing_ok=True)
        raise


def pom_rows(root):
    coordinate = coordinates(root)
    ns = root.tag[:-len("project")]
    def field(node, key):
        found = node.findall(ns + key)
        if len(found) > 1:
            raise ValueError("Duplicate POM field")
        return found[0].text.strip() if found and found[0].text else None
    rows = []
    for kind, path in (("direct", "dependencies/dependency"),
                       ("managed", "dependencyManagement/dependencies/dependency")):
        for dep in root.findall("/".join(ns + x for x in path.split("/"))):
            key = str(field(dep, "groupId")) + ":" + str(field(dep, "artifactId"))
            if not KEY.fullmatch(key) or len(rows) >= 200:
                raise ValueError("Invalid POM dependency")
            rows.append({"kind": kind, "key": key, "version_literal": field(dep, "version"),
                         "scope": field(dep, "scope"), "optional": field(dep, "optional")})
    props = {}
    for p in root.findall(ns + "properties/" + "*"):
        key = p.tag[len(ns):]
        value = p.text.strip() if p.text else ""
        if key in props or len(props) >= 200 or len(key) > 150 or len(value) > 1000 or len(p):
            raise ValueError("Invalid POM property")
        props[key] = value
    parent = root.find(ns + "parent")
    return {"coordinate": ":".join(coordinate), "dependencies": rows, "properties": props,
            "parent": [field(parent, k) for k in ("groupId", "artifactId", "version")] if parent is not None else None}


def module_rows(data, version):
    component = data["component"]
    if (component.get("group"), component.get("module"), component.get("version")) != (
            "com.google.guava", "guava", version):
        raise ValueError("Module coordinate mismatch")
    variants = data["variants"]
    if not isinstance(variants, list) or not 1 <= len(variants) <= 64:
        raise ValueError("Variant budget")
    result = []
    names = set()
    for variant in variants:
        name = variant["name"]
        if not isinstance(name, str) or not name or len(name) > 150 or name in names:
            raise ValueError("Invalid variant name")
        names.add(name)
        deps = []
        for kind in ("dependencies", "dependencyConstraints"):
            for dep in variant.get(kind, []):
                key = dep["group"] + ":" + dep["module"]
                if not KEY.fullmatch(key) or len(deps) >= 200:
                    raise ValueError("Dependency budget")
                deps.append({"kind": kind, "key": key, "version": dep.get("version"),
                             "excludes": dep.get("excludes", [])})
        result.append({"name": name, "attributes": variant.get("attributes", {}),
                       "dependencies": deps, "available_at": variant.get("available-at")})
    return result


def self_test():
    xml = '<project><groupId>g</groupId><artifactId>a</artifactId><version>1</version><dependencies><dependency><groupId>g</groupId><artifactId>b</artifactId><version>${v}</version></dependency></dependencies></project>'
    assert pom_rows(ET.fromstring(xml))["dependencies"][0]["version_literal"] == "${v}"
    assert pom_rows(ET.fromstring(xml.replace("<dependencies>", "<dependencyManagement><dependencies>").replace("</dependencies>", "</dependencies></dependencyManagement>")))["dependencies"][0]["kind"] == "managed"
    data = {"component": {"group": "com.google.guava", "module": "guava", "version": "1"},
            "variants": [{"name": "runtime", "dependencies": [{"group": "g", "module": "a",
                                                               "version": {"requires": "2"}}]}]}
    assert module_rows(data, "1")[0]["dependencies"][0]["version"] == {"requires": "2"}
    for bad in ({**data, "variants": []}, {**data, "variants": data["variants"] * 2},
                {**data, "component": {**data["component"], "version": "2"}}):
        try:
            module_rows(bad, "1")
        except ValueError:
            continue
        raise AssertionError("Invalid module accepted")
    print("GUAVA_METADATA_FIXTURES 6 passed", flush=True)
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "fixture.pom"
        url = BASE + "/g/a/1/a-1.pom"
        deadline = time.monotonic() + 100
        def fake(code, status, payload=b"valid"):
            def run(cmd, **kw):
                assert cmd[cmd.index("--retry") + 1] == "2"
                assert cmd[cmd.index("--retry-max-time") + 1] == "60"
                assert 0 < kw["timeout"] <= 90
                path.write_bytes(payload)
                return subprocess.CompletedProcess(cmd, code, status, "")
            return run
        assert fetch_metadata(url, path, deadline, run=fake(0, "200"))
        assert not fetch_metadata(url, path, deadline, optional=True, run=fake(22, "404"))
        assert not path.exists()
        for code, status, payload, optional in ((22, "429", b"rate limit", True),
                                               (22, "404", b"missing", False),
                                               (0, "200", b"", False),
                                               (0, "302", b"redirect", True)):
            try:
                fetch_metadata(url, path, deadline, optional=optional, run=fake(code, status, payload))
            except ValueError:
                assert not path.exists()
                continue
            raise AssertionError("Invalid retrieval accepted")
        try:
            fetch_metadata(url, path, time.monotonic() - 1, run=fake(0, "200"))
        except ValueError:
            pass
        else:
            raise AssertionError("Expired budget accepted")
    print("GUAVA_FETCH_FIXTURES 7 passed", flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    evidence = json.loads((ROOT / "docs/research/experiments/UTP-GUAVA-RUN-068-FAILURE.json").read_text())
    if evidence["run"] != "RUN-068" or evidence["conclusion"] != "failure" or len(evidence["exact_deltas"]) != 52:
        raise ValueError("Invalid failed graph evidence")
    added = sorted({c for r in evidence["exact_deltas"] for c in r["added"]})
    removed = sorted({c for r in evidence["exact_deltas"] for c in r["removed"]})
    if len(added) != 5 or len(removed) > 15:
        raise ValueError("Review changed delta inventory")
    observed = []
    deadline = time.monotonic() + 300
    with tempfile.TemporaryDirectory(prefix="filerion-guava-metadata-") as tmp:
        tmp = Path(tmp)
        for version in VERSIONS:
            url = f"{BASE}/com/google/guava/guava/{version}/guava-{version}"
            p = tmp / (version + ".pom")
            fetch_metadata(url + ".pom", p, deadline)
            row = pom_rows(ET.parse(p).getroot())
            if row["coordinate"] != "com.google.guava:guava:" + version:
                raise ValueError("POM coordinate mismatch")
            row.update(url=url + ".pom", sha256_observed=digest(p))
            parent = row["parent"]
            if parent:
                if any(not isinstance(v, str) or not TOKEN.fullmatch(v) for v in parent):
                    raise ValueError("Unresolved parent coordinate")
                g, a, v = parent
                u = f"{BASE}/{g.replace('.', '/')}/{a}/{v}/{a}-{v}.pom"
                pp = tmp / (version + "-parent.pom")
                fetch_metadata(u, pp, deadline)
                parent_row = pom_rows(ET.parse(pp).getroot())
                if parent_row["coordinate"] != ":".join(parent):
                    raise ValueError("Parent mismatch")
                parent_row.update(url=u, sha256_observed=digest(pp))
                row["parent_observed"] = parent_row
            m = tmp / (version + ".module")
            if not fetch_metadata(url + ".module", m, deadline, optional=True):
                row["module"] = {"observed": False, "http_status": 404}
            else:
                row["module"] = {"observed": True, "url": url + ".module",
                                 "sha256_observed": digest(m),
                                 "variants": module_rows(json.loads(m.read_text()), version)}
            observed.append(row)
            print("GUAVA_METADATA " + json.dumps(row, sort_keys=True), flush=True)
    queries = [{"package": {"name": c.rsplit(":", 1)[0], "ecosystem": "Maven"},
                "version": c.rsplit(":", 1)[1]} for c in added]
    matches = collect(queries)
    result = {"pom_count": len(observed), "module_count": sum(r["module"]["observed"] for r in observed),
              "removed_coordinates": removed, "added_advisories": {c: matches[i] for i, c in enumerate(added)},
              "causal_graph_verified": False, "comparator_relaxed": False,
              "device_runtime": "not_run", "dependency_adoption": False}
    print("GUAVA_METADATA_SCOPE " + json.dumps(result, sort_keys=True), flush=True)
    if any(matches.values()):
        raise SystemExit("Added coordinate advisory match; retain blocker")


if __name__ == "__main__":
    main()
